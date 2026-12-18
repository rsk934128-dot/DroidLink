const {
  getJson,
  setJson,
  isPersistentStorageEnabled,
  setSignedCookie,
  readSignedCookie,
  clearNamedCookie
} = require('./store');

const DRIVE_FOLDER_NAME = 'DroidLink Call Recordings';
const DRIVE_COOKIE_NAME = 'droidlink_gdrive';
const SAFE_DRIVE_ID_RE = /^[a-zA-Z0-9_-]{10,120}$/;
const SAFE_CLIENT_ID_RE = /^[0-9]{6,20}-[a-zA-Z0-9_-]{8,80}\.apps\.googleusercontent\.com$/;

function getServerOAuthEnv() {
  const clientId = String(process.env.GOOGLE_CLIENT_ID || '').trim();
  const clientSecret = String(process.env.GOOGLE_CLIENT_SECRET || '').trim();
  return {
    clientId,
    clientSecret,
    configured: Boolean(clientId && clientSecret)
  };
}

function getOriginUrl(req) {
  const protoHeader = String(req?.headers?.['x-forwarded-proto'] || 'https').split(',')[0].trim();
  const host = String(req?.headers?.['x-forwarded-host'] || req?.headers?.host || '').split(',')[0].trim();
  if (!host) return 'https://localhost';
  const proto = host.startsWith('localhost') || host.startsWith('127.0.0.1') ? 'http' : (protoHeader || 'https');
  return `${proto}://${host}`;
}

function getRedirectUri(req) {
  return `${getOriginUrl(req)}/api/gdrive?action=callback`;
}

async function getDriveRecord(email, req = null) {
  const stored = await getJson(`gdrive:${email}`);
  if (stored) return stored;
  if (req && !isPersistentStorageEnabled()) {
    const fromCookie = readSignedCookie(req, DRIVE_COOKIE_NAME);
    if (fromCookie && fromCookie.ownerEmail === email) {
      await setJson(`gdrive:${email}`, fromCookie);
      return fromCookie;
    }
  }
  return null;
}

async function saveDriveRecord(email, record, req = null, res = null) {
  const fullRecord = { ...record, ownerEmail: email };
  await setJson(`gdrive:${email}`, fullRecord);
  if (res && !isPersistentStorageEnabled()) {
    const compact = {
      ownerEmail: email,
      connected: Boolean(fullRecord.connected),
      driveEmail: fullRecord.driveEmail || '',
      driveName: fullRecord.driveName || '',
      drivePicture: fullRecord.drivePicture || '',
      accessToken: fullRecord.accessToken || '',
      refreshToken: fullRecord.refreshToken || '',
      expiresAt: Number(fullRecord.expiresAt || 0),
      folderId: fullRecord.folderId || '',
      folderName: fullRecord.folderName || DRIVE_FOLDER_NAME,
      publicClientId: fullRecord.publicClientId || '',
      autoSync: fullRecord.autoSync !== undefined ? Boolean(fullRecord.autoSync) : true,
      updatedAt: Number(fullRecord.updatedAt || Date.now())
    };
    setSignedCookie(res, DRIVE_COOKIE_NAME, compact, req, 60 * 60 * 24 * 7);
  }
  return fullRecord;
}

async function clearDriveRecord(email, existing = {}, req = null, res = null) {
  const next = {
    ownerEmail: email,
    connected: false,
    publicClientId: existing?.publicClientId || '',
    autoSync: existing?.autoSync !== undefined ? Boolean(existing.autoSync) : true,
    updatedAt: Date.now()
  };
  await setJson(`gdrive:${email}`, next);
  if (res) {
    if (next.publicClientId && !isPersistentStorageEnabled()) {
      setSignedCookie(res, DRIVE_COOKIE_NAME, next, req, 60 * 60 * 24 * 7);
    } else {
      clearNamedCookie(res, DRIVE_COOKIE_NAME);
    }
  }
  return next;
}

function isValidDriveId(id) {
  return SAFE_DRIVE_ID_RE.test(String(id || '').trim());
}

function isValidGoogleClientId(id) {
  return SAFE_CLIENT_ID_RE.test(String(id || '').trim());
}

function sanitizeFilename(raw) {
  return String(raw || 'Call_Recording')
    .replace(/[^a-zA-Z0-9._ -]/g, '_')
    .replace(/\s+/g, '_')
    .slice(0, 90);
}

