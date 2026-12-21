const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

function createMockRes() {
  const headers = {};
  return {
    statusCode: 200,
    body: null,
    headers,
    setHeader(name, val) {
      headers[name.toLowerCase()] = val;
    },
    getHeader(name) {
      return headers[name.toLowerCase()];
    },
    status(code) {
      this.statusCode = code;
      return this;
    },
    json(obj) {
      this.body = obj;
      return this;
    },
    send(payload) {
      this.body = payload;
      return this;
    }
  };
}

function setupTempEnv() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'droidlink-test-'));
  const storeFile = path.join(dir, 'store.json');
  process.env.DROIDLINK_STORE_FILE = storeFile;
  process.env.SESSION_SECRET = '0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef';
  delete process.env.KV_REST_API_URL;
  delete process.env.KV_REST_API_TOKEN;
  delete process.env.UPSTASH_REDIS_REST_URL;
  delete process.env.UPSTASH_REDIS_REST_TOKEN;
  delete process.env.DATABASE_URL;
  delete process.env.POSTGRES_URL;
  delete process.env.PRISMA_DATABASE_URL;
  delete globalThis.__droidlinkPgPool;
  if (globalThis.__droidlinkPgState) {
    globalThis.__droidlinkPgState.url = '';
    globalThis.__droidlinkPgState.pool = null;
    globalThis.__droidlinkPgState.initPromise = null;
    globalThis.__droidlinkPgState.lastCleanupAt = 0;
  }
  delete process.env.TURN_URLS;
  delete process.env.TURN_USERNAME;
  delete process.env.TURN_CREDENTIAL;
  delete process.env.ICE_SERVERS_JSON;
  delete process.env.CLOUDFLARE_TURN_TOKEN_ID;
  delete process.env.CLOUDFLARE_TURN_API_TOKEN;
  delete process.env.METERED_TURN_DOMAIN;
  delete process.env.METERED_TURN_API_KEY;
  if (globalThis.__droidlinkMem) globalThis.__droidlinkMem.clear();
  if (globalThis.__droidlinkDiskState) {
    globalThis.__droidlinkDiskState.filePath = '';
    globalThis.__droidlinkDiskState.mtimeMs = -1;
  }
  return { dir, storeFile };
}

