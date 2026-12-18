const crypto = require('crypto');
const {
  ONLINE_WINDOW_MS,
  getJson,
  setJson,
  deleteJson,
  pushQueue,
  rehydrateUserFromProof,
  requireUser,
  readJsonBody,
  normalizeEmail,
  isPersistentStorageEnabled
} = require('../_lib/store');

const ALLOWED_OPS = new Set(['roots', 'list', 'mkdir', 'delete', 'upload', 'download', 'revoke']);

function cleanDeviceId(raw) {
  return String(raw || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 48);
}

function cleanRequestId(raw) {
  const s = String(raw || '').trim();
  return /^[a-zA-Z0-9_-]{6,64}$/.test(s) ? s : '';
}

function hasCsrfHeader(req) {
  const auth = String(req?.headers?.authorization || '');
  if (auth.toLowerCase().startsWith('bearer ')) return true;
  return String(req?.headers?.['x-requested-with'] || '') === 'DroidLink';
}

async function verifyDeviceAuth(email, pin, accountProofToken = '') {
  if (!email || !pin) {
    return { ok: false, code: 'MISSING_CREDENTIALS', message: 'Missing Gmail or Pairing PIN' };
  }
  let user = await getJson(`user:${email}`);
  if ((!user || !user.passwordHash) && accountProofToken) {
    const restored = await rehydrateUserFromProof(accountProofToken, email);
    if (restored) user = restored;
  }
  if (user) {
    if (user.pairCode === pin) {
      return { ok: true };
    }
    return {
      ok: false,
      code: 'PIN_MISMATCH',
      message: 'Pairing PIN mismatch — match the 6-digit PIN shown on Website'
    };
  }
  if (!isPersistentStorageEnabled() && pin.length >= 4) {
    return { ok: true };
  }
  return {
    ok: false,
    code: 'ACCOUNT_NOT_FOUND',
    message: 'Account not registered on this Website yet'
  };
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

module.exports = async function handler(req, res) {
  const action = String(req.query?.action || '').toLowerCase();

  if (req.method === 'POST' && action === 'respond') {
    let body;
    try {
      body = await readJsonBody(req, 4 * 1024 * 1024);
    } catch (err) {
      return res.status(413).json({ error: err?.message || 'Payload too large' });
    }

    const email = normalizeEmail(req.headers['x-droidlink-email'] || body.email);
    const auth = String(req.headers.authorization || '');
    const pin = auth.toLowerCase().startsWith('bearer ')
      ? auth.slice(7).trim()
      : String(body.pairCode || '').trim();

    const accountProof = String(req.headers['x-droidlink-account-proof'] || body.accountProof || '').trim();
    const check = await verifyDeviceAuth(email, pin, accountProof);
    if (!check.ok) {
      return res.status(401).json({ error: check.message, errorCode: check.code });
    }

    const requestId = cleanRequestId(body.requestId);
    if (!requestId) {
      return res.status(400).json({ error: 'Valid requestId required' });
    }

    await setJson(`fres:${email}:${requestId}`, body, 30);
    return res.status(200).json({ ok: true, requestId });
  }

  if (req.method === 'POST' && (action === 'rpc' || !action)) {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    if (!hasCsrfHeader(req)) {
      return res.status(403).json({ error: 'CSRF header required' });
    }

    let body;
    try {
      body = await readJsonBody(req, 4 * 1024 * 1024);
    } catch (err) {
      return res.status(413).json({ error: err?.message || 'Payload too large (max ~2.1 MB file via cloud relay)' });
    }

    const op = String(body.op || '').trim().toLowerCase();
    if (!ALLOWED_OPS.has(op)) {
      return res.status(400).json({ error: 'Unsupported file operation' });
    }

    const devices = (await getJson(`devices:${session.email}`)) || [];
    let targetDeviceId = cleanDeviceId(body.deviceId);
    if (!targetDeviceId) {
      const now = Date.now();
      const online = devices.find((d) => now - Number(d.updatedAt || 0) < ONLINE_WINDOW_MS);
      targetDeviceId = (online || devices[0])?.deviceId || '';
    }
    if (!targetDeviceId) {
      return res.status(404).json({ error: 'No paired Android device online' });
    }

    const requestId = crypto.randomBytes(12).toString('hex');
    const cmdPayload = {
      type: 'file_op',
      requestId,
      op,
      treeUri: String(body.treeUri || ''),
      docId: String(body.docId || ''),
      name: String(body.name || ''),
      mimeType: String(body.mimeType || ''),
      deviceId: targetDeviceId,
      ts: Date.now()
    };
    if (op === 'upload') {
      cmdPayload.dataBase64 = String(body.dataBase64 || '');
    }

    await pushQueue(`cmd:${session.email}:${targetDeviceId}`, cmdPayload, 60);

    const resKey = `fres:${session.email}:${requestId}`;
    const maxWaitMs = Number(process.env.DROIDLINK_FILE_RPC_TIMEOUT_MS || 10500);
    const deadline = Date.now() + Math.max(400, maxWaitMs);
    let reply = null;

    while (Date.now() < deadline) {
      reply = await getJson(resKey);
      if (reply) {
        await deleteJson(resKey);
        break;
      }
      await sleep(220);
    }

    if (!reply) {
      return res.status(504).json({
        error: 'Phone did not respond in time — keep DroidLink active on your device and try again'
      });
    }

    if (reply.ok === false) {
      return res.status(400).json({
        ok: false,
        error: reply.error || 'File operation failed on device'
      });
    }

    return res.status(200).json(reply);
  }

  return res.status(405).json({ error: 'Method or action not allowed' });
};
