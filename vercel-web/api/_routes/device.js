const {
  ONLINE_WINDOW_MS,
  getJson,
  setJson,
  deleteJson,
  pushQueue,
  drainQueue,
  rehydrateUserFromProof,
  requireUser,
  readJsonBody,
  normalizeEmail,
  isKvEnabled,
  getStorageMode
} = require('../_lib/store');

const REGISTRY_TTL_SEC = 60 * 60 * 24 * 7;
const BATTERY_HISTORY_WINDOW_MS = 24 * 60 * 60 * 1000;
const BATTERY_HISTORY_TTL_SEC = 60 * 60 * 48;
const BATTERY_STEADY_INTERVAL_MS = 5 * 60 * 1000;
const BATTERY_MAX_POINTS = 360;

function normalizeBatteryHistory(rawList, nowMs = Date.now()) {
  if (!Array.isArray(rawList) || !rawList.length) return [];
  const cutoff = nowMs - BATTERY_HISTORY_WINDOW_MS;
  const maxFuture = nowMs + 60000;
  const valid = [];
  for (const item of rawList) {
    if (!item || typeof item !== 'object') continue;
    const ts = Number(item.ts);
    const pct = Number(item.pct);
    if (!Number.isFinite(ts) || ts < cutoff || ts > maxFuture) continue;
    if (!Number.isFinite(pct) || pct < 0 || pct > 100) continue;
    valid.push({
      ts: Math.round(ts),
      pct: Math.round(pct),
      charging: Boolean(item.charging)
    });
  }
  valid.sort((a, b) => a.ts - b.ts);
  const deduped = [];
  for (const pt of valid) {
    const prev = deduped[deduped.length - 1];
    if (!prev) {
      deduped.push(pt);
      continue;
    }
    if (pt.ts === prev.ts) {
      deduped[deduped.length - 1] = pt;
      continue;
    }
    if (pt.pct !== prev.pct || pt.charging !== prev.charging || pt.ts - prev.ts >= BATTERY_STEADY_INTERVAL_MS) {
      deduped.push(pt);
    }
  }
  return deduped.length > BATTERY_MAX_POINTS ? deduped.slice(-BATTERY_MAX_POINTS) : deduped;
}

function appendBatterySample(history, pct, charging, nowMs = Date.now()) {
  const numPct = Number(pct);
  if (!Number.isFinite(numPct) || numPct < 0 || numPct > 100) {
    return normalizeBatteryHistory(history, nowMs);
  }
  const cleanPct = Math.round(numPct);
  const cleanCharging = Boolean(charging);
  const list = normalizeBatteryHistory(history, nowMs);
  const last = list[list.length - 1];
  if (!last) {
    list.push({ ts: nowMs, pct: cleanPct, charging: cleanCharging });
  } else if (last.charging !== cleanCharging) {
    list.push({ ts: nowMs, pct: cleanPct, charging: cleanCharging });
  } else if (last.pct !== cleanPct) {
    if (nowMs >= last.ts && nowMs - last.ts < 5000) {
      list[list.length - 1] = { ts: nowMs, pct: cleanPct, charging: cleanCharging };
    } else {
      list.push({ ts: nowMs, pct: cleanPct, charging: cleanCharging });
    }
  } else if (nowMs - last.ts >= BATTERY_STEADY_INTERVAL_MS) {
    list.push({ ts: nowMs, pct: cleanPct, charging: cleanCharging });
  }
  return list.length > BATTERY_MAX_POINTS ? list.slice(-BATTERY_MAX_POINTS) : list;
}

