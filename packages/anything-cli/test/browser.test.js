import { test } from 'node:test';
import assert from 'node:assert/strict';
import { withBrowserMcp, PLAYWRIGHT_MCP, MINI_VIEWPORT } from '../src/browser/mcp.js';

test('adds a headed, mini-sized Playwright MCP server and keeps existing keys', () => {
  const out = withBrowserMcp({ model: 'x', mcp: { other: { type: 'local', command: ['a'] } } });
  assert.equal(out.model, 'x');
  assert.equal(out.mcp.other.command[0], 'a');
  const cmd = out.mcp.playwright.command;
  assert.deepEqual(cmd.slice(0, 2), ['npx', '@playwright/mcp@latest']);
  assert.ok(cmd.includes('--headed'));
  assert.ok(cmd.includes(`${MINI_VIEWPORT.width},${MINI_VIEWPORT.height}`));
  assert.equal(PLAYWRIGHT_MCP.type, 'local');
});
