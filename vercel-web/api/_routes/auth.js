const crypto = require('crypto');
const {
  SESSION_TTL_SEC,
  getJson,
  setJson,
  deleteJson,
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
  indexPairCode,
  lookupEmailByPairCode,
  getStorageMode
} = require('../_lib/store');

const SESSION_TTL_MS = 1000 * SESSION_TTL_SEC;
const SESSION_REFRESH_THRESHOLD_MS = 1000 * 60 * 60 * 24 * 10;
const OTP_TTL_SEC = 300;
const PIN_RL_MAX_FAILS = 5;
const PIN_RL_WINDOW_SEC = 600;
const DEFAULT_GOOGLE_WEB_CLIENT_ID = '294181068680-mliodfu948emogrclrj8u78urf1qodhh.apps.googleusercontent.com';

function sha256Hex(value) {
  return crypto.createHash('sha256').update(String(value || '')).digest('hex');
}

function constantTimeStringEqual(a, b) {
  const ha = crypto.createHash('sha256').update(String(a || '')).digest();
  const hb = crypto.createHash('sha256').update(String(b || '')).digest();
  return crypto.timingSafeEqual(ha, hb);
}

function getClientIpHash(req) {
  const fwd = String(req?.headers?.['x-forwarded-for'] || '').split(',')[0].trim();
  const raw = fwd || String(req?.headers?.['x-real-ip'] || req?.socket?.remoteAddress || 'unknown').trim();
  return sha256Hex(`ip:${raw}`).slice(0, 24);
}

async function checkPinRateLimit(rlKey) {
  const rec = await getJson(rlKey);
  if (!rec || typeof rec !== 'object') return { limited: false, retryAfterSec: 0 };
  const now = Date.now();
  const resetAt = Number(rec.resetAt || 0);
  if (resetAt <= now) return { limited: false, retryAfterSec: 0 };
  if (Number(rec.fails || 0) >= PIN_RL_MAX_FAILS) {
    return { limited: true, retryAfterSec: Math.max(1, Math.ceil((resetAt - now) / 1000)) };
  }
  return { limited: false, retryAfterSec: 0 };
}

async function recordPinFailure(rlKey) {
  const now = Date.now();
  const rec = await getJson(rlKey);
  const active = rec && Number(rec.resetAt || 0) > now ? rec : null;
  const next = {
    fails: Number(active?.fails || 0) + 1,
    resetAt: Number(active?.resetAt || (now + PIN_RL_WINDOW_SEC * 1000))
  };
  const ttl = Math.max(10, Math.ceil((next.resetAt - now) / 1000));
  await setJson(rlKey, next, ttl);
  return next;
}

async function clearPinRateLimit(rlKey) {
  await deleteJson(rlKey);
}

function resolveGoogleClientConfig() {
  const rawEnv = String(process.env.GOOGLE_CLIENT_ID || '').trim();
  const envIds = rawEnv
    ? rawEnv.split(',').map((s) => s.trim()).filter((s) => s.endsWith('.apps.googleusercontent.com'))
    : [];
  const primary = envIds[0] || DEFAULT_GOOGLE_WEB_CLIENT_ID;
  const allowed = new Set(envIds);
  if (process.env.GOOGLE_CLIENT_ID_STRICT !== '1') {
    allowed.add(DEFAULT_GOOGLE_WEB_CLIENT_ID);
  }
  return {
    clientId: primary,
    allowedClientIds: allowed,
    source: envIds.length ? 'env' : 'project-default'
  };
}

