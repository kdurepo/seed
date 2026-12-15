import { test } from 'node:test';
import assert from 'node:assert/strict';
import { surface } from '../src/jarvis/a2ui.js';
import { createJarvisServer } from '../src/jarvis/server.js';

test('surface rejects components outside the catalog', () => {
  assert.throws(() => surface('s', [{ component: 'Iframe' }]), /not in catalog/);
  const s = surface('s', [{ component: 'Text', text: 'ok' }]);
  assert.equal(s.children[0].component, 'Text');
});

test('server serves the page and rejects unknown paths', async () => {
  const j = createJarvisServer({ port: 0 });
  const addr = await j.listen();
  const page = await fetch(`http://127.0.0.1:${addr.port}/`);
  assert.equal(page.status, 200);
  assert.match(await page.text(), /id="jarvis"/);
  const missing = await fetch(`http://127.0.0.1:${addr.port}/nope`);
  assert.equal(missing.status, 404);
  await j.close();
});
