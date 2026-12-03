const { getJson, requireUser } = require('../_lib/store');

module.exports = async function handler(req, res) {
  const session = requireUser(req);
  if (!session) {
    return res.status(401).json({ error: 'Authentication required' });
  }
  const user = await getJson(`user:${session.email}`);
  const pairCode = user?.pairCode || session.pairCode || '482910';
  const proto = req.headers['x-forwarded-proto'] || 'https';
  const host = req.headers['x-forwarded-host'] || req.headers.host || '';
  const origin = `${proto}://${host}`;
  const qrPayload =
    `droidlink://pair?url=${encodeURIComponent(origin)}` +
    `&email=${encodeURIComponent(session.email)}` +
    `&code=${encodeURIComponent(pairCode)}`;

  res.status(200).json({
    origin,
    email: session.email,
    pairCode,
    qrPayload
  });
};
