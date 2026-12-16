const crypto = require('crypto');
const {
  SESSION_TTL_SEC,
  getJson,
  setJson,
  hashPassword,
  verifyPassword,
  signSession,
  buildAccountProof,
  rehydrateUserFromProof,
  extractToken,
  requireUser,
  hasSameOriginOrCsrfHeader,
  readJsonBody,
  setSessionCookie,
  clearSessionCookie,
  setAccountProofCookie,
  readAccountProofCookie,
  normalizeEmail,
  getStorageMode
} = require('../_lib/store');

const SESSION_TTL_MS = 1000 * SESSION_TTL_SEC;
const SESSION_REFRESH_THRESHOLD_MS = 1000 * 60 * 60 * 24 * 10;

module.exports = async function handler(req, res) {
  const action = (req.query?.action || '').toLowerCase();

  if (req.method === 'GET') {
    const rawToken = extractToken(req);
    const session = requireUser(req);
    if (!session) {
      if (rawToken) {
        clearSessionCookie(res);
      }
      return res.status(401).json({
        authenticated: false,
        hadSession: Boolean(rawToken),
        errorCode: rawToken ? 'SESSION_EXPIRED' : 'AUTH_REQUIRED',
        error: rawToken ? 'Session token is invalid or expired' : 'Authentication required'
      });
    }

    let user = await getJson(`user:${session.email}`);
    if (!user || !user.passwordHash) {
      const restored = await rehydrateUserFromProof(readAccountProofCookie(req), session.email);
      if (restored) user = restored;
    }

    const displayName = user?.displayName || session.displayName || session.email.split('@')[0];
    const pairCode = user?.pairCode || session.pairCode || '482910';
    const remainingMs = session.exp ? Number(session.exp) - Date.now() : 0;
    let activeToken = rawToken;
    let expiresAt = session.exp || (Date.now() + SESSION_TTL_MS);

    if (!session.exp || remainingMs < SESSION_REFRESH_THRESHOLD_MS || pairCode !== session.pairCode) {
      expiresAt = Date.now() + SESSION_TTL_MS;
      activeToken = signSession({
        email: session.email,
        displayName,
        pairCode,
        exp: expiresAt
      });
      setSessionCookie(res, activeToken, req);
    }

    const accountProof = user?.passwordHash ? buildAccountProof(user) : '';
    if (accountProof) {
      setAccountProofCookie(res, accountProof, req);
    }

    return res.status(200).json({
      authenticated: true,
      token: activeToken,
      expiresAt,
      email: session.email,
      displayName,
      pairCode,
      accountProof,
      storageMode: getStorageMode()
    });
  }

  if (req.method !== 'POST') {
    return res.status(405).json({ error: 'Method not allowed' });
  }

  if (action === 'logout') {
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Missing CSRF header' });
    }
    clearSessionCookie(res);
    return res.status(200).json({ ok: true });
  }

  const body = await readJsonBody(req);

  if (action === 'set-pin') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Missing CSRF header' });
    }
    const newPin = String(body.pairCode || '').replace(/\D/g, '').slice(0, 8);
    if (newPin.length < 4) {
      return res.status(400).json({ error: 'PIN must be at least 4 digits' });
    }
    let existing = await getJson(`user:${session.email}`);
    if (!existing || !existing.passwordHash) {
      const restored = await rehydrateUserFromProof(readAccountProofCookie(req), session.email);
      if (restored) existing = restored;
    }
    const baseUser = existing || {
      email: session.email,
      displayName: session.displayName || session.email.split('@')[0],
      createdAt: Date.now()
    };
    const updatedUser = {
      ...baseUser,
      pairCode: newPin
    };
    await setJson(`user:${session.email}`, updatedUser);

    const token = signSession({
      email: updatedUser.email,
      displayName: updatedUser.displayName,
      pairCode: newPin,
      exp: Date.now() + SESSION_TTL_MS
    });
    const accountProof = buildAccountProof(updatedUser);
    setSessionCookie(res, token, req);
    if (accountProof) {
      setAccountProofCookie(res, accountProof, req);
    }
    return res.status(200).json({
      ok: true,
      token,
      email: updatedUser.email,
      displayName: updatedUser.displayName,
      pairCode: newPin,
      accountProof
    });
  }

  const storageMode = getStorageMode();
  const email = normalizeEmail(body.email);
  const password = String(body.password || '');

  if (action === 'register') {
    if (!email || !email.includes('@') || !email.includes('.')) {
      return res.status(400).json({ error: 'Valid Gmail address required', errorCode: 'INVALID_EMAIL', storageMode });
    }
    if (password.length < 6) {
      return res.status(400).json({ error: 'Password must be at least 6 characters', errorCode: 'WEAK_PASSWORD', storageMode });
    }
    let existing = await getJson(`user:${email}`);
    if (!existing) {
      existing = await rehydrateUserFromProof(body.accountProof || readAccountProofCookie(req), email);
    }
    if (existing && existing.passwordHash) {
      return res.status(409).json({
        error: 'Account already exists for this Gmail — please log in.',
        errorCode: 'ACCOUNT_EXISTS',
        storageMode
      });
    }
    const displayName = String(body.name || '').trim() || existing?.displayName || email.split('@')[0];
    const requestedPin = String(body.pairCode || '').replace(/\D/g, '').slice(0, 8);
    const pairCode = requestedPin.length >= 4
      ? requestedPin
      : (existing?.pairCode || String(crypto.randomInt(100000, 999999)));
    const user = {
      email,
      displayName,
      passwordHash: hashPassword(password),
      pairCode,
      createdAt: existing?.createdAt || Date.now()
    };
    await setJson(`user:${email}`, user);

    const token = signSession({
      email,
      displayName,
      pairCode,
      exp: Date.now() + SESSION_TTL_MS
    });
    const accountProof = buildAccountProof(user);
    setSessionCookie(res, token, req);
    setAccountProofCookie(res, accountProof, req);
    return res.status(200).json({
      token,
      email,
      displayName,
      pairCode,
      accountProof,
      storageMode
    });
  }

  if (action === 'login') {
    if (!email || !email.includes('@') || !email.includes('.')) {
      return res.status(400).json({ error: 'Valid Gmail address required', errorCode: 'INVALID_EMAIL', storageMode });
    }
    if (!password) {
      return res.status(400).json({ error: 'Password is required', errorCode: 'MISSING_PASSWORD', storageMode });
    }
    let user = await getJson(`user:${email}`);
    if (!user || !user.passwordHash) {
      const restored = await rehydrateUserFromProof(body.accountProof || readAccountProofCookie(req), email);
      if (restored) {
        user = restored;
      }
    }
    if (!user || !user.passwordHash) {
      return res.status(401).json({
        error: 'No account found for this Gmail — please create an account first.',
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
      exp: Date.now() + SESSION_TTL_MS
    });
    const accountProof = buildAccountProof(user);
    setSessionCookie(res, token, req);
    setAccountProofCookie(res, accountProof, req);
    return res.status(200).json({
      token,
      email: user.email,
      displayName: user.displayName,
      pairCode: user.pairCode,
      accountProof,
      storageMode
    });
  }

  return res.status(400).json({ error: 'Unknown auth action' });
};
