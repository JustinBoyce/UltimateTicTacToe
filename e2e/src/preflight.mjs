async function fetchWithTimeout(url, options, timeoutMs) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Lightweight preflight verifying:
 * 1. Frontend HTML returns HTTP 200.
 * 2. Socket.IO Engine.IO handshake responds with sid & CORS header for target origin.
 */
export async function runPreflight(config) {
  const startedAt = Date.now();
  const timeoutMs = Math.min(config.timeoutMs, 12000);
  const details = {
    webStatus: null,
    socketHandshakeStatus: null,
    corsAllowOrigin: null,
  };

  // 1. Frontend check
  let webRes;
  try {
    webRes = await fetchWithTimeout(config.webUrl, { method: 'GET', cache: 'no-store' }, timeoutMs);
  } catch (err) {
    throw new Error(`Preflight failed: frontend unreachable at ${config.webUrl} (${err.message})`);
  }
  details.webStatus = webRes.status;
  if (!webRes.ok) {
    throw new Error(`Preflight failed: frontend ${config.webUrl} returned HTTP ${webRes.status}`);
  }

  // 2. Socket.IO handshake check
  const handshakeUrl = `${config.socketUrl.replace(/\/+$/, '')}/socket.io/?EIO=4&transport=polling`;
  let socketRes;
  try {
    socketRes = await fetchWithTimeout(
      handshakeUrl,
      {
        method: 'GET',
        cache: 'no-store',
        headers: config.origin ? { Origin: config.origin } : {},
      },
      timeoutMs
    );
  } catch (err) {
    throw new Error(
      `Preflight failed: Socket.IO backend unreachable at ${config.socketUrl} (${err.message})`
    );
  }
  details.socketHandshakeStatus = socketRes.status;
  details.corsAllowOrigin = socketRes.headers.get('access-control-allow-origin');
  const body = await socketRes.text();
  if (!socketRes.ok || !body.includes('"sid"')) {
    throw new Error(
      `Preflight failed: Socket.IO handshake at ${handshakeUrl} returned HTTP ${socketRes.status}`
    );
  }

  return {
    ok: true,
    durationMs: Date.now() - startedAt,
    ...details,
  };
}
