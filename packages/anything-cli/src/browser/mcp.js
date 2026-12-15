// Browser automation through Playwright MCP. The agent drives pages via the accessibility
// snapshot (refs such as e5). The window is kept small so it sits beside the terminal.
export const MINI_VIEWPORT = { width: 480, height: 320 };

export const PLAYWRIGHT_MCP = {
  type: 'local',
  command: [
    'npx',
    '@playwright/mcp@latest',
    '--headed',
    '--viewport-size', `${MINI_VIEWPORT.width},${MINI_VIEWPORT.height}`,
  ],
  timeout: 30000,
};

// Writes the MCP entry into OpenCode's project config, keeping any existing keys.
export function withBrowserMcp(config = {}) {
  const mcp = { ...(config.mcp ?? {}) };
  mcp.playwright = { ...PLAYWRIGHT_MCP };
  return { ...config, mcp };
}
