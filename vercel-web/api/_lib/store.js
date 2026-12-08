const crypto = require('crypto');

const KV_URL = process.env.KV_REST_API_URL || process.env.UPSTASH_REDIS_REST_URL || '';
const KV_TOKEN = process.env.KV_REST_API_TOKEN || process.env.UPSTASH_REDIS_REST_TOKEN || '';

const memStore = globalThis.__droidlinkMem || (globalThis.__droidlinkMem = new Map());

function getSessionSecret() {
  if (process.env.SESSION_SECRET && process.env.SESSION_SECRET.trim()) {
    return process.env.SESSION_SECRET.trim();
  }
  const projectSeed =
    process.env.VERCEL_PROJECT_ID ||
    process.env.VERCEL_PROJECT_PRODUCTION_URL ||
    process.env.KV_REST_API_URL ||
    process.env.GOOGLE_CLIENT_SECRET ||
    process.env.VERCEL_GIT_COMMIT_SHA ||
    process.env.VERCEL_URL ||
    process.env.GOOGLE_CLIENT_ID;
  if (projectSeed && String(projectSeed).trim()) {
    return crypto.createHash('sha256').update(`droidlink:${String(projectSeed).trim()}`).digest('hex');
  }
  if (!globalThis.__droidlinkSessionSecret) {
    globalThis.__droidlinkSessionSecret = crypto.randomBytes(32).toString('hex');
  }
  return globalThis.__droidlinkSessionSecret;
}

function isKvEnabled() {
  return Boolean(KV_URL && KV_TOKEN);
}

async function kvCmd(args) {
  const res = await fetch(KV_URL, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${KV_TOKEN}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify(args)
  });
  if (!res.ok) {
    throw new Error(`KV error ${res.status}`);
  }
  const data = await res.json();
  return data.result;
}

async function getJson(key) {
  if (isKvEnabled()) {
    const raw = await kvCmd(['GET', key]);
    if (!raw) return null;
    try {
      return typeof raw === 'string' ? JSON.parse(raw) : raw;
    } catch {
      return null;
    }
  }
  const entry = memStore.get(key);
  if (!entry) return null;
  if (entry.exp && Date.now() > entry.exp) {
    memStore.delete(key);
    return null;
  }
  return entry.val;
}

async function setJson(key, value, ttlSeconds = 0) {
  const serialized = JSON.stringify(value);
  if (isKvEnabled()) {
    if (ttlSeconds > 0) {
      await kvCmd(['SET', key, serialized, 'EX', String(ttlSeconds)]);
    } else {
      await kvCmd(['SET', key, serialized]);
    }
    return;
  }
  memStore.set(key, {
    val: JSON.parse(serialized),
    exp: ttlSeconds > 0 ? Date.now() + ttlSeconds * 1000 : 0
  });
}

async function deleteJson(key) {
  if (isKvEnabled()) {
    await kvCmd(['DEL', key]);
    return;
  }
  memStore.delete(key);
}

async function pushQueue(key, item, ttlSeconds = 120) {
  if (isKvEnabled()) {
    await kvCmd(['RPUSH', key, JSON.stringify(item)]);
    await kvCmd(['EXPIRE', key, String(ttlSeconds)]);
    return;
  }
  const list = (await getJson(key)) || [];
  list.push(item);
  await setJson(key, list.slice(-60), ttlSeconds);
}

async function drainQueue(key) {
  if (isKvEnabled()) {
    const items = [];
    for (let i = 0; i < 40; i++) {
      const raw = await kvCmd(['LPOP', key]);
      if (!raw) break;
      try {
        items.push(typeof raw === 'string' ? JSON.parse(raw) : raw);
      } catch {}
    }
    return items;
  }
  const list = (await getJson(key)) || [];
  memStore.delete(key);
  return list;
}

function hashPassword(password, saltHex) {
  const salt = saltHex || crypto.randomBytes(16).toString('hex');
  const hash = crypto.scryptSync(password, salt, 64).toString('hex');
  return `${salt}:${hash}`;
}

function verifyPassword(password, stored) {
  if (!stored || !stored.includes(':')) return false;
  const [salt, expectedHex] = stored.split(':');
  const actual = crypto.scryptSync(password, salt, 64);
  const expected = Buffer.from(expectedHex, 'hex');
  if (actual.length !== expected.length) return false;
  return crypto.timingSafeEqual(actual, expected);
}

function signSession(payloadObj) {
  const payload = Buffer.from(JSON.stringify(payloadObj)).toString('base64url');
  const sig = crypto.createHmac('sha256', getSessionSecret()).update(payload).digest('base64url');
  return `${payload}.${sig}`;
}

