const {
  getJson,
  setJson,
  deleteJson,
  pushQueue,
  drainQueue,
  requireUser,
  readJsonBody,
  normalizeEmail,
  isKvEnabled
} = require('../_lib/store');

const ONLINE_WINDOW_MS = 35000;
const REGISTRY_TTL_SEC = 60 * 60 * 24 * 7;

async function verifyDeviceAuth(email, pin) {
  if (!email || !pin) {
    return { ok: false, code: 'MISSING_CREDENTIALS', message: 'Missing Gmail or Pairing PIN' };
  }
  const user = await getJson(`user:${email}`);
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
    if (activeDeviceId) {
      activeStatus =
        (await getJson(`status:${session.email}:${activeDeviceId}`)) ||
        devices.find((d) => d.deviceId === activeDeviceId) ||
        null;
      signals = await drainQueue(`sig:${session.email}:${activeDeviceId}`);
    }

    const online = activeStatus
      ? now - Number(activeStatus.updatedAt || 0) < ONLINE_WINDOW_MS
      : false;

    const user = await getJson(`user:${session.email}`);

    return res.status(200).json({
      online,
      activeDeviceId,
      pairCode: user?.pairCode || session.pairCode || '482910',
      storageMode: isKvEnabled() ? 'vercel-kv' : 'memory',
      serverTime: now,
      device: activeStatus,
      devices,
      signals
    });
  }

  if (req.method === 'POST' && action === 'heartbeat') {
    const body = await readJsonBody(req);
    const email = normalizeEmail(req.headers['x-droidlink-email'] || body.email);
    const auth = req.headers.authorization || '';
    const pin = auth.toLowerCase().startsWith('bearer ')
      ? auth.slice(7).trim()
      : String(body.pairCode || '').trim();

    const check = await verifyDeviceAuth(email, pin);
    if (!check.ok) {
      return res.status(401).json({ error: check.message, errorCode: check.code });
    }

    const deviceId = cleanDeviceId(req.headers['x-droidlink-device-id'] || body.deviceId);
    const deviceName = String(body.deviceName || body.deviceModel || 'Android Device').trim().slice(0, 48);
    const now = Date.now();

    const statusObj = {
      ...body,
      email,
      deviceId,
      deviceName,
      updatedAt: now
    };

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
    return res.status(200).json({ ok: true, deviceId, commands });
  }

  if (req.method === 'POST' && action === 'signal') {
    const body = await readJsonBody(req);
    const email = normalizeEmail(req.headers['x-droidlink-email'] || body.email);
    const auth = req.headers.authorization || '';
    const pin = auth.toLowerCase().startsWith('bearer ')
      ? auth.slice(7).trim()
      : String(body.pairCode || '').trim();

    const check = await verifyDeviceAuth(email, pin);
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
    return res.status(200).json({ ok: true, removed: targetId, devicesCount: filtered.length });
  }

  return res.status(400).json({ error: 'Unknown device action' });
};
