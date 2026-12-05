const crypto = require('crypto');
const {
  getJson,
  setJson,
  deleteJson,
  requireUser,
  readJsonBody,
  signSession,
  verifySession
} = require('../_lib/store');
const {
  DRIVE_FOLDER_NAME,
  getServerOAuthEnv,
  getRedirectUri,
  isValidDriveId,
  isValidGoogleClientId,
  fetchGoogleUserInfo,
  getValidDriveAuth,
  ensureDriveFolder,
  uploadRecordingBufferToDrive,
  listDriveRecordings
} = require('../_lib/gdrive');

function verifyPostOriginOrHeader(req) {
  const auth = req.headers.authorization || '';
  if (auth.toLowerCase().startsWith('bearer ')) return true;
  if (req.headers['x-requested-with'] === 'DroidLink') return true;
  const origin = String(req.headers.origin || '').trim();
  const host = String(req.headers['x-forwarded-host'] || req.headers.host || '').split(',')[0].trim();
  if (!origin || !host) return false;
  try {
    return new URL(origin).host === host;
  } catch {
    return false;
  }
}

function renderPopupResultHtml(ok, payload) {
  const safeData = JSON.stringify({
    type: 'droidlink_gdrive_connected',
    ok: Boolean(ok),
    email: String(payload.email || ''),
    error: String(payload.error || '')
  });
  const titleText = ok ? 'Google Drive Connected' : 'Google Drive Connection Failed';
  const msgText = ok
    ? `Connected ${String(payload.email || '')}. You can close this window.`
    : String(payload.error || 'Unable to connect Google Drive.');

  return `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>${titleText}</title>
  <style>
    body { font-family: system-ui, sans-serif; background: #070b14; color: #f1f5f9; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; padding: 20px; }
    .box { background: #131d32; border: 1px solid #253554; border-radius: 16px; padding: 24px; max-width: 420px; text-align: center; }
    h2 { margin: 0 0 10px; color: ${ok ? '#00e5a3' : '#fb7185'}; }
    p { color: #94a3b8; line-height: 1.5; margin-bottom: 18px; }
    button { background: #00e5a3; color: #04281d; border: none; border-radius: 10px; padding: 10px 18px; font-weight: 700; cursor: pointer; }
  </style>
</head>
<body>
  <div class="box">
    <h2 id="title"></h2>
    <p id="msg"></p>
    <button type="button" onclick="window.close()">Close</button>
  </div>
  <script>
    const result = ${safeData};
    document.getElementById('title').textContent = ${JSON.stringify(titleText)};
    document.getElementById('msg').textContent = ${JSON.stringify(msgText)};
    try {
      if (window.opener && !window.opener.closed) {
        window.opener.postMessage(result, window.location.origin);
      }
    } catch (_e) {}
    if (result.ok) {
      setTimeout(() => { try { window.close(); } catch (_e) {} }, 900);
    }
  </script>
</body>
</html>`;
}

