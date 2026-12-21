export function percentile(sortedValues, p) {
  if (!sortedValues.length) return null;
  if (sortedValues.length === 1) return sortedValues[0];
  const clamped = Math.min(100, Math.max(0, p));
  const rank = (clamped / 100) * (sortedValues.length - 1);
  const lower = Math.floor(rank);
  const upper = Math.ceil(rank);
  if (lower === upper) return sortedValues[lower];
  const weight = rank - lower;
  return sortedValues[lower] + weight * (sortedValues[upper] - sortedValues[lower]);
}

export function round2(value) {
  if (value === null || value === undefined || Number.isNaN(value)) return null;
  return Math.round(value * 100) / 100;
}

export function summarizeSamples(samples) {
  const clean = samples.filter((v) => typeof v === 'number' && Number.isFinite(v));
  if (clean.length === 0) {
    return {
      count: 0,
      min: null,
      avg: null,
      p50: null,
      p95: null,
      p99: null,
      max: null,
    };
  }
  const sorted = [...clean].sort((a, b) => a - b);
  const sum = sorted.reduce((acc, v) => acc + v, 0);
  return {
    count: sorted.length,
    min: round2(sorted[0]),
    avg: round2(sum / sorted.length),
    p50: round2(percentile(sorted, 50)),
    p95: round2(percentile(sorted, 95)),
    p99: round2(percentile(sorted, 99)),
    max: round2(sorted[sorted.length - 1]),
  };
}

export class MetricsCollector {
  constructor() {
    this.series = new Map();
    this.counters = new Map();
    this.errors = [];
  }

  record(metricName, value) {
    if (typeof value !== 'number' || !Number.isFinite(value)) return;
    let bucket = this.series.get(metricName);
    if (!bucket) {
      bucket = [];
      this.series.set(metricName, bucket);
    }
    bucket.push(value);
  }

  increment(counterName, delta = 1) {
    this.counters.set(counterName, (this.counters.get(counterName) ?? 0) + delta);
  }

  recordError(context, err) {
    const message = err instanceof Error ? err.message : String(err);
    this.errors.push({ context, message });
    this.increment('errors', 1);
  }

  summary() {
    const metrics = {};
    for (const [name, values] of this.series.entries()) {
      metrics[name] = summarizeSamples(values);
    }
    const counters = Object.fromEntries(this.counters.entries());
    return {
      metrics,
      counters,
      errorCount: this.errors.length,
      errors: this.errors.slice(0, 25),
    };
  }
}

export function evaluateThresholds(checks) {
  const results = checks.map((check) => {
    if (check.actual === null || check.actual === undefined) {
      return {
        ...check,
        status: 'SKIP',
      };
    }
    const passed = check.actual <= check.threshold;
    return {
      ...check,
      status: passed ? 'PASS' : 'FAIL',
    };
  });

  const failed = results.filter((r) => r.status === 'FAIL');
  return {
    passed: failed.length === 0,
    failedCount: failed.length,
    checks: results,
  };
}