function getConfiguredIceServers() {
  const servers = [];
  const rawJson = String(process.env.ICE_SERVERS_JSON || '').trim();
  if (rawJson) {
    try {
      const parsed = JSON.parse(rawJson);
      if (Array.isArray(parsed)) {
        for (const item of parsed) {
          if (item && (item.urls || item.url)) servers.push(item);
        }
      }
    } catch {}
  }

  const turnUrlsRaw = String(process.env.TURN_URLS || '').trim();
  if (turnUrlsRaw) {
    const turnUrls = turnUrlsRaw
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);
    if (turnUrls.length) {
      const entry = { urls: turnUrls };
      if (process.env.TURN_USERNAME) entry.username = String(process.env.TURN_USERNAME).trim();
      if (process.env.TURN_CREDENTIAL) entry.credential = String(process.env.TURN_CREDENTIAL).trim();
      servers.push(entry);
    }
  }

  servers.push(
    { urls: 'stun:stun.l.google.com:19302' },
    { urls: 'stun:stun1.l.google.com:19302' },
    { urls: 'stun:stun2.l.google.com:19302' },
    { urls: 'stun:stun.cloudflare.com:3478' }
  );
  return servers;
}

async function verifyDeviceAuth(email, pin, accountProofToken = '') {
  if (!email || !pin) {
    return { ok: false, code: 'MISSING_CREDENTIALS', message: 'Missing Gmail or Pairing PIN' };
  }
  let user = await getJson(`user:${email}`);
  if ((!user || !user.passwordHash) && accountProofToken) {
    const restored = await rehydrateUserFromProof(accountProofToken, email);
    if (restored) {
      user = restored;
    }
  }
  if (user) {
    if (user.pairCode === pin) {
      return { ok: true };
    }
    return {
      ok: false,
      code: 'PIN_MISMATCH',
      message: 'Pairing PIN mismatch — match the 6-digit PIN shown on Website'
    };
  }
  if (!isKvEnabled() && pin.length >= 4) {
    return { ok: true };
  }
  return {
    ok: false,
    code: 'ACCOUNT_NOT_FOUND',
    message: 'Account not registered on this Website yet'
  };
}

function cleanDeviceId(raw) {
  return String(raw || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 48) || 'default';
}

