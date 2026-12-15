import { test } from 'node:test';
import assert from 'node:assert/strict';
import { withBrowserMcp, PLAYWRIGHT_MCP } from '../src/browser/mcp.js';

test('adds a headed Playwright MCP server and keeps existing keys', () => {
  const out = withBrowserMcp({ model: 'x', mcp: { other: { type: 'local', command: ['a'] } } });
  assert.equal(out.model, 'x');
  assert.equal(out.mcp.other.command[0], 'a');
  assert.deepEqual(out.mcp.playwright.command.slice(0, 2), ['npx', '@playwright/mcp@latest']);
  assert.ok(out.mcp.playwright.command.includes('--headed'));
  assert.equal(PLAYWRIGHT_MCP.type, 'local');
});
