import { test } from 'node:test';
import assert from 'node:assert/strict';
import { startDaemon } from '../src/daemon.js';
import { Channel, LocalBus, newChannelKey } from '../src/chat/channel.js';
import { createPanel } from '../src/tui/panel.js';

const post = (port, path, body) =>
  fetch(`http://127.0.0.1:${port}${path}`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) });

test('user chat goes to the channel and peer messages come back to the pane', async () => {
  const bus = new LocalBus();
  const key = newChannelKey();
  const d = await startDaemon({ port: 0, Channel, p2p: { bus, channelName: 'dev', key, self: 'me' } });
  const other = new Channel({ name: 'dev', key, bus, self: 'you' });
  await post(d.port, '/chat', { text: 'hi team' });
  assert.deepEqual(other.log, [{ author: 'me', text: 'hi team' }]);
  other.send('hello back');
  const res = await fetch(`http://127.0.0.1:${d.port}/events`);
  const text = new TextDecoder().decode((await res.body.getReader().read()).value);
  assert.match(text, /hi team/);
  assert.match(text, /you: hello back/);
  await d.close();
});

test('browser actions open a page and forward clicks through the daemon', async () => {
  const log = [];
  const page = {
    url: () => 'u', goto: async (u) => log.push(['goto', u]), screenshot: async () => Buffer.from([1]),
    mouse: { click: async (x, y) => log.push(['click', x, y]) }, keyboard: { type: async (t) => log.push(['type', t]) },
  };
  const d = await startDaemon({ port: 0, Channel, launchBrowser: async () => ({ newPage: async () => page, close: async () => log.push(['close']) }) });
  await post(d.port, '/action', { name: 'browser.open', url: 'https://example.test/' });
  await new Promise((r) => setTimeout(r, 100));
  await post(d.port, '/action', { name: 'browser.click', x: 3, y: 4 });
  await new Promise((r) => setTimeout(r, 100));
  await d.close();
  assert.deepEqual(log.filter((e) => e[0] !== 'close'), [['goto', 'https://example.test/'], ['click', 3, 4]]);
  assert.equal(log.at(-1)[0], 'close');
});

test('typing in the pane sends a chat line; digits press buttons otherwise', () => {
  const posted = [];
  const panel = createPanel({ out: { write() {}, columns: 40, rows: 20 }, post: (...a) => posted.push(a) });
  for (const k of ['\r', 'h', 'i', '\r']) panel.press(k);
  assert.deepEqual(posted, [['/chat', { text: 'hi' }]]);
});
