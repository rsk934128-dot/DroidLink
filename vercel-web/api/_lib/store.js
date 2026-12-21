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

const POSTGRES_URL_RE = /^postgres(?:ql)?:\/\//i;
const PG_CLEANUP_INTERVAL_MS = 15 * 60 * 1000;
const DB_RESTRICTION_RE = /planlimitreached|account has restrictions|prisma support|compute time quota|data transfer quota|storage quota exceeded/i;
const DB_RESTRICTION_MESSAGE =
  'Database account limit reached (planLimitReached). Resolve or upgrade your Prisma Postgres account in Prisma Console, switch Vercel Storage to Upstash Redis / Vercel KV (KV_REST_API_URL & KV_REST_API_TOKEN) or Neon Postgres, or remove the restricted PRISMA_DATABASE_URL / DATABASE_URL / POSTGRES_URL env var and redeploy.';

function isDatabaseRestrictionError(err) {
  if (!err) return false;
  if (err.errorCode === 'DATABASE_PLAN_LIMIT') return true;
  const text = [err.message, err.detail, err.hint].filter(Boolean).join(' ');
  return DB_RESTRICTION_RE.test(text);
}

function normalizeDatabaseError(err) {
  if (!err || !isDatabaseRestrictionError(err)) return err;
  if (err.errorCode === 'DATABASE_PLAN_LIMIT' && err.statusCode === 503) return err;
  const wrapped = new Error(DB_RESTRICTION_MESSAGE);
  wrapped.statusCode = 503;
  wrapped.errorCode = 'DATABASE_PLAN_LIMIT';
  wrapped.cause = err;
  return wrapped;
}

function getPostgresUrl() {
  const candidates = [
    process.env.DATABASE_URL,
    process.env.POSTGRES_URL,
    process.env.PRISMA_DATABASE_URL
  ];
  for (const raw of candidates) {
    const url = String(raw || '').trim();
    if (url && POSTGRES_URL_RE.test(url)) {
      return url;
    }
  }
  return '';
}

function isKvEnabled() {
  return Boolean(getKvUrl() && getKvToken());
}

function isPostgresEnabled() {
  return Boolean(getPostgresUrl());
}

function isPersistentStorageEnabled() {
  return isKvEnabled() || isPostgresEnabled();
}

function getStorageMode() {
  if (isKvEnabled()) return 'vercel-kv';
  if (isPostgresEnabled()) return 'postgres';
  return 'file-cache';
}

function resolvePgSslOption(connUrl) {
  try {
    const parsed = new URL(connUrl);
    const host = String(parsed.hostname || '').toLowerCase();
    const sslMode = String(parsed.searchParams.get('sslmode') || '').toLowerCase();
    if (sslMode === 'disable' || host === 'localhost' || host === '127.0.0.1' || host === '::1') {
      return false;
    }
    if (sslMode === 'no-verify') {
      return { rejectUnauthorized: false };
    }
    return { rejectUnauthorized: true };
  } catch {
    return { rejectUnauthorized: true };
  }
}

function getPgState() {
  if (!globalThis.__droidlinkPgState) {
    globalThis.__droidlinkPgState = {
      url: '',
      pool: null,
      initPromise: null,
      lastCleanupAt: 0
    };
  }
  return globalThis.__droidlinkPgState;
}

function getPgPool() {
  if (globalThis.__droidlinkPgPool) {
    return globalThis.__droidlinkPgPool;
  }
  const url = getPostgresUrl();
  if (!url) {
    throw new Error('PostgreSQL connection URL is not configured');
  }
  const state = getPgState();
  if (state.pool && state.url === url) {
    return state.pool;
  }
  if (state.pool && state.url !== url) {
    const prevPool = state.pool;
    state.pool = null;
    state.initPromise = null;
    state.lastCleanupAt = 0;
    if (typeof prevPool.end === 'function') {
      prevPool.end().catch(() => {});
    }
  }
  const { Pool } = require('pg');
  const pool = new Pool({
    connectionString: url,
    max: 5,
    idleTimeoutMillis: 10000,
    connectionTimeoutMillis: 8000,
    ssl: resolvePgSslOption(url)
  });
  state.url = url;
  state.pool = pool;
  state.initPromise = null;
  return pool;
}