module.exports = async function handler(req, res) {
  const action = String(req.query?.action || 'status').toLowerCase();

  // OAuth2 redirect callback from Google
  if (req.method === 'GET' && action === 'callback') {
    const errParam = String(req.query?.error || '').trim();
    if (errParam) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, { error: `Google OAuth error: ${errParam}` }));
    }

    const code = String(req.query?.code || '').trim();
    const stateToken = String(req.query?.state || '').trim();
    const statePayload = verifySession(stateToken);
    if (!code || !statePayload || !statePayload.email || !statePayload.nonce) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, { error: 'Invalid or expired OAuth state.' }));
    }

    const stateKey = `gdrive_oauth_state:${statePayload.nonce}`;
    const storedState = await getJson(stateKey);
    await deleteJson(stateKey);
    if (!storedState || storedState.email !== statePayload.email) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, { error: 'OAuth state already used or expired.' }));
    }

    const cookieSession = requireUser(req);
    if (cookieSession && cookieSession.email !== statePayload.email) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(403).send(renderPopupResultHtml(false, { error: 'Session mismatch.' }));
    }

    const { clientId, clientSecret, configured } = getServerOAuthEnv();
    if (!configured) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(500).send(renderPopupResultHtml(false, { error: 'Google OAuth env vars not configured on server.' }));
    }

    const redirectUri = storedState.redirectUri || getRedirectUri(req);
    const tokenRes = await fetch('https://oauth2.googleapis.com/token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        code,
        client_id: clientId,
        client_secret: clientSecret,
        redirect_uri: redirectUri,
        grant_type: 'authorization_code'
      }).toString()
    });

    if (!tokenRes.ok) {
      const txt = await tokenRes.text().catch(() => '');
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, { error: `Token exchange failed: ${txt.slice(0, 120)}` }));
    }

    const tokens = await tokenRes.json();
    if (!tokens.access_token) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, { error: 'Missing Google access token.' }));
    }

    const profile = await fetchGoogleUserInfo(tokens.access_token);
    const existing = (await getJson(`gdrive:${statePayload.email}`)) || {};
    const folder = await ensureDriveFolder(tokens.access_token, existing.folderId || '');
    const expiresIn = Math.max(60, Number(tokens.expires_in || 3600));

    await setJson(`gdrive:${statePayload.email}`, {
      ...existing,
      connected: true,
      driveEmail: profile.email,
      driveName: profile.name,
      drivePicture: profile.picture,
      accessToken: tokens.access_token,
      refreshToken: tokens.refresh_token || existing.refreshToken || '',
      expiresAt: Date.now() + expiresIn * 1000,
      folderId: folder.id,
      folderName: folder.name || DRIVE_FOLDER_NAME,
      autoSync: existing.autoSync !== undefined ? Boolean(existing.autoSync) : true,
      updatedAt: Date.now()
    });

    res.setHeader('Content-Type', 'text/html; charset=utf-8');
    return res.status(200).send(renderPopupResultHtml(true, { email: profile.email }));
  }

  // All remaining routes require an authenticated DroidLink user
  const session = requireUser(req);
  if (!session) {
    return res.status(401).json({ error: 'Authentication required' });
  }

  if (req.method === 'POST' && !verifyPostOriginOrHeader(req)) {
    return res.status(403).json({ error: 'Invalid request origin' });
  }

  const email = session.email;
  const env = getServerOAuthEnv();

  if (req.method === 'GET' && action === 'status') {
    const stored = (await getJson(`gdrive:${email}`)) || {};
    const valid = await getValidDriveAuth(email);
    const connected = Boolean(valid);
    return res.status(200).json({
      connected,
      tokenExpired: Boolean(stored.connected && !valid),
      driveEmail: stored.driveEmail || '',
      driveName: stored.driveName || '',
      drivePicture: stored.drivePicture || '',
      folderId: stored.folderId || '',
      folderName: stored.folderName || DRIVE_FOLDER_NAME,
      folderUrl: stored.folderId ? `https://drive.google.com/drive/folders/${stored.folderId}` : '',
      autoSync: stored.autoSync !== undefined ? Boolean(stored.autoSync) : true,
      hasRefreshToken: Boolean(stored.refreshToken),
      serverOAuthConfigured: env.configured,
      serverClientId: env.clientId || '',
      publicClientId: stored.publicClientId || '',
      redirectUri: getRedirectUri(req)
    });
  }

  if (req.method === 'GET' && action === 'auth-url') {
    if (!env.configured) {
      return res.status(400).json({
        error: 'Server Google OAuth credentials (GOOGLE_CLIENT_ID / GOOGLE_CLIENT_SECRET) are not set.',
        needsClientConfig: true
      });
    }
    const nonce = crypto.randomBytes(16).toString('hex');
    const redirectUri = getRedirectUri(req);
    await setJson(`gdrive_oauth_state:${nonce}`, { email, redirectUri }, 600);
    const state = signSession({
      email,
      nonce,
      exp: Date.now() + 600_000
    });

    const params = new URLSearchParams({
      client_id: env.clientId,
      redirect_uri: redirectUri,
      response_type: 'code',
      scope: 'https://www.googleapis.com/auth/drive.file openid email profile',
      access_type: 'offline',
      prompt: 'consent',
      include_granted_scopes: 'true',
      state
    });

    return res.status(200).json({
      url: `https://accounts.google.com/o/oauth2/v2/auth?${params.toString()}`
    });
  }

  if (req.method === 'GET' && action === 'files') {
    try {
      const result = await listDriveRecordings(email);
      return res.status(200).json({
        ok: true,
        folderId: result.folderId,
        folderName: result.folderName,
        folderUrl: result.folderId ? `https://drive.google.com/drive/folders/${result.folderId}` : '',
        files: result.files
      });
    } catch (err) {
      return res.status(409).json({ error: err?.message || 'Google Drive list failed' });
    }
  }

  if (req.method === 'GET' && action === 'stream') {
    const fileId = String(req.query?.fileId || '').trim();
    if (!isValidDriveId(fileId)) {
      return res.status(400).json({ error: 'Invalid Google Drive file ID' });
    }
    const auth = await getValidDriveAuth(email);
    if (!auth) {
      return res.status(401).json({ error: 'Google Drive session expired — please reconnect' });
    }

    const upstreamHeaders = { Authorization: `Bearer ${auth.accessToken}` };
    if (req.headers.range) {
      upstreamHeaders.Range = String(req.headers.range);
    }

    const driveRes = await fetch(
      `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(fileId)}?alt=media`,
      { headers: upstreamHeaders }
    );
    if (!driveRes.ok && driveRes.status !== 206) {
      return res.status(driveRes.status).json({ error: `Google Drive stream error (${driveRes.status})` });
    }

    const contentType = driveRes.headers.get('content-type') || 'audio/mp4';
    const contentLength = driveRes.headers.get('content-length');
    const contentRange = driveRes.headers.get('content-range');
    res.setHeader('Content-Type', contentType);
    res.setHeader('Accept-Ranges', 'bytes');
    res.setHeader('Cache-Control', 'no-store');
    if (contentLength) res.setHeader('Content-Length', contentLength);
    if (contentRange) res.setHeader('Content-Range', contentRange);

    if (String(req.query?.download || '') === '1') {
      const safeName = String(req.query?.name || `call_${fileId}.m4a`).replace(/[^a-zA-Z0-9._-]/g, '_');
      res.setHeader('Content-Disposition', `attachment; filename="${safeName}"`);
    }

    const arrayBuf = await driveRes.arrayBuffer();
    return res.status(driveRes.status === 206 ? 206 : 200).send(Buffer.from(arrayBuf));
  }

  if (req.method === 'POST' && action === 'save-config') {
    const body = await readJsonBody(req);
    const existing = (await getJson(`gdrive:${email}`)) || {};
    const next = { ...existing, updatedAt: Date.now() };

    if (typeof body.autoSync === 'boolean') {
      next.autoSync = body.autoSync;
    }
    if (typeof body.publicClientId === 'string') {
      const cleanedId = body.publicClientId.trim();
      if (cleanedId && !isValidGoogleClientId(cleanedId)) {
        return res.status(400).json({ error: 'Invalid Google OAuth Client ID format (*.apps.googleusercontent.com)' });
      }
      next.publicClientId = cleanedId;
    }

    await setJson(`gdrive:${email}`, next);
    return res.status(200).json({
      ok: true,
      autoSync: next.autoSync !== undefined ? Boolean(next.autoSync) : true,
      publicClientId: next.publicClientId || ''
    });
  }

  if (req.method === 'POST' && action === 'browser-token') {
    const body = await readJsonBody(req);
    const accessToken = String(body.accessToken || '').trim();
    const expiresIn = Math.max(60, Math.min(7200, Number(body.expiresIn || 3600)));
    const clientId = String(body.clientId || '').trim();
    if (!accessToken) {
      return res.status(400).json({ error: 'Missing Google access token' });
    }
    if (clientId && !isValidGoogleClientId(clientId)) {
      return res.status(400).json({ error: 'Invalid Google Client ID format' });
    }

    const profile = await fetchGoogleUserInfo(accessToken);
    const existing = (await getJson(`gdrive:${email}`)) || {};
    const folder = await ensureDriveFolder(accessToken, existing.folderId || '');

    await setJson(`gdrive:${email}`, {
      ...existing,
      connected: true,
      driveEmail: profile.email,
      driveName: profile.name,
      drivePicture: profile.picture,
      accessToken,
      expiresAt: Date.now() + expiresIn * 1000,
      folderId: folder.id,
      folderName: folder.name || DRIVE_FOLDER_NAME,
      publicClientId: clientId || existing.publicClientId || '',
      autoSync: existing.autoSync !== undefined ? Boolean(existing.autoSync) : true,
      updatedAt: Date.now()
    });

    return res.status(200).json({
      ok: true,
      driveEmail: profile.email,
      driveName: profile.name,
      folderId: folder.id,
      folderName: folder.name || DRIVE_FOLDER_NAME
    });
  }

  if (req.method === 'POST' && action === 'upload') {
    const body = await readJsonBody(req);
    const auth = await getValidDriveAuth(email);
    if (!auth) {
      return res.status(401).json({ error: 'Connect Google Drive first (or session expired).' });
    }

    const recs = (await getJson(`recs:${email}`)) || [];
    const targetIds = body.all
      ? recs.filter((r) => !r.driveFileId).map((r) => String(r.id))
      : [String(body.recordingId || '').trim()].filter(Boolean);

    if (!targetIds.length) {
      return res.status(200).json({ ok: true, uploadedCount: 0, message: 'All synced recordings are already in Google Drive.' });
    }

    let uploadedCount = 0;
    let lastError = '';
    const updatedList = [...recs];

    for (const recId of targetIds) {
      const idx = updatedList.findIndex((r) => String(r.id) === recId);
      if (idx === -1) continue;
      const audioObj = await getJson(`audio:${email}:${recId}`);
      if (!audioObj || !audioObj.base64) {
        lastError = 'Audio payload missing for recording';
        continue;
      }
      try {
        const driveInfo = await uploadRecordingBufferToDrive(
          email,
          updatedList[idx],
          Buffer.from(audioObj.base64, 'base64')
        );
        updatedList[idx] = {
          ...updatedList[idx],
          ...driveInfo
        };
        uploadedCount++;
      } catch (err) {
        lastError = err?.message || 'Drive upload failed';
      }
    }

    if (uploadedCount > 0) {
      await setJson(`recs:${email}`, updatedList, 60 * 60 * 24 * 7);
    }

    if (uploadedCount === 0 && lastError) {
      return res.status(409).json({ error: lastError });
    }

    return res.status(200).json({
      ok: true,
      uploadedCount,
      message: `Uploaded ${uploadedCount} recording(s) to Google Drive`
    });
  }

  if (req.method === 'POST' && action === 'disconnect') {
    const existing = (await getJson(`gdrive:${email}`)) || {};
    await setJson(`gdrive:${email}`, {
      connected: false,
      publicClientId: existing.publicClientId || '',
      autoSync: existing.autoSync !== undefined ? Boolean(existing.autoSync) : true,
      updatedAt: Date.now()
    });
    return res.status(200).json({ ok: true, message: 'Google Drive disconnected' });
  }

  return res.status(400).json({ error: `Unknown gdrive action: ${action}` });
};
