import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtemp, readFile, writeFile, mkdir } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { initProject } from '../src/opencode/init.js';
import { createJarvisServer } from '../src/jarvis/server.js';
import { AnythingPlugin } from '../plugin/anything.js';

test('init writes plugin and MCP into the project only, keeping existing keys', async () => {
  const dir = await mkdtemp(join(tmpdir(), 'proj-'));
  await mkdir(join(dir, '.opencode'));
  await writeFile(join(dir, '.opencode', 'opencode.json'), JSON.stringify({ model: 'm' }));
  const file = await initProject(dir);
  const cfg = JSON.parse(await readFile(file, 'utf8'));
  assert.equal(cfg.model, 'm');
  assert.ok(cfg.mcp.playwright);
  assert.match(await readFile(join(dir, '.opencode', 'plugins', 'anything.js'), 'utf8'), /AnythingPlugin/);
});

test('plugin forwards session events to the daemon and ignores others', async () => {
  const j = createJarvisServer({ port: 0 });
  const addr = await j.listen();
  process.env.ANYTHING_PORT = String(addr.port);
  const hooks = await AnythingPlugin();
  await hooks.event({ event: { type: 'session.idle', properties: { id: 's1' } } });
  await hooks.event({ event: { type: 'file.edited', properties: {} } });
  await hooks['tool.execute.after']({ tool: 'bash' });
  assert.deepEqual(j.events.map((e) => e.type), ['session.idle', 'tool.execute.after']);
  await j.close();
  delete process.env.ANYTHING_PORT;
});
