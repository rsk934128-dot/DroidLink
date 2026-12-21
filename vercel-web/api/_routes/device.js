const {
  ONLINE_WINDOW_MS,
  getJson,
  setJson,
  deleteJson,
  pushQueue,
  drainQueue,
  rehydrateUserFromProof,
  requireUser,
  hasSameOriginOrCsrfHeader,
  readJsonBody,
  normalizeEmail,
  indexPairCode,
  isPersistentStorageEnabled,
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

const DEFAULT_STUN_SERVERS = [
  { urls: 'stun:stun.l.google.com:19302' },
  { urls: 'stun:stun1.l.google.com:19302' },
  { urls: 'stun:stun2.l.google.com:19302' },
  { urls: 'stun:stun.cloudflare.com:3478' },
  { urls: 'stun:stun.nextcloud.com:443' }
];

const dynamicTurnCache = globalThis.__droidlinkDynamicTurnCache || (globalThis.__droidlinkDynamicTurnCache = {
  key: '',
  expiresAt: 0,
  servers: []
});

function normalizeIceEntry(raw) {
  if (!raw || typeof raw !== 'object') return null;
  const rawUrls = raw.urls ?? raw.url;
  let urls = [];
  if (typeof rawUrls === 'string') {
    urls = rawUrls.split(',').map((s) => s.trim()).filter(Boolean);
  } else if (Array.isArray(rawUrls)) {
    urls = rawUrls.map((s) => String(s || '').trim()).filter(Boolean);
  }
  urls = [...new Set(urls)];
  if (!urls.length) return null;
  const entry = {
    urls: urls.length === 1 ? urls[0] : urls
  };
  const username = String(raw.username || '').trim();
  const credential = String(raw.credential || '').trim();
  if (username) entry.username = username;
  if (credential) entry.credential = credential;
  return entry;
}

function appendIceServersDeduped(target, seenKeys, list) {
  if (!Array.isArray(list)) return;
  for (const raw of list) {
    const entry = normalizeIceEntry(raw);
    if (!entry) continue;
    const urlsArr = Array.isArray(entry.urls) ? entry.urls : [entry.urls];
    const key = `${urlsArr.join('|')}|${entry.username || ''}|${entry.credential || ''}`;
    if (seenKeys.has(key)) continue;
    seenKeys.add(key);
    target.push(entry);
  }
}

function hasTurnEntry(servers) {
  if (!Array.isArray(servers)) return false;
  return servers.some((s) => {
    const u = Array.isArray(s?.urls) ? s.urls.join(',') : String(s?.urls || '');
    return /(^|,)turns?:/i.test(u);
  });
}

async function fetchDynamicProviderIceServers() {
  const cfTokenId = String(process.env.CLOUDFLARE_TURN_TOKEN_ID || '').trim();
  const cfApiToken = String(process.env.CLOUDFLARE_TURN_API_TOKEN || '').trim();
  const meteredDomain = String(process.env.METERED_TURN_DOMAIN || '').trim();
  const meteredKey = String(process.env.METERED_TURN_API_KEY || '').trim();

  if (!cfTokenId && !meteredDomain) {
    return [];
  }
  const cacheKey = `${cfTokenId}:${meteredDomain}`;
  const now = Date.now();
  if (dynamicTurnCache.key === cacheKey && dynamicTurnCache.expiresAt > now && dynamicTurnCache.servers.length) {
    return dynamicTurnCache.servers;
  }

  const fetched = [];
  if (cfTokenId && cfApiToken) {
    try {
      const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
      const timer = controller ? setTimeout(() => controller.abort(), 2500) : null;
      const resp = await fetch(`https://rtc.live.cloudflare.com/v1/turn/keys/${encodeURIComponent(cfTokenId)}/credentials/generate-ice-servers`, {
        method: 'POST',
        headers: {
          Authorization: `Bearer ${cfApiToken}`,
          'Content-Type': 'application/json'
        },
        body: JSON.stringify({ ttl: 3600 }),
        signal: controller ? controller.signal : undefined
      });
      if (timer) clearTimeout(timer);
      if (resp.ok) {
        const data = await resp.json().catch(() => null);
        if (data && Array.isArray(data.iceServers)) {
          fetched.push(...data.iceServers);
        } else if (data && data.iceServers && typeof data.iceServers === 'object') {
          fetched.push(data.iceServers);
        }
      }
    } catch {}
  }

  if (meteredDomain && meteredKey) {
    try {
      const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
      const timer = controller ? setTimeout(() => controller.abort(), 2500) : null;
      const cleanHost = meteredDomain.replace(/^https?:\/\//i, '').replace(/\/+$/, '');
      const resp = await fetch(`https://${cleanHost}/api/v1/turn/credentials?apiKey=${encodeURIComponent(meteredKey)}`, {
        method: 'GET',
        signal: controller ? controller.signal : undefined
      });
      if (timer) clearTimeout(timer);
      if (resp.ok) {
        const data = await resp.json().catch(() => null);
        if (Array.isArray(data)) {
          fetched.push(...data);
        } else if (data && Array.isArray(data.iceServers)) {
          fetched.push(...data.iceServers);
        }
      }
    } catch {}
  }

  if (fetched.length) {
    dynamicTurnCache.key = cacheKey;
    dynamicTurnCache.expiresAt = now + 10 * 60 * 1000;
    dynamicTurnCache.servers = fetched;
  }
  return fetched;
}

function getConfiguredIceServers() {
  const servers = [];
  const seen = new Set();

  const rawJson = String(process.env.ICE_SERVERS_JSON || '').trim();
  if (rawJson) {
    try {
      const parsed = JSON.parse(rawJson);
      if (Array.isArray(parsed)) {
        appendIceServersDeduped(servers, seen, parsed);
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
      appendIceServersDeduped(servers, seen, [entry]);
    }
  }

  appendIceServersDeduped(servers, seen, DEFAULT_STUN_SERVERS);
  return servers;
}

async function resolveIceServersForAccount(email) {
  const servers = [];
  const seen = new Set();
  let forceTurnRelay = false;
  let customTurnConfigured = false;
  let customTurnUrls = '';
  let customTurnUsername = '';

  if (email) {
    const customCfg = await getJson(`turncfg:${normalizeEmail(email)}`);
    if (customCfg && typeof customCfg === 'object') {
      forceTurnRelay = Boolean(customCfg.forceTurnRelay);
      customTurnUrls = String(customCfg.turnUrls || '').trim();
      customTurnUsername = String(customCfg.turnUsername || '').trim();
      const customCred = String(customCfg.turnCredential || '').trim();
      if (customTurnUrls) {
        const urls = customTurnUrls.split(',').map((s) => s.trim()).filter(Boolean);
        if (urls.length) {
          const entry = { urls: urls.length === 1 ? urls[0] : urls };
          if (customTurnUsername) entry.username = customTurnUsername;
          if (customCred) entry.credential = customCred;
          appendIceServersDeduped(servers, seen, [entry]);
          customTurnConfigured = true;
        }
      }
      if (Array.isArray(customCfg.iceServers) && customCfg.iceServers.length) {
        appendIceServersDeduped(servers, seen, customCfg.iceServers);
        customTurnConfigured = true;
      }
    }
  }

  const envConfigured = getConfiguredIceServers();
  const envTurnOnly = envConfigured.filter((s) => hasTurnEntry([s]));
  const envStunOnly = envConfigured.filter((s) => !hasTurnEntry([s]));
  appendIceServersDeduped(servers, seen, envTurnOnly);

  const dynamicTurn = await fetchDynamicProviderIceServers();
  if (dynamicTurn.length) {
    appendIceServersDeduped(servers, seen, dynamicTurn);
  }

  appendIceServersDeduped(servers, seen, envStunOnly);
  appendIceServersDeduped(servers, seen, DEFAULT_STUN_SERVERS);

  const hasTurn = hasTurnEntry(servers);
  const turnSource = customTurnConfigured
    ? 'custom-account'
    : (envTurnOnly.length ? 'vercel-env' : (hasTurn ? 'dynamic-provider' : 'stun-only'));

  return {
    iceServers: servers,
    hasTurn,
    forceTurnRelay: forceTurnRelay && hasTurn,
    rawForceTurnRelay: forceTurnRelay,
    turnSource,
    customTurnConfigured,
    customTurnUrls,
    customTurnUsername
  };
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
      await indexPairCode(email, pin).catch(() => {});
      return { ok: true };
    }
    return {
      ok: false,
      code: 'PIN_MISMATCH',
      message: 'Pairing PIN mismatch — match the 6-digit PIN shown on Website'
    };
  }
  if (!isPersistentStorageEnabled() && pin.length >= 4) {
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
    const manualSelection = req.query?.manual === '1' || req.query?.manual === 'true';
    const onlineDev = devices.find((d) => d.online);
    const requestedDev = requestedId ? devices.find((d) => d.deviceId === requestedId) : null;
    let activeDeviceId = '';
    if (requestedDev && (requestedDev.online || manualSelection || !onlineDev)) {
      activeDeviceId = requestedDev.deviceId;
    } else {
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
    const iceResolved = await resolveIceServersForAccount(session.email);

    return res.status(200).json({
      online,
      onlineWindowMs: ONLINE_WINDOW_MS,
      activeDeviceId,
      pairCode: user?.pairCode || session.pairCode || '482910',
      storageMode: getStorageMode(),
      serverTime: now,
      iceServers: iceResolved.iceServers,
      hasTurn: iceResolved.hasTurn,
      forceTurnRelay: iceResolved.forceTurnRelay,
      turnSource: iceResolved.turnSource,
      customTurnConfigured: iceResolved.customTurnConfigured,
      customTurnUrls: iceResolved.customTurnUrls,
      customTurnUsername: iceResolved.customTurnUsername,
      device: activeStatus,
      batteryHistory,
      devices,
      signals
    });
  }

  if (action === 'ice-config') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const key = `turncfg:${normalizeEmail(session.email)}`;
    if (req.method === 'GET') {
      const iceResolved = await resolveIceServersForAccount(session.email);
      return res.status(200).json({
        ok: true,
        ...iceResolved
      });
    }
    if (req.method === 'POST') {
      const body = await readJsonBody(req);
      if (body.clear) {
        await deleteJson(key);
      } else {
        const existing = (await getJson(key)) || {};
        const turnUrls = typeof body.turnUrls === 'string'
          ? body.turnUrls.trim().slice(0, 600)
          : String(existing.turnUrls || '').trim();
        const turnUsername = typeof body.turnUsername === 'string'
          ? body.turnUsername.trim().slice(0, 128)
          : String(existing.turnUsername || '').trim();
        const existingUrls = String(existing.turnUrls || '').trim();
        const incomingCred = typeof body.turnCredential === 'string' ? body.turnCredential.trim() : undefined;
        const turnCredential = !turnUrls
          ? ''
          : (incomingCred !== undefined && (incomingCred.length > 0 || body.clearCredential || turnUrls !== existingUrls)
            ? incomingCred.slice(0, 256)
            : String(existing.turnCredential || '').trim());
        const forceTurnRelay = typeof body.forceTurnRelay === 'boolean'
          ? body.forceTurnRelay
          : Boolean(existing.forceTurnRelay);
        let iceServers = existing.iceServers || [];
        if (typeof body.iceServersJson === 'string') {
          const trimmedJson = body.iceServersJson.trim();
          if (!trimmedJson) {
            iceServers = [];
          } else {
            try {
              const parsed = JSON.parse(trimmedJson);
              if (!Array.isArray(parsed)) {
                return res.status(400).json({ error: 'ICE_SERVERS_JSON must be a JSON array' });
              }
              iceServers = parsed.map(normalizeIceEntry).filter(Boolean).slice(0, 16);
            } catch {
              return res.status(400).json({ error: 'Invalid ICE_SERVERS_JSON syntax' });
            }
          }
        }
        await setJson(key, {
          turnUrls,
          turnUsername,
          turnCredential,
          forceTurnRelay,
          iceServers,
          updatedAt: Date.now()
        }, 60 * 60 * 24 * 180);
      }
      const iceResolved = await resolveIceServersForAccount(session.email);
      return res.status(200).json({
        ok: true,
        ...iceResolved
      });
    }
    return res.status(405).json({ error: 'Method not allowed' });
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
      source: String(frame.source || 'media_projection'),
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
    const source = body.source === 'shizuku' ? 'shizuku' : 'media_projection';
    await setJson(`screenframe:${email}:${deviceId}`, {
      frameBase64,
      width: Number(body.width || 0),
      height: Number(body.height || 0),
      source,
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
      shizukuInstalled: Boolean(body.shizukuInstalled),
      shizukuRunning: Boolean(body.shizukuRunning),
      shizukuGranted: Boolean(body.shizukuGranted),
      shizukuServiceBound: Boolean(body.shizukuServiceBound),
      shizukuUid: Number.isFinite(Number(body.shizukuUid)) ? Number(body.shizukuUid) : -1,
      shizukuVersion: Number.isFinite(Number(body.shizukuVersion)) ? Number(body.shizukuVersion) : -1,
      shizukuMode: String(body.shizukuMode || '').slice(0, 64),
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
      webrtcControlConnected: Boolean(body.webrtcControlConnected),
      webrtcScreenConnected: Boolean(body.webrtcScreenConnected),
      webrtcCameraConnected: Boolean(body.webrtcCameraConnected),
      webrtcMicConnected: Boolean(body.webrtcMicConnected),
      webrtcIcePath: String(body.webrtcIcePath || ''),
      updatedAt: now
    };
    const existing = (await getJson(`devices:${email}`)) || [];
    const updatedList = [summary, ...existing.filter((d) => d.deviceId !== deviceId)].slice(0, 30);
    await setJson(`devices:${email}`, updatedList, REGISTRY_TTL_SEC);

    // Two-way sync for saved admin command macros
    const MACRO_TTL_SEC = 60 * 60 * 24 * 30;
    let syncedMacros = null;
    if (body.pushAdminMacros && Array.isArray(body.adminMacros)) {
      const cleanedMacros = body.adminMacros
        .map((m) => {
          if (!m || typeof m !== 'object') return null;
          const name = String(m.name || '').trim().replace(/\s+/g, ' ').slice(0, 40);
          const cmds = (Array.isArray(m.commands) ? m.commands : [])
            .map((c) => String(c || '').trim().replace(/\s+/g, ' '))
            .filter((c) => c && c.length <= 120 && !/[\x00-\x1f]/.test(c))
            .slice(0, 6);
          if (!name || !cmds.length) return null;
          const id = String(m.id || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 36)
            || `mac_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`;
          return {
            id,
            name,
            commands: cmds,
            updatedAt: Number(m.updatedAt) > 0 ? Number(m.updatedAt) : now
          };
        })
        .filter(Boolean)
        .slice(0, 20);
      await setJson(`macros:${email}`, cleanedMacros, MACRO_TTL_SEC);
      syncedMacros = cleanedMacros;
    } else {
      const storedMacros = await getJson(`macros:${email}`);
      if (Array.isArray(storedMacros) && storedMacros.length) {
        syncedMacros = storedMacros;
      }
    }

    // Two-way sync for saved macro schedules
    let syncedSchedules = null;
    const DAILY_TIME_RE = /^([01]\d|2[0-3]):([0-5]\d)$/;
    if (body.pushMacroSchedules && Array.isArray(body.macroSchedules)) {
      const cleanedSchedules = body.macroSchedules
        .map((s) => {
          if (!s || typeof s !== 'object') return null;
          const macroId = String(s.macroId || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 36);
          if (!macroId) return null;
          const macroName = String(s.macroName || 'Macro').trim().replace(/\s+/g, ' ').slice(0, 40) || 'Macro';
          const mode = String(s.mode || 'daily').toLowerCase() === 'interval' ? 'interval' : 'daily';
          const rawDaily = String(s.dailyTime || '09:00').trim();
          const dailyTime = DAILY_TIME_RE.test(rawDaily) ? rawDaily : '09:00';
          const rawInt = Number(s.intervalMinutes);
          const intervalMinutes = Number.isFinite(rawInt) ? Math.max(15, Math.min(1440, Math.round(rawInt))) : 60;
          const id = String(s.id || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 36)
            || `sch_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`;
          const rawLast = Number(s.lastRunAt);
          const rawStatus = String(s.lastRunStatus || '').trim().toUpperCase();
          return {
            id,
            macroId,
            macroName,
            mode,
            dailyTime,
            intervalMinutes,
            enabled: s.enabled !== false,
            lastRunAt: Number.isFinite(rawLast) && rawLast > 0 ? rawLast : 0,
            lastRunStatus: ['OK', 'ERR', 'SKIP'].includes(rawStatus) ? rawStatus : '',
            updatedAt: Number(s.updatedAt) > 0 ? Number(s.updatedAt) : now
          };
        })
        .filter(Boolean)
        .slice(0, 15);
      await setJson(`schedules:${email}`, cleanedSchedules, MACRO_TTL_SEC);
      syncedSchedules = cleanedSchedules;
    } else {
      const storedSchedules = await getJson(`schedules:${email}`);
      if (Array.isArray(storedSchedules)) {
        syncedSchedules = storedSchedules;
      }
    }

    const commands = await drainQueue(`cmd:${email}:${deviceId}`);
    const iceResolved = await resolveIceServersForAccount(email);
    return res.status(200).json({
      ok: true,
      deviceId,
      storageMode: getStorageMode(),
      onlineWindowMs: ONLINE_WINDOW_MS,
      commands,
      ...(syncedMacros ? { adminMacros: syncedMacros } : {}),
      ...(syncedSchedules ? { macroSchedules: syncedSchedules } : {}),
      iceServers: iceResolved.iceServers,
      hasTurn: iceResolved.hasTurn,
      forceTurnRelay: iceResolved.forceTurnRelay,
      turnSource: iceResolved.turnSource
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
    }, 90, 120);
    return res.status(200).json({ ok: true });
  }

  if (req.method === 'POST' && action === 'remove-offline') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Invalid request origin' });
    }
    const now = Date.now();
    const existing = (await getJson(`devices:${session.email}`)) || [];
    const keep = [];
    const removedIds = [];
    for (const d of existing) {
      if (!d || !d.deviceId) continue;
      const isOnline = now - Number(d.updatedAt || 0) < ONLINE_WINDOW_MS;
      if (isOnline) {
        keep.push(d);
      } else {
        removedIds.push(d.deviceId);
      }
    }
    await setJson(`devices:${session.email}`, keep, REGISTRY_TTL_SEC);
    for (const id of removedIds) {
      await deleteJson(`status:${session.email}:${id}`);
      await deleteJson(`bh:${session.email}:${id}`);
      await deleteJson(`cmd:${session.email}:${id}`);
      await deleteJson(`sig:${session.email}:${id}`);
      await deleteJson(`camframe:${session.email}:${id}`);
      await deleteJson(`screenframe:${session.email}:${id}`);
    }
    return res.status(200).json({
      ok: true,
      removedCount: removedIds.length,
      removedIds,
      devicesCount: keep.length
    });
  }

  if ((req.method === 'POST' && action === 'remove') || req.method === 'DELETE') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Invalid request origin' });
    }
    const body = req.method === 'POST' ? await readJsonBody(req) : {};
    const rawTargetId = String(req.query?.deviceId || body.deviceId || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 48);
    if (!rawTargetId) {
      return res.status(400).json({ error: 'deviceId is required' });
    }
    const targetId = rawTargetId;
    const existing = (await getJson(`devices:${session.email}`)) || [];
    const filtered = existing.filter((d) => d.deviceId !== targetId);
    await setJson(`devices:${session.email}`, filtered, REGISTRY_TTL_SEC);
    await deleteJson(`status:${session.email}:${targetId}`);
    await deleteJson(`bh:${session.email}:${targetId}`);
    await deleteJson(`cmd:${session.email}:${targetId}`);
    await deleteJson(`sig:${session.email}:${targetId}`);
    await deleteJson(`camframe:${session.email}:${targetId}`);
    await deleteJson(`screenframe:${session.email}:${targetId}`);
    return res.status(200).json({ ok: true, removed: targetId, devicesCount: filtered.length });
  }

  return res.status(400).json({ error: 'Unknown device action' });
};
