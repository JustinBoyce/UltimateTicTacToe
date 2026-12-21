import fs from 'node:fs';
import path from 'node:path';

export async function captureScenarioScreenshots(scenarioName, users, reportDir, runTag) {
  const saved = [];
  if (!reportDir || !Array.isArray(users) || users.length === 0) return saved;
  const shotDir = path.join(reportDir, `${runTag}-failures`);
  fs.mkdirSync(shotDir, { recursive: true });
  for (const user of users) {
    const filePath = path.join(shotDir, `${scenarioName}-${user.label}.png`);
    const out = await user.captureScreenshot(filePath);
    if (out) saved.push(out);
  }
  return saved;
}

export function sanitizeReport(report) {
  return {
    ...report,
    results: report.results.map(({ failedUsers: _ignored, ...rest }) => rest),
  };
}

export function writeReportFiles(report, reportDir, runTag) {
  fs.mkdirSync(reportDir, { recursive: true });
  const clean = sanitizeReport(report);
  const stampedPath = path.join(reportDir, `${runTag}.json`);
  const latestPath = path.join(reportDir, `latest-${report.env}.json`);
  const json = JSON.stringify(clean, null, 2);
  fs.writeFileSync(stampedPath, json, 'utf8');
  fs.writeFileSync(latestPath, json, 'utf8');
  return { stampedPath, latestPath };
}

/**
 * Compact, token-efficient stdout summary.
 * Only expands full error details & screenshot paths when a scenario fails.
 */
export function formatCompactSummary(report, reportPaths = null) {
  const lines = [];
  lines.push(
    `UTTT E2E [${report.env.toUpperCase()}] ${report.overallStatus} | ${report.counts.passed} passed, ${report.counts.failed} failed, ${report.counts.skipped} skipped | ${(report.durationMs / 1000).toFixed(1)}s`
  );
  lines.push(`Target: web=${report.webUrl} | socket=${report.socketUrl}`);
  if (report.preflight) {
    lines.push(
      `Preflight: web HTTP ${report.preflight.webStatus}, socket HTTP ${report.preflight.socketHandshakeStatus} (${report.preflight.durationMs}ms)`
    );
  }
  lines.push('');
  for (const r of report.results) {
    const secs = (r.durationMs / 1000).toFixed(1);
    const note = r.status === 'PASS' ? r.checks.join('; ') : r.error || r.checks.join('; ');
    lines.push(`- [${r.status}] ${r.name} (${r.users} users, ${secs}s): ${note}`);
    if (r.status === 'FAIL') {
      if (r.browserErrors?.length) {
        lines.push(`    browserErrors: ${r.browserErrors.slice(0, 5).join(' | ')}`);
      }
      if (r.screenshots?.length) {
        lines.push(`    screenshots: ${r.screenshots.join(', ')}`);
      }
    }
  }
  if (reportPaths) {
    lines.push('');
    lines.push(`Report: ${reportPaths.latestPath}`);
  }
  return lines.join('\n');
}