async function fetchGoogleUserInfo(accessToken) {
  const res = await fetch('https://www.googleapis.com/oauth2/v3/userinfo', {
    headers: { Authorization: `Bearer ${accessToken}` }
  });
  if (!res.ok) {
    throw new Error(`Google userinfo failed (${res.status})`);
  }
  const data = await res.json();
  return {
    email: String(data.email || '').trim().toLowerCase(),
    name: String(data.name || data.email || 'Google Account').trim(),
    picture: String(data.picture || '').trim()
  };
}

async function refreshServerAccessToken(email, record, req = null, res = null) {
  const { clientId, clientSecret, configured } = getServerOAuthEnv();
  if (!configured || !record?.refreshToken) {
    return null;
  }
  const body = new URLSearchParams({
    client_id: clientId,
    client_secret: clientSecret,
    refresh_token: record.refreshToken,
    grant_type: 'refresh_token'
  });
  const tokenRes = await fetch('https://oauth2.googleapis.com/token', {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: body.toString()
  });
  if (!tokenRes.ok) {
    return null;
  }
  const tokens = await tokenRes.json();
  if (!tokens.access_token) return null;

  const expiresIn = Math.max(60, Number(tokens.expires_in || 3600));
  const updated = {
    ...record,
    accessToken: tokens.access_token,
    expiresAt: Date.now() + expiresIn * 1000,
    updatedAt: Date.now()
  };
  await saveDriveRecord(email, updated, req, res);
  return updated;
}

async function getValidDriveAuth(email, req = null, res = null) {
  const record = await getDriveRecord(email, req);
  if (!record || !record.connected) return null;

  if (record.accessToken && Number(record.expiresAt || 0) > Date.now() + 60_000) {
    return record;
  }
  if (record.refreshToken) {
    const refreshed = await refreshServerAccessToken(email, record, req, res);
    if (refreshed) return refreshed;
  }
  return null;
}

