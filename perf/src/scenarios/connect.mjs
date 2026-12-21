import { performance } from 'node:perf_hooks';
import { MetricsCollector } from '../stats.mjs';
import { UtttSocketClient } from '../socketClient.mjs';

export async function runConnectScenario(config) {
  const startedAt = performance.now();
  const collector = new MetricsCollector();
  const { connectConcurrency, connectIterations } = config.profileConfig;
  const transportsObserved = new Set();

  for (let wave = 0; wave < connectIterations; wave += 1) {
    const clients = Array.from({ length: connectConcurrency }, (_, idx) => {
      return new UtttSocketClient({
        socketUrl: config.socketUrl,
        origin: config.origin,
        transport: config.transport,
        timeoutMs: config.timeoutMs,
        label: `connect-w${wave + 1}-c${idx + 1}`,
      });
    });

    const results = await Promise.allSettled(
      clients.map(async (client) => {
        const res = await client.connect();
        collector.record('socket_connect_ms', res.connectLatencyMs);
        collector.increment('connections_succeeded', 1);
        if (res.transport) transportsObserved.add(res.transport);
      })
    );

    results.forEach((result, idx) => {
      if (result.status === 'rejected') {
        collector.recordError(`wave${wave + 1}_client${idx + 1}`, result.reason);
      }
    });

    // Brief hold so all sockets overlap simultaneously, then cleanly disconnect
    await new Promise((r) => setTimeout(r, 150));
    for (const client of clients) {
      client.disconnect();
    }
  }

  const summary = collector.summary();
  const durationMs = performance.now() - startedAt;
  return {
    name: 'connect',
    status: summary.errorCount === 0 ? 'PASS' : 'WARN',
    durationMs,
    ...summary,
    extras: {
      concurrencyPerWave: connectConcurrency,
      waves: connectIterations,
      transportsObserved: [...transportsObserved],
    },
  };
}
