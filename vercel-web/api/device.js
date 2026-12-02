const {
  getJson,
  setJson,
  pushQueue,
  drainQueue,
  requireUser,
  readJsonBody,
  normalizeEmail,
  isKvEnabled
} = require('./_lib/store');

const ONLINE_WINDOW_MS = 18000;
const REGISTRY_TTL_SEC = 60 * 60 * 24 * 7;

async function verifyDeviceAuth(email, pin) {
  if (!email || !pin) return false;
  const user = await getJson(`user:${email}`);
  if (user) {
    return user.pairCode === pin;
  }
  return !isKvEnabled() && pin.length >= 4;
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

    return res.status(200).json({
      online,
      activeDeviceId,
      storageMode: isKvEnabled() ? 'vercel-kv' : 'memory',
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

    if (!(await verifyDeviceAuth(email, pin))) {
      return res.status(401).json({ error: 'Invalid device Gmail or Pairing PIN' });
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

    if (!(await verifyDeviceAuth(email, pin))) {
      return res.status(401).json({ error: 'Invalid device credentials' });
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
    await setJson(`status:${session.email}:${targetId}`, null, 1);
    return res.status(200).json({ ok: true, removed: targetId, devicesCount: filtered.length });
  }

  return res.status(400).json({ error: 'Unknown device action' });
};