async function ensureDriveFolder(accessToken, knownFolderId = '') {
  if (isValidDriveId(knownFolderId)) {
    const checkRes = await fetch(
      `https://www.googleapis.com/drive/v3/files/${encodeURIComponent(knownFolderId)}?fields=id,name,trashed`,
      { headers: { Authorization: `Bearer ${accessToken}` } }
    );
    if (checkRes.ok) {
      const f = await checkRes.json();
      if (f && f.id && !f.trashed) {
        return { id: f.id, name: f.name || DRIVE_FOLDER_NAME };
      }
    }
  }

  const query = `name='${DRIVE_FOLDER_NAME}' and mimeType='application/vnd.google-apps.folder' and trashed=false`;
  const searchUrl = `https://www.googleapis.com/drive/v3/files?q=${encodeURIComponent(query)}&pageSize=1&fields=files(id,name)`;
  const searchRes = await fetch(searchUrl, {
    headers: { Authorization: `Bearer ${accessToken}` }
  });
  if (searchRes.ok) {
    const data = await searchRes.json();
    const existing = Array.isArray(data.files) ? data.files[0] : null;
    if (existing && existing.id) {
      return { id: existing.id, name: existing.name || DRIVE_FOLDER_NAME };
    }
  }

  const createRes = await fetch('https://www.googleapis.com/drive/v3/files?fields=id,name', {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${accessToken}`,
      'Content-Type': 'application/json'
    },
    body: JSON.stringify({
      name: DRIVE_FOLDER_NAME,
      mimeType: 'application/vnd.google-apps.folder'
    })
  });
  if (!createRes.ok) {
    const txt = await createRes.text().catch(() => '');
    throw new Error(`Unable to create Google Drive folder (${createRes.status}): ${txt.slice(0, 120)}`);
  }
  const created = await createRes.json();
  return { id: created.id, name: created.name || DRIVE_FOLDER_NAME };
}

async function uploadRecordingBufferToDrive(email, entry, audioBuffer, req = null, res = null) {
  if (!audioBuffer || audioBuffer.length === 0) {
    throw new Error('Recording audio buffer is empty');
  }
  const auth = await getValidDriveAuth(email, req, res);
  if (!auth) {
    throw new Error('Google Drive session not connected or expired');
  }
  const folder = await ensureDriveFolder(auth.accessToken, auth.folderId);
  if (folder.id !== auth.folderId) {
    await saveDriveRecord(email, { ...auth, folderId: folder.id, folderName: folder.name }, req, res);
  }

  const createdTs = Number(entry.createdAt || Date.now());
  const dateTag = new Date(createdTs).toISOString().slice(0, 19).replace(/[:T]/g, '-');
  const devTag = entry.deviceName ? `_${sanitizeFilename(entry.deviceName)}` : '';
  const titleTag = sanitizeFilename(entry.title || entry.phoneNumber || 'Call_Recording');
  const fileName = `${titleTag}${devTag}_${dateTag}.m4a`;

  const metadata = {
    name: fileName,
    parents: [folder.id],
    description: [
      'DroidLink Call Recording',
      entry.deviceName ? `Device: ${entry.deviceName}` : '',
      entry.phoneNumber ? `Other Number: ${entry.phoneNumber}` : '',
      entry.localPhoneNumber ? `Device SIM: ${entry.localPhoneNumber}` : '',
      (typeof entry.gpsLat === 'number' && typeof entry.gpsLon === 'number')
        ? `GPS: ${entry.gpsLat.toFixed(5)},${entry.gpsLon.toFixed(5)}${entry.locationLabel ? ' (' + entry.locationLabel + ')' : ''}`
        : '',
      entry.callMode ? `Mode: ${entry.callMode}` : '',
      `Duration: ${Math.round(Number(entry.durationMs || 0) / 1000)}s`
    ].filter(Boolean).join(' | ')
  };

  const boundary = `droidlink_drive_${Date.now().toString(16)}`;
  const part1 = Buffer.from(
    `--${boundary}\r\n` +
    'Content-Type: application/json; charset=UTF-8\r\n\r\n' +
    JSON.stringify(metadata) +
    '\r\n',
    'utf8'
  );
  const part2Head = Buffer.from(
    `--${boundary}\r\n` +
    'Content-Type: audio/mp4\r\n\r\n',
    'utf8'
  );
  const tail = Buffer.from(`\r\n--${boundary}--`, 'utf8');
  const multipartBody = Buffer.concat([part1, part2Head, audioBuffer, tail]);

  const uploadRes = await fetch(
    'https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name,size,mimeType,createdTime,webViewLink',
    {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${auth.accessToken}`,
        'Content-Type': `multipart/related; boundary=${boundary}`,
        'Content-Length': String(multipartBody.length)
      },
      body: multipartBody
    }
  );

  if (!uploadRes.ok) {
    const errText = await uploadRes.text().catch(() => '');
    throw new Error(`Google Drive upload failed (${uploadRes.status}): ${errText.slice(0, 160)}`);
  }

  const uploaded = await uploadRes.json();
  return {
    driveFileId: uploaded.id,
    driveFileName: uploaded.name || fileName,
    driveWebViewLink: uploaded.webViewLink || `https://drive.google.com/file/d/${uploaded.id}/view`,
    driveFolderId: folder.id,
    driveSyncedAt: Date.now()
  };
}

async function listDriveRecordings(email, req = null, res = null) {
  const auth = await getValidDriveAuth(email, req, res);
  if (!auth) {
    throw new Error('Google Drive not connected or expired');
  }
  const folder = await ensureDriveFolder(auth.accessToken, auth.folderId);
  const safeFolderId = isValidDriveId(folder.id) ? folder.id : '';
  if (!safeFolderId) {
    return { folderId: '', folderName: DRIVE_FOLDER_NAME, files: [] };
  }
  const q = `'${safeFolderId}' in parents and trashed=false`;
  const url = `https://www.googleapis.com/drive/v3/files?q=${encodeURIComponent(q)}&orderBy=createdTime desc&pageSize=60&fields=files(id,name,size,mimeType,createdTime,webViewLink,description)`;
  const listRes = await fetch(url, {
    headers: { Authorization: `Bearer ${auth.accessToken}` }
  });
  if (!listRes.ok) {
    const txt = await listRes.text().catch(() => '');
    throw new Error(`Failed to list Google Drive files (${listRes.status}): ${txt.slice(0, 120)}`);
  }
  const data = await listRes.json();
  return {
    folderId: folder.id,
    folderName: folder.name || DRIVE_FOLDER_NAME,
    files: Array.isArray(data.files) ? data.files : []
  };
}

module.exports = {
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
};