test('auth register saves to disk store and accountProof rehydrates after cold wipe', async () => {
  const { dir, storeFile } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { 'x-forwarded-proto': 'https', host: 'example.vercel.app' },
        body: {
          email: 'UserTest@Gmail.com',
          password: 'SecretPass123',
          name: 'Test User'
        }
      },
      regRes
    );

    assert.equal(regRes.statusCode, 200);
    assert.equal(regRes.body.email, 'usertest@gmail.com');
    assert.ok(regRes.body.token);
    assert.ok(regRes.body.accountProof);
    assert.equal(regRes.body.storageMode, 'file-cache');
    assert.equal(fs.existsSync(storeFile), true);

    const setCookies = [].concat(regRes.getHeader('set-cookie') || []);
    const acctCookie = setCookies.find((c) => c.startsWith('droidlink_acct='));
    assert.ok(acctCookie, 'should issue HttpOnly droidlink_acct cookie');

    // Clear in-memory map: disk store should keep account intact on restart
    globalThis.__droidlinkMem.clear();
    globalThis.__droidlinkDiskState.mtimeMs = -1;

    const diskLoginRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'login' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'usertest@gmail.com',
          password: 'SecretPass123'
        }
      },
      diskLoginRes
    );
    assert.equal(diskLoginRes.statusCode, 200);
    assert.equal(diskLoginRes.body.pairCode, regRes.body.pairCode);

    // Simulate brand-new cold container (both memory and /tmp deleted) with accountProof cookie
    globalThis.__droidlinkMem.clear();
    fs.unlinkSync(storeFile);
    globalThis.__droidlinkDiskState.mtimeMs = -1;

    const wrongPassRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'login' },
        headers: { cookie: acctCookie.split(';')[0], host: 'example.vercel.app' },
        body: {
          email: 'usertest@gmail.com',
          password: 'WrongPassword!'
        }
      },
      wrongPassRes
    );
    assert.equal(wrongPassRes.statusCode, 401);
    assert.equal(wrongPassRes.body.errorCode, 'WRONG_PASSWORD');

    const proofLoginRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'login' },
        headers: { cookie: acctCookie.split(';')[0], host: 'example.vercel.app' },
        body: {
          email: 'usertest@gmail.com',
          password: 'SecretPass123'
        }
      },
      proofLoginRes
    );
    assert.equal(proofLoginRes.statusCode, 200);
    assert.equal(proofLoginRes.body.pairCode, regRes.body.pairCode);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('device heartbeat restores account from accountProof, tolerates 90s inactivity, and relays camframe + TURN ICE', async () => {
  const { dir, storeFile } = setupTempEnv();
  try {
    process.env.TURN_URLS = 'turn:turn.example.com:3478?transport=udp,turn:turn.example.com:3478?transport=tcp';
    process.env.TURN_USERNAME = 'turnuser';
    process.env.TURN_CREDENTIAL = 'turncred';

    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');
    const store = require('../api/_lib/store');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'deviceowner@gmail.com',
          password: 'DevicePass123',
          pairCode: '654321'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token, accountProof } = regRes.body;

    // Wipe disk + memory to simulate cold container receiving phone heartbeat
    globalThis.__droidlinkMem.clear();
    fs.unlinkSync(storeFile);
    globalThis.__droidlinkDiskState.mtimeMs = -1;

    const hbRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 654321',
          'x-droidlink-email': 'deviceowner@gmail.com',
          'x-droidlink-device-id': 'pixel_test_1',
          'x-droidlink-account-proof': accountProof
        },
        body: {
          deviceName: 'Pixel Test',
          cameraStreaming: true,
          networkTransport: 'Cellular 4G/5G'
        }
      },
      hbRes
    );
    assert.equal(hbRes.statusCode, 200);
    assert.ok(Array.isArray(hbRes.body.iceServers));
    assert.equal(hbRes.body.iceServers[0].username, 'turnuser');

    // Account should now be restored in store so website login works
    const restoredUser = await store.getJson('user:deviceowner@gmail.com');
    assert.ok(restoredUser);
    assert.equal(restoredUser.pairCode, '654321');

    // Simulate 90s of inactivity -> device must still remain ONLINE under 120s window
    const statusObj = await store.getJson('status:deviceowner@gmail.com:pixel_test_1');
    statusObj.updatedAt = Date.now() - 90000;
    await store.setJson('status:deviceowner@gmail.com:pixel_test_1', statusObj, 600);
    const devicesList = await store.getJson('devices:deviceowner@gmail.com');
    devicesList[0].updatedAt = statusObj.updatedAt;
    await store.setJson('devices:deviceowner@gmail.com', devicesList, 600);

    const statusRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'status', deviceId: 'pixel_test_1' },
        headers: { authorization: `Bearer ${token}` }
      },
      statusRes
    );
    assert.equal(statusRes.statusCode, 200);
    assert.equal(statusRes.body.online, true);
    assert.equal(statusRes.body.onlineWindowMs, 120000);

    // Camera live frame relay round-trip
    const framePostRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'camframe' },
        headers: {
          authorization: 'Bearer 654321',
          'x-droidlink-email': 'deviceowner@gmail.com',
          'x-droidlink-device-id': 'pixel_test_1'
        },
        body: {
          lens: 'BACK',
          ts: Date.now(),
          frameBase64: '/9j/4AAQSkZJRgABAQAAAQABAAD/'
        }
      },
      framePostRes
    );
    assert.equal(framePostRes.statusCode, 200);

    const frameGetRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'camframe', deviceId: 'pixel_test_1' },
        headers: { authorization: `Bearer ${token}` }
      },
      frameGetRes
    );
    assert.equal(frameGetRes.statusCode, 200);
    assert.equal(frameGetRes.body.available, true);
    assert.equal(frameGetRes.body.lens, 'BACK');
    assert.equal(frameGetRes.body.frameBase64, '/9j/4AAQSkZJRgABAQAAAQABAAD/');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('device heartbeat records 24h batteryHistory, prunes stale entries, and returns sorted samples in status', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'battery@gmail.com',
          password: 'BatteryPass123',
          pairCode: '112233'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;

    const now = Date.now();
    const stale25h = now - 25 * 60 * 60 * 1000;
    const within2h = now - 2 * 60 * 60 * 1000;
    const within1h = now - 1 * 60 * 60 * 1000;

    const hb1 = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 112233',
          'x-droidlink-email': 'battery@gmail.com',
          'x-droidlink-device-id': 'bat_phone_1'
        },
        body: {
          deviceName: 'Battery Test Phone',
          batteryPercent: 72,
          isCharging: false,
          batteryHistory: [
            { ts: stale25h, pct: 99, charging: false },
            { ts: within2h, pct: 84, charging: false },
            { ts: within1h, pct: 78, charging: false }
          ]
        }
      },
      hb1
    );
    assert.equal(hb1.statusCode, 200);

    const hb2 = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 112233',
          'x-droidlink-email': 'battery@gmail.com',
          'x-droidlink-device-id': 'bat_phone_1'
        },
        body: {
          deviceName: 'Battery Test Phone',
          batteryPercent: 73,
          isCharging: true
        }
      },
      hb2
    );
    assert.equal(hb2.statusCode, 200);

    const statusRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'status', deviceId: 'bat_phone_1' },
        headers: { authorization: `Bearer ${token}` }
      },
      statusRes
    );
    assert.equal(statusRes.statusCode, 200);
    assert.ok(Array.isArray(statusRes.body.batteryHistory));
    assert.equal(statusRes.body.batteryHistory.length, 4);
    assert.equal(statusRes.body.batteryHistory[0].pct, 84);
    assert.equal(statusRes.body.batteryHistory[1].pct, 78);
    assert.equal(statusRes.body.batteryHistory[2].pct, 72);
    assert.equal(statusRes.body.batteryHistory[2].charging, false);
    assert.equal(statusRes.body.batteryHistory[3].pct, 73);
    assert.equal(statusRes.body.batteryHistory[3].charging, true);
    assert.deepEqual(statusRes.body.device.batteryHistory, statusRes.body.batteryHistory);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('delayed offline recording upload rehydrates user via accountProof, sorts by createdAt desc, and device status surfaces pending queue', async () => {
  const { dir, storeFile } = setupTempEnv();
  const { EventEmitter } = require('node:events');
  try {
    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');
    const recordingsHandler = require('../api/_routes/recordings');
    const { setJson } = require('../api/_lib/store');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { 'x-forwarded-proto': 'https', host: 'example.vercel.app' },
        body: {
          email: 'OfflineCaller@Gmail.com',
          password: 'Password999!',
          name: 'Offline Caller'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token, pairCode, accountProof } = regRes.body;

    // 1. Report pending offline recording queue in phone heartbeat
    const hbRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          'x-droidlink-email': 'offlinecaller@gmail.com',
          authorization: `Bearer ${pairCode}`,
          'x-droidlink-device-id': 'phone-offline-1'
        },
        body: {
          deviceId: 'phone-offline-1',
          deviceName: 'Pixel Offline',
          batteryPercent: 68,
          callRecording: false,
          autoRecordPhoneCalls: true,
          autoUploadAfterCall: true,
          pendingRecordingsCount: 2,
          pendingRecordings: [
            {
              id: 101,
              title: 'GSM_Offline_Call_1',
              phoneNumber: '+8801711000001',
              callMode: 'OFFLINE_GSM',
              durationMs: 42000,
              fileSizeBytes: 256000,
              createdAt: 1760000100000,
              syncStatus: 'PENDING',
              errorMessage: 'Offline — queued for automatic upload'
            },
            {
              id: 102,
              title: 'GSM_Offline_Call_2',
              phoneNumber: '+8801711000002',
              callMode: 'OFFLINE_GSM',
              durationMs: 18000,
              fileSizeBytes: 112000,
              createdAt: 1760000500000,
              syncStatus: 'PENDING',
              errorMessage: 'Offline — queued for automatic upload'
            }
          ]
        }
      },
      hbRes
    );
    assert.equal(hbRes.statusCode, 200);

    const statusRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'status', deviceId: 'phone-offline-1' },
        headers: { authorization: `Bearer ${token}` }
      },
      statusRes
    );
    assert.equal(statusRes.statusCode, 200);
    assert.equal(statusRes.body.device.autoRecordPhoneCalls, true);
    assert.equal(statusRes.body.device.pendingRecordingsCount, 2);
    assert.equal(statusRes.body.device.pendingRecordings.length, 2);

    // 2. Simulate cold container restart (clear in-memory cache + store file) BEFORE delayed offline upload arrives
    fs.writeFileSync(storeFile, '{}');
    if (globalThis.__droidlinkMem) globalThis.__droidlinkMem.clear();
    if (globalThis.__droidlinkDiskState) globalThis.__droidlinkDiskState.mtimeMs = -1;

    // Seed drive state unused; helper builds JSON request stream for POST /api/recordings
    function makeJsonReq(payload, createdHeaderProof = accountProof) {
      const req = new EventEmitter();
      req.method = 'POST';
      req.query = {};
      req.headers = {
        'content-type': 'application/json',
        'x-droidlink-email': 'offlinecaller@gmail.com',
        authorization: `Bearer ${pairCode}`,
        'x-droidlink-account-proof': createdHeaderProof,
        'x-droidlink-device-id': 'phone-offline-1',
        'x-forwarded-proto': 'https',
        host: 'example.vercel.app'
      };
      process.nextTick(() => {
        req.emit('data', Buffer.from(JSON.stringify(payload), 'utf8'));
        req.emit('end');
      });
      return req;
    }

    // Upload the OLDER call first, then upload an intermediate call, verifying newer-first sort even out of order!
    const upNewerRes = createMockRes();
    await recordingsHandler(
      makeJsonReq({
        id: '102',
        title: 'GSM_Offline_Call_2',
        phoneNumber: '+8801711000002',
        callMode: 'OFFLINE_GSM',
        durationMs: 18000,
        createdAt: 1760000500000,
        audioBase64: Buffer.from('FAKE_M4A_NEW').toString('base64')
      }),
      upNewerRes
    );
    assert.equal(upNewerRes.statusCode, 200);
    assert.equal(upNewerRes.body.ok, true);

    const upOlderRes = createMockRes();
    await recordingsHandler(
      makeJsonReq({
        id: '101',
        title: 'GSM_Offline_Call_1',
        phoneNumber: '+8801711000001',
        callMode: 'OFFLINE_GSM',
        durationMs: 42000,
        createdAt: 1760000100000,
        audioBase64: Buffer.from('FAKE_M4A_OLD').toString('base64')
      }),
      upOlderRes
    );
    assert.equal(upOlderRes.statusCode, 200);
    assert.equal(upOlderRes.body.ok, true);

    // Verify recordings GET list is sorted descending by createdAt (102 before 101)
    const listRes = createMockRes();
    await recordingsHandler(
      {
        method: 'GET',
        query: {},
        headers: { authorization: `Bearer ${token}` }
      },
      listRes
    );
    assert.equal(listRes.statusCode, 200);
    assert.equal(listRes.body.length, 2);
    assert.equal(listRes.body[0].id, '102');
    assert.equal(listRes.body[1].id, '101');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('device relays screenframe via HTTP fallback for carrier CGNAT and skips ephemeral disk flush', async () => {
  const { dir, storeFile } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'screenrelay@gmail.com',
          password: 'ScreenPass123',
          pairCode: '778899'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;

    const postRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'screenframe' },
        headers: {
          authorization: 'Bearer 778899',
          'x-droidlink-email': 'screenrelay@gmail.com',
          'x-droidlink-device-id': 'screen_dev_1'
        },
        body: {
          width: 720,
          height: 1600,
          ts: Date.now(),
          frameBase64: '/9j/4AAQSkZJRgABAQEASABIAAD/'
        }
      },
      postRes
    );
    assert.equal(postRes.statusCode, 200);
    assert.equal(postRes.body.ok, true);

    const diskContent = fs.readFileSync(storeFile, 'utf8');
    assert.equal(diskContent.includes('screenframe:screenrelay@gmail.com:screen_dev_1'), false);

    const getRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'screenframe', deviceId: 'screen_dev_1' },
        headers: { authorization: `Bearer ${token}` }
      },
      getRes
    );
    assert.equal(getRes.statusCode, 200);
    assert.equal(getRes.body.available, true);
    assert.equal(getRes.body.width, 720);
    assert.equal(getRes.body.height, 1600);
    assert.equal(getRes.body.frameBase64, '/9j/4AAQSkZJRgABAQEASABIAAD/');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('device ice-config saves custom TURN, preserves credential on partial update, and clears cleanly', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'turnuser@gmail.com',
          password: 'TurnPass123',
          pairCode: '554433'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;

    // Initial GET: STUN-only
    const getInit = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'ice-config' },
        headers: { authorization: `Bearer ${token}` }
      },
      getInit
    );
    assert.equal(getInit.statusCode, 200);
    assert.equal(getInit.body.hasTurn, false);
    assert.equal(getInit.body.turnSource, 'stun-only');
    assert.ok(Array.isArray(getInit.body.iceServers) && getInit.body.iceServers.length >= 4);

    // POST custom TURN servers
    const postSave = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'ice-config' },
        headers: { authorization: `Bearer ${token}` },
        body: {
          turnUrls: 'turn:relay.example.com:3478, turns:relay.example.com:443?transport=tcp',
          turnUsername: 'alice',
          turnCredential: 'secret-pass-1',
          forceTurnRelay: true
        }
      },
      postSave
    );
    assert.equal(postSave.statusCode, 200);
    assert.equal(postSave.body.hasTurn, true);
    assert.equal(postSave.body.forceTurnRelay, true);
    assert.equal(postSave.body.turnSource, 'custom-account');
    assert.equal(postSave.body.customTurnConfigured, true);
    const turnEntry = postSave.body.iceServers.find((s) => JSON.stringify(s.urls).includes('turn:relay.example.com'));
    assert.ok(turnEntry);
    assert.equal(turnEntry.credential, 'secret-pass-1');

    // Partial POST toggling forceTurnRelay with blank turnCredential preserves secret-pass-1
    const postPartial = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'ice-config' },
        headers: { authorization: `Bearer ${token}` },
        body: {
          turnUrls: 'turn:relay.example.com:3478, turns:relay.example.com:443?transport=tcp',
          turnUsername: 'alice',
          turnCredential: '',
          forceTurnRelay: false
        }
      },
      postPartial
    );
    assert.equal(postPartial.statusCode, 200);
    assert.equal(postPartial.body.forceTurnRelay, false);
    const preservedEntry = postPartial.body.iceServers.find((s) => JSON.stringify(s.urls).includes('turn:relay.example.com'));
    assert.equal(preservedEntry.credential, 'secret-pass-1');

    // Clear resets back to STUN-only
    const postClear = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'ice-config' },
        headers: { authorization: `Bearer ${token}` },
        body: { clear: true }
      },
      postClear
    );
    assert.equal(postClear.statusCode, 200);
    assert.equal(postClear.body.hasTurn, false);
    assert.equal(postClear.body.customTurnConfigured, false);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('control and signal queues retain >60 items for cross-network WebRTC ICE bursts', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');
    const controlHandler = require('../api/_routes/control');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'iceburst@gmail.com',
          password: 'BurstPass123',
          pairCode: '889900'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;

    // Enqueue WebRTC offer + 75 ICE commands from console
    const offerRes = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        headers: { authorization: `Bearer ${token}` },
        body: {
          deviceId: 'dev_ice_1',
          type: 'webrtc_offer',
          payload: { channel: 'screen', sessionId: 'sess_1', sdp: 'v=0...' }
        }
      },
      offerRes
    );
    assert.equal(offerRes.statusCode, 200);

    for (let i = 0; i < 75; i++) {
      const iceRes = createMockRes();
      await controlHandler(
        {
          method: 'POST',
          headers: { authorization: `Bearer ${token}` },
          body: {
            deviceId: 'dev_ice_1',
            type: 'webrtc_ice',
            payload: { sessionId: 'sess_1', candidate: `cand-${i}` }
          }
        },
        iceRes
      );
      assert.equal(iceRes.statusCode, 200);
    }

    // Heartbeat drains all 76 commands without dropping the initial offer
    const hbRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 889900',
          'x-droidlink-email': 'iceburst@gmail.com',
          'x-droidlink-device-id': 'dev_ice_1'
        },
        body: {
          deviceName: 'Test Phone',
          batteryPercent: 85,
          webrtcIcePath: 'TURN Relay'
        }
      },
      hbRes
    );
    assert.equal(hbRes.statusCode, 200);
    assert.equal(hbRes.body.commands.length, 76);
    assert.equal(hbRes.body.commands[0].type, 'webrtc_offer');
    assert.equal(hbRes.body.commands[75].payload.candidate, 'cand-74');

    // Device can push correlated webrtc_error signal with offerId and status drains it
    const sigRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'signal' },
        headers: {
          authorization: 'Bearer 889900',
          'x-droidlink-email': 'iceburst@gmail.com',
          'x-droidlink-device-id': 'dev_ice_1'
        },
        body: {
          type: 'webrtc_error',
          channel: 'control',
          offerId: 'control-123-abc',
          error: 'STUN timed out'
        }
      },
      sigRes
    );
    assert.equal(sigRes.statusCode, 200);

    const statusRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'status', deviceId: 'dev_ice_1' },
        headers: { authorization: `Bearer ${token}` }
      },
      statusRes
    );
    assert.equal(statusRes.statusCode, 200);
    assert.equal(statusRes.body.signals.length, 1);
    assert.equal(statusRes.body.signals[0].type, 'webrtc_error');
    assert.equal(statusRes.body.signals[0].offerId, 'control-123-abc');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('status auto-switches away from stale offline deviceId to online device unless manual=1', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');
    const store = require('../api/_lib/store');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'fleet@gmail.com',
          password: 'FleetPass123',
          pairCode: '334455'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;

    // Register stale device then age it past ONLINE_WINDOW_MS
    const hbStale = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 334455',
          'x-droidlink-email': 'fleet@gmail.com',
          'x-droidlink-device-id': 'stale_dev_1'
        },
        body: { deviceName: 'Old Phone', batteryPercent: 40 }
      },
      hbStale
    );
    assert.equal(hbStale.statusCode, 200);
    assert.equal(hbStale.body.storageMode, 'file-cache');

    const staleUpdatedAt = Date.now() - 240000;
    const staleStatus = await store.getJson('status:fleet@gmail.com:stale_dev_1');
    staleStatus.updatedAt = staleUpdatedAt;
    await store.setJson('status:fleet@gmail.com:stale_dev_1', staleStatus, 600);
    const devicesBefore = await store.getJson('devices:fleet@gmail.com');
    devicesBefore[0].updatedAt = staleUpdatedAt;
    await store.setJson('devices:fleet@gmail.com', devicesBefore, 600);

    // Send live heartbeat from a new device
    const hbLive = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 334455',
          'x-droidlink-email': 'fleet@gmail.com',
          'x-droidlink-device-id': 'live_dev_2'
        },
        body: { deviceName: 'New Phone', batteryPercent: 95 }
      },
      hbLive
    );
    assert.equal(hbLive.statusCode, 200);

    // Requesting stale_dev_1 without manual=1 automatically switches to live_dev_2
    const autoSwitchRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'status', deviceId: 'stale_dev_1' },
        headers: { authorization: `Bearer ${token}` }
      },
      autoSwitchRes
    );
    assert.equal(autoSwitchRes.statusCode, 200);
    assert.equal(autoSwitchRes.body.online, true);
    assert.equal(autoSwitchRes.body.activeDeviceId, 'live_dev_2');

    // Requesting stale_dev_1 with manual=1 respects manual selection
    const manualRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'status', deviceId: 'stale_dev_1', manual: '1' },
        headers: { authorization: `Bearer ${token}` }
      },
      manualRes
    );
    assert.equal(manualRes.statusCode, 200);
    assert.equal(manualRes.body.online, false);
    assert.equal(manualRes.body.activeDeviceId, 'stale_dev_1');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('Upstash Redis env vars switch storageMode to vercel-kv and pipeline queues in one request', async () => {
  const { dir } = setupTempEnv();
  const prevFetch = globalThis.fetch;
  const calls = [];
  const fakeLists = new Map();
  try {
    process.env.UPSTASH_REDIS_REST_URL = 'https://demo-upstash.upstash.io/';
    process.env.UPSTASH_REDIS_REST_TOKEN = 'demo-token-xyz';
    globalThis.fetch = async (url, init) => {
      calls.push({ url, auth: init?.headers?.Authorization, body: JSON.parse(init?.body || '[]') });
      if (String(url).endsWith('/pipeline')) {
        const cmds = JSON.parse(init.body);
        const out = cmds.map((cmd) => {
          const op = cmd[0];
          const key = cmd[1];
          if (op === 'RPUSH') {
            const arr = fakeLists.get(key) || [];
            arr.push(cmd[2]);
            fakeLists.set(key, arr);
            return { result: arr.length };
          }
          if (op === 'LTRIM') {
            const arr = fakeLists.get(key) || [];
            const start = Number(cmd[2]);
            fakeLists.set(key, arr.slice(start));
            return { result: 'OK' };
          }
          if (op === 'EXPIRE') {
            return { result: 1 };
          }
          if (op === 'LRANGE') {
            return { result: (fakeLists.get(key) || []).slice() };
          }
          if (op === 'DEL') {
            fakeLists.delete(key);
            return { result: 1 };
          }
          return { result: null };
        });
        return { ok: true, status: 200, json: async () => out };
      }
      return { ok: true, status: 200, json: async () => ({ result: 'OK' }) };
    };

    const store = require('../api/_lib/store');
    assert.equal(store.isKvEnabled(), true);
    assert.equal(store.getStorageMode(), 'vercel-kv');

    await store.pushQueue('cmd:u@gmail.com:d1', { type: 'ping', n: 1 }, 90, 60);
    await store.pushQueue('cmd:u@gmail.com:d1', { type: 'ping', n: 2 }, 90, 60);
    const drained = await store.drainQueue('cmd:u@gmail.com:d1');
    assert.equal(drained.length, 2);
    assert.equal(drained[0].n, 1);
    assert.equal(drained[1].n, 2);
    assert.equal(calls.length, 3);
    assert.ok(calls.every((c) => c.url === 'https://demo-upstash.upstash.io/pipeline'));
    assert.ok(calls.every((c) => c.auth === 'Bearer demo-token-xyz'));
  } finally {
    globalThis.fetch = prevFetch;
    delete process.env.UPSTASH_REDIS_REST_URL;
    delete process.env.UPSTASH_REDIS_REST_TOKEN;
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('DATABASE_URL, POSTGRES_URL, and PRISMA_DATABASE_URL enable postgres mode with parameterized queries', async () => {
  const { dir } = setupTempEnv();
  const rows = new Map();
  const queries = [];

  globalThis.__droidlinkPgPool = {
    async query(sql, params = []) {
      queries.push({ sql, params });
      if (/CREATE TABLE IF NOT EXISTS droidlink_kv/i.test(sql) || /CREATE INDEX IF NOT EXISTS/i.test(sql)) {
        return { rows: [] };
      }
      if (/SELECT value, expires_at FROM droidlink_kv WHERE key = \$1/i.test(sql)) {
        const entry = rows.get(params[0]);
        return { rows: entry ? [entry] : [] };
      }
      if (/INSERT INTO droidlink_kv \(key, value, expires_at, updated_at\)/i.test(sql) && /VALUES \(\$1, \$2::jsonb, \$3, \$4\)/i.test(sql)) {
        rows.set(params[0], {
          value: JSON.parse(params[1]),
          expires_at: Number(params[2]),
          updated_at: Number(params[3])
        });
        return { rows: [] };
      }
      if (/INSERT INTO droidlink_kv \(key, value, expires_at, updated_at\)/i.test(sql) && /jsonb_build_array\(\$2::jsonb\)/i.test(sql)) {
        const key = params[0];
        const item = JSON.parse(params[1]);
        const expiresAt = Number(params[2]);
        const now = Number(params[3]);
        const cap = Number(params[4]);
        const prev = rows.get(key);
        const validPrev = prev && (prev.expires_at === 0 || prev.expires_at > now) && Array.isArray(prev.value)
          ? prev.value
          : [];
        const nextArr = [...validPrev, item].slice(-cap);
        rows.set(key, { value: nextArr, expires_at: expiresAt, updated_at: now });
        return { rows: [] };
      }
      if (/DELETE FROM droidlink_kv WHERE key = \$1 RETURNING value, expires_at/i.test(sql)) {
        const entry = rows.get(params[0]);
        rows.delete(params[0]);
        return { rows: entry ? [entry] : [] };
      }
      if (/DELETE FROM droidlink_kv WHERE key = \$1 AND expires_at > 0 AND expires_at <= \$2/i.test(sql)) {
        const entry = rows.get(params[0]);
        if (entry && entry.expires_at > 0 && entry.expires_at <= Number(params[1])) {
          rows.delete(params[0]);
        }
        return { rows: [] };
      }
      if (/DELETE FROM droidlink_kv WHERE expires_at > 0 AND expires_at <= \$1/i.test(sql)) {
        for (const [k, v] of rows.entries()) {
          if (v.expires_at > 0 && v.expires_at <= Number(params[0])) rows.delete(k);
        }
        return { rows: [] };
      }
      if (/DELETE FROM droidlink_kv WHERE key = \$1/i.test(sql)) {
        rows.delete(params[0]);
        return { rows: [] };
      }
      throw new Error(`Unexpected SQL: ${sql}`);
    }
  };

  try {
    const store = require('../api/_lib/store');
    const health = require('../api/_routes/health');

    // prisma+postgres:// Accelerate URL alone is ignored cleanly
    process.env.PRISMA_DATABASE_URL = 'prisma+postgres://accelerate.prisma-data.net/?api_key=demo';
    assert.equal(store.getPostgresUrl(), '');
    assert.equal(store.getStorageMode(), 'file-cache');

    // Direct postgres:// in PRISMA_DATABASE_URL works
    process.env.PRISMA_DATABASE_URL = 'postgres://u:p@db.prisma.io:5432/postgres?sslmode=require';
    assert.equal(store.getPostgresUrl(), process.env.PRISMA_DATABASE_URL);
    assert.equal(store.isKvEnabled(), false);
    assert.equal(store.isPostgresEnabled(), true);
    assert.equal(store.isPersistentStorageEnabled(), true);
    assert.equal(store.getStorageMode(), 'postgres');

    // POSTGRES_URL takes precedence over PRISMA_DATABASE_URL
    process.env.POSTGRES_URL = 'postgresql://u:p@ep-demo.neon.tech/neondb?sslmode=require';
    assert.equal(store.getPostgresUrl(), process.env.POSTGRES_URL);

    // DATABASE_URL takes precedence over POSTGRES_URL
    process.env.DATABASE_URL = 'postgresql://u:p@primary.db.example/app?sslmode=require';
    assert.equal(store.getPostgresUrl(), process.env.DATABASE_URL);

    // Health endpoint reports postgres
    const hRes = createMockRes();
    await health({}, hRes);
    assert.equal(hRes.statusCode, 200);
    assert.equal(hRes.body.storageMode, 'postgres');

    // KV REST takes priority over Postgres when both are configured
    process.env.KV_REST_API_URL = 'https://kv.example.com';
    process.env.KV_REST_API_TOKEN = 'secret';
    assert.equal(store.getStorageMode(), 'vercel-kv');
    delete process.env.KV_REST_API_URL;
    delete process.env.KV_REST_API_TOKEN;
    assert.equal(store.getStorageMode(), 'postgres');

    // CRUD + TTL + atomic queue operations
    await store.setJson('user:test@gmail.com', { email: 'test@gmail.com', pairCode: '123456' });
    const loaded = await store.getJson('user:test@gmail.com');
    assert.equal(loaded.pairCode, '123456');

    await store.setJson('ephemeral:key', { ok: true }, 60);
    assert.deepEqual(await store.getJson('ephemeral:key'), { ok: true });
    rows.get('ephemeral:key').expires_at = Date.now() - 1000;
    assert.equal(await store.getJson('ephemeral:key'), null);

    await store.pushQueue('cmd:test@gmail.com:d1', { type: 'tap', x: 1 }, 90, 25);
    await store.pushQueue('cmd:test@gmail.com:d1', { type: 'tap', x: 2 }, 90, 25);
    const drained = await store.drainQueue('cmd:test@gmail.com:d1');
    assert.deepEqual(drained, [{ type: 'tap', x: 1 }, { type: 'tap', x: 2 }]);
    assert.deepEqual(await store.drainQueue('cmd:test@gmail.com:d1'), []);

    await store.deleteJson('user:test@gmail.com');
    assert.equal(await store.getJson('user:test@gmail.com'), null);

    // Ensure table creation ran only once and no raw key was interpolated into SQL
    const createCount = queries.filter((q) => /CREATE TABLE IF NOT EXISTS droidlink_kv/i.test(q.sql)).length;
    assert.equal(createCount, 1);
    assert.ok(queries.every((q) => !q.sql.includes('test@gmail.com')));
  } finally {
    delete globalThis.__droidlinkPgPool;
    delete process.env.DATABASE_URL;
    delete process.env.POSTGRES_URL;
    delete process.env.PRISMA_DATABASE_URL;
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('device heartbeat forwards Shizuku telemetry fields to status response', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'shizuku@gmail.com',
          password: 'ShizukuPass123',
          pairCode: '445566'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;

    const hbRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 445566',
          'x-droidlink-email': 'shizuku@gmail.com',
          'x-droidlink-device-id': 'shizuku_dev_1'
        },
        body: {
          deviceName: 'Shizuku Phone',
          batteryPercent: 90,
          shizukuInstalled: true,
          shizukuRunning: true,
          shizukuGranted: true,
          shizukuServiceBound: true,
          shizukuUid: 2000,
          shizukuVersion: 13,
          shizukuMode: 'ADB Shell (UID 2000)'
        }
      },
      hbRes
    );
    assert.equal(hbRes.statusCode, 200);

    const statusRes = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'status', deviceId: 'shizuku_dev_1' },
        headers: { authorization: `Bearer ${token}` }
      },
      statusRes
    );
    assert.equal(statusRes.statusCode, 200);
    assert.equal(statusRes.body.device.shizukuInstalled, true);
    assert.equal(statusRes.body.device.shizukuRunning, true);
    assert.equal(statusRes.body.device.shizukuGranted, true);
    assert.equal(statusRes.body.device.shizukuServiceBound, true);
    assert.equal(statusRes.body.device.shizukuUid, 2000);
    assert.equal(statusRes.body.device.shizukuVersion, 13);
    assert.equal(statusRes.body.device.shizukuMode, 'ADB Shell (UID 2000)');

    // Shizuku screenshot fallback frame source round-trip
    const sfPost = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'screenframe' },
        headers: {
          authorization: 'Bearer 445566',
          'x-droidlink-email': 'shizuku@gmail.com',
          'x-droidlink-device-id': 'shizuku_dev_1'
        },
        body: {
          width: 540,
          height: 1200,
          source: 'shizuku',
          ts: Date.now(),
          frameBase64: '/9j/4AAQSkZJRgABAQEASABIAAD/'
        }
      },
      sfPost
    );
    assert.equal(sfPost.statusCode, 200);

    const sfGet = createMockRes();
    await deviceHandler(
      {
        method: 'GET',
        query: { action: 'screenframe', deviceId: 'shizuku_dev_1' },
        headers: { authorization: `Bearer ${token}` }
      },
      sfGet
    );
    assert.equal(sfGet.statusCode, 200);
    assert.equal(sfGet.body.available, true);
    assert.equal(sfGet.body.source, 'shizuku');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('control route enforces allowlist, validates shizuku inputs, rate limits sensitive commands, and logs audit entries', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const controlHandler = require('../api/_routes/control');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'audituser@gmail.com',
          password: 'AuditPassword123',
          pairCode: '551122'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;
    const headers = { authorization: `Bearer ${token}` };

    // Unknown command rejected with 400 and audited
    const badRes = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        headers,
        body: { deviceId: 'dev_audit', type: 'rm_rf_shell' }
      },
      badRes
    );
    assert.equal(badRes.statusCode, 400);

    // Invalid Shizuku inputs rejected
    const badText = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        headers,
        body: { deviceId: 'dev_audit', type: 'shizuku_text', text: 'hello\nworld' }
      },
      badText
    );
    assert.equal(badText.statusCode, 400);

    const badPkg = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        headers,
        body: { deviceId: 'dev_audit', type: 'shizuku_launch_app', packageName: 'bad;pkg' }
      },
      badPkg
    );
    assert.equal(badPkg.statusCode, 400);

    const okText = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        headers,
        body: { deviceId: 'dev_audit', type: 'shizuku_text', text: 'Hello DroidLink' }
      },
      okText
    );
    assert.equal(okText.statusCode, 200);
    assert.equal(okText.body.queued, 'shizuku_text');

    // Sensitive command rate limited after 5 calls in 60s
    for (let i = 0; i < 5; i++) {
      const lockRes = createMockRes();
      await controlHandler(
        {
          method: 'POST',
          headers,
          body: { deviceId: 'dev_audit', type: 'admin_lock' }
        },
        lockRes
      );
      assert.equal(lockRes.statusCode, 200);
    }
    const limitedRes = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        headers,
        body: { deviceId: 'dev_audit', type: 'admin_lock' }
      },
      limitedRes
    );
    assert.equal(limitedRes.statusCode, 429);
    assert.ok(limitedRes.body.retryAfterSec >= 1);

    // Audit log reflects rejected, queued, and rate_limited records
    const auditRes = createMockRes();
    await controlHandler(
      {
        method: 'GET',
        query: { action: 'audit', limit: '20' },
        headers
      },
      auditRes
    );
    assert.equal(auditRes.statusCode, 200);
    assert.ok(Array.isArray(auditRes.body.entries));
    assert.ok(auditRes.body.entries.some((e) => e.status === 'rejected' && e.type === 'rm_rf_shell'));
    assert.ok(auditRes.body.entries.some((e) => e.status === 'rate_limited' && e.type === 'admin_lock'));
    assert.ok(auditRes.body.entries.some((e) => e.status === 'queued' && e.type === 'shizuku_text'));

    // Clear audit log
    const delRes = createMockRes();
    await controlHandler(
      {
        method: 'DELETE',
        query: { action: 'audit' },
        headers
      },
      delRes
    );
    assert.equal(delRes.statusCode, 200);

    const auditAfterClear = createMockRes();
    await controlHandler(
      {
        method: 'GET',
        query: { action: 'audit' },
        headers
      },
      auditAfterClear
    );
    assert.equal(auditAfterClear.body.entries.length, 0);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('device remove and remove-offline enforce validation, clean stale queues, and keep online devices', async () => {
  const { dir } = setupTempEnv();
  try {
    const store = require('../api/_lib/store');
    const authHandler = require('../api/_routes/auth');
    const deviceHandler = require('../api/_routes/device');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'fleetuser@gmail.com',
          password: 'FleetPassword123',
          pairCode: '774411'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;
    const headers = { authorization: `Bearer ${token}` };

    const now = Date.now();
    await store.setJson('devices:fleetuser@gmail.com', [
      { deviceId: 'dev_online', deviceName: 'Active Phone', updatedAt: now },
      { deviceId: 'dev_stale_1', deviceName: 'Old Phone 1', updatedAt: now - store.ONLINE_WINDOW_MS - 60000 },
      { deviceId: 'dev_stale_2', deviceName: 'Old Phone 2', updatedAt: now - store.ONLINE_WINDOW_MS - 120000 }
    ]);
    await store.setJson('status:fleetuser@gmail.com:dev_stale_1', { batteryPercent: 10 });
    await store.setJson('cmd:fleetuser@gmail.com:dev_stale_1', [{ type: 'refresh_location' }]);
    await store.setJson('status:fleetuser@gmail.com:dev_stale_2', { batteryPercent: 20 });

    // Missing deviceId rejected with 400
    const missingRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'remove' },
        headers,
        body: {}
      },
      missingRes
    );
    assert.equal(missingRes.statusCode, 400);

    // Remove single device cleans associated status and command queue
    const rmOne = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'remove' },
        headers,
        body: { deviceId: 'dev_stale_1' }
      },
      rmOne
    );
    assert.equal(rmOne.statusCode, 200);
    assert.equal(rmOne.body.removed, 'dev_stale_1');
    assert.equal(rmOne.body.devicesCount, 2);
    assert.equal(await store.getJson('status:fleetuser@gmail.com:dev_stale_1'), null);
    assert.equal(await store.getJson('cmd:fleetuser@gmail.com:dev_stale_1'), null);

    // Bulk remove-offline removes remaining stale device and keeps online device
    const rmOffline = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'remove-offline' },
        headers,
        body: {}
      },
      rmOffline
    );
    assert.equal(rmOffline.statusCode, 200);
    assert.equal(rmOffline.body.removedCount, 1);
    assert.deepEqual(rmOffline.body.removedIds, ['dev_stale_2']);
    assert.equal(rmOffline.body.devicesCount, 1);
    assert.equal(await store.getJson('status:fleetuser@gmail.com:dev_stale_2'), null);
    const remaining = await store.getJson('devices:fleetuser@gmail.com');
    assert.equal(remaining.length, 1);
    assert.equal(remaining[0].deviceId, 'dev_online');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('admin macros sync across cloud control API and device heartbeat with validation', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const controlHandler = require('../api/_routes/control');
    const deviceHandler = require('../api/_routes/device');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'macrosuser@gmail.com',
          password: 'MacrosPassword123',
          pairCode: '445566'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;
    const webHeaders = {
      authorization: `Bearer ${token}`,
      origin: 'https://example.vercel.app',
      host: 'example.vercel.app'
    };

    // Starter macros returned when none saved
    const getInit = createMockRes();
    await controlHandler({ method: 'GET', query: { action: 'macros' }, headers: webHeaders }, getInit);
    assert.equal(getInit.statusCode, 200);
    assert.equal(getInit.body.ok, true);
    assert.ok(getInit.body.macros.length >= 1);

    // Save custom macro pushes admin_macros_sync to device queue
    const saveRes = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        query: { action: 'macros' },
        headers: webHeaders,
        body: {
          mode: 'save',
          deviceId: 'mac_dev_1',
          macro: { id: 'm_night', name: 'Night Audit', commands: ['status', 'battery', 'sync'] }
        }
      },
      saveRes
    );
    assert.equal(saveRes.statusCode, 200);
    assert.equal(saveRes.body.macros[0].id, 'm_night');

    // Invalid empty macro rejected
    const badMacro = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        query: { action: 'macros' },
        headers: webHeaders,
        body: { mode: 'save', macro: { name: 'Bad', commands: [] } }
      },
      badMacro
    );
    assert.equal(badMacro.statusCode, 400);

    // admin_run_macro rejects empty commands and accepts valid sequence
    const badRun = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        query: {},
        headers: webHeaders,
        body: { type: 'admin_run_macro', deviceId: 'mac_dev_1', name: 'Empty', commands: [] }
      },
      badRun
    );
    assert.equal(badRun.statusCode, 400);

    const okRun = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        query: {},
        headers: webHeaders,
        body: { type: 'admin_run_macro', deviceId: 'mac_dev_1', name: 'Night Audit', commands: ['status', 'battery'] }
      },
      okRun
    );
    assert.equal(okRun.statusCode, 200);

    // Heartbeat drains queued commands and pushes phone macro back to cloud
    const hbPush = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 445566',
          'x-droidlink-email': 'macrosuser@gmail.com',
          'x-droidlink-device-id': 'mac_dev_1'
        },
        body: {
          batteryPercent: 80,
          pushAdminMacros: true,
          adminMacros: [{ id: 'm_phone', name: 'Phone Sync', commands: ['boost', 'sync'] }]
        }
      },
      hbPush
    );
    assert.equal(hbPush.statusCode, 200);
    assert.ok(hbPush.body.commands.some((c) => c.type === 'admin_macros_sync'));
    assert.ok(hbPush.body.commands.some((c) => c.type === 'admin_run_macro'));
    assert.equal(hbPush.body.adminMacros[0].id, 'm_phone');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('macro schedules sync across cloud control API and device heartbeat with validation', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const controlHandler = require('../api/_routes/control');
    const deviceHandler = require('../api/_routes/device');

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: { host: 'example.vercel.app' },
        body: {
          email: 'schuser@gmail.com',
          password: 'SchedulePassword123',
          pairCode: '556677'
        }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;
    const webHeaders = {
      authorization: `Bearer ${token}`,
      origin: 'https://example.vercel.app',
      host: 'example.vercel.app'
    };

    // Invalid empty macroId rejected
    const badRes = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        query: { action: 'schedules' },
        headers: webHeaders,
        body: { mode: 'save', schedule: { macroId: '', mode: 'daily', dailyTime: '09:00' } }
      },
      badRes
    );
    assert.equal(badRes.statusCode, 400);

    // Save valid daily schedule pushes admin_schedules_sync
    const saveRes = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        query: { action: 'schedules' },
        headers: webHeaders,
        body: {
          mode: 'save',
          deviceId: 'sch_dev_1',
          schedule: { id: 'sch_daily', macroId: 'preset_health', macroName: 'Health Check', mode: 'daily', dailyTime: '08:30', enabled: true }
        }
      },
      saveRes
    );
    assert.equal(saveRes.statusCode, 200);
    assert.equal(saveRes.body.schedules[0].id, 'sch_daily');

    // Toggle off
    const toggleRes = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        query: { action: 'schedules' },
        headers: webHeaders,
        body: { mode: 'toggle', id: 'sch_daily', enabled: false, deviceId: 'sch_dev_1' }
      },
      toggleRes
    );
    assert.equal(toggleRes.statusCode, 200);
    assert.equal(toggleRes.body.schedules[0].enabled, false);

    // Heartbeat drains admin_schedules_sync and pushes updated phone schedule back
    const hbRes = createMockRes();
    await deviceHandler(
      {
        method: 'POST',
        query: { action: 'heartbeat' },
        headers: {
          authorization: 'Bearer 556677',
          'x-droidlink-email': 'schuser@gmail.com',
          'x-droidlink-device-id': 'sch_dev_1'
        },
        body: {
          batteryPercent: 85,
          pushMacroSchedules: true,
          macroSchedules: [{ id: 'sch_phone', macroId: 'preset_boost_sync', macroName: 'Boost', mode: 'interval', intervalMinutes: 30, enabled: true, lastRunStatus: 'OK' }]
        }
      },
      hbRes
    );
    assert.equal(hbRes.statusCode, 200);
    assert.ok(hbRes.body.commands.some((c) => c.type === 'admin_schedules_sync'));
    assert.equal(hbRes.body.macroSchedules[0].id, 'sch_phone');

    // Delete via control API
    const delRes = createMockRes();
    await controlHandler(
      {
        method: 'POST',
        query: { action: 'schedules' },
        headers: webHeaders,
        body: { mode: 'delete', id: 'sch_phone', deviceId: 'sch_dev_1' }
      },
      delRes
    );
    assert.equal(delRes.statusCode, 200);
    assert.equal(delRes.body.schedules.length, 0);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('auth google-config and verified Google Sign-In enforce checks and preserve existing pairCode', async () => {
  const { dir } = setupTempEnv();
  const prevFetch = global.fetch;
  const prevGoogleClientId = process.env.GOOGLE_CLIENT_ID;
  const prevStrict = process.env.GOOGLE_CLIENT_ID_STRICT;
  try {
    delete process.env.GOOGLE_CLIENT_ID;
    delete process.env.GOOGLE_CLIENT_ID_STRICT;
    const authHandler = require('../api/_routes/auth');

    const cfgRes = createMockRes();
    await authHandler(
      { method: 'GET', query: { action: 'google-config' }, headers: { host: 'example.vercel.app' } },
      cfgRes
    );
    assert.equal(cfgRes.statusCode, 200);
    assert.equal(cfgRes.body.ok, true);
    assert.equal(cfgRes.body.enabled, true);
    assert.ok(cfgRes.body.clientId.endsWith('.apps.googleusercontent.com'));
    const expectedClientId = cfgRes.body.clientId;

    // Missing CSRF header rejected
    const csrfRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'google' },
        headers: { host: 'example.vercel.app' },
        body: { credential: 'aaa.bbb.ccc' }
      },
      csrfRes
    );
    assert.equal(csrfRes.statusCode, 403);

    const validHeaders = {
      host: 'example.vercel.app',
      'x-requested-with': 'DroidLink'
    };

    // Malformed token rejected before fetch
    const badShapeRes = createMockRes();
    await authHandler(
      { method: 'POST', query: { action: 'google' }, headers: validHeaders, body: { credential: 'not-a-jwt' } },
      badShapeRes
    );
    assert.equal(badShapeRes.statusCode, 401);
    assert.equal(badShapeRes.body.errorCode, 'INVALID_GOOGLE_TOKEN');

    // Mock Google tokeninfo endpoint
    let mockTokenInfo = { ok: false, status: 400, body: { error: 'invalid_token' } };
    global.fetch = async (url) => {
      assert.ok(String(url).startsWith('https://oauth2.googleapis.com/tokeninfo?id_token='));
      return {
        ok: mockTokenInfo.ok,
        status: mockTokenInfo.status,
        json: async () => mockTokenInfo.body
      };
    };

    // Invalid token
    const invalidRes = createMockRes();
    await authHandler(
      { method: 'POST', query: { action: 'google' }, headers: validHeaders, body: { credential: 'a.b.c' } },
      invalidRes
    );
    assert.equal(invalidRes.statusCode, 401);
    assert.equal(invalidRes.body.errorCode, 'INVALID_GOOGLE_TOKEN');

    const futureExp = String(Math.floor(Date.now() / 1000) + 3600);

    // Unverified email rejected
    mockTokenInfo = {
      ok: true,
      status: 200,
      body: {
        iss: 'https://accounts.google.com',
        aud: expectedClientId,
        exp: futureExp,
        email: 'unverified@gmail.com',
        email_verified: 'false',
        sub: 'sub-unv'
      }
    };
    const unvRes = createMockRes();
    await authHandler(
      { method: 'POST', query: { action: 'google' }, headers: validHeaders, body: { credential: 'a.b.c' } },
      unvRes
    );
    assert.equal(unvRes.statusCode, 401);
    assert.equal(unvRes.body.errorCode, 'GOOGLE_EMAIL_UNVERIFIED');

    // Audience mismatch rejected
    mockTokenInfo = {
      ok: true,
      status: 200,
      body: {
        iss: 'https://accounts.google.com',
        aud: 'other-app.apps.googleusercontent.com',
        exp: futureExp,
        email: 'good@gmail.com',
        email_verified: 'true',
        sub: 'sub-aud'
      }
    };
    const audRes = createMockRes();
    await authHandler(
      { method: 'POST', query: { action: 'google' }, headers: validHeaders, body: { credential: 'a.b.c' } },
      audRes
    );
    assert.equal(audRes.statusCode, 401);
    assert.equal(audRes.body.errorCode, 'GOOGLE_AUDIENCE_MISMATCH');

    // Expired token rejected
    mockTokenInfo = {
      ok: true,
      status: 200,
      body: {
        iss: 'https://accounts.google.com',
        aud: expectedClientId,
        exp: String(Math.floor(Date.now() / 1000) - 120),
        email: 'good@gmail.com',
        email_verified: 'true',
        sub: 'sub-exp'
      }
    };
    const expRes = createMockRes();
    await authHandler(
      { method: 'POST', query: { action: 'google' }, headers: validHeaders, body: { credential: 'a.b.c' } },
      expRes
    );
    assert.equal(expRes.statusCode, 401);
    assert.equal(expRes.body.errorCode, 'GOOGLE_TOKEN_EXPIRED');

    // Valid token creates new account with pairCode & accountProof and strips non-https picture
    mockTokenInfo = {
      ok: true,
      status: 200,
      body: {
        iss: 'https://accounts.google.com',
        aud: expectedClientId,
        exp: futureExp,
        email: 'NewGoogle@Gmail.com',
        email_verified: 'true',
        name: 'Google User',
        sub: 'sub-new-1',
        picture: 'javascript:alert(1)'
      }
    };
    const newRes = createMockRes();
    await authHandler(
      { method: 'POST', query: { action: 'google' }, headers: validHeaders, body: { credential: 'a.b.c' } },
      newRes
    );
    assert.equal(newRes.statusCode, 200);
    assert.equal(newRes.body.email, 'newgoogle@gmail.com');
    assert.equal(newRes.body.authProvider, 'google');
    assert.equal(newRes.body.picture, '');
    assert.ok(newRes.body.pairCode && /^\d{6}$/.test(newRes.body.pairCode));
    assert.ok(newRes.body.token);
    assert.ok(newRes.body.accountProof);

    // Existing email/password account links Google and preserves pairCode
    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: validHeaders,
        body: { email: 'linked@gmail.com', password: 'StrongPassword99', name: 'Linked User', pairCode: '918273' }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);

    mockTokenInfo = {
      ok: true,
      status: 200,
      body: {
        iss: 'accounts.google.com',
        aud: expectedClientId,
        exp: futureExp,
        email: 'linked@gmail.com',
        email_verified: true,
        name: 'Linked Google',
        sub: 'sub-linked-1',
        picture: 'https://lh3.googleusercontent.com/a/example'
      }
    };
    const linkRes = createMockRes();
    await authHandler(
      { method: 'POST', query: { action: 'google' }, headers: validHeaders, body: { credential: 'a.b.c' } },
      linkRes
    );
    assert.equal(linkRes.statusCode, 200);
    assert.equal(linkRes.body.pairCode, '918273');
    assert.equal(linkRes.body.authProvider, 'email+google');
    assert.equal(linkRes.body.picture, 'https://lh3.googleusercontent.com/a/example');
  } finally {
    global.fetch = prevFetch;
    if (prevGoogleClientId === undefined) delete process.env.GOOGLE_CLIENT_ID;
    else process.env.GOOGLE_CLIENT_ID = prevGoogleClientId;
    if (prevStrict === undefined) delete process.env.GOOGLE_CLIENT_ID_STRICT;
    else process.env.GOOGLE_CLIENT_ID_STRICT = prevStrict;
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('auth router resolves action from req.url, embedded route query, path suffix, and body.action', async () => {
  const { dir } = setupTempEnv();
  try {
    const apiIndex = require('../api/index');
    const authHandler = require('../api/_routes/auth');

    const res1 = createMockRes();
    await apiIndex(
      {
        method: 'GET',
        url: '/api/auth?action=google-config',
        query: { route: 'auth' },
        headers: { host: 'example.vercel.app' }
      },
      res1
    );
    assert.equal(res1.statusCode, 200);
    assert.equal(res1.body.ok, true);

    const res2 = createMockRes();
    await apiIndex(
      {
        method: 'GET',
        url: '/api/index?route=auth?action=google-config',
        query: { route: 'auth?action=google-config' },
        headers: { host: 'example.vercel.app' }
      },
      res2
    );
    assert.equal(res2.statusCode, 200);
    assert.equal(res2.body.enabled, true);

    const res3 = createMockRes();
    await authHandler(
      {
        method: 'GET',
        url: '/api/auth/google-config',
        query: {},
        headers: { host: 'example.vercel.app' }
      },
      res3
    );
    assert.equal(res3.statusCode, 200);
    assert.equal(res3.body.ok, true);

    const res4 = createMockRes();
    await authHandler(
      {
        method: 'POST',
        url: '/api/auth',
        query: {},
        headers: { host: 'example.vercel.app', 'x-requested-with': 'DroidLink' },
        body: { action: 'logout' }
      },
      res4
    );
    assert.equal(res4.statusCode, 200);
    assert.equal(res4.body.ok, true);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('Prisma planLimitReached Postgres error returns HTTP 503 with DATABASE_PLAN_LIMIT errorCode', async () => {
  const { dir } = setupTempEnv();
  try {
    process.env.PRISMA_DATABASE_URL = 'postgres://u:p@db.prisma.io:5432/postgres?sslmode=require';
    globalThis.__droidlinkPgPool = {
      async query() {
        throw new Error(
          'Failed to identify your database: Your account has restrictions: planLimitReached. Please contact Prisma support to resolve account restrictions.'
        );
      }
    };

    const apiIndex = require('../api/index');
    const store = require('../api/_lib/store');
    assert.equal(store.isDatabaseRestrictionError(new Error('account has restrictions: planLimitReached')), true);
    assert.equal(store.isDatabaseRestrictionError(new Error('Connection refused')), false);

    const res = createMockRes();
    await apiIndex(
      {
        method: 'POST',
        url: '/api/auth?action=login',
        query: { route: 'auth', action: 'login' },
        headers: { host: 'example.vercel.app', 'x-requested-with': 'DroidLink' },
        body: { action: 'login', email: 'user@gmail.com', password: 'Password123!' }
      },
      res
    );
    assert.equal(res.statusCode, 503);
    assert.equal(res.body.errorCode, 'DATABASE_PLAN_LIMIT');
    assert.match(res.body.error, /planLimitReached/i);
    assert.match(res.body.error, /Upstash Redis/i);
  } finally {
    delete globalThis.__droidlinkPgPool;
    delete process.env.PRISMA_DATABASE_URL;
    if (globalThis.__droidlinkPgState) {
      globalThis.__droidlinkPgState.url = '';
      globalThis.__droidlinkPgState.pool = null;
      globalThis.__droidlinkPgState.initPromise = null;
      globalThis.__droidlinkPgState.lastCleanupAt = 0;
    }
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test('auth otp-create and pin login support single-use OTP, Gmail+pairCode, and brute-force rate limiting', async () => {
  const { dir } = setupTempEnv();
  try {
    const authHandler = require('../api/_routes/auth');
    const csrfHeaders = { host: 'example.vercel.app', 'x-requested-with': 'DroidLink' };

    const regRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: csrfHeaders,
        body: { email: 'pinowner@gmail.com', password: 'StrongPassword123', pairCode: '739204' }
      },
      regRes
    );
    assert.equal(regRes.statusCode, 200);
    const { token } = regRes.body;

    // otp-create requires authentication
    const unauthOtp = createMockRes();
    await authHandler(
      { method: 'POST', query: { action: 'otp-create' }, headers: csrfHeaders, body: {} },
      unauthOtp
    );
    assert.equal(unauthOtp.statusCode, 401);

    // Authenticated user creates a 6-digit single-use OTP
    const createOtp = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'otp-create' },
        headers: { ...csrfHeaders, authorization: `Bearer ${token}` },
        body: { action: 'otp-create' }
      },
      createOtp
    );
    assert.equal(createOtp.statusCode, 200);
    assert.match(createOtp.body.otp, /^\d{6}$/);
    const otp = createOtp.body.otp;

    // Login using only the 6-digit OTP (no Gmail required)
    const otpLoginRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'pin' },
        headers: csrfHeaders,
        body: { action: 'pin', pin: otp }
      },
      otpLoginRes
    );
    assert.equal(otpLoginRes.statusCode, 200);
    assert.equal(otpLoginRes.body.email, 'pinowner@gmail.com');
    assert.equal(otpLoginRes.body.authProvider, 'otp');
    assert.ok(otpLoginRes.body.token);

    // Reusing the same OTP must fail (single-use)
    const reuseRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'pin' },
        headers: { ...csrfHeaders, 'x-forwarded-for': '203.0.113.9' },
        body: { action: 'pin', pin: otp }
      },
      reuseRes
    );
    assert.equal(reuseRes.statusCode, 401);
    assert.equal(reuseRes.body.errorCode, 'WRONG_PIN');

    // Login using ONLY permanent Pairing PIN (no Gmail, no link)
    const pinOnlyRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'pin' },
        headers: { ...csrfHeaders, 'x-forwarded-for': '203.0.113.10' },
        body: { action: 'pin', pin: '739204' }
      },
      pinOnlyRes
    );
    assert.equal(pinOnlyRes.statusCode, 200);
    assert.equal(pinOnlyRes.body.email, 'pinowner@gmail.com');
    assert.equal(pinOnlyRes.body.authProvider, 'pin');
    assert.ok(pinOnlyRes.body.token);

    // Second account cannot hijack an already-claimed Pairing PIN
    const reg2Res = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'register' },
        headers: csrfHeaders,
        body: { email: 'otheruser@gmail.com', password: 'StrongPassword123', pairCode: '651982' }
      },
      reg2Res
    );
    assert.equal(reg2Res.statusCode, 200);
    const conflictRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'set-pin' },
        headers: { ...csrfHeaders, authorization: `Bearer ${reg2Res.body.token}` },
        body: { action: 'set-pin', pairCode: '739204' }
      },
      conflictRes
    );
    assert.equal(conflictRes.statusCode, 409);
    assert.equal(conflictRes.body.errorCode, 'PIN_ALREADY_IN_USE');

    // Login with Gmail + permanent pairCode works
    const pinOkRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'pin' },
        headers: csrfHeaders,
        body: { action: 'pin', email: 'pinowner@gmail.com', pin: '739204' }
      },
      pinOkRes
    );
    assert.equal(pinOkRes.statusCode, 200);
    assert.equal(pinOkRes.body.authProvider, 'pin');
    assert.ok(pinOkRes.body.token);

    // 5 failed attempts trigger 429 PIN_RATE_LIMITED
    for (let i = 0; i < 5; i++) {
      const badRes = createMockRes();
      await authHandler(
        {
          method: 'POST',
          query: { action: 'pin' },
          headers: csrfHeaders,
          body: { action: 'pin', email: 'pinowner@gmail.com', pin: '000000' }
        },
        badRes
      );
      assert.equal(badRes.statusCode, 401);
      assert.equal(badRes.body.errorCode, 'WRONG_PIN');
    }
    const blockedRes = createMockRes();
    await authHandler(
      {
        method: 'POST',
        query: { action: 'pin' },
        headers: csrfHeaders,
        body: { action: 'pin', email: 'pinowner@gmail.com', pin: '739204' }
      },
      blockedRes
    );
    assert.equal(blockedRes.statusCode, 429);
    assert.equal(blockedRes.body.errorCode, 'PIN_RATE_LIMITED');
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

