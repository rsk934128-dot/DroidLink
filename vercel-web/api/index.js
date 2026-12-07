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

module.exports = async function handler(req, res) {
  const route = resolveRoute(req);
  const fn = routes[route];
  if (!fn) {
    return res.status(404).json({ error: `Unknown API route: ${route}` });
  }
  try {
    return await fn(req, res);
  } catch (err) {
    return res.status(500).json({ error: err?.message || 'Internal server error' });
  }
};
