import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createJarvisServer } from '../src/jarvis/server.js';
import { surface } from '../src/jarvis/a2ui.js';

test('surfaces pushed by the agent stream to the terminal pane', async () => {
  const j = createJarvisServer({ port: 0 });
  const addr = await j.listen();
  j.push(surface('s', [{ component: 'Text', text: 'agent-sent' }]));
  const res = await fetch(`http://127.0.0.1:${addr.port}/events`);
  const reader = res.body.getReader();
  const { value } = await reader.read();
  assert.match(new TextDecoder().decode(value), /agent-sent/);
  await reader.cancel();
  await j.close();
});