function verifySession(token) {
  if (!token || !token.includes('.')) return null;
  const [payload, sig] = token.split('.');
  if (!payload || !sig) return null;
  const expected = crypto.createHmac('sha256', getSessionSecret()).update(payload).digest('base64url');
  const a = Buffer.from(sig);
  const b = Buffer.from(expected);
  if (a.length !== b.length || !crypto.timingSafeEqual(a, b)) return null;
  try {
    const parsed = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
    if (parsed.exp && Date.now() > parsed.exp) return null;
    return parsed;
  } catch {
    return null;
  }
}

function readCookie(req, name) {
  const cookie = req?.headers?.cookie || '';
  const prefix = `${name}=`;
  for (const part of cookie.split(';')) {
    const t = part.trim();
    if (t.startsWith(prefix)) {
      try {
        return decodeURIComponent(t.slice(prefix.length));
      } catch {
        return '';
      }
    }
  }
  return '';
}

function extractToken(req) {
  const auth = req.headers.authorization || '';
  if (auth.toLowerCase().startsWith('bearer ')) {
    return auth.slice(7).trim();
  }
  if (req.query && typeof req.query.token === 'string' && req.query.token.trim()) {
    return req.query.token.trim();
  }
  return readCookie(req, 'droidlink_sid');
}

function requireUser(req) {
  const token = extractToken(req);
  const session = verifySession(token);
  if (!session || !session.email) return null;
  return session;
}

async function readJsonBody(req, maxBytes = 512 * 1024) {
  if (req.body && typeof req.body === 'object' && !Buffer.isBuffer(req.body)) {
    return req.body;
  }
  if (typeof req.body === 'string' && req.body.length) {
    try {
      return JSON.parse(req.body);
    } catch {
      return {};
    }
  }
  const raw = await readRawBody(req, maxBytes);
  if (!raw.length) return {};
  try {
    return JSON.parse(raw.toString('utf8'));
  } catch {
    return {};
  }
}

function readRawBody(req, maxBytes = 4 * 1024 * 1024) {
  if (Buffer.isBuffer(req.body)) return Promise.resolve(req.body);
  if (typeof req.body === 'string') return Promise.resolve(Buffer.from(req.body));
  return new Promise((resolve, reject) => {
    const chunks = [];
    let total = 0;
    req.on('data', (chunk) => {
      total += chunk.length;
      if (total > maxBytes) {
        reject(new Error('Payload too large'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks)));
    req.on('error', reject);
  });
}

function appendSetCookie(res, cookieStr) {
  const prev = res.getHeader('Set-Cookie');
  if (!prev) {
    res.setHeader('Set-Cookie', cookieStr);
  } else if (Array.isArray(prev)) {
    res.setHeader('Set-Cookie', [...prev, cookieStr]);
  } else {
    res.setHeader('Set-Cookie', [String(prev), cookieStr]);
  }
}

function setSessionCookie(res, token, req) {
  const isHttps = (req.headers['x-forwarded-proto'] || '').includes('https');
  const attrs = [
    `droidlink_sid=${encodeURIComponent(token)}`,
    'HttpOnly',
    'Path=/',
    'SameSite=Lax',
    `Max-Age=${60 * 60 * 24 * 7}`
  ];
  if (isHttps) attrs.push('Secure');
  appendSetCookie(res, attrs.join('; '));
}

function clearSessionCookie(res) {
  appendSetCookie(res, 'droidlink_sid=; HttpOnly; Path=/; SameSite=Lax; Max-Age=0');
}

function setSignedCookie(res, name, payloadObj, req, maxAgeSec = 60 * 60 * 24 * 7) {
  const token = signSession({ ...payloadObj, exp: Date.now() + maxAgeSec * 1000 });
  const isHttps = (req?.headers?.['x-forwarded-proto'] || '').includes('https');
  const attrs = [
    `${name}=${encodeURIComponent(token)}`,
    'HttpOnly',
    'Path=/',
    'SameSite=Lax',
    `Max-Age=${maxAgeSec}`
  ];
  if (isHttps) attrs.push('Secure');
  appendSetCookie(res, attrs.join('; '));
}

function readSignedCookie(req, name) {
  const raw = readCookie(req, name);
  if (!raw) return null;
  return verifySession(raw);
}

function clearNamedCookie(res, name) {
  appendSetCookie(res, `${name}=; HttpOnly; Path=/; SameSite=Lax; Max-Age=0`);
}

function normalizeEmail(email) {
  return String(email || '').trim().toLowerCase();
}

module.exports = {
  isKvEnabled,
  getJson,
  setJson,
  deleteJson,
  pushQueue,
  drainQueue,
  hashPassword,
  verifyPassword,
  signSession,
  verifySession,
  extractToken,
  requireUser,
  readJsonBody,
  readRawBody,
  setSessionCookie,
  clearSessionCookie,
  setSignedCookie,
  readSignedCookie,
  clearNamedCookie,
  normalizeEmail
};
