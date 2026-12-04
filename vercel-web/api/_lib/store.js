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
    process.env.KV_REST_API_URL;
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

function extractToken(req) {
  const auth = req.headers.authorization || '';
  if (auth.toLowerCase().startsWith('bearer ')) {
    return auth.slice(7).trim();
  }
  if (req.query && typeof req.query.token === 'string' && req.query.token.trim()) {
    return req.query.token.trim();
  }
  const cookie = req.headers.cookie || '';
  for (const part of cookie.split(';')) {
    const t = part.trim();
    if (t.startsWith('droidlink_sid=')) {
      return decodeURIComponent(t.slice('droidlink_sid='.length));
    }
  }
  return '';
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
  res.setHeader('Set-Cookie', attrs.join('; '));
}

function clearSessionCookie(res) {
  res.setHeader('Set-Cookie', 'droidlink_sid=; HttpOnly; Path=/; SameSite=Lax; Max-Age=0');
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
  requireUser,
  readJsonBody,
  readRawBody,
  setSessionCookie,
  clearSessionCookie,
  normalizeEmail
};
