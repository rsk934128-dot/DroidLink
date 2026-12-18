const crypto = require('crypto');
const {
  getJson,
  setJson,
  deleteJson,
  rehydrateUserFromProof,
  requireUser,
  readJsonBody,
  readRawBody,
  normalizeEmail,
  isPersistentStorageEnabled
} = require('../_lib/store');
const {
  getValidDriveAuth,
  isValidDriveId,
  uploadRecordingBufferToDrive
} = require('../_lib/gdrive');

function normalizeTagList(rawTags) {
  if (!Array.isArray(rawTags)) return [];
  const seen = new Set();
  const clean = [];
  for (const raw of rawTags) {
    if (typeof raw !== 'string') continue;
    const tag = raw
      .replace(/[\u0000-\u001F\u007F]/g, '')
      .replace(/\s+/g, ' ')
      .trim()
      .slice(0, 32);
    if (!tag) continue;
    const key = tag.toLowerCase();
    if (seen.has(key)) continue;
    seen.add(key);
    clean.push(tag);
    if (clean.length >= 12) break;
  }
  return clean;
}

function normalizeNotes(rawNotes) {
  if (typeof rawNotes !== 'string') return '';
  return rawNotes
    .replace(/\r\n/g, '\n')
    .replace(/\r/g, '\n')
    .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, '')
    .trim()
    .slice(0, 4000);
}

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
    const list = ((await getJson(`recs:${session.email}`)) || [])
      .slice()
      .sort((a, b) => Number(b.createdAt || 0) - Number(a.createdAt || 0));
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

    let user = await getJson(`user:${email}`);
    if (!user) {
      const accountProof = String(req.headers['x-droidlink-account-proof'] || '').trim();
      if (accountProof) {
        user = await rehydrateUserFromProof(accountProof, email);
      }
    }
    if (user && user.pairCode !== token) {
      return res.status(401).json({ error: 'Invalid Pairing PIN' });
    }
    if (!user && isPersistentStorageEnabled()) {
      return res.status(401).json({ error: 'Account not registered on Vercel' });
    }

    let raw;
    try {
      raw = await readRawBody(req, Math.floor(4.3 * 1024 * 1024));
    } catch (_err) {
      return res.status(413).json({
        error: 'Recording file exceeds upload body limit (~4.3 MB).'
      });
    }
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
      let json = {};
      try {
        json = JSON.parse(raw.toString('utf8') || '{}');
      } catch {
        return res.status(400).json({ error: 'Invalid JSON payload' });
      }
      meta = json;
      if (json.audioBase64) audioBuf = Buffer.from(json.audioBase64, 'base64');
    }

    const recId = String(meta.id || crypto.randomUUID());
    const gpsLat = typeof meta.gpsLat === 'number' && Number.isFinite(meta.gpsLat) ? meta.gpsLat : null;
    const gpsLon = typeof meta.gpsLon === 'number' && Number.isFinite(meta.gpsLon) ? meta.gpsLon : null;
    const gpsAccuracyMeters = typeof meta.gpsAccuracyMeters === 'number' && Number.isFinite(meta.gpsAccuracyMeters)
      ? meta.gpsAccuracyMeters
      : null;
    const entry = {
      id: recId,
      title: meta.title || 'Call Recording',
      phoneNumber: meta.phoneNumber || '',
      localPhoneNumber: String(meta.localPhoneNumber || '').slice(0, 160),
      gpsLat,
      gpsLon,
      gpsAccuracyMeters,
      gpsProvider: String(meta.gpsProvider || '').slice(0, 24),
      locationLabel: String(meta.locationLabel || '').slice(0, 160),
      capturedAtLocationMs: Number(meta.capturedAtLocationMs || 0),
      callMode: meta.callMode || 'OFFLINE_GSM',
      durationMs: Number(meta.durationMs || 0),
      fileSizeBytes: audioBuf ? audioBuf.length : Number(meta.fileSizeBytes || 0),
      createdAt: Number(meta.createdAt || Date.now()),
      deviceId: String(meta.deviceId || req.headers['x-droidlink-device-id'] || ''),
      deviceName: String(meta.deviceName || 'Android Device'),
      syncedAt: Date.now(),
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
    const prevEntry = existing.find((x) => String(x.id) === recId);
    entry.tags = Array.isArray(meta.tags)
      ? normalizeTagList(meta.tags)
      : (Array.isArray(prevEntry?.tags) ? normalizeTagList(prevEntry.tags) : []);
    entry.notes = typeof meta.notes === 'string'
      ? normalizeNotes(meta.notes)
      : normalizeNotes(prevEntry?.notes || '');
    const updated = [entry, ...existing.filter((x) => String(x.id) !== recId)]
      .sort((a, b) => Number(b.createdAt || 0) - Number(a.createdAt || 0))
      .slice(0, 100);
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

  if (req.method === 'DELETE' || (req.method === 'POST' && action === 'delete')) {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const authHeader = String(req.headers.authorization || '').toLowerCase();
    if (!authHeader.startsWith('bearer ') && req.headers['x-requested-with'] !== 'DroidLink') {
      return res.status(403).json({ error: 'Missing required request header' });
    }
    const body = req.method === 'POST' ? await readJsonBody(req) : {};
    const recId = String(req.query?.id || body?.id || '').trim();
    if (!recId || recId.length > 128 || /[\s\r\n]/.test(recId)) {
      return res.status(400).json({ error: 'Invalid recording id' });
    }

    const existing = (await getJson(`recs:${session.email}`)) || [];
    const target = existing.find((x) => String(x.id) === recId);
    if (!target) {
      return res.status(404).json({ error: 'Recording not found' });
    }

    const updated = existing.filter((x) => String(x.id) !== recId);
    await setJson(`recs:${session.email}`, updated, 60 * 60 * 24 * 7);
    await deleteJson(`audio:${session.email}:${recId}`);
    return res.status(200).json({ ok: true, deletedId: recId, remainingCount: updated.length });
  }

  if (req.method === 'PATCH' || (req.method === 'POST' && (action === 'tags' || action === 'notes'))) {
    const session = requireUser(req);
    if (!session) {
      return res.status(401).json({ error: 'Authentication required' });
    }
    const authHeader = String(req.headers.authorization || '').toLowerCase();
    if (!authHeader.startsWith('bearer ') && req.headers['x-requested-with'] !== 'DroidLink') {
      return res.status(403).json({ error: 'Missing required request header' });
    }
    const body = await readJsonBody(req);
    const recId = String(req.query?.id || body?.id || '').trim();
    if (!recId || recId.length > 128 || /[\s\r\n]/.test(recId)) {
      return res.status(400).json({ error: 'Invalid recording id' });
    }
    const hasTags = Array.isArray(body?.tags);
    const hasNotes = typeof body?.notes === 'string';
    if (!hasTags && !hasNotes) {
      return res.status(400).json({ error: 'Invalid tags or notes payload' });
    }

    const existing = (await getJson(`recs:${session.email}`)) || [];
    const idx = existing.findIndex((x) => String(x.id) === recId);
    if (idx === -1) {
      return res.status(404).json({ error: 'Recording not found' });
    }

    const prevItem = existing[idx];
    const normalizedTags = hasTags ? normalizeTagList(body.tags) : (Array.isArray(prevItem.tags) ? prevItem.tags : []);
    const normalizedNotes = hasNotes ? normalizeNotes(body.notes) : normalizeNotes(prevItem.notes || '');
    const updated = existing.map((item, i) =>
      i === idx ? { ...item, tags: normalizedTags, notes: normalizedNotes } : item
    );
    await setJson(`recs:${session.email}`, updated, 60 * 60 * 24 * 7);
    return res.status(200).json({ ok: true, id: recId, tags: normalizedTags, notes: normalizedNotes });
  }

  return res.status(405).json({ error: 'Method not allowed' });
};
