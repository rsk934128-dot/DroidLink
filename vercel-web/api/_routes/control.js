const {
  ONLINE_WINDOW_MS,
  getJson,
  setJson,
  deleteJson,
  pushQueue,
  requireUser,
  hasSameOriginOrCsrfHeader,
  readJsonBody
} = require('../_lib/store');

const ALLOWED_COMMANDS = new Set([
  // WebRTC & session lifecycle
  'webrtc_offer',
  'webrtc_ice',
  'webrtc_ice_batch',
  'webrtc_close',
  'ice_config_updated',
  'viewer_disconnect',
  'website_closed',
  'session_disconnect',
  'viewer_closed',
  // Media & recording
  'camera_start',
  'camera_stop',
  'camera_switch',
  'camera_torch',
  'screen_start',
  'screen_stop',
  'shizuku_screen_keepalive',
  'mic_start',
  'mic_stop',
  'mic_mute',
  'mic_speaker',
  'mic_volume',
  'rec_start',
  'rec_stop',
  'rec_auto_toggle',
  // Remote control & navigation
  'toggle_remote_control',
  'tap',
  'swipe',
  'action',
  'open_accessibility',
  'open_battery_settings',
  'set_battery_optimization',
  // Shizuku power features
  'shizuku_boost',
  'shizuku_grant_all',
  'shizuku_text',
  'shizuku_brightness',
  'shizuku_launch_app',
  // Device, location & files
  'rename_device',
  'refresh_location',
  'geofence_save',
  'geofence_clear_alerts',
  'file_op',
  'files_request_grant',
  // Admin & security controls
  'admin_lock',
  'admin_activate_prompt',
  'admin_uninstall_block',
  'admin_reset_block',
  'admin_anti_bypass',
  'admin_lock_notice',
  'admin_stop_all',
  'admin_sync_now',
  'admin_restart_host',
  'admin_emi_save',
  'admin_emi_lock',
  'admin_emi_paid',
  'admin_siren_start',
  'admin_siren_stop',
  'admin_sim_watch',
  'admin_sim_trust',
  'admin_sim_clear_alerts',
  'admin_hide_notifications'
]);

const SENSITIVE_COMMANDS = new Set([
  'admin_lock',
  'admin_uninstall_block',
  'admin_reset_block',
  'admin_anti_bypass',
  'admin_emi_lock',
  'admin_emi_paid',
  'admin_emi_save',
  'admin_siren_start',
  'admin_stop_all',
  'admin_hide_notifications',
  'shizuku_grant_all',
  'shizuku_launch_app'
]);

const HIGH_FREQ_NO_AUDIT = new Set([
  'webrtc_ice',
  'webrtc_ice_batch',
  'shizuku_screen_keepalive',
  'tap',
  'swipe'
]);

const RATE_WINDOW_MS = 60 * 1000;
const RATE_MAX_SENSITIVE = 5;
const AUDIT_MAX_ITEMS = 100;
const AUDIT_TTL_SEC = 60 * 60 * 24 * 30;
const SAFE_PKG_RE = /^[a-zA-Z0-9._]{3,120}$/;

function cleanDeviceId(raw) {
  return String(raw || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 48);
}

function summarizeCommand(type, body) {
  if (type === 'action') return `action:${String(body.action || '').slice(0, 24)}`;
  if (type === 'shizuku_brightness') return `brightness:${Math.max(0, Math.min(100, Number(body.percent || 50)))}%`;
  if (type === 'shizuku_launch_app') return `pkg:${String(body.packageName || '').slice(0, 64)}`;
  if (type === 'shizuku_text') return `chars:${String(body.text || '').trim().length}`;
  if (type === 'rename_device') return `name:${String(body.name || '').trim().slice(0, 32)}`;
  if (type === 'admin_uninstall_block' || type === 'admin_reset_block') {
    return body.blocked === false ? 'unlock' : 'lock';
  }
  if (type === 'admin_anti_bypass' || type === 'admin_sim_watch' || type === 'rec_auto_toggle' || type === 'toggle_remote_control') {
    return body.enabled === false ? 'off' : 'on';
  }
  if (type === 'admin_hide_notifications') return body.hidden === false ? 'show' : 'hide';
  if (type === 'admin_siren_start') return `dur:${Math.max(10, Math.min(300, Number(body.durationSec || 120)))}s`;
  return '';
}

async function appendAuditEntry(email, entry) {
  const key = `audit:${email}`;
  const existing = (await getJson(key)) || [];
  const list = Array.isArray(existing) ? existing : [];
  list.unshift({
    id: `${entry.ts}_${Math.random().toString(36).slice(2, 7)}`,
    ts: entry.ts,
    type: String(entry.type || '').slice(0, 48),
    deviceId: String(entry.deviceId || 'default').slice(0, 48),
    sensitive: Boolean(entry.sensitive),
    status: String(entry.status || 'queued').slice(0, 24),
    summary: String(entry.summary || '').slice(0, 80)
  });
  await setJson(key, list.slice(0, AUDIT_MAX_ITEMS), AUDIT_TTL_SEC);
}

