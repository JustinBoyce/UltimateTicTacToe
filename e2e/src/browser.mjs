import fs from 'node:fs';
import path from 'node:path';
import { chromium } from 'playwright-core';

const CANDIDATE_BROWSER_PATHS = [
  // Windows Chrome & Edge
  'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
  'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe',
  process.env.LOCALAPPDATA
    ? path.join(process.env.LOCALAPPDATA, 'Google\\Chrome\\Application\\chrome.exe')
    : null,
  'C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe',
  'C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe',
  // macOS Chrome & Edge
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
  '/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge',
  // Linux Chrome & Chromium
  '/usr/bin/google-chrome',
  '/usr/bin/chromium',
  '/usr/bin/chromium-browser',
].filter(Boolean);

export function resolveBrowserExecutable(explicitPath = null) {
  if (explicitPath) {
    if (!fs.existsSync(explicitPath)) {
      throw new Error(`Specified browser executable not found: ${explicitPath}`);
    }
    return explicitPath;
  }
  for (const candidate of CANDIDATE_BROWSER_PATHS) {
    if (fs.existsSync(candidate)) {
      return candidate;
    }
  }
  throw new Error(
    'No local Chromium/Chrome/Edge browser found. Pass --browser-path <path> or set E2E_BROWSER_PATH.'
  );
}

export async function launchBrowser({ headed = false, browserPath = null } = {}) {
  const executablePath = resolveBrowserExecutable(browserPath);
  const browser = await chromium.launch({
    executablePath,
    headless: !headed,
    args: [
      '--disable-gpu',
      '--no-first-run',
      '--no-default-browser-check',
      '--disable-background-timer-throttling',
      '--disable-backgrounding-occluded-windows',
      '--disable-renderer-backgrounding',
    ],
  });
  return { browser, executablePath };
}

/**
 * Creates an isolated browser user (separate context, sessionStorage, cookies, WebSocket).
 * Automatically captures uncaught page errors and unexpected console errors.
 */
export async function createUserSession(browser, { label, webUrl, timeoutMs = 15000 }) {
  const context = await browser.newContext({
    viewport: { width: 1280, height: 900 },
  });
  const page = await context.newPage();
  page.setDefaultTimeout(timeoutMs);

  const pageErrors = [];
  const consoleErrors = [];
  let allowSocketConsoleErrors = false;

  page.on('pageerror', (err) => {
    pageErrors.push(`[${label}] pageerror: ${err.message}`);
  });

  page.on('console', (msg) => {
    if (msg.type() !== 'error') return;
    const text = msg.text();
    if (allowSocketConsoleErrors && text.startsWith('Socket error:')) {
      return;
    }
    consoleErrors.push(`[${label}] console.error: ${text}`);
  });

  await page.goto(webUrl, { waitUntil: 'domcontentloaded', timeout: timeoutMs });
  await page.locator('.status-indicator.connected').waitFor({ state: 'visible', timeout: timeoutMs });
  // Brief realistic settle so Socket.IO finishes initial Engine.IO transport upgrade
  await page.waitForTimeout(300);

  return {
    label,
    context,
    page,
    setAllowSocketErrors(flag) {
      allowSocketConsoleErrors = Boolean(flag);
    },
    getErrors() {
      return [...pageErrors, ...consoleErrors];
    },
    async captureScreenshot(filePath) {
      try {
        await page.screenshot({ path: filePath, fullPage: true });
        return filePath;
      } catch {
        return null;
      }
    },
    async close() {
      try {
        await context.close();
      } catch {
        // Ignore teardown errors
      }
    },
  };
}
