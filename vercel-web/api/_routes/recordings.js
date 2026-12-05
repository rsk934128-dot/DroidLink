const crypto = require('crypto');
const {
  getJson,
  setJson,
  requireUser,
  readRawBody,
  normalizeEmail,
  isKvEnabled
} = require('../_lib/store');
const {
  getValidDriveAuth,
  isValidDriveId,
  uploadRecordingBufferToDrive
} = require('../_lib/gdrive');

function parseMultipart(buffer, contentType) {
  const match = /boundary=([^;]+)/i.exec(contentType || '');
  if (!match) return { fields: {}, file: null };
  const boundary = '--' + match[1].trim().replace(/^"|"$/g, '');
  const boundaryBuf = Buffer.from(boundary);

  const fields = {};
  let file = null;
  let pos = buffer.indexOf(boundaryBuf);

  while (pos !== -1) {
    const start = pos + boundaryBuf.length;
    if (buffer.slice(start, start + 2).toString() === '--') break;
    const headerStart = start + 2; // skip \r\n
    const headerEnd = buffer.indexOf(Buffer.from('\r\n\r\n'), headerStart);
    if (headerEnd === -1) break;

    const headerStr = buffer.slice(headerStart, headerEnd).toString('utf8');
    const nextBoundary = buffer.indexOf(boundaryBuf, headerEnd + 4);
    if (nextBoundary === -1) break;

    const partData = buffer.slice(headerEnd + 4, nextBoundary - 2); // strip trailing \r\n
    const nameMatch = /name="([^"]+)"/i.exec(headerStr);
    const fileMatch = /filename="([^"]+)"/i.exec(headerStr);

    if (nameMatch) {
      if (fileMatch) {
        file = { field: nameMatch[1], filename: fileMatch[1], data: partData };
      } else {
        fields[nameMatch[1]] = partData.toString('utf8');
      }
    }
    pos = nextBoundary;
  }
  return { fields, file };
}

module.exports = async function handler(req, res) {
  const action = (req.query?.action || '').toLowerCase();

  if (req.method === 'GET' && action === 'audio') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const id = String(req.query?.id || '').trim();
    const audioObj = await getJson(`audio:${session.email}:${id}`);
    if (audioObj && audioObj.base64) {
      const buf = Buffer.from(audioObj.base64, 'base64');
      res.setHeader('Content-Type', 'audio/mp4');
      res.setHeader('Content-Length', String(buf.length));
      res.setHeader('Accept-Ranges', 'bytes');
      return res.status(200).send(buf);
    }

    const list = (await getJson(`recs:${session.email}`)) || [];
    const rec = list.find((item) => String(item.id) === id);
    if (rec && isValidDriveId(rec.driveFileId)) {
      const auth = await getValidDriveAuth(session.email);
      if (auth) {
        const headers = { Authorization: `Bearer ${auth.accessToken}` };
        if (req.headers.range) headers.Range = String(req.headers.range);
        const driveRes = await fetch(
          `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(rec.driveFileId)}?alt=media`,
          { headers }
        );
        if (driveRes.ok || driveRes.status === 206) {
          res.setHeader('Content-Type', driveRes.headers.get('content-type') || 'audio/mp4');
          res.setHeader('Accept-Ranges', 'bytes');
          const cl = driveRes.headers.get('content-length');
          const cr = driveRes.headers.get('content-range');
          if (cl) res.setHeader('Content-Length', cl);
          if (cr) res.setHeader('Content-Range', cr);
          const arrBuf = await driveRes.arrayBuffer();
          return res.status(driveRes.status === 206 ? 206 : 200).send(Buffer.from(arrBuf));
        }
      }
    }

    return res.status(404).json({ error: 'Audio recording not found' });
  }

  if (req.method === 'GET') {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const list = (await getJson(`recs:${session.email}`)) || [];
    return res.status(200).json(list);
  }

  if (req.method === 'POST') {
    const email = normalizeEmail(req.headers['x-droidlink-email']);
    const auth = req.headers.authorization || '';
    const token = auth.toLowerCase().startsWith('bearer ') ? auth.slice(7).trim() : '';

    // Allow health probe from Android "Test URL" button
    if (req.headers['x-droidlink-probe'] === '1') {
      return res.status(200).json({ ok: true, message: 'DroidLink Vercel Upload API ready' });
    }

    if (!email || !token) {
      return res.status(401).json({ error: 'Missing X-DroidLink-Email or Pairing PIN token' });
    }

    const user = await getJson(`user:${email}`);
    if (user && user.pairCode !== token) {
      return res.status(401).json({ error: 'Invalid Pairing PIN' });
    }
    if (!user && isKvEnabled()) {
      return res.status(401).json({ error: 'Account not registered on Vercel' });
    }

    const raw = await readRawBody(req, 4 * 1024 * 1024);
    const ct = req.headers['content-type'] || '';
    let meta = {};
    let audioBuf = null;

    if (ct.includes('multipart/form-data')) {
      const parsed = parseMultipart(raw, ct);
      try {
        meta = JSON.parse(parsed.fields.metadata || '{}');
      } catch {}
      audioBuf = parsed.file?.data || null;
    } else {
      const json = JSON.parse(raw.toString('utf8') || '{}');
      meta = json;
      if (json.audioBase64) audioBuf = Buffer.from(json.audioBase64, 'base64');
    }

    const recId = String(meta.id || crypto.randomUUID());
    const entry = {
      id: recId,
      title: meta.title || 'Call Recording',
      phoneNumber: meta.phoneNumber || '',
      callMode: meta.callMode || 'OFFLINE_GSM',
      durationMs: Number(meta.durationMs || 0),
      fileSizeBytes: audioBuf ? audioBuf.length : Number(meta.fileSizeBytes || 0),
      createdAt: Number(meta.createdAt || Date.now()),
      deviceId: String(meta.deviceId || req.headers['x-droidlink-device-id'] || ''),
      deviceName: String(meta.deviceName || 'Android Device'),
      syncStatus: 'SYNCED'
    };

    if (audioBuf && audioBuf.length > 0) {
      await setJson(`audio:${email}:${recId}`, { base64: audioBuf.toString('base64') }, 60 * 60 * 24 * 7);
      try {
        const driveCfg = await getJson(`gdrive:${email}`);
        if (driveCfg && driveCfg.connected && driveCfg.autoSync !== false) {
          const driveInfo = await uploadRecordingBufferToDrive(email, entry, audioBuf);
          Object.assign(entry, driveInfo);
        }
      } catch (_driveErr) {
        // Keep KV recording intact even if Drive upload needs re-auth
      }
    }

    const existing = (await getJson(`recs:${email}`)) || [];
    const updated = [entry, ...existing.filter((x) => String(x.id) !== recId)].slice(0, 40);
    await setJson(`recs:${email}`, updated, 60 * 60 * 24 * 7);

    const proto = req.headers['x-forwarded-proto'] || 'https';
    const host = req.headers['x-forwarded-host'] || req.headers.host || '';
    return res.status(200).json({
      ok: true,
      id: recId,
      driveSynced: Boolean(entry.driveFileId),
      driveFileId: entry.driveFileId || '',
      driveWebViewLink: entry.driveWebViewLink || '',
      url: `${proto}://${host}/api/recordings?action=audio&id=${encodeURIComponent(recId)}`
    });
  }

  return res.status(405).json({ error: 'Method not allowed' });
};
