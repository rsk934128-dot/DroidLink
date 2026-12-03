const { getJson, setJson, pushQueue, requireUser, readJsonBody } = require('../_lib/store');

const ONLINE_WINDOW_MS = 35000;

function cleanDeviceId(raw) {
  return String(raw || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 48);
}

module.exports = async function handler(req, res) {
  if (req.method !== 'POST') {
    return res.status(405).json({ error: 'Method not allowed' });
  }
  const session = requireUser(req);
  if (!session) {
    return res.status(401).json({ error: 'Authentication required' });
  }

  const body = await readJsonBody(req);
  const type = String(body.type || '').trim();
  if (!type) {
    return res.status(400).json({ error: 'Command type required' });
  }

  let targetDeviceId = cleanDeviceId(body.deviceId);
  const devices = (await getJson(`devices:${session.email}`)) || [];
  if (!targetDeviceId) {
    const now = Date.now();
    const online = devices.find((d) => now - Number(d.updatedAt || 0) < ONLINE_WINDOW_MS);
    targetDeviceId = (online || devices[0])?.deviceId || 'default';
  }

  if (type === 'rename_device' && body.name) {
    const cleanName = String(body.name).trim().slice(0, 48);
    if (cleanName && devices.length) {
      const updated = devices.map((d) =>
        d.deviceId === targetDeviceId ? { ...d, deviceName: cleanName } : d
      );
      await setJson(`devices:${session.email}`, updated, 60 * 60 * 24 * 7);
    }
  }

  await pushQueue(`cmd:${session.email}:${targetDeviceId}`, {
    ...body,
    deviceId: targetDeviceId,
    ts: Date.now()
  }, 60);

  return res.status(200).json({
    ok: true,
    deviceId: targetDeviceId,
    queued: type,
    message: `Command ${type} queued for ${targetDeviceId}`
  });
};
