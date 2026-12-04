const crypto = require('crypto');
const {
  getJson,
  setJson,
  hashPassword,
  verifyPassword,
  signSession,
  requireUser,
  readJsonBody,
  setSessionCookie,
  clearSessionCookie,
  normalizeEmail,
  isKvEnabled
} = require('../_lib/store');

module.exports = async function handler(req, res) {
  const action = (req.query?.action || '').toLowerCase();

  if (req.method === 'GET') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const user = await getJson(`user:${session.email}`);
    return res.status(200).json({
      email: session.email,
      displayName: user?.displayName || session.displayName || session.email.split('@')[0],
      pairCode: user?.pairCode || session.pairCode || '482910'
    });
  }

  if (req.method !== 'POST') {
    return res.status(405).json({ error: 'Method not allowed' });
  }

  if (action === 'logout') {
    clearSessionCookie(res);
    return res.status(200).json({ ok: true });
  }

  const body = await readJsonBody(req);

  if (action === 'set-pin') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const newPin = String(body.pairCode || '').replace(/\D/g, '').slice(0, 8);
    if (newPin.length < 4) {
      return res.status(400).json({ error: 'PIN must be at least 4 digits' });
    }
    const existing = (await getJson(`user:${session.email}`)) || {
      email: session.email,
      displayName: session.displayName || session.email.split('@')[0],
      createdAt: Date.now()
    };
    const updatedUser = {
      ...existing,
      pairCode: newPin
    };
    await setJson(`user:${session.email}`, updatedUser);

    const token = signSession({
      email: updatedUser.email,
      displayName: updatedUser.displayName,
      pairCode: newPin,
      exp: Date.now() + 1000 * 60 * 60 * 24 * 7
    });
    setSessionCookie(res, token, req);
    return res.status(200).json({
      ok: true,
      token,
      email: updatedUser.email,
      displayName: updatedUser.displayName,
      pairCode: newPin
    });
  }

  const storageMode = isKvEnabled() ? 'vercel-kv' : 'memory';

  const email = normalizeEmail(body.email);
  const password = String(body.password || '');

  if (action === 'register') {
    if (!email || !email.includes('@') || !email.includes('.')) {
      return res.status(400).json({ error: 'Valid Gmail address required', errorCode: 'INVALID_EMAIL', storageMode });
    }
    if (password.length < 6) {
      return res.status(400).json({ error: 'Password must be at least 6 characters', errorCode: 'WEAK_PASSWORD', storageMode });
    }
    const existing = await getJson(`user:${email}`);
    if (existing) {
      return res.status(409).json({
        error: 'Account already exists for this Gmail — please log in.',
        errorCode: 'ACCOUNT_EXISTS',
        storageMode
      });
    }
    const displayName = String(body.name || '').trim() || email.split('@')[0];
    const requestedPin = String(body.pairCode || '').replace(/\D/g, '').slice(0, 8);
    const pairCode = requestedPin.length >= 4 ? requestedPin : String(crypto.randomInt(100000, 999999));
    const user = {
      email,
      displayName,
      passwordHash: hashPassword(password),
      pairCode,
      createdAt: Date.now()
    };
    await setJson(`user:${email}`, user);

    const token = signSession({
      email,
      displayName,
      pairCode,
      exp: Date.now() + 1000 * 60 * 60 * 24 * 7
    });
    setSessionCookie(res, token, req);
    return res.status(200).json({ token, email, displayName, pairCode, storageMode });
  }

  if (action === 'login') {
    if (!email || !email.includes('@') || !email.includes('.')) {
      return res.status(400).json({ error: 'Valid Gmail address required', errorCode: 'INVALID_EMAIL', storageMode });
    }
    if (!password) {
      return res.status(400).json({ error: 'Password is required', errorCode: 'MISSING_PASSWORD', storageMode });
    }
    const user = await getJson(`user:${email}`);
    if (!user) {
      return res.status(401).json({
        error: isKvEnabled()
          ? 'No account found for this Gmail — please create an account first.'
          : 'No account found on this server instance (memory resets after redeploy) — please create your account.',
        errorCode: 'ACCOUNT_NOT_FOUND',
        storageMode
      });
    }
    if (!verifyPassword(password, user.passwordHash)) {
      return res.status(401).json({
        error: 'Incorrect password for this Gmail.',
        errorCode: 'WRONG_PASSWORD',
        storageMode
      });
    }
    const token = signSession({
      email: user.email,
      displayName: user.displayName,
      pairCode: user.pairCode,
      exp: Date.now() + 1000 * 60 * 60 * 24 * 7
    });
    setSessionCookie(res, token, req);
    return res.status(200).json({
      token,
      email: user.email,
      displayName: user.displayName,
      pairCode: user.pairCode,
      storageMode
    });
  }

  return res.status(400).json({ error: 'Unknown auth action' });
};
