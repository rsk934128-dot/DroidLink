const { getJson, requireUser } = require('../_lib/store');

function cleanIp(raw) {
  return String(raw || '').trim().replace(/[^0-9a-fA-F.:]/g, '').slice(0, 64);
}

function getClientIp(req) {
  const fwd = String(req.headers['x-forwarded-for'] || '').split(',')[0].trim();
  const realIp = String(req.headers['x-real-ip'] || '').trim();
  return cleanIp(fwd || realIp || '');
}

async function fetchIpWhoIs(ip) {
  const target = ip ? `https://ipwho.is/${encodeURIComponent(ip)}` : 'https://ipwho.is/';
  const resp = await fetch(target, { headers: { Accept: 'application/json' } });
  if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
  const data = await resp.json();
  if (!data.success) {
    throw new Error(data.message || 'IP lookup failed');
  }
  return {
    ip: data.ip || ip,
    success: true,
    country: data.country || '',
    countryCode: data.country_code || '',
    region: data.region || '',
    city: data.city || '',
    postal: data.postal || '',
    latitude: typeof data.latitude === 'number' ? data.latitude : null,
    longitude: typeof data.longitude === 'number' ? data.longitude : null,
    isp: data.connection?.isp || '',
    org: data.connection?.org || '',
    asn: data.connection?.asn ? `AS${data.connection.asn}` : '',
    timezone: data.timezone?.id || '',
    source: 'ipwho.is'
  };
}

async function fetchIpApiCo(ip) {
  const target = ip
    ? `https://ipapi.co/${encodeURIComponent(ip)}/json/`
    : 'https://ipapi.co/json/';
  const resp = await fetch(target, { headers: { Accept: 'application/json', 'User-Agent': 'DroidLink/1.0' } });
  if (!resp.ok) throw new Error(`HTTP ${resp.status}`);
  const data = await resp.json();
  if (data.error) throw new Error(data.reason || 'IP lookup failed');
  return {
    ip: data.ip || ip,
    success: true,
    country: data.country_name || '',
    countryCode: data.country_code || '',
    region: data.region || '',
    city: data.city || '',
    postal: data.postal || '',
    latitude: typeof data.latitude === 'number' ? data.latitude : null,
    longitude: typeof data.longitude === 'number' ? data.longitude : null,
    isp: data.org || '',
    org: data.org || '',
    asn: data.asn || '',
    timezone: data.timezone || '',
    source: 'ipapi.co'
  };
}

function decodeNumberPrefix(rawInput) {
  const trimmed = String(rawInput || '').trim();
  const digits = trimmed.replace(/\D/g, '');
  const bdLocal = digits.startsWith('8801') && digits.length >= 13
    ? '0' + digits.slice(3)
    : digits;

  if (digits.startsWith('880') || (digits.startsWith('01') && digits.length >= 3 && digits.length <= 11)) {
    const p3 = bdLocal.slice(0, 3);
    const carriers = {
      '017': 'Grameenphone (GP)',
      '013': 'Grameenphone (GP)',
      '018': 'Robi',
      '016': 'Airtel (Robi Axiata)',
      '019': 'Banglalink',
      '014': 'Banglalink',
      '015': 'Teletalk'
    };
    return {
      input: trimmed,
      normalized: digits.startsWith('880') ? `+${digits}` : (bdLocal.startsWith('01') ? `+88${bdLocal}` : trimmed),
      country: 'Bangladesh (+880)',
      carrier: carriers[p3] || 'Bangladesh Mobile / Telecom',
      networkNote: 'BTRC MCC 470 • Matches paired DroidLink devices and active SIM slots.'
    };
  }
  if (digits.startsWith('91')) {
    return { input: trimmed, normalized: `+${digits}`, country: 'India (+91)', carrier: 'India Mobile (MCC 404/405)', networkNote: 'Prefix match only' };
  }
  if (digits.startsWith('92')) {
    return { input: trimmed, normalized: `+${digits}`, country: 'Pakistan (+92)', carrier: 'Pakistan Telecom (MCC 410)', networkNote: 'Prefix match only' };
  }
  if (digits.startsWith('966')) {
    return { input: trimmed, normalized: `+${digits}`, country: 'Saudi Arabia (+966)', carrier: 'Saudi Telecom', networkNote: 'Prefix match only' };
  }
  if (digits.startsWith('971')) {
    return { input: trimmed, normalized: `+${digits}`, country: 'UAE (+971)', carrier: 'Etisalat / du', networkNote: 'Prefix match only' };
  }
  if (digits.startsWith('60')) {
    return { input: trimmed, normalized: `+${digits}`, country: 'Malaysia (+60)', carrier: 'Malaysia Mobile', networkNote: 'Prefix match only' };
  }
  if (digits.startsWith('65')) {
    return { input: trimmed, normalized: `+${digits}`, country: 'Singapore (+65)', carrier: 'Singapore Mobile', networkNote: 'Prefix match only' };
  }
  if (digits.startsWith('44')) {
    return { input: trimmed, normalized: `+${digits}`, country: 'United Kingdom (+44)', carrier: 'UK Mobile', networkNote: 'Prefix match only' };
  }
  if (digits.startsWith('1') && digits.length >= 10) {
    return { input: trimmed, normalized: `+${digits}`, country: 'USA / Canada (+1)', carrier: 'NANP Carrier', networkNote: 'Prefix match only' };
  }
  return {
    input: trimmed,
    normalized: trimmed,
    country: 'Unknown / Fleet Search',
    carrier: 'Search by +880/01... prefix, operator name, or IP',
    networkNote: 'Searches all paired DroidLink devices & SIM slots.'
  };
}

