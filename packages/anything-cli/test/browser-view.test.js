import { test } from 'node:test';
import assert from 'node:assert/strict';
import { BrowserView } from '../src/browser/view.js';
import { surface } from '../src/jarvis/a2ui.js';

function fakeBrowser(log) {
  const page = {
    url: () => 'https://example.test/',
    goto: async (url) => log.push(['goto', url]),
    screenshot: async () => Buffer.from([0xff, 0xd8, 0xff]),
    mouse: { click: async (x, y) => log.push(['click', x, y]) },
    keyboard: { type: async (t) => log.push(['type', t]) },
  };
  return {
    newPage: async () => page,
    close: async () => log.push(['close']),
  };
}

test('browser view opens, streams a frame, forwards clicks and typing, and closes', async () => {
  const log = [];
  const pushed = [];
  const view = new BrowserView({
    launch: async () => fakeBrowser(log),
    push: (s) => pushed.push(s),
    frameMs: 10,
  });
  assert.equal(await view.open('https://example.test/'), 'https://example.test/');
  await new Promise((r) => setTimeout(r, 40));
  await view.click(12, 34);
  await view.type('hi');
  await view.close();

  assert.ok(pushed.length >= 1);
  assert.match(pushed[0].children[0].src, /^data:image\/jpeg;base64,/);
  assert.deepEqual(log.find((e) => e[0] === 'click'), ['click', 12, 34]);
  assert.deepEqual(log.find((e) => e[0] === 'type'), ['type', 'hi']);
  assert.equal(log.at(-1)[0], 'close');
  assert.doesNotThrow(() => surface('browser', pushed[0].children));
});
