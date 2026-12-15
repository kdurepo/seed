// Browser automation through Playwright MCP. The agent drives pages via the accessibility
// snapshot (refs such as e5), so the user can watch a headed browser in the Jarvis panel.
export const PLAYWRIGHT_MCP = {
  type: 'local',
  command: ['npx', '@playwright/mcp@latest', '--headed'],
  timeout: 30000,
};

// Writes the MCP entry into OpenCode's project config, keeping any existing keys.
export function withBrowserMcp(config = {}) {
  const mcp = { ...(config.mcp ?? {}) };
  mcp.playwright = { ...PLAYWRIGHT_MCP };
  return { ...config, mcp };
}
