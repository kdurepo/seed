import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, readFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { main } from '../src/index.js';
import { validateNetwork } from '../src/config.js';

test('validateNetwork accepts only public or private', () => {
  assert.equal(validateNetwork('public'), 'public');
  assert.throws(() => validateNetwork('mesh'), /unknown network/);
});

test('net command stores the chosen network and launches nothing', async () => {
  const home = await mkdtemp(join(tmpdir(), 'anything-'));
  let launched = false;
  const code = await main(['net', 'private'], { home, launch: async () => { launched = true; return 0; } });
  assert.equal(code, 0);
  assert.equal(launched, false);
  const saved = JSON.parse(await readFile(join(home, '.anything', 'config.json'), 'utf8'));
  assert.equal(saved.network, 'private');
});
