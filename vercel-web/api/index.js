const routes = {
  auth: require('./_routes/auth'),
  device: require('./_routes/device'),
  control: require('./_routes/control'),
  pair: require('./_routes/pair'),
  recordings: require('./_routes/recordings'),
  gdrive: require('./_routes/gdrive'),
  files: require('./_routes/files'),
  lookup: require('./_routes/lookup'),
  health: require('./_routes/health')
};

function resolveRoute(req) {
  const fromQuery = String(req.query?.route || '').trim().replace(/^\/+/, '');
  if (fromQuery) {
    return fromQuery.split('?')[0].split('/')[0].toLowerCase();
  }
  const urlPath = String(req.url || '').split('?')[0];
  const match = /^\/api\/([^/?]+)/i.exec(urlPath);
  return match ? match[1].toLowerCase() : 'health';
}

function mergeQueryParams(req) {
  const merged = { ...(req.query || {}) };
  const rawRoute = Array.isArray(merged.route) ? merged.route[0] : merged.route;
  if (typeof rawRoute === 'string' && rawRoute.includes('?')) {
    const embeddedQs = rawRoute.slice(rawRoute.indexOf('?') + 1);
    const sp = new URLSearchParams(embeddedQs);
    for (const [k, v] of sp.entries()) {
      if (merged[k] === undefined || merged[k] === '') {
        merged[k] = v;
      }
    }
  }
  const rawUrl = String(req.url || '');
  if (rawUrl.includes('?')) {
    try {
      const parsed = new URL(rawUrl, 'http://localhost');
      for (const [k, v] of parsed.searchParams.entries()) {
        if (merged[k] === undefined || merged[k] === '') {
          merged[k] = v;
        }
      }
    } catch {
      // Ignore malformed URLs
    }
  }
  req.query = merged;
}

module.exports = async function handler(req, res) {
  mergeQueryParams(req);
  const route = resolveRoute(req);
  const fn = routes[route];
  if (!fn) {
    return res.status(404).json({ error: `Unknown API route: ${route}` });
  }
  try {
    return await fn(req, res);
  } catch (err) {
    const status = Number(err?.statusCode) >= 400 && Number(err?.statusCode) < 600
      ? Number(err.statusCode)
      : 500;
    const payload = { error: err?.message || 'Internal server error' };
    if (err?.errorCode) {
      payload.errorCode = String(err.errorCode);
    }
    return res.status(status).json(payload);
  }
};