module.exports = async function handler(req, res) {
  const session = requireUser(req);
  if (!session) {
    return res.status(401).json({ error: 'Authentication required' });
  }

  const rawIp = String(req.query?.ip || '').trim();
  const rawNumber = String(req.query?.number || '').trim();
  const out = {};

  if (rawIp) {
    const targetIp = rawIp.toLowerCase() === 'self' ? getClientIp(req) : cleanIp(rawIp);
    try {
      out.ipResult = await fetchIpWhoIs(targetIp);
    } catch (_e1) {
      try {
        out.ipResult = await fetchIpApiCo(targetIp);
      } catch (e2) {
        out.ipResult = {
          ip: targetIp,
          success: false,
          error: e2?.message || 'Unable to resolve IP location'
        };
      }
    }
  }

  if (rawNumber) {
    const prefix = decodeNumberPrefix(rawNumber);
    const devices = (await getJson(`devices:${session.email}`)) || [];
    const digits = rawNumber.replace(/\D/g, '');
    const qLower = rawNumber.toLowerCase();
    const deviceMatches = [];

    for (const dev of devices) {
      const sims = Array.isArray(dev.simCards) ? dev.simCards : [];
      const matchedSims = sims.filter((s) => {
        const simDigits = String(s.phoneNumber || '').replace(/\D/g, '');
        const hay = `${s.carrierName || ''} ${s.displayName || ''} ${s.mcc || ''}${s.mnc || ''} ${s.countryIso || ''}`.toLowerCase();
        return (digits && simDigits && simDigits.includes(digits.slice(-8))) || hay.includes(qLower);
      });
      const devHay = `${dev.deviceName || ''} ${dev.deviceModel || ''} ${dev.publicIp || ''} ${dev.localIp || ''}`.toLowerCase();
      if (matchedSims.length > 0 || devHay.includes(qLower)) {
        deviceMatches.push({
          deviceId: dev.deviceId,
          deviceName: dev.deviceName,
          deviceModel: dev.deviceModel,
          publicIp: dev.publicIp || '',
          localIp: dev.localIp || '',
          gpsLat: dev.gpsLat ?? null,
          gpsLon: dev.gpsLon ?? null,
          ipLat: dev.ipLat ?? null,
          ipLon: dev.ipLon ?? null,
          simCards: matchedSims.length ? matchedSims : sims
        });
      }
    }

    out.simResult = {
      ...prefix,
      deviceMatches
    };
  }

  return res.status(200).json(out);
};
