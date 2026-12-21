import fs from 'node:fs/promises';
import path from 'node:path';

function fmtMs(value) {
  return value === null || value === undefined ? '-' : `${value.toFixed(1)} ms`;
}

function pad(str, len, alignRight = false) {
  const text = String(str);
  if (text.length >= len) return text;
  return alignRight ? ' '.repeat(len - text.length) + text : text + ' '.repeat(len - text.length);
}

export function renderConsoleReport(report) {
  const lines = [];
  lines.push('================================================================================');
  lines.push(`UTTT Deployed Performance Report — profile=${report.meta.profile} (${report.meta.timestamp})`);
  lines.push(`  Frontend : ${report.meta.webUrl}`);
  lines.push(`  Backend  : ${report.meta.socketUrl}`);
  lines.push(`  Origin   : ${report.meta.origin}`);
  lines.push(`  Duration : ${(report.meta.durationMs / 1000).toFixed(2)}s`);
  lines.push('================================================================================');

  for (const scenario of report.scenarios) {
    lines.push('');
    lines.push(`[${scenario.status}] ${scenario.name} (${(scenario.durationMs / 1000).toFixed(2)}s)`);
    if (scenario.note) {
      lines.push(`  Note: ${scenario.note}`);
    }

    const metricEntries = Object.entries(scenario.metrics || {});
    if (metricEntries.length > 0) {
      const header =
        `  ${pad('Metric', 34)} ${pad('N', 5, true)} ${pad('Min', 10, true)} ${pad('Avg', 10, true)} ` +
        `${pad('p50', 10, true)} ${pad('p95', 10, true)} ${pad('p99', 10, true)} ${pad('Max', 10, true)}`;
      lines.push(header);
      lines.push(`  ${'-'.repeat(header.length - 2)}`);
      for (const [metricName, stats] of metricEntries) {
        const isBytes = metricName.endsWith('_bytes');
        const fmt = (v) =>
          v === null || v === undefined
            ? '-'
            : isBytes
              ? `${Math.round(v)} B`
              : fmtMs(v);
        lines.push(
          `  ${pad(metricName, 34)} ${pad(stats.count, 5, true)} ${pad(fmt(stats.min), 10, true)} ` +
            `${pad(fmt(stats.avg), 10, true)} ${pad(fmt(stats.p50), 10, true)} ` +
            `${pad(fmt(stats.p95), 10, true)} ${pad(fmt(stats.p99), 10, true)} ${pad(fmt(stats.max), 10, true)}`
        );
      }
    }

    if (scenario.extras && Object.keys(scenario.extras).length > 0) {
      for (const [key, val] of Object.entries(scenario.extras)) {
        const rendered = typeof val === 'object' ? JSON.stringify(val) : String(val);
        lines.push(`  • ${key}: ${rendered}`);
      }
    }

    if (scenario.errors && scenario.errors.length > 0) {
      lines.push(`  Errors (${scenario.errorCount}):`);
      for (const err of scenario.errors.slice(0, 5)) {
        lines.push(`    - [${err.context}] ${err.message}`);
      }
    }
  }

  lines.push('');
  lines.push('SLO Threshold Evaluation');
  lines.push('--------------------------------------------------------------------------------');
  for (const check of report.slo.checks) {
    const unit = check.unit || 'ms';
    const actualText =
      check.actual === null || check.actual === undefined
        ? 'n/a'
        : unit === '%'
          ? `${(check.actual * 100).toFixed(2)}%`
          : `${check.actual.toFixed(1)} ${unit}`;
    const thresholdText =
      unit === '%' ? `${(check.threshold * 100).toFixed(2)}%` : `${check.threshold} ${unit}`;
    lines.push(
      `  [${pad(check.status, 4)}] ${pad(check.name, 36)} actual=${pad(actualText, 12, true)}  budget<=${thresholdText}`
    );
  }

  lines.push('================================================================================');
  lines.push(`OVERALL RESULT: ${report.slo.passed ? 'PASS' : 'FAIL'} (${report.slo.failedCount} SLO failure(s))`);
  lines.push('================================================================================');
  return lines.join('\n');
}