module.exports = async function handler(req, res) {
  const action = (req.query?.action || '').toLowerCase();

  if (req.method === 'GET' && action === 'status') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }

    const now = Date.now();
    const rawList = (await getJson(`devices:${session.email}`)) || [];
    const devices = rawList.map((d) => ({
      ...d,
      online: now - Number(d.updatedAt || 0) < ONLINE_WINDOW_MS
    }));

    const requestedId = req.query?.deviceId ? cleanDeviceId(req.query.deviceId) : '';
    let activeDeviceId = '';
    if (requestedId && devices.some((d) => d.deviceId === requestedId)) {
      activeDeviceId = requestedId;
    } else {
      const onlineDev = devices.find((d) => d.online);
      activeDeviceId = (onlineDev || devices[0])?.deviceId || '';
    }

    let activeStatus = null;
    let signals = [];
    let batteryHistory = [];
    if (activeDeviceId) {
      activeStatus =
        (await getJson(`status:${session.email}:${activeDeviceId}`)) ||
        devices.find((d) => d.deviceId === activeDeviceId) ||
        null;
      signals = await drainQueue(`sig:${session.email}:${activeDeviceId}`);
      const storedHist = await getJson(`bh:${session.email}:${activeDeviceId}`);
      batteryHistory = normalizeBatteryHistory(
        storedHist || activeStatus?.batteryHistory || [],
        now
      );
      if (activeStatus) {
        activeStatus = { ...activeStatus, batteryHistory };
      }
    }

    const online = activeStatus
      ? now - Number(activeStatus.updatedAt || 0) < ONLINE_WINDOW_MS
      : false;

    const user = await getJson(`user:${session.email}`);

    return res.status(200).json({
      online,
      onlineWindowMs: ONLINE_WINDOW_MS,
      activeDeviceId,
      pairCode: user?.pairCode || session.pairCode || '482910',
      storageMode: getStorageMode(),
      serverTime: now,
      iceServers: getConfiguredIceServers(),
      device: activeStatus,
      batteryHistory,
      devices,
      signals
    });
  }

  if (req.method === 'GET' && action === 'camframe') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const requestedId = req.query?.deviceId ? cleanDeviceId(req.query.deviceId) : 'default';
    const frame = await getJson(`camframe:${session.email}:${requestedId}`);
    if (!frame || !frame.frameBase64 || Date.now() - Number(frame.ts || 0) > 15000) {
      return res.status(200).json({ ok: true, available: false });
    }
    return res.status(200).json({
      ok: true,
      available: true,
      ts: Number(frame.ts || 0),
      lens: String(frame.lens || 'BACK'),
      frameBase64: String(frame.frameBase64)
    });
  }

  if (req.method === 'POST' && action === 'camframe') {
    let body;
    try {
      body = await readJsonBody(req, 256 * 1024);
    } catch (err) {
      return res.status(413).json({ error: err?.message || 'Frame too large' });
    }
    const email = normalizeEmail(req.headers['x-droidlink-email'] || body.email);
    const auth = req.headers.authorization || '';
    const pin = auth.toLowerCase().startsWith('bearer ')
      ? auth.slice(7).trim()
      : String(body.pairCode || '').trim();
    const accountProof = String(req.headers['x-droidlink-account-proof'] || body.accountProof || '').trim();

    const check = await verifyDeviceAuth(email, pin, accountProof);
    if (!check.ok) {
      return res.status(401).json({ error: check.message, errorCode: check.code });
    }
    const deviceId = cleanDeviceId(req.headers['x-droidlink-device-id'] || body.deviceId);
    const frameBase64 = String(body.frameBase64 || '').trim();
    if (!frameBase64 || frameBase64.length > 220000) {
      return res.status(400).json({ error: 'Invalid frame payload' });
    }
    await setJson(`camframe:${email}:${deviceId}`, {
      frameBase64,
      lens: String(body.lens || 'BACK').slice(0, 12),
      ts: Number(body.ts || Date.now())
    }, 20);
    return res.status(200).json({ ok: true });
  }

  if (req.method === 'GET' && action === 'screenframe') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const requestedId = req.query?.deviceId ? cleanDeviceId(req.query.deviceId) : 'default';
    const frame = await getJson(`screenframe:${session.email}:${requestedId}`);
    if (!frame || !frame.frameBase64 || Date.now() - Number(frame.ts || 0) > 15000) {
      return res.status(200).json({ ok: true, available: false });
    }
    return res.status(200).json({
      ok: true,
      available: true,
      ts: Number(frame.ts || 0),
      width: Number(frame.width || 0),
      height: Number(frame.height || 0),
      frameBase64: String(frame.frameBase64)
    });
  }

  if (req.method === 'POST' && action === 'screenframe') {
    let body;
    try {
      body = await readJsonBody(req, 256 * 1024);
    } catch (err) {
      return res.status(413).json({ error: err?.message || 'Frame too large' });
    }
    const email = normalizeEmail(req.headers['x-droidlink-email'] || body.email);
    const auth = req.headers.authorization || '';
    const pin = auth.toLowerCase().startsWith('bearer ')
      ? auth.slice(7).trim()
      : String(body.pairCode || '').trim();
    const accountProof = String(req.headers['x-droidlink-account-proof'] || body.accountProof || '').trim();

    const check = await verifyDeviceAuth(email, pin, accountProof);
    if (!check.ok) {
      return res.status(401).json({ error: check.message, errorCode: check.code });
    }
    const deviceId = cleanDeviceId(req.headers['x-droidlink-device-id'] || body.deviceId);
    const frameBase64 = String(body.frameBase64 || '').trim();
    if (!frameBase64 || frameBase64.length > 220000) {
      return res.status(400).json({ error: 'Invalid frame payload' });
    }
    await setJson(`screenframe:${email}:${deviceId}`, {
      frameBase64,
      width: Number(body.width || 0),
      height: Number(body.height || 0),
      ts: Number(body.ts || Date.now())
    }, 20);
    return res.status(200).json({ ok: true });
  }

  if (req.method === 'POST' && action === 'heartbeat') {
    const body = await readJsonBody(req);
    const email = normalizeEmail(req.headers['x-droidlink-email'] || body.email);
    const auth = req.headers.authorization || '';
    const pin = auth.toLowerCase().startsWith('bearer ')
      ? auth.slice(7).trim()
      : String(body.pairCode || '').trim();
    const accountProof = String(req.headers['x-droidlink-account-proof'] || body.accountProof || '').trim();

    const check = await verifyDeviceAuth(email, pin, accountProof);
    if (!check.ok) {
      return res.status(401).json({ error: check.message, errorCode: check.code });
    }

    const deviceId = cleanDeviceId(req.headers['x-droidlink-device-id'] || body.deviceId);
    const deviceName = String(body.deviceName || body.deviceModel || 'Android Device').trim().slice(0, 48);
    const now = Date.now();

    const hasBatteryField = body.batteryPercent !== undefined && body.batteryPercent !== null && body.batteryPercent !== '';
    const existingHistory = (await getJson(`bh:${email}:${deviceId}`)) || [];
    const mergedInput = Array.isArray(body.batteryHistory) && body.batteryHistory.length
      ? [...existingHistory, ...body.batteryHistory]
      : existingHistory;
    const nextBatteryHistory = hasBatteryField
      ? appendBatterySample(mergedInput, body.batteryPercent, body.isCharging, now)
      : normalizeBatteryHistory(mergedInput, now);
    await setJson(`bh:${email}:${deviceId}`, nextBatteryHistory, BATTERY_HISTORY_TTL_SEC);

    const statusObj = {
      ...body,
      email,
      deviceId,
      deviceName,
      batteryHistory: nextBatteryHistory,
      updatedAt: now
    };
    delete statusObj.accountProof;

    await setJson(`status:${email}:${deviceId}`, statusObj, 600);

    const summary = {
      deviceId,
      deviceName,
      deviceModel: body.deviceModel || 'Android',
      androidVersion: body.androidVersion || '',
      batteryPercent: Number(body.batteryPercent ?? 0),
      isCharging: Boolean(body.isCharging),
      cameraStreaming: Boolean(body.cameraStreaming),
      screenMonitoring: Boolean(body.screenMonitoring),
      micActive: Boolean(body.micActive),
      accessibilityReady: Boolean(body.accessibilityReady),
      deviceAdminActive: Boolean(body.deviceAdminActive),
      deviceOwner: Boolean(body.deviceOwner),
      uninstallBlocked: Boolean(body.uninstallBlocked),
      factoryResetBlocked: Boolean(body.factoryResetBlocked),
      antiBypassLocked: Boolean(body.antiBypassLocked),
      localIp: body.localIp || '',
      publicIp: body.publicIp || '',
      ipCountry: body.ipCountry || '',
      ipCity: body.ipCity || '',
      ipIsp: body.ipIsp || '',
      ipLat: typeof body.ipLat === 'number' ? body.ipLat : null,
      ipLon: typeof body.ipLon === 'number' ? body.ipLon : null,
      gpsLat: typeof body.gpsLat === 'number' ? body.gpsLat : null,
      gpsLon: typeof body.gpsLon === 'number' ? body.gpsLon : null,
      simCards: Array.isArray(body.simCards) ? body.simCards.slice(0, 4) : [],
      emiEnabled: Boolean(body.emiEnabled),
      emiLocked: Boolean(body.emiLocked),
      emiStatus: body.emiStatus || 'ACTIVE',
      emiCustomerName: body.emiCustomerName || '',
      emiImei: body.emiImei || '',
      emiDueDate: body.emiDueDate || '',
      emiDueAmount: body.emiDueAmount || '',
      emiPaymentDetails: body.emiPaymentDetails || '',
      emiSupportPhone: body.emiSupportPhone || '',
      emiLastPaymentAt: Number(body.emiLastPaymentAt || 0),
      geofenceEnabled: Boolean(body.geofenceEnabled),
      geofenceConfigured: Boolean(body.geofenceConfigured),
      geofenceName: body.geofenceName || 'Safe Zone',
      geofenceLat: typeof body.geofenceLat === 'number' ? body.geofenceLat : 0,
      geofenceLon: typeof body.geofenceLon === 'number' ? body.geofenceLon : 0,
      geofenceRadiusMeters: Number(body.geofenceRadiusMeters || 500),
      geofenceInside: body.geofenceInside !== false,
      geofenceDistanceMeters: typeof body.geofenceDistanceMeters === 'number' ? body.geofenceDistanceMeters : null,
      geofenceBreached: Boolean(body.geofenceBreached),
      geofenceLastAlertAt: Number(body.geofenceLastAlertAt || 0),
      geofenceLastAlertMessage: body.geofenceLastAlertMessage || '',
      geofenceAlerts: Array.isArray(body.geofenceAlerts) ? body.geofenceAlerts.slice(0, 25) : [],
      gpsTrail: Array.isArray(body.gpsTrail) ? body.gpsTrail.slice(-40) : [],
      simWatchEnabled: body.simWatchEnabled !== false,
      trustedSimSummary: body.trustedSimSummary || '',
      currentSimSummary: body.currentSimSummary || '',
      simChangeAlertActive: Boolean(body.simChangeAlertActive),
      simChangeLastAlertAt: Number(body.simChangeLastAlertAt || 0),
      simChangeLastAlertMessage: body.simChangeLastAlertMessage || '',
      simChangeAlerts: Array.isArray(body.simChangeAlerts) ? body.simChangeAlerts.slice(0, 25) : [],
      sirenActive: Boolean(body.sirenActive),
      sirenStartedAt: Number(body.sirenStartedAt || 0),
      callRecording: Boolean(body.callRecording),
      autoRecordPhoneCalls: Boolean(body.autoRecordPhoneCalls),
      autoUploadAfterCall: body.autoUploadAfterCall !== false,
      pendingRecordingsCount: Number(body.pendingRecordingsCount || 0),
      pendingRecordings: Array.isArray(body.pendingRecordings) ? body.pendingRecordings.slice(0, 12) : [],
      fileManagerFoldersCount: Number(body.fileManagerFoldersCount || 0),
      fileManagerReady: Boolean(body.fileManagerReady),
      masterVolumePercent: Number(body.masterVolumePercent ?? 50),
      mediaVolumePercent: Number(body.mediaVolumePercent ?? 50),
      notificationVolumePercent: Number(body.notificationVolumePercent ?? 50),
      updatedAt: now
    };
    const existing = (await getJson(`devices:${email}`)) || [];
    const updatedList = [summary, ...existing.filter((d) => d.deviceId !== deviceId)].slice(0, 30);
    await setJson(`devices:${email}`, updatedList, REGISTRY_TTL_SEC);

    const commands = await drainQueue(`cmd:${email}:${deviceId}`);
    return res.status(200).json({
      ok: true,
      deviceId,
      commands,
      iceServers: getConfiguredIceServers()
    });
  }

  if (req.method === 'POST' && action === 'signal') {
    const body = await readJsonBody(req);
    const email = normalizeEmail(req.headers['x-droidlink-email'] || body.email);
    const auth = req.headers.authorization || '';
    const pin = auth.toLowerCase().startsWith('bearer ')
      ? auth.slice(7).trim()
      : String(body.pairCode || '').trim();
    const accountProof = String(req.headers['x-droidlink-account-proof'] || body.accountProof || '').trim();

    const check = await verifyDeviceAuth(email, pin, accountProof);
    if (!check.ok) {
      return res.status(401).json({ error: check.message, errorCode: check.code });
    }

    const deviceId = cleanDeviceId(req.headers['x-droidlink-device-id'] || body.deviceId);
    await pushQueue(`sig:${email}:${deviceId}`, {
      ...body,
      deviceId,
      ts: Date.now()
    }, 90);
    return res.status(200).json({ ok: true });
  }

  if ((req.method === 'POST' && action === 'remove') || req.method === 'DELETE') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const body = req.method === 'POST' ? await readJsonBody(req) : {};
    const targetId = cleanDeviceId(req.query?.deviceId || body.deviceId);
    const existing = (await getJson(`devices:${session.email}`)) || [];
    const filtered = existing.filter((d) => d.deviceId !== targetId);
    await setJson(`devices:${session.email}`, filtered, REGISTRY_TTL_SEC);
    await deleteJson(`status:${session.email}:${targetId}`);
    await deleteJson(`bh:${session.email}:${targetId}`);
    return res.status(200).json({ ok: true, removed: targetId, devicesCount: filtered.length });
  }

  return res.status(400).json({ error: 'Unknown device action' });
};
