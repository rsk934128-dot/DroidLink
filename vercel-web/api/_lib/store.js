const crypto = require('crypto');
const fs = require('fs');
const os = require('os');
const path = require('path');

function getKvUrl() {
  return String(
    process.env.KV_REST_API_URL ||
    process.env.UPSTASH_REDIS_REST_URL ||
    ''
  ).trim().replace(/\/+$/, '');
}

function getKvToken() {
  return String(
    process.env.KV_REST_API_TOKEN ||
    process.env.UPSTASH_REDIS_REST_TOKEN ||
    ''
  ).trim();
}

const ONLINE_WINDOW_MS = Math.max(
  35000,
  Number(process.env.DROIDLINK_ONLINE_WINDOW_MS || 120000)
);
const SESSION_TTL_SEC = 60 * 60 * 24 * 30;
const ACCOUNT_PROOF_TTL_SEC = 60 * 60 * 24 * 180;

const memStore = globalThis.__droidlinkMem || (globalThis.__droidlinkMem = new Map());
let diskState = globalThis.__droidlinkDiskState || (globalThis.__droidlinkDiskState = {
  filePath: '',
  mtimeMs: -1
});

function getStoreFilePath() {
  const custom = process.env.DROIDLINK_STORE_FILE;
  if (custom && custom.trim()) {
    return custom.trim();
  }
  return path.join(os.tmpdir(), 'droidlink_store.json');
}

function isEphemeralKey(key) {
  const k = String(key || '');
  return k.startsWith('camframe:') || k.startsWith('screenframe:');
}

function pruneExpiredFromMap(targetMap) {
  const now = Date.now();
  for (const [k, entry] of targetMap.entries()) {
    if (entry && entry.exp && now > entry.exp) {
      targetMap.delete(k);
    }
  }
}

function syncFromDiskIfNeeded() {
  if (isKvEnabled()) return;
  const filePath = getStoreFilePath();
  if (diskState.filePath !== filePath) {
    memStore.clear();
    diskState.filePath = filePath;
    diskState.mtimeMs = -1;
  }
  try {
    if (!fs.existsSync(filePath)) {
      return;
    }
    const stat = fs.statSync(filePath);
    if (stat.mtimeMs === diskState.mtimeMs) {
      return;
    }
    const raw = fs.readFileSync(filePath, 'utf8');
    if (!raw.trim()) {
      diskState.mtimeMs = stat.mtimeMs;
      return;
    }
    const parsed = JSON.parse(raw);
    if (parsed && typeof parsed === 'object') {
      const now = Date.now();
      for (const [k, entry] of Object.entries(parsed)) {
        if (!entry || (entry.exp && now > entry.exp)) continue;
        memStore.set(k, entry);
      }
    }
    diskState.mtimeMs = stat.mtimeMs;
  } catch {
    // Non-fatal: keep in-memory entries active if temp storage read fails
  }
}

function flushToDisk() {
  if (isKvEnabled()) return;
  const filePath = getStoreFilePath();
  try {
    pruneExpiredFromMap(memStore);
    const out = {};
    for (const [k, entry] of memStore.entries()) {
      if (isEphemeralKey(k)) continue;
      out[k] = entry;
    }
    const dir = path.dirname(filePath);
    if (!fs.existsSync(dir)) {
      fs.mkdirSync(dir, { recursive: true });
    }
    const tmpFile = `${filePath}.${process.pid}.${Date.now()}.tmp`;
    fs.writeFileSync(tmpFile, JSON.stringify(out), 'utf8');
    fs.renameSync(tmpFile, filePath);
    const stat = fs.statSync(filePath);
    diskState.filePath = filePath;
    diskState.mtimeMs = stat.mtimeMs;
  } catch {
    // Non-fatal fallback to memory when filesystem is read-only
  }
}

