import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createJarvisServer } from '../src/jarvis/server.js';
import { message } from '../src/jarvis/a2ui.js';

const post = (port, path, body) =>
  fetch(`http://127.0.0.1:${port}${path}`, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) });

test('chat input and button actions reach the daemon; empty input is rejected', async () => {
  const j = createJarvisServer({ port: 0, strings: { placeholder: 'p' } });
  const { port } = await j.listen();
  const got = [];
  j.onUserMessage((t) => got.push(['chat', t]));
  j.onAction((a) => got.push(['action', a.name]));

  assert.equal((await post(port, '/chat', { text: 'hi' })).status, 204);
  assert.equal((await post(port, '/chat', { text: '  ' })).status, 400);
  assert.equal((await post(port, '/action', { name: 'browser.click', x: 1, y: 2 })).status, 204);
  assert.deepEqual(got, [['chat', 'hi'], ['action', 'browser.click']]);
  assert.deepEqual(await (await fetch(`http://127.0.0.1:${port}/strings`)).json(), { placeholder: 'p' });
  await j.close();
});

test('messages are validated against the component catalog', () => {
  assert.equal(message('assistant', [{ component: 'Card', children: [{ component: 'Text', text: 'x' }] }]).type, 'message');
  assert.throws(() => message('assistant', [{ component: 'Script' }]), /not in catalog/);
  assert.throws(() => message('system', []), /unknown role/);
});
