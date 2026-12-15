// Starts Chromium through playwright-core. The browser binary comes from the user's machine
// (ANYTHING_CHROMIUM) or Playwright's own download; nothing is bundled here.
export async function launchChromium() {
  const { chromium } = await import('playwright-core');
  return chromium.launch({ executablePath: process.env.ANYTHING_CHROMIUM || undefined });
}