async function ensurePgTable() {
  const pool = getPgPool();
  const state = getPgState();
  if (!state.initPromise) {
    state.initPromise = (async () => {
      await pool.query(
        'CREATE TABLE IF NOT EXISTS droidlink_kv (' +
          'key TEXT PRIMARY KEY, ' +
          'value JSONB NOT NULL, ' +
          'expires_at BIGINT NOT NULL DEFAULT 0, ' +
          'updated_at BIGINT NOT NULL DEFAULT 0' +
        ')'
      );
      await pool.query(
        'CREATE INDEX IF NOT EXISTS idx_droidlink_kv_expires_at ' +
          'ON droidlink_kv (expires_at) WHERE expires_at > 0'
      );
    })().catch((err) => {
      state.initPromise = null;
      throw normalizeDatabaseError(err);
    });
  }
  await state.initPromise;
  return pool;
}

function maybeCleanupExpiredPgRows(pool) {
  const state = getPgState();
  const now = Date.now();
  if (now - (state.lastCleanupAt || 0) < PG_CLEANUP_INTERVAL_MS) return;
  state.lastCleanupAt = now;
  pool.query(
    'DELETE FROM droidlink_kv WHERE expires_at > 0 AND expires_at <= $1',
    [now]
  ).catch(() => {});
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
  if (isPersistentStorageEnabled()) return;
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
  if (isPersistentStorageEnabled()) return;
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
    getPostgresUrl() ||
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
  if (isPostgresEnabled()) {
    try {
      const pool = await ensurePgTable();
      const res = await pool.query(
        'SELECT value, expires_at FROM droidlink_kv WHERE key = $1',
        [String(key)]
      );
      const row = res && res.rows && res.rows[0];
      if (!row) return null;
      const exp = Number(row.expires_at || 0);
      if (exp > 0 && Date.now() > exp) {
        pool.query(
          'DELETE FROM droidlink_kv WHERE key = $1 AND expires_at > 0 AND expires_at <= $2',
          [String(key), Date.now()]
        ).catch(() => {});
        return null;
      }
      return row.value === undefined ? null : row.value;
    } catch (err) {
      throw normalizeDatabaseError(err);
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
  if (isPostgresEnabled()) {
    try {
      const pool = await ensurePgTable();
      const now = Date.now();
      const expiresAt = ttlSeconds > 0 ? now + ttlSeconds * 1000 : 0;
      await pool.query(
        'INSERT INTO droidlink_kv (key, value, expires_at, updated_at) ' +
          'VALUES ($1, $2::jsonb, $3, $4) ' +
          'ON CONFLICT (key) DO UPDATE ' +
          'SET value = EXCLUDED.value, expires_at = EXCLUDED.expires_at, updated_at = EXCLUDED.updated_at',
        [String(key), serialized, expiresAt, now]
      );
      if (!isEphemeralKey(key)) {
        maybeCleanupExpiredPgRows(pool);
      }
      return;
    } catch (err) {
      throw normalizeDatabaseError(err);
    }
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
  if (isPostgresEnabled()) {
    try {
      const pool = await ensurePgTable();
      await pool.query('DELETE FROM droidlink_kv WHERE key = $1', [String(key)]);
      return;
    } catch (err) {
      throw normalizeDatabaseError(err);
    }
  }
  syncFromDiskIfNeeded();
  const existed = memStore.delete(key);
  if (existed && !isEphemeralKey(key)) {
    flushToDisk();
  }
}

async function pushQueue(key, item, ttlSeconds = 120, maxItems = 120) {
  const cap = Math.max(20, maxItems);
  if (isKvEnabled()) {
    const keep = String(-cap);
    await kvPipeline([
      ['RPUSH', key, JSON.stringify(item)],
      ['LTRIM', key, keep, '-1'],
      ['EXPIRE', key, String(ttlSeconds)]
    ]);
    return;
  }
  if (isPostgresEnabled()) {
    try {
      const pool = await ensurePgTable();
      const now = Date.now();
      const expiresAt = ttlSeconds > 0 ? now + ttlSeconds * 1000 : 0;
      const itemJson = JSON.stringify(item);
      await pool.query(
        'INSERT INTO droidlink_kv (key, value, expires_at, updated_at) ' +
          'VALUES ($1, jsonb_build_array($2::jsonb), $3, $4) ' +
          'ON CONFLICT (key) DO UPDATE SET ' +
          'value = COALESCE((' +
            'SELECT jsonb_agg(elem ORDER BY ord) FROM (' +
              'SELECT elem, ord FROM jsonb_array_elements(' +
                'CASE ' +
                  "WHEN (droidlink_kv.expires_at = 0 OR droidlink_kv.expires_at > $4) AND jsonb_typeof(droidlink_kv.value) = 'array' " +
                    'THEN droidlink_kv.value || jsonb_build_array($2::jsonb) ' +
                  'ELSE jsonb_build_array($2::jsonb) ' +
                'END' +
              ') WITH ORDINALITY AS t(elem, ord) ' +
              'ORDER BY ord DESC LIMIT $5' +
            ') capped' +
          '), jsonb_build_array($2::jsonb)), ' +
          'expires_at = $3, updated_at = $4',
        [String(key), itemJson, expiresAt, now, cap]
      );
      maybeCleanupExpiredPgRows(pool);
      return;
    } catch (err) {
      throw normalizeDatabaseError(err);
    }
  }
  const list = (await getJson(key)) || [];
  list.push(item);
  await setJson(key, list.slice(-cap), ttlSeconds);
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
  if (isPostgresEnabled()) {
    try {
      const pool = await ensurePgTable();
      const res = await pool.query(
        'DELETE FROM droidlink_kv WHERE key = $1 RETURNING value, expires_at',
        [String(key)]
      );
      const row = res && res.rows && res.rows[0];
      if (!row) return [];
      const exp = Number(row.expires_at || 0);
      if (exp > 0 && Date.now() > exp) return [];
      return Array.isArray(row.value) ? row.value : [];
    } catch (err) {
      throw normalizeDatabaseError(err);
    }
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

function getPairIndexKey(pin) {
  const cleanPin = String(pin || '').replace(/\D/g, '').slice(0, 8);
  if (cleanPin.length < 4) return '';
  const digest = crypto.createHash('sha256').update(`droidlink-pair:${cleanPin}`).digest('hex');
  return `pairidx:${digest}`;
}

async function lookupEmailByPairCode(pin) {
  const key = getPairIndexKey(pin);
  if (!key) return '';
  const entry = await getJson(key);
  if (!entry || typeof entry !== 'object') return '';
  return normalizeEmail(entry.email);
}

async function indexPairCode(email, pin, previousPin = '') {
  const cleanEmail = normalizeEmail(email);
  const cleanPin = String(pin || '').replace(/\D/g, '').slice(0, 8);
  if (!cleanEmail || cleanPin.length < 4) return { ok: false, conflict: false };
  const newKey = getPairIndexKey(cleanPin);
  const existing = await getJson(newKey);
  const existingEmail = normalizeEmail(existing?.email);
  if (existingEmail && existingEmail !== cleanEmail) {
    return { ok: false, conflict: true };
  }
  const cleanPrev = String(previousPin || '').replace(/\D/g, '').slice(0, 8);
  if (cleanPrev.length >= 4 && cleanPrev !== cleanPin) {
    const prevKey = getPairIndexKey(cleanPrev);
    const prevEntry = await getJson(prevKey);
    if (normalizeEmail(prevEntry?.email) === cleanEmail) {
      await deleteJson(prevKey);
    }
  }
  await setJson(newKey, { email: cleanEmail, updatedAt: Date.now() });
  return { ok: true, conflict: false };
}

module.exports = {
  ONLINE_WINDOW_MS,
  SESSION_TTL_SEC,
  getPostgresUrl,
  isKvEnabled,
  isPostgresEnabled,
  isPersistentStorageEnabled,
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
  normalizeEmail,
  getPairIndexKey,
  lookupEmailByPairCode,
  indexPairCode,
  isDatabaseRestrictionError,
  normalizeDatabaseError
};