export function renderMarkdownReport(report) {
  const lines = [];
  lines.push(`# UTTT Deployed Performance Report`);
  lines.push('');
  lines.push(`- **Timestamp:** ${report.meta.timestamp}`);
  lines.push(`- **Profile:** \`${report.meta.profile}\``);
  lines.push(`- **Frontend:** ${report.meta.webUrl}`);
  lines.push(`- **Backend:** ${report.meta.socketUrl}`);
  lines.push(`- **Origin:** \`${report.meta.origin}\``);
  lines.push(`- **Total Duration:** ${(report.meta.durationMs / 1000).toFixed(2)}s`);
  lines.push(`- **Overall Result:** **${report.slo.passed ? 'PASS' : 'FAIL'}**`);
  lines.push('');

  lines.push('## SLO Evaluation');
  lines.push('');
  lines.push('| Status | Check | Actual | Budget |');
  lines.push('|--------|-------|-------:|-------:|');
  for (const check of report.slo.checks) {
    const unit = check.unit || 'ms';
    const actualText =
      check.actual === null || check.actual === undefined
        ? 'n/a'
        : unit === '%'
          ? `${(check.actual * 100).toFixed(2)}%`
          : `${check.actual.toFixed(1)} ${unit}`;
    const thresholdText =
      unit === '%' ? `${(check.threshold * 100).toFixed(2)}%` : `${check.threshold} ${unit}`;
    lines.push(`| ${check.status} | ${check.name} | ${actualText} | <= ${thresholdText} |`);
  }

  for (const scenario of report.scenarios) {
    lines.push('');
    lines.push(`## Scenario: \`${scenario.name}\` (${scenario.status})`);
    if (scenario.note) {
      lines.push('');
      lines.push(`> ${scenario.note}`);
    }
    const metricEntries = Object.entries(scenario.metrics || {});
    if (metricEntries.length > 0) {
      lines.push('');
      lines.push('| Metric | Count | Min | Avg | p50 | p95 | p99 | Max |');
      lines.push('|--------|------:|----:|----:|----:|----:|----:|----:|');
      for (const [name, s] of metricEntries) {
        const isBytes = name.endsWith('_bytes');
        const fmt = (v) =>
          v === null || v === undefined ? '-' : isBytes ? `${Math.round(v)} B` : `${v.toFixed(1)} ms`;
        lines.push(
          `| \`${name}\` | ${s.count} | ${fmt(s.min)} | ${fmt(s.avg)} | ${fmt(s.p50)} | ${fmt(s.p95)} | ${fmt(s.p99)} | ${fmt(s.max)} |`
        );
      }
    }
    if (scenario.extras && Object.keys(scenario.extras).length > 0) {
      lines.push('');
      for (const [k, v] of Object.entries(scenario.extras)) {
        lines.push(`- **${k}:** \`${typeof v === 'object' ? JSON.stringify(v) : v}\``);
      }
    }
  }

  return `${lines.join('\n')}\n`;
}

export async function writeReports(report, reportDir) {
  await fs.mkdir(reportDir, { recursive: true });
  const stamp = report.meta.timestamp.replace(/[:.]/g, '-');
  const baseName = `perf-${report.meta.profile}-${stamp}`;
  const jsonPath = path.join(reportDir, `${baseName}.json`);
  const mdPath = path.join(reportDir, `${baseName}.md`);
  const latestJsonPath = path.join(reportDir, 'latest.json');
  const latestMdPath = path.join(reportDir, 'latest.md');

  const jsonBody = JSON.stringify(report, null, 2);
  const mdBody = renderMarkdownReport(report);

  await Promise.all([
    fs.writeFile(jsonPath, jsonBody, 'utf8'),
    fs.writeFile(mdPath, mdBody, 'utf8'),
    fs.writeFile(latestJsonPath, jsonBody, 'utf8'),
    fs.writeFile(latestMdPath, mdBody, 'utf8'),
  ]);

  return { jsonPath, mdPath, latestJsonPath, latestMdPath };
}
