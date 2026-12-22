import { formatHelp, parseCliArgs } from './config.mjs';
import { launchBrowser } from './browser.mjs';
import { runPreflight } from './preflight.mjs';
import {
  captureScenarioScreenshots,
  formatCompactSummary,
  sanitizeReport,
  writeReportFiles,
} from './reporter.mjs';
import { runMultiUserPvpScenario } from './scenarios/multiUserPvp.mjs';
import { runReconnectScenario } from './scenarios/reconnect.mjs';
import { runAiModeScenario } from './scenarios/aiMode.mjs';
import { runConcurrentRoomsScenario } from './scenarios/concurrentRooms.mjs';
import { runAccountsScenario } from './scenarios/accounts.mjs';

const SCENARIO_RUNNERS = {
  'multi-user-pvp': runMultiUserPvpScenario,
  reconnect: runReconnectScenario,
  'ai-mode': runAiModeScenario,
  'concurrent-rooms': runConcurrentRoomsScenario,
  accounts: runAccountsScenario,
};

async function main() {
  let config;
  try {
    config = parseCliArgs();
  } catch (err) {
    console.error(`Argument error: ${err.message}`);
    console.error('Run with --help for usage.');
    process.exit(2);
  }

  if (config.help) {
    console.log(formatHelp());
    process.exit(0);
  }

  const startedAt = Date.now();
  const runTag = `e2e-${config.env}-${new Date().toISOString().replace(/[:.]/g, '-')}`;

  let preflight = null;
  if (!config.skipPreflight) {
    try {
      preflight = await runPreflight(config);
    } catch (err) {
      const errorReport = {
        env: config.env,
        webUrl: config.webUrl,
        socketUrl: config.socketUrl,
        overallStatus: 'FAIL',
        durationMs: Date.now() - startedAt,
        counts: { passed: 0, failed: 1, skipped: 0 },
        preflightError: err.message,
        results: [],
      };
      if (config.json) {
        console.log(JSON.stringify(errorReport));
      } else {
        console.error(`UTTT E2E [${config.env.toUpperCase()}] FAIL — ${err.message}`);
      }
      process.exit(1);
    }
  }

  let browser;
  let executablePath;
  const results = [];

  try {
    ({ browser, executablePath } = await launchBrowser({
      headed: config.headed,
      browserPath: config.browserPath,
    }));

    const onFailureCapture = (scenarioName, users) =>
      config.noReport
        ? Promise.resolve([])
        : captureScenarioScreenshots(scenarioName, users, config.reportDir, runTag);

    for (const scenarioName of config.scenarios) {
      const runner = SCENARIO_RUNNERS[scenarioName];
      const result = await runner(browser, { ...config, onFailureCapture });
      results.push(result);
    }
  } finally {
    if (browser) {
      await browser.close().catch(() => {});
    }
  }

  const counts = {
    passed: results.filter((r) => r.status === 'PASS').length,
    failed: results.filter((r) => r.status === 'FAIL').length,
    skipped: results.filter((r) => r.status === 'SKIP').length,
  };

  const report = {
    env: config.env,
    webUrl: config.webUrl,
    socketUrl: config.socketUrl,
    browserExecutable: executablePath,
    overallStatus: counts.failed === 0 ? 'PASS' : 'FAIL',
    durationMs: Date.now() - startedAt,
    counts,
    preflight,
    results,
  };

  let reportPaths = null;
  if (!config.noReport) {
    reportPaths = writeReportFiles(report, config.reportDir, runTag);
  }

  if (config.json) {
    console.log(JSON.stringify({ ...sanitizeReport(report), reportPath: reportPaths?.latestPath ?? null }));
  } else {
    console.log(formatCompactSummary(report, reportPaths));
  }

  process.exit(counts.failed === 0 ? 0 : 1);
}

main().catch((err) => {
  console.error(`Fatal E2E runner error: ${err instanceof Error ? err.stack : err}`);
  process.exit(1);
});