async function checkSensitiveRateLimit(email, deviceId, type, nowMs) {
  const key = `rl:${email}:${deviceId}:${type}`;
  const raw = (await getJson(key)) || [];
  const recent = (Array.isArray(raw) ? raw : []).filter((ts) => typeof ts === 'number' && nowMs - ts < RATE_WINDOW_MS);
  if (recent.length >= RATE_MAX_SENSITIVE) {
    const oldest = Math.min(...recent);
    const retryAfterSec = Math.max(1, Math.ceil((RATE_WINDOW_MS - (nowMs - oldest)) / 1000));
    return { allowed: false, retryAfterSec };
  }
  recent.push(nowMs);
  await setJson(key, recent, Math.ceil(RATE_WINDOW_MS / 1000) + 10);
  return { allowed: true, retryAfterSec: 0 };
}

module.exports = async function handler(req, res) {
  const session = requireUser(req);
  if (!session) {
    return res.status(401).json({ error: 'Authentication required' });
  }

  const action = String(req.query?.action || '').trim().toLowerCase();
  if (req.method === 'GET' && action === 'audit') {
    const limit = Math.max(1, Math.min(AUDIT_MAX_ITEMS, Number(req.query?.limit || 50)));
    const raw = (await getJson(`audit:${session.email}`)) || [];
    const entries = (Array.isArray(raw) ? raw : []).slice(0, limit);
    return res.status(200).json({ ok: true, entries });
  }

  if (req.method === 'DELETE' && action === 'audit') {
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Invalid request origin' });
    }
    await deleteJson(`audit:${session.email}`);
    return res.status(200).json({ ok: true, cleared: true });
  }

  if (req.method !== 'POST') {
    return res.status(405).json({ error: 'Method not allowed' });
  }
  if (!hasSameOriginOrCsrfHeader(req)) {
    return res.status(403).json({ error: 'Invalid request origin' });
  }

  const body = await readJsonBody(req);
  const type = String(body.type || '').trim();
  if (!type) {
    return res.status(400).json({ error: 'Command type required' });
  }

  const nowMs = Date.now();
  let targetDeviceId = cleanDeviceId(body.deviceId);
  const devices = (await getJson(`devices:${session.email}`)) || [];
  if (!targetDeviceId) {
    const online = devices.find((d) => nowMs - Number(d.updatedAt || 0) < ONLINE_WINDOW_MS);
    targetDeviceId = (online || devices[0])?.deviceId || 'default';
  }

  if (!ALLOWED_COMMANDS.has(type)) {
    await appendAuditEntry(session.email, {
      ts: nowMs,
      type: type.slice(0, 48),
      deviceId: targetDeviceId,
      sensitive: false,
      status: 'rejected',
      summary: 'disallowed_type'
    });
    return res.status(400).json({ error: `Unsupported command type: ${type.slice(0, 40)}` });
  }

  // Targeted validation for Shizuku power inputs
  if (type === 'shizuku_text') {
    const txt = String(body.text || '').trim();
    if (!txt || txt.length > 240 || /[^\x20-\x7E]/.test(txt)) {
      return res.status(400).json({ error: 'Text must be 1-240 printable ASCII characters' });
    }
  }
  if (type === 'shizuku_launch_app') {
    const pkg = String(body.packageName || '').trim();
    if (!SAFE_PKG_RE.test(pkg)) {
      return res.status(400).json({ error: 'Invalid Android package name' });
    }
  }
  if (type === 'shizuku_brightness') {
    const pct = Number(body.percent);
    if (!Number.isFinite(pct) || pct < 0 || pct > 100) {
      return res.status(400).json({ error: 'Brightness percent must be 0-100' });
    }
  }

  const isSensitive = SENSITIVE_COMMANDS.has(type);
  if (isSensitive) {
    const rl = await checkSensitiveRateLimit(session.email, targetDeviceId, type, nowMs);
    if (!rl.allowed) {
      await appendAuditEntry(session.email, {
        ts: nowMs,
        type,
        deviceId: targetDeviceId,
        sensitive: true,
        status: 'rate_limited',
        summary: `retry:${rl.retryAfterSec}s`
      });
      return res.status(429).json({
        error: `Rate limit reached for ${type}. Wait ${rl.retryAfterSec}s.`,
        retryAfterSec: rl.retryAfterSec
      });
    }
  }

  if (type === 'rename_device' && body.name) {
    const cleanName = String(body.name).trim().slice(0, 48);
    if (cleanName && devices.length) {
      const updated = devices.map((d) =>
        d.deviceId === targetDeviceId ? { ...d, deviceName: cleanName } : d
      );
      await setJson(`devices:${session.email}`, updated, 60 * 60 * 24 * 7);
    }
  }

  await pushQueue(
    `cmd:${session.email}:${targetDeviceId}`,
    {
      ...body,
      type,
      deviceId: targetDeviceId,
      ts: nowMs
    },
    90,
    120
  );

  if (!HIGH_FREQ_NO_AUDIT.has(type)) {
    await appendAuditEntry(session.email, {
      ts: nowMs,
      type,
      deviceId: targetDeviceId,
      sensitive: isSensitive,
      status: 'queued',
      summary: summarizeCommand(type, body)
    });
  }

  return res.status(200).json({
    ok: true,
    deviceId: targetDeviceId,
    queued: type,
    sensitive: isSensitive,
    message: `Command ${type} queued for ${targetDeviceId}`
  });
};
