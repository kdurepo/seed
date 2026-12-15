// A real Chromium page that the agent can operate and the Jarvis screen can show.
// The page is streamed as JPEG frames inside an A2UI Image component. Clicks and typing
// from either the agent or the user are applied to the same page.
export class BrowserView {
  // launch: async () => browser (Playwright-compatible); push: (surface) => void
  constructor({ launch, push, width = 480, height = 320, frameMs = 500 }) {
    this.launch = launch;
    this.push = push;
    this.width = width;
    this.height = height;
    this.frameMs = frameMs;
    this.page = null;
    this.timer = null;
  }

  async open(url) {
    if (!this.page) {
      const browser = await this.launch();
      this.page = await browser.newPage({ viewport: { width: this.width, height: this.height } });
      this.browser = browser;
    }
    await this.page.goto(url, { waitUntil: 'domcontentloaded' });
    this.startStream();
    return this.page.url();
  }

  async frame() {
    const bytes = await this.page.screenshot({ type: 'jpeg', quality: 60 });
    return `data:image/jpeg;base64,${Buffer.from(bytes).toString('base64')}`;
  }

  startStream() {
    if (this.timer) return;
    this.timer = setInterval(async () => {
      if (!this.page) return;
      try {
        this.push({ type: 'surface', id: 'browser', children: [{ component: 'Image', src: await this.frame() }] });
      } catch {
        // the page may be navigating; the next tick retries
      }
    }, this.frameMs);
  }

  // Used by the agent (via snapshot refs or coordinates) and by the user's clicks on the frame.
  async click(x, y) {
    await this.page.mouse.click(x, y);
  }

  async type(text) {
    await this.page.keyboard.type(text);
  }

  async close() {
    clearInterval(this.timer);
    this.timer = null;
    if (this.browser) await this.browser.close();
    this.page = null;
    this.browser = null;
  }
}