async function verifyGoogleIdToken(idToken, allowedClientIds) {
  const token = String(idToken || '').trim();
  if (!token || token.split('.').length !== 3 || token.length > 4096) {
    return { ok: false, errorCode: 'INVALID_GOOGLE_TOKEN', error: 'Invalid Google credential token.' };
  }
  const url = `https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(token)}`;
  let resp;
  try {
    resp = await fetch(url, { method: 'GET' });
  } catch {
    return { ok: false, errorCode: 'GOOGLE_VERIFY_UNAVAILABLE', error: 'Could not reach Google verification service.' };
  }
  const info = await resp.json().catch(() => null);
  if (!resp.ok || !info || typeof info !== 'object') {
    return { ok: false, errorCode: 'INVALID_GOOGLE_TOKEN', error: 'Google token verification failed.' };
  }
  const iss = String(info.iss || '').trim();
  if (iss !== 'accounts.google.com' && iss !== 'https://accounts.google.com') {
    return { ok: false, errorCode: 'INVALID_GOOGLE_ISSUER', error: 'Unexpected Google token issuer.' };
  }
  const aud = String(info.aud || '').trim();
  if (!aud || !allowedClientIds.has(aud)) {
    return {
      ok: false,
      errorCode: 'GOOGLE_AUDIENCE_MISMATCH',
      error: 'Google Client ID mismatch. Verify GOOGLE_CLIENT_ID in Vercel settings.'
    };
  }
  const expSec = Number(info.exp || 0);
  if (!Number.isFinite(expSec) || expSec * 1000 <= Date.now()) {
    return { ok: false, errorCode: 'GOOGLE_TOKEN_EXPIRED', error: 'Google sign-in token expired. Please try again.' };
  }
  const emailVerified = info.email_verified === true || String(info.email_verified).toLowerCase() === 'true';
  const email = normalizeEmail(info.email);
  if (!email || !email.includes('@') || !emailVerified) {
    return { ok: false, errorCode: 'GOOGLE_EMAIL_UNVERIFIED', error: 'Google account email must be verified.' };
  }
  const rawPic = String(info.picture || '').trim().slice(0, 512);
  const safePic = rawPic.startsWith('https://') ? rawPic : '';
  return {
    ok: true,
    email,
    name: String(info.name || info.given_name || email.split('@')[0]).trim().slice(0, 64),
    sub: String(info.sub || '').trim().slice(0, 128),
    picture: safePic
  };
}

function resolveAuthAction(req, bodyAction) {
  const qRaw = req.query?.action;
  const fromQuery = Array.isArray(qRaw) ? qRaw[0] : qRaw;
  if (typeof fromQuery === 'string' && fromQuery.trim()) {
    return fromQuery.trim().toLowerCase();
  }
  const routeRaw = Array.isArray(req.query?.route) ? req.query.route[0] : req.query?.route;
  if (typeof routeRaw === 'string') {
    const cleanRoute = routeRaw.split('?')[0].replace(/^\/+/, '');
    const parts = cleanRoute.split('/').filter(Boolean);
    if (parts.length >= 2 && parts[0].toLowerCase() === 'auth') {
      return parts[1].trim().toLowerCase();
    }
  }
  const rawUrl = String(req.url || '');
  if (rawUrl) {
    try {
      const parsed = new URL(rawUrl, 'http://localhost');
      const spAction = parsed.searchParams.get('action');
      if (spAction && spAction.trim()) {
        return spAction.trim().toLowerCase();
      }
      const pathMatch = /^\/api\/auth\/([^/?]+)/i.exec(parsed.pathname);
      if (pathMatch && pathMatch[1]) {
        return pathMatch[1].trim().toLowerCase();
      }
    } catch {
      // Ignore malformed URLs
    }
  }
  if (typeof bodyAction === 'string' && bodyAction.trim()) {
    return bodyAction.trim().toLowerCase();
  }
  return '';
}

