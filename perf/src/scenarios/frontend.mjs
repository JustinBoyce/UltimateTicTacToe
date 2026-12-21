import { performance } from 'node:perf_hooks';
import { MetricsCollector } from '../stats.mjs';

function extractAssets(html, baseUrl) {
  const assets = [];
  const seen = new Set();

  const scriptRegex = /<script\b[^>]*\bsrc=["']([^"']+)["'][^>]*>/gi;
  let match;
  while ((match = scriptRegex.exec(html)) !== null) {
    const resolved = new URL(match[1], baseUrl).toString();
    if (!seen.has(resolved)) {
      seen.add(resolved);
      assets.push({ kind: 'js', url: resolved });
    }
  }

  const linkRegex = /<link\b[^>]*>/gi;
  while ((match = linkRegex.exec(html)) !== null) {
    const tag = match[0];
    if (!/\brel=["']stylesheet["']/i.test(tag)) continue;
    const hrefMatch = /\bhref=["']([^"']+)["']/i.exec(tag);
    if (!hrefMatch) continue;
    const resolved = new URL(hrefMatch[1], baseUrl).toString();
    if (!seen.has(resolved)) {
      seen.add(resolved);
      assets.push({ kind: 'css', url: resolved });
    }
  }

  return assets;
}

async function timedFetch(url, timeoutMs) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  const start = performance.now();
  try {
    const response = await fetch(url, {
      method: 'GET',
      cache: 'no-store',
      signal: controller.signal,
    });
    const ttfbMs = performance.now() - start;
    const text = await response.text();
    const totalMs = performance.now() - start;
    return {
      status: response.status,
      ok: response.ok,
      ttfbMs,
      totalMs,
      bytes: Buffer.byteLength(text, 'utf8'),
      text,
      cacheControl: response.headers.get('cache-control'),
      contentEncoding: response.headers.get('content-encoding'),
    };
  } finally {
    clearTimeout(timer);
  }
}

export async function runFrontendScenario(config) {
  const startedAt = performance.now();
  const collector = new MetricsCollector();
  const samples = config.profileConfig.frontendSamples;
  const extras = {
    webUrl: config.webUrl,
    assetsDiscovered: [],
    bundleSocketUrlDetected: null,
    bundleMatchesTargetSocket: null,
  };

  let latestHtml = null;

  for (let i = 0; i < samples; i += 1) {
    try {
      const res = await timedFetch(config.webUrl, config.timeoutMs);
      if (!res.ok) {
        collector.recordError(`frontend_html_${i + 1}`, new Error(`HTTP ${res.status}`));
        continue;
      }
      collector.record('frontend_html_ttfb_ms', res.ttfbMs);
      collector.record('frontend_html_total_ms', res.totalMs);
      collector.record('frontend_html_bytes', res.bytes);
      collector.increment('http_requests', 1);
      latestHtml = res.text;
    } catch (err) {
      collector.recordError(`frontend_html_${i + 1}`, err);
    }
  }

  if (latestHtml) {
    const assets = extractAssets(latestHtml, config.webUrl);
    extras.assetsDiscovered = assets.map((a) => `${a.kind}:${a.url}`);

    const targetHost = (() => {
      try {
        return new URL(config.socketUrl).host;
      } catch {
        return config.socketUrl;
      }
    })();

    for (const asset of assets) {
      for (let i = 0; i < samples; i += 1) {
        try {
          const res = await timedFetch(asset.url, config.timeoutMs);
          if (!res.ok) {
            collector.recordError(`asset_${asset.kind}_${i + 1}`, new Error(`HTTP ${res.status} for ${asset.url}`));
            continue;
          }
          collector.record(`frontend_${asset.kind}_total_ms`, res.totalMs);
          collector.record('frontend_asset_total_ms', res.totalMs);
          collector.record(`frontend_${asset.kind}_bytes`, res.bytes);
          collector.increment('http_requests', 1);

          if (asset.kind === 'js' && i === 0) {
            const urlMatches = res.text.match(/https?:\/\/[a-zA-Z0-9.-]+(?:up\.railway\.app|localhost:\d+)/g);
            if (urlMatches && urlMatches.length > 0) {
              extras.bundleSocketUrlDetected = [...new Set(urlMatches)];
              extras.bundleMatchesTargetSocket = extras.bundleSocketUrlDetected.some((u) =>
                u.includes(targetHost)
              );
            }
          }
        } catch (err) {
          collector.recordError(`asset_${asset.kind}_${i + 1}`, err);
        }
      }
    }
  }

  const summary = collector.summary();
  const durationMs = performance.now() - startedAt;
  return {
    name: 'frontend',
    status: summary.errorCount === 0 ? 'PASS' : 'WARN',
    durationMs,
    ...summary,
    extras,
  };
}
