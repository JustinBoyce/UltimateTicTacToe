import test from 'node:test';
import assert from 'node:assert/strict';
import {
  MetricsCollector,
  evaluateThresholds,
  percentile,
  summarizeSamples,
} from '../src/stats.mjs';
import { isProductionTarget, parseCliArgs } from '../src/config.mjs';

test('percentile interpolates accurately', () => {
  assert.equal(percentile([], 50), null);
  assert.equal(percentile([42], 95), 42);
  assert.equal(percentile([10, 20, 30, 40, 50], 50), 30);
  assert.equal(percentile([10, 20, 30, 40, 50], 95), 48);
  assert.equal(percentile([10, 20, 30, 40, 50], 100), 50);
});

test('summarizeSamples computes min/avg/p50/p95/p99/max and ignores NaN', () => {
  const s = summarizeSamples([50, 10, Number.NaN, 30, 20, 40]);
  assert.equal(s.count, 5);
  assert.equal(s.min, 10);
  assert.equal(s.avg, 30);
  assert.equal(s.p50, 30);
  assert.equal(s.p95, 48);
  assert.equal(s.max, 50);
});

test('MetricsCollector tracks series, counters, and errors', () => {
  const c = new MetricsCollector();
  c.record('latency_ms', 12.5);
  c.record('latency_ms', 27.5);
  c.increment('moves', 2);
  c.recordError('room_1', new Error('boom'));

  const summary = c.summary();
  assert.equal(summary.metrics.latency_ms.count, 2);
  assert.equal(summary.metrics.latency_ms.avg, 20);
  assert.equal(summary.counters.moves, 2);
  assert.equal(summary.errorCount, 1);
  assert.equal(summary.errors[0].message, 'boom');
});

test('evaluateThresholds marks PASS, FAIL, and SKIP properly', () => {
  const res = evaluateThresholds([
    { name: 'ok', actual: 100, threshold: 200 },
    { name: 'slow', actual: 250, threshold: 200 },
    { name: 'skipped', actual: null, threshold: 200 },
  ]);
  assert.equal(res.passed, false);
  assert.equal(res.failedCount, 1);
  assert.deepEqual(
    res.checks.map((c) => c.status),
    ['PASS', 'FAIL', 'SKIP']
  );
});

test('parseCliArgs parses profiles, overrides, and detects production targets', () => {
  const parsed = parseCliArgs(
    ['--profile', 'load', '--scenarios', 'frontend,pvp', '--rooms', '4', '--transport', 'websocket'],
    {}
  );
  assert.equal(parsed.profile, 'load');
  assert.deepEqual(parsed.scenarios, ['frontend', 'pvp']);
  assert.equal(parsed.profileConfig.pvpRooms, 4);
  assert.equal(parsed.transport, 'websocket');
  assert.equal(isProductionTarget(parsed.socketUrl), true);
  assert.equal(isProductionTarget('http://localhost:8085'), false);
});
