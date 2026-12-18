const crypto = require('crypto');
const {
  getJson,
  setJson,
  deleteJson,
  isPersistentStorageEnabled,
  requireUser,
  readJsonBody,
  signSession,
  verifySession
} = require('../_lib/store');
const {
  DRIVE_FOLDER_NAME,
  getServerOAuthEnv,
  getOriginUrl,
  getRedirectUri,
  getDriveRecord,
  saveDriveRecord,
  clearDriveRecord,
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

function renderCallbackInfoHtml(req) {
  const env = getServerOAuthEnv();
  const hasId = Boolean(env.clientId);
  const hasSecret = Boolean(env.clientSecret);
  const kvReady = isPersistentStorageEnabled();
  const origin = getOriginUrl(req);
  const redirectUri = getRedirectUri(req);

  const cfg = JSON.stringify({
    origin,
    redirectUri,
    hasId,
    hasSecret,
    kvReady
  });

  return `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>DroidLink Google Drive OAuth Callback</title>
  <style>
    body { font-family: system-ui, -apple-system, sans-serif; background: #070b14; color: #f1f5f9; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; padding: 20px; box-sizing: border-box; }
    .box { background: #111b2e; border: 1px solid #253554; border-radius: 18px; padding: 24px; max-width: 560px; width: 100%; box-shadow: 0 20px 50px rgba(0,0,0,0.45); }
    .head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; margin-bottom: 14px; }
    h2 { margin: 0; font-size: 1.15rem; color: #00e5a3; }
    .badge { padding: 4px 10px; border-radius: 999px; font-size: 0.75rem; font-weight: 700; background: rgba(0,229,163,0.14); color: #00e5a3; border: 1px solid rgba(0,229,163,0.35); }
    .sub { color: #94a3b8; font-size: 0.88rem; line-height: 1.55; margin: 0 0 16px; }
    .row { background: #0a1220; border: 1px solid #1e2d48; border-radius: 12px; padding: 12px; margin-bottom: 10px; }
    .lbl { font-size: 0.75rem; color: #94a3b8; margin-bottom: 4px; display: block; }
    .codeRow { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }
    code { color: #38bdf8; font-size: 0.82rem; word-break: break-all; flex: 1; }
    .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 8px; margin: 14px 0; }
    .stat { background: #0a1220; border: 1px solid #1e2d48; border-radius: 10px; padding: 10px; }
    .stat-k { font-size: 0.72rem; color: #94a3b8; }
    .stat-v { font-size: 0.84rem; font-weight: 700; margin-top: 4px; }
    .ok { color: #00e5a3; }
    .warn { color: #fbbf24; }
    ol { margin: 10px 0 18px; padding-left: 18px; color: #cbd5e1; font-size: 0.84rem; line-height: 1.6; }
    .actions { display: flex; gap: 10px; flex-wrap: wrap; }
    a.btn, button { background: #00e5a3; color: #04281d; border: none; border-radius: 10px; padding: 10px 16px; font-weight: 700; font-size: 0.85rem; cursor: pointer; text-decoration: none; display: inline-flex; align-items: center; }
    button.sec { background: #1e293b; color: #e2e8f0; border: 1px solid #334155; padding: 6px 10px; font-size: 0.75rem; }
  </style>
</head>
<body>
  <div class="box">
    <div class="head">
      <h2>☁️ DroidLink Google Drive OAuth Callback</h2>
      <span class="badge">Endpoint Active</span>
    </div>
    <p class="sub">
      এই URL-টি Google OAuth2 লগইনের Redirect Callback হিসেবে কাজ করে। সরাসরি ব্রাউজারে না খুলে DroidLink ড্যাশবোর্ডের <b>Call Recordings → Google Drive দিয়ে লগইন করুন</b> বাটন থেকে ব্যবহার করুন।
    </p>

    <div class="row">
      <span class="lbl">Authorized Redirect URI (Google Cloud Console-এ বসান):</span>
      <div class="codeRow">
        <code id="redirCode"></code>
        <button type="button" class="sec" onclick="copyText('redirCode')">Copy URI</button>
      </div>
    </div>

    <div class="row">
      <span class="lbl">Authorized JavaScript Origin:</span>
      <div class="codeRow">
        <code id="origCode"></code>
        <button type="button" class="sec" onclick="copyText('origCode')">Copy Origin</button>
      </div>
    </div>

    <div class="grid">
      <div class="stat">
        <div class="stat-k">GOOGLE_CLIENT_ID</div>
        <div id="stId" class="stat-v"></div>
      </div>
      <div class="stat">
        <div class="stat-k">GOOGLE_CLIENT_SECRET</div>
        <div id="stSecret" class="stat-v"></div>
      </div>
      <div class="stat">
        <div class="stat-k">KV / Redis Storage</div>
        <div id="stKv" class="stat-v"></div>
      </div>
    </div>

    <ol>
      <li>Google Cloud Console → <b>APIs &amp; Services → Credentials</b> → Web Client-এ উপরের <b>Redirect URI</b> ও <b>JavaScript Origin</b> সেভ করুন।</li>
      <li><b>Google Auth Platform → Audience / Test users</b>-এ আপনার নিজের Gmail যোগ করুন (যদি App Testing মোডে থাকে)।</li>
      <li><b>Vercel → Project Settings → Environment Variables</b>-এ <code>GOOGLE_CLIENT_ID</code> ও <code>GOOGLE_CLIENT_SECRET</code> (এবং চাইলে Upstash Redis KV) যোগ করে Redeploy করুন।</li>
    </ol>

    <div class="actions">
      <a class="btn" href="/?tab=recordings">Open DroidLink Console →</a>
    </div>
  </div>
  <script>
    const c = ${cfg};
    document.getElementById('redirCode').textContent = c.redirectUri;
    document.getElementById('origCode').textContent = c.origin;
    const stId = document.getElementById('stId');
    stId.textContent = c.hasId ? 'Configured ✓' : 'Not Set in Vercel';
    stId.className = 'stat-v ' + (c.hasId ? 'ok' : 'warn');
    const stSecret = document.getElementById('stSecret');
    stSecret.textContent = c.hasSecret ? 'Configured ✓' : 'Not Set in Vercel';
    stSecret.className = 'stat-v ' + (c.hasSecret ? 'ok' : 'warn');
    const stKv = document.getElementById('stKv');
    stKv.textContent = c.kvReady ? 'Vercel KV Active ✓' : 'Cookie/Memory Mode';
    stKv.className = 'stat-v ' + (c.kvReady ? 'ok' : 'warn');
    function copyText(id) {
      const txt = document.getElementById(id).textContent || '';
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(txt).catch(() => {});
      }
    }
  </script>
</body>
</html>`;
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
    ? `Connected ${String(payload.email || '')}. Returning to DroidLink...`
    : String(payload.error || 'Unable to connect Google Drive.');

  return `<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>${titleText}</title>
  <style>
    body { font-family: system-ui, sans-serif; background: #070b14; color: #f1f5f9; display: flex; align-items: center; justify-content: center; min-height: 100vh; margin: 0; padding: 20px; }
    .box { background: #131d32; border: 1px solid #253554; border-radius: 16px; padding: 24px; max-width: 440px; text-align: center; }
    h2 { margin: 0 0 10px; color: ${ok ? '#00e5a3' : '#fb7185'}; }
    p { color: #cbd5e1; line-height: 1.55; margin-bottom: 18px; word-break: break-word; }
    .row { display: flex; gap: 10px; justify-content: center; flex-wrap: wrap; }
    button, a { background: #00e5a3; color: #04281d; border: none; border-radius: 10px; padding: 10px 18px; font-weight: 700; cursor: pointer; text-decoration: none; font-size: 0.88rem; }
    a.sec { background: #1e293b; color: #e2e8f0; border: 1px solid #334155; }
  </style>
</head>
<body>
  <div class="box">
    <h2 id="title"></h2>
    <p id="msg"></p>
    <div class="row">
      <button type="button" id="closeBtn" onclick="window.close()">Close Window</button>
      <a class="sec" href="/?tab=recordings&gdrive=${ok ? 'ok' : 'err'}">Back to Console</a>
    </div>
  </div>
  <script>
    const result = ${safeData};
    document.getElementById('title').textContent = ${JSON.stringify(titleText)};
    document.getElementById('msg').textContent = ${JSON.stringify(msgText)};
    let hasOpener = false;
    try {
      if (window.opener && !window.opener.closed) {
        hasOpener = true;
        window.opener.postMessage(result, window.location.origin);
      }
    } catch (_e) {}
    if (result.ok) {
      if (hasOpener) {
        setTimeout(() => { try { window.close(); } catch (_e) {} }, 900);
      } else {
        setTimeout(() => { window.location.replace('/?tab=recordings&gdrive=ok'); }, 900);
      }
    }
  </script>
</body>
</html>`;
}

module.exports = async function handler(req, res) {
  const action = String(req.query?.action || 'status').toLowerCase();

  // OAuth2 redirect callback from Google (also handles direct browser check cleanly)
  if (req.method === 'GET' && action === 'callback') {
    const errParam = String(req.query?.error || '').trim();
    const code = String(req.query?.code || '').trim();
    const stateToken = String(req.query?.state || '').trim();

    if (!errParam && !code && !stateToken) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      res.setHeader('Cache-Control', 'no-store');
      return res.status(200).send(renderCallbackInfoHtml(req));
    }

    if (errParam) {
      const hint = errParam === 'access_denied'
        ? 'Google OAuth access_denied — Ensure your Gmail is added under Audience / Test Users in Google Cloud Console (or you clicked Cancel).'
        : `Google OAuth error: ${errParam}`;
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, { error: hint }));
    }

    const statePayload = verifySession(stateToken);
    if (!code || !statePayload || !statePayload.email || !statePayload.nonce) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, {
        error: 'Invalid or expired OAuth state. Please click "Sign in with Google Drive" again from the DroidLink Console.'
      }));
    }

    const stateKey = `gdrive_oauth_state:${statePayload.nonce}`;
    const storedState = await getJson(stateKey);
    if (storedState) {
      await deleteJson(stateKey);
      if (storedState.email !== statePayload.email) {
        res.setHeader('Content-Type', 'text/html; charset=utf-8');
        return res.status(400).send(renderPopupResultHtml(false, { error: 'OAuth state user mismatch.' }));
      }
    } else if (isPersistentStorageEnabled()) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, {
        error: 'OAuth state already used or expired. Please try logging in again.'
      }));
    }

    const cookieSession = requireUser(req);
    if (cookieSession && cookieSession.email !== statePayload.email) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(403).send(renderPopupResultHtml(false, { error: 'DroidLink account session mismatch.' }));
    }

    const { clientId, clientSecret, configured } = getServerOAuthEnv();
    if (!configured) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(500).send(renderPopupResultHtml(false, {
        error: 'GOOGLE_CLIENT_ID and GOOGLE_CLIENT_SECRET are not set in Vercel Environment Variables.'
      }));
    }

    const redirectUri = statePayload.redirectUri || storedState?.redirectUri || getRedirectUri(req);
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
      let readableErr = txt.slice(0, 140);
      try {
        const parsed = JSON.parse(txt);
        readableErr = parsed.error_description || parsed.error || readableErr;
      } catch {}
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, {
        error: `Google token exchange failed (${readableErr}). Verify Redirect URI in Google Cloud Console matches: ${redirectUri}`
      }));
    }

    const tokens = await tokenRes.json();
    if (!tokens.access_token) {
      res.setHeader('Content-Type', 'text/html; charset=utf-8');
      return res.status(400).send(renderPopupResultHtml(false, { error: 'Missing Google access token.' }));
    }

    const profile = await fetchGoogleUserInfo(tokens.access_token);
    const existing = (await getDriveRecord(statePayload.email, req)) || {};
    const folder = await ensureDriveFolder(tokens.access_token, existing.folderId || '');
    const expiresIn = Math.max(60, Number(tokens.expires_in || 3600));

    await saveDriveRecord(statePayload.email, {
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
    }, req, res);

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
    const stored = (await getDriveRecord(email, req)) || {};
    const valid = await getValidDriveAuth(email, req, res);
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
      origin: getOriginUrl(req),
      redirectUri: getRedirectUri(req),
      kvEnabled: isPersistentStorageEnabled()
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
      redirectUri,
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
      const result = await listDriveRecordings(email, req, res);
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
    const auth = await getValidDriveAuth(email, req, res);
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
    const existing = (await getDriveRecord(email, req)) || {};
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

    await saveDriveRecord(email, next, req, res);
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
    const existing = (await getDriveRecord(email, req)) || {};
    const folder = await ensureDriveFolder(accessToken, existing.folderId || '');

    await saveDriveRecord(email, {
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
    }, req, res);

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
    const auth = await getValidDriveAuth(email, req, res);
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
          Buffer.from(audioObj.base64, 'base64'),
          req,
          res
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
    const existing = (await getDriveRecord(email, req)) || {};
    await clearDriveRecord(email, existing, req, res);
    return res.status(200).json({ ok: true, message: 'Google Drive disconnected' });
  }

  return res.status(400).json({ error: `Unknown gdrive action: ${action}` });
};
