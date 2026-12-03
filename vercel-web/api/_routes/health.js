const { isKvEnabled } = require('../_lib/store');

module.exports = async function handler(req, res) {
  res.status(200).json({
    ok: true,
    service: 'DroidLink Vercel WebRTC Console',
    unifiedRuntime: true,
    storageMode: isKvEnabled() ? 'vercel-kv' : 'memory',
    timestamp: Date.now()
  });
};
