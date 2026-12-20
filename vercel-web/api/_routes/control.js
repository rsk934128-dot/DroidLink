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
  'admin_hide_notifications',
  'admin_run_cmd',
  'admin_run_macro',
  'admin_macros_sync',
  'admin_schedules_sync'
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
  if (type === 'admin_run_cmd') return `cmd:${String(body.command || '').trim().slice(0, 48)}`;
  if (type === 'admin_run_macro') return `macro:${String(body.name || body.macroId || '').trim().slice(0, 32)} (${Array.isArray(body.commands) ? body.commands.length : 0} steps)`;
  if (type === 'admin_macros_sync') return 'macros_sync';
  if (type === 'admin_schedules_sync') return 'schedules_sync';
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

  const MACRO_TTL_SEC = 60 * 60 * 24 * 30;
  const MAX_MACROS = 20;
  const MAX_CMDS_PER_MACRO = 6;
  const DEFAULT_MACROS = [
    { id: 'preset_health', name: 'Health Check', commands: ['status', 'battery', 'network', 'dpm'], updatedAt: 0 },
    { id: 'preset_boost_sync', name: 'Boost & Sync', commands: ['boost', 'sync'], updatedAt: 0 },
    { id: 'preset_stealth_lock', name: 'Stealth Lock', commands: ['sleep', 'lock'], updatedAt: 0 }
  ];

  function sanitizeMacroItem(item) {
    if (!item || typeof item !== 'object') return null;
    const name = String(item.name || '').trim().replace(/\s+/g, ' ').slice(0, 40);
    if (!name) return null;
    const rawCmds = Array.isArray(item.commands) ? item.commands : [];
    const commands = rawCmds
      .map((c) => String(c || '').trim().replace(/\s+/g, ' '))
      .filter((c) => c.length > 0 && c.length <= 120 && !/[\r\n\x00-\x1F]/.test(c))
      .slice(0, MAX_CMDS_PER_MACRO);
    if (!commands.length) return null;
    const id = String(item.id || '')
      .replace(/[^a-zA-Z0-9_-]/g, '')
      .slice(0, 36) || `mac_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`;
    return {
      id,
      name,
      commands,
      updatedAt: Number(item.updatedAt) > 0 ? Number(item.updatedAt) : Date.now()
    };
  }

  function isSensitiveCmdString(raw) {
    const c = String(raw || '').trim().toLowerCase();
    return (
      c === 'grant all' ||
      c === 'grant_all' ||
      c === 'shizuku grant all' ||
      c === 'lock' ||
      c === 'lock screen' ||
      c === 'siren on' ||
      c === 'siren start' ||
      c.startsWith('launch ') ||
      c.startsWith('start ')
    );
  }

  if (req.method === 'GET' && action === 'macros') {
    const saved = await getJson(`macros:${session.email}`);
    const macros = Array.isArray(saved) && saved.length ? saved : DEFAULT_MACROS;
    return res.status(200).json({ ok: true, macros });
  }

  if (req.method === 'POST' && action === 'macros') {
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Invalid request origin' });
    }
    const body = await readJsonBody(req);
    const mode = String(body.mode || 'save').toLowerCase();
    const existingRaw = await getJson(`macros:${session.email}`);
    const existing = Array.isArray(existingRaw) && existingRaw.length ? existingRaw : [...DEFAULT_MACROS];
    let next = existing;

    if (mode === 'delete') {
      const targetId = String(body.id || '').trim();
      if (!targetId) {
        return res.status(400).json({ error: 'Macro id required' });
      }
      next = existing.filter((m) => m.id !== targetId);
    } else if (mode === 'replace' && Array.isArray(body.macros)) {
      next = body.macros.map(sanitizeMacroItem).filter(Boolean).slice(0, MAX_MACROS);
    } else {
      const cleaned = sanitizeMacroItem(body.macro || body);
      if (!cleaned) {
        return res.status(400).json({ error: 'Macro name and 1-6 valid commands are required' });
      }
      next = [cleaned, ...existing.filter((m) => m.id !== cleaned.id)].slice(0, MAX_MACROS);
    }

    await setJson(`macros:${session.email}`, next, MACRO_TTL_SEC);

    // Notify paired devices so phone stays synced automatically
    const devices = (await getJson(`devices:${session.email}`)) || [];
    const targetDeviceId = cleanDeviceId(body.deviceId) || devices[0]?.deviceId || 'default';
    await pushQueue(
      `cmd:${session.email}:${targetDeviceId}`,
      { type: 'admin_macros_sync', macros: next, ts: Date.now() },
      90,
      120
    );

    return res.status(200).json({ ok: true, macros: next });
  }

  const MAX_SCHEDULES = 15;
  const DAILY_TIME_RE = /^([01]\d|2[0-3]):([0-5]\d)$/;

  function sanitizeScheduleItem(item) {
    if (!item || typeof item !== 'object') return null;
    const macroId = String(item.macroId || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 36);
    if (!macroId) return null;
    const macroName = String(item.macroName || 'Macro').trim().replace(/\s+/g, ' ').slice(0, 40) || 'Macro';
    const mode = String(item.mode || 'daily').toLowerCase() === 'interval' ? 'interval' : 'daily';
    const rawDaily = String(item.dailyTime || '09:00').trim();
    const dailyTime = DAILY_TIME_RE.test(rawDaily) ? rawDaily : '09:00';
    const rawInt = Number(item.intervalMinutes);
    const intervalMinutes = Number.isFinite(rawInt) ? Math.max(15, Math.min(1440, Math.round(rawInt))) : 60;
    const enabled = item.enabled !== false;
    const id = String(item.id || '').replace(/[^a-zA-Z0-9_-]/g, '').slice(0, 36)
      || `sch_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 6)}`;
    const rawLast = Number(item.lastRunAt);
    const lastRunAt = Number.isFinite(rawLast) && rawLast > 0 ? rawLast : 0;
    const rawStatus = String(item.lastRunStatus || '').trim().toUpperCase();
    const lastRunStatus = ['OK', 'ERR', 'SKIP'].includes(rawStatus) ? rawStatus : '';
    return {
      id,
      macroId,
      macroName,
      mode,
      dailyTime,
      intervalMinutes,
      enabled,
      lastRunAt,
      lastRunStatus,
      updatedAt: Number(item.updatedAt) > 0 ? Number(item.updatedAt) : Date.now()
    };
  }

  if (req.method === 'GET' && action === 'schedules') {
    const saved = await getJson(`schedules:${session.email}`);
    const schedules = Array.isArray(saved) ? saved : [];
    return res.status(200).json({ ok: true, schedules });
  }

  if (req.method === 'POST' && action === 'schedules') {
    if (!hasSameOriginOrCsrfHeader(req)) {
      return res.status(403).json({ error: 'Invalid request origin' });
    }
    const body = await readJsonBody(req);
    const mode = String(body.mode || 'save').toLowerCase();
    const existingRaw = await getJson(`schedules:${session.email}`);
    const existing = Array.isArray(existingRaw) ? existingRaw : [];
    let next = existing;

    if (mode === 'delete') {
      const targetId = String(body.id || '').trim();
      if (!targetId) {
        return res.status(400).json({ error: 'Schedule id required' });
      }
      next = existing.filter((s) => s.id !== targetId);
    } else if (mode === 'toggle') {
      const targetId = String(body.id || '').trim();
      if (!targetId) {
        return res.status(400).json({ error: 'Schedule id required' });
      }
      const nextEnabled = Boolean(body.enabled);
      const nowMs = Date.now();
      next = existing.map((s) => (s.id === targetId
        ? {
            ...s,
            enabled: nextEnabled,
            lastRunAt: nextEnabled && s.mode === 'interval' ? nowMs : s.lastRunAt,
            updatedAt: nowMs
          }
        : s));
    } else if (mode === 'replace' && Array.isArray(body.schedules)) {
      next = body.schedules.map(sanitizeScheduleItem).filter(Boolean).slice(0, MAX_SCHEDULES);
    } else {
      const candidate = body.schedule || body;
      const cleaned = sanitizeScheduleItem({
        ...candidate,
        lastRunAt: candidate.mode === 'interval' && !candidate.lastRunAt ? Date.now() : candidate.lastRunAt
      });
      if (!cleaned) {
        return res.status(400).json({ error: 'Valid macroId and schedule settings required' });
      }
      next = [cleaned, ...existing.filter((s) => s.id !== cleaned.id)].slice(0, MAX_SCHEDULES);
    }

    await setJson(`schedules:${session.email}`, next, MACRO_TTL_SEC);

    const devices = (await getJson(`devices:${session.email}`)) || [];
    const targetDeviceId = cleanDeviceId(body.deviceId) || devices[0]?.deviceId || 'default';
    await pushQueue(
      `cmd:${session.email}:${targetDeviceId}`,
      { type: 'admin_schedules_sync', schedules: next, ts: Date.now() },
      90,
      120
    );

    return res.status(200).json({ ok: true, schedules: next });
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
  if (type === 'admin_run_cmd') {
    const cmd = String(body.command || '').trim();
    if (!cmd || cmd.length > 240 || /[\r\n\x00-\x1F]/.test(cmd)) {
      return res.status(400).json({ error: 'Command must be a single line (1-240 characters)' });
    }
  }
  if (type === 'admin_run_macro') {
    const rawList = Array.isArray(body.commands) ? body.commands : [];
    const cleanedList = rawList
      .map((c) => String(c || '').trim().replace(/\s+/g, ' '))
      .filter((c) => c.length > 0 && c.length <= 120 && !/[\r\n\x00-\x1F]/.test(c))
      .slice(0, MAX_CMDS_PER_MACRO);
    if (!cleanedList.length) {
      return res.status(400).json({ error: 'Macro requires 1-6 valid single-line commands' });
    }
    body.commands = cleanedList;
  }

  const normalizedRunCmd = type === 'admin_run_cmd' ? String(body.command || '').trim().toLowerCase() : '';
  const isSensitiveRunCmd = type === 'admin_run_cmd' && isSensitiveCmdString(normalizedRunCmd);
  const isSensitiveMacro = type === 'admin_run_macro' && body.commands.some((c) => isSensitiveCmdString(c));
  const isSensitive = SENSITIVE_COMMANDS.has(type) || isSensitiveRunCmd || isSensitiveMacro;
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