module.exports = async function handler(req, res) {
  let action = resolveAuthAction(req, '');

  if (req.method === 'GET' && action === 'google-config') {
    const cfg = resolveGoogleClientConfig();
    return res.status(200).json({
      ok: true,
      enabled: Boolean(cfg.clientId),
      clientId: cfg.clientId,
      source: cfg.source
    });
  }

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
    if (user && pairCode) {
      await indexPairCode(session.email, pairCode).catch(() => {});
    }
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

  const body = await readJsonBody(req);
  if (!action) {
    action = resolveAuthAction(req, body?.action);
  }

  if (action === 'logout') {
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Missing CSRF header' });
    }
    clearSessionCookie(res);
    return res.status(200).json({ ok: true });
  }

  if (action === 'google') {
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Missing CSRF header' });
    }
    const cfg = resolveGoogleClientConfig();
    const verified = await verifyGoogleIdToken(body.credential || body.idToken, cfg.allowedClientIds);
    if (!verified.ok) {
      return res.status(401).json({
        error: verified.error,
        errorCode: verified.errorCode,
        storageMode: getStorageMode()
      });
    }

    const storageMode = getStorageMode();
    let existing = await getJson(`user:${verified.email}`);
    if (!existing) {
      existing = await rehydrateUserFromProof(body.accountProof || readAccountProofCookie(req), verified.email);
    }

    const displayName = existing?.displayName || verified.name || verified.email.split('@')[0];
    const requestedPin = String(body.pairCode || '').replace(/\D/g, '').slice(0, 8);
    const pairCode = existing?.pairCode || (requestedPin.length >= 4 ? requestedPin : String(crypto.randomInt(100000, 999999)));
    const user = {
      ...(existing || {}),
      email: verified.email,
      displayName,
      pairCode,
      passwordHash: existing?.passwordHash || hashPassword(crypto.randomBytes(24).toString('hex')),
      googleLinked: true,
      googleSub: verified.sub || existing?.googleSub || '',
      picture: verified.picture || existing?.picture || '',
      authProvider: existing?.passwordHash && !existing?.googleLinked ? 'email+google' : 'google',
      createdAt: existing?.createdAt || Date.now()
    };
    await setJson(`user:${verified.email}`, user);
    await indexPairCode(verified.email, pairCode, existing?.pairCode).catch(() => {});

    const token = signSession({
      email: user.email,
      displayName: user.displayName,
      pairCode: user.pairCode,
      exp: Date.now() + SESSION_TTL_MS
    });
    const accountProof = buildAccountProof(user);
    setSessionCookie(res, token, req);
    if (accountProof) {
      setAccountProofCookie(res, accountProof, req);
    }
    return res.status(200).json({
      token,
      email: user.email,
      displayName: user.displayName,
      pairCode: user.pairCode,
      accountProof,
      authProvider: user.authProvider,
      picture: user.picture,
      storageMode
    });
  }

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
    const idxRes = await indexPairCode(session.email, newPin, existing?.pairCode);
    if (idxRes.conflict) {
      return res.status(409).json({
        error: 'This Pairing PIN is already used by another account. Choose a different PIN.',
        errorCode: 'PIN_ALREADY_IN_USE'
      });
    }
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

  if (action === 'otp-create') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required', errorCode: 'AUTH_REQUIRED' });
    }
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Missing CSRF header' });
    }
    let user = await getJson(`user:${session.email}`);
    if (!user || !user.passwordHash) {
      const restored = await rehydrateUserFromProof(readAccountProofCookie(req), session.email);
      if (restored) user = restored;
    }
    const otp = String(crypto.randomInt(100000, 1000000));
    const otpKey = `otp:${sha256Hex(`droidlink-otp:${otp}`)}`;
    const expiresAt = Date.now() + OTP_TTL_SEC * 1000;
    await setJson(
      otpKey,
      {
        email: session.email,
        displayName: user?.displayName || session.displayName || session.email.split('@')[0],
        pairCode: user?.pairCode || session.pairCode || '482910',
        expiresAt
      },
      OTP_TTL_SEC
    );
    return res.status(200).json({
      ok: true,
      otp,
      expiresAt,
      ttlSeconds: OTP_TTL_SEC,
      storageMode: getStorageMode()
    });
  }

  if (action === 'pin') {
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Missing CSRF header' });
    }
    const storageMode = getStorageMode();
    const rawEmail = normalizeEmail(body.email);
    const cleanPin = String(body.pin ?? body.otp ?? body.pairCode ?? '').replace(/\D/g, '').slice(0, 8);
    if (cleanPin.length < 4) {
      return res.status(400).json({
        error: 'Enter a valid 4-8 digit OTP or Pairing PIN.',
        errorCode: 'INVALID_PIN_FORMAT',
        storageMode
      });
    }

    const rlKey = rawEmail ? `pinrl:email:${rawEmail}` : `pinrl:ip:${getClientIpHash(req)}`;
    const rl = await checkPinRateLimit(rlKey);
    if (rl.limited) {
      return res.status(429).json({
        error: `Too many failed PIN attempts. Try again in ${rl.retryAfterSec}s.`,
        errorCode: 'PIN_RATE_LIMITED',
        retryAfterSec: rl.retryAfterSec,
        storageMode
      });
    }

    // Check single-use time-limited OTP first (works with or without email).
    const otpKey = `otp:${sha256Hex(`droidlink-otp:${cleanPin}`)}`;
    const otpRecord = await getJson(otpKey);
    if (
      otpRecord &&
      Number(otpRecord.expiresAt || 0) > Date.now() &&
      (!rawEmail || normalizeEmail(otpRecord.email) === rawEmail)
    ) {
      await deleteJson(otpKey);
      await clearPinRateLimit(rlKey);
      const targetEmail = normalizeEmail(otpRecord.email);
      const user = await getJson(`user:${targetEmail}`);
      const displayName = user?.displayName || otpRecord.displayName || targetEmail.split('@')[0];
      const pairCode = user?.pairCode || otpRecord.pairCode || '482910';
      const token = signSession({
        email: targetEmail,
        displayName,
        pairCode,
        authProvider: 'otp',
        exp: Date.now() + SESSION_TTL_MS
      });
      const accountProof = user?.passwordHash ? buildAccountProof(user) : '';
      setSessionCookie(res, token, req);
      if (accountProof) {
        setAccountProofCookie(res, accountProof, req);
      }
      return res.status(200).json({
        token,
        email: targetEmail,
        displayName,
        pairCode,
        accountProof,
        authProvider: 'otp',
        storageMode
      });
    }

    // Without email, also allow permanent Pairing PIN lookup via hashed pairidx (rate-limited by IP).
    if (!rawEmail || !rawEmail.includes('@')) {
      const matchedEmail = await lookupEmailByPairCode(cleanPin);
      if (matchedEmail) {
        const matchedUser = await getJson(`user:${matchedEmail}`);
        if (matchedUser && matchedUser.pairCode && constantTimeStringEqual(cleanPin, String(matchedUser.pairCode).trim())) {
          await clearPinRateLimit(rlKey);
          const token = signSession({
            email: matchedUser.email,
            displayName: matchedUser.displayName,
            pairCode: matchedUser.pairCode,
            authProvider: 'pin',
            exp: Date.now() + SESSION_TTL_MS
          });
          const accountProof = matchedUser.passwordHash ? buildAccountProof(matchedUser) : '';
          setSessionCookie(res, token, req);
          if (accountProof) {
            setAccountProofCookie(res, accountProof, req);
          }
          return res.status(200).json({
            token,
            email: matchedUser.email,
            displayName: matchedUser.displayName,
            pairCode: matchedUser.pairCode,
            accountProof,
            authProvider: 'pin',
            storageMode
          });
        }
      }
      await recordPinFailure(rlKey);
      return res.status(401).json({
        error: 'Incorrect Pairing PIN or expired OTP.',
        errorCode: 'WRONG_PIN',
        storageMode
      });
    }

    let user = await getJson(`user:${rawEmail}`);
    if (!user || !user.pairCode) {
      const restored = await rehydrateUserFromProof(body.accountProof || readAccountProofCookie(req), rawEmail);
      if (restored) user = restored;
    }
    if (!user || !user.pairCode) {
      await recordPinFailure(rlKey);
      return res.status(401).json({
        error: 'No account found for this Gmail.',
        errorCode: 'ACCOUNT_NOT_FOUND',
        storageMode
      });
    }
    if (!constantTimeStringEqual(cleanPin, String(user.pairCode).trim())) {
      await recordPinFailure(rlKey);
      return res.status(401).json({
        error: 'Incorrect Pairing PIN or OTP.',
        errorCode: 'WRONG_PIN',
        storageMode
      });
    }

    await clearPinRateLimit(rlKey);
    const token = signSession({
      email: user.email,
      displayName: user.displayName,
      pairCode: user.pairCode,
      authProvider: 'pin',
      exp: Date.now() + SESSION_TTL_MS
    });
    const accountProof = user.passwordHash ? buildAccountProof(user) : '';
    setSessionCookie(res, token, req);
    if (accountProof) {
      setAccountProofCookie(res, accountProof, req);
    }
    return res.status(200).json({
      token,
      email: user.email,
      displayName: user.displayName,
      pairCode: user.pairCode,
      accountProof,
      authProvider: 'pin',
      storageMode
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
    await indexPairCode(email, pairCode, existing?.pairCode).catch(() => {});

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
    if (user.pairCode) {
      await indexPairCode(user.email, user.pairCode).catch(() => {});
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