function getSessionSecret() {
  if (process.env.SESSION_SECRET && process.env.SESSION_SECRET.trim()) {
    return process.env.SESSION_SECRET.trim();
  }
  const projectSeed =
    process.env.VERCEL_PROJECT_ID ||
    process.env.VERCEL_PROJECT_PRODUCTION_URL ||
    getKvUrl() ||
    process.env.GOOGLE_CLIENT_SECRET ||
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
  return Boolean(getKvUrl() && getKvToken());
}

function getStorageMode() {
  return isKvEnabled() ? 'vercel-kv' : 'file-cache';
}

async function kvCmd(args) {
  const url = getKvUrl();
  const token = getKvToken();
  const res = await fetch(url, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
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

async function kvPipeline(commands) {
  const url = getKvUrl();
  const token = getKvToken();
  const res = await fetch(`${url}/pipeline`, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${token}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify(commands)
  });
  if (!res.ok) {
    throw new Error(`KV pipeline error ${res.status}`);
  }
  const results = await res.json();
  return Array.isArray(results) ? results : [];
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
  syncFromDiskIfNeeded();
  const entry = memStore.get(key);
  if (!entry) return null;
  if (entry.exp && Date.now() > entry.exp) {
    memStore.delete(key);
    if (!isEphemeralKey(key)) flushToDisk();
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
  syncFromDiskIfNeeded();
  memStore.set(key, {
    val: JSON.parse(serialized),
    exp: ttlSeconds > 0 ? Date.now() + ttlSeconds * 1000 : 0
  });
  if (!isEphemeralKey(key)) {
    flushToDisk();
  }
}

async function deleteJson(key) {
  if (isKvEnabled()) {
    await kvCmd(['DEL', key]);
    return;
  }
  syncFromDiskIfNeeded();
  const existed = memStore.delete(key);
  if (existed && !isEphemeralKey(key)) {
    flushToDisk();
  }
}

async function pushQueue(key, item, ttlSeconds = 120, maxItems = 120) {
  if (isKvEnabled()) {
    const keep = String(-Math.max(20, maxItems));
    await kvPipeline([
      ['RPUSH', key, JSON.stringify(item)],
      ['LTRIM', key, keep, '-1'],
      ['EXPIRE', key, String(ttlSeconds)]
    ]);
    return;
  }
  const list = (await getJson(key)) || [];
  list.push(item);
  await setJson(key, list.slice(-Math.max(20, maxItems)), ttlSeconds);
}

async function drainQueue(key) {
  if (isKvEnabled()) {
    const results = await kvPipeline([
      ['LRANGE', key, '0', '-1'],
      ['DEL', key]
    ]);
    const rawList = results[0] && Array.isArray(results[0].result) ? results[0].result : [];
    const items = [];
    for (const raw of rawList) {
      if (!raw) continue;
      try {
        items.push(typeof raw === 'string' ? JSON.parse(raw) : raw);
      } catch {}
    }
    return items;
  }
  syncFromDiskIfNeeded();
  const list = (await getJson(key)) || [];
  if (memStore.delete(key)) {
    flushToDisk();
  }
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
  if (!salt || !expectedHex) return false;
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
  if (!token || typeof token !== 'string' || !token.includes('.')) return null;
  const parts = token.split('.');
  if (parts.length !== 2) return null;
  const [payload, sig] = parts;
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

function buildAccountProof(user) {
  if (!user || !user.email || !user.passwordHash) return '';
  return signSession({
    t: 'acct',
    email: normalizeEmail(user.email),
    displayName: String(user.displayName || '').trim() || normalizeEmail(user.email).split('@')[0],
    pairCode: String(user.pairCode || '482910'),
    passwordHash: String(user.passwordHash),
    createdAt: Number(user.createdAt || Date.now()),
    exp: Date.now() + ACCOUNT_PROOF_TTL_SEC * 1000
  });
}

function verifyAccountProof(token) {
  const parsed = verifySession(token);
  if (!parsed || parsed.t !== 'acct' || !parsed.email || !parsed.passwordHash) {
    return null;
  }
  return {
    email: normalizeEmail(parsed.email),
    displayName: String(parsed.displayName || '').trim() || normalizeEmail(parsed.email).split('@')[0],
    pairCode: String(parsed.pairCode || '482910'),
    passwordHash: String(parsed.passwordHash),
    createdAt: Number(parsed.createdAt || Date.now())
  };
}

async function rehydrateUserFromProof(proofToken, expectedEmail = '') {
  const proof = verifyAccountProof(proofToken);
  if (!proof) return null;
  const cleanExpected = normalizeEmail(expectedEmail);
  if (cleanExpected && proof.email !== cleanExpected) return null;
  const existing = await getJson(`user:${proof.email}`);
  if (existing && existing.passwordHash) {
    return existing;
  }
  const restored = {
    email: proof.email,
    displayName: existing?.displayName || proof.displayName,
    passwordHash: proof.passwordHash,
    pairCode: existing?.pairCode || proof.pairCode,
    createdAt: existing?.createdAt || proof.createdAt
  };
  await setJson(`user:${proof.email}`, restored);
  return restored;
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
  if (!session || !session.email || session.t === 'acct') return null;
  return session;
}

function hasSameOriginOrCsrfHeader(req) {
  const auth = String(req?.headers?.authorization || '');
  if (auth.toLowerCase().startsWith('bearer ')) return true;
  if (String(req?.headers?.['x-requested-with'] || '') === 'DroidLink') return true;
  const origin = String(req?.headers?.origin || '').trim();
  if (origin) {
    try {
      const originHost = new URL(origin).host.toLowerCase();
      const rawReqHost = String(req.headers['x-forwarded-host'] || req.headers.host || '');
      const reqHost = rawReqHost.split(',')[0].trim().toLowerCase();
      if (reqHost && originHost === reqHost) return true;
    } catch {
      return false;
    }
  }
  return false;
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

function isRequestHttps(req) {
  return String(req?.headers?.['x-forwarded-proto'] || '').includes('https');
}

function setSessionCookie(res, token, req) {
  const isHttps = isRequestHttps(req);
  const attrs = [
    `droidlink_sid=${encodeURIComponent(token)}`,
    'HttpOnly',
    'Path=/',
    'SameSite=Lax',
    `Max-Age=${SESSION_TTL_SEC}`
  ];
  if (isHttps) attrs.push('Secure');
  appendSetCookie(res, attrs.join('; '));
}

function clearSessionCookie(res) {
  appendSetCookie(res, 'droidlink_sid=; HttpOnly; Path=/; SameSite=Lax; Max-Age=0');
}

function setAccountProofCookie(res, proofToken, req) {
  if (!proofToken) return;
  const isHttps = isRequestHttps(req);
  const attrs = [
    `droidlink_acct=${encodeURIComponent(proofToken)}`,
    'HttpOnly',
    'Path=/',
    'SameSite=Lax',
    `Max-Age=${ACCOUNT_PROOF_TTL_SEC}`
  ];
  if (isHttps) attrs.push('Secure');
  appendSetCookie(res, attrs.join('; '));
}

function readAccountProofCookie(req) {
  return readCookie(req, 'droidlink_acct');
}

function setSignedCookie(res, name, payloadObj, req, maxAgeSec = 60 * 60 * 24 * 7) {
  const token = signSession({ ...payloadObj, exp: Date.now() + maxAgeSec * 1000 });
  const isHttps = isRequestHttps(req);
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
  ONLINE_WINDOW_MS,
  SESSION_TTL_SEC,
  isKvEnabled,
  getStorageMode,
  getJson,
  setJson,
  deleteJson,
  pushQueue,
  drainQueue,
  hashPassword,
  verifyPassword,
  signSession,
  verifySession,
  buildAccountProof,
  verifyAccountProof,
  rehydrateUserFromProof,
  extractToken,
  requireUser,
  hasSameOriginOrCsrfHeader,
  readJsonBody,
  readRawBody,
  setSessionCookie,
  clearSessionCookie,
  setAccountProofCookie,
  readAccountProofCookie,
  setSignedCookie,
  readSignedCookie,
  clearNamedCookie,
  normalizeEmail
};
