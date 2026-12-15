import { mkdir, readFile, writeFile, copyFile } from 'node:fs/promises';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { withBrowserMcp } from '../browser/mcp.js';

const pluginSource = join(dirname(fileURLToPath(import.meta.url)), '..', '..', 'plugin', 'anything.js');

// Writes project-level OpenCode config only; the user's global config is never touched.
export async function initProject(dir) {
  const target = join(dir, '.opencode');
  await mkdir(join(target, 'plugins'), { recursive: true });
  await copyFile(pluginSource, join(target, 'plugins', 'anything.js'));

  const file = join(target, 'opencode.json');
  let config = {};
  try {
    config = JSON.parse(await readFile(file, 'utf8'));
  } catch {
    // no config yet
  }
  await writeFile(file, JSON.stringify(withBrowserMcp(config), null, 2) + '\n');
  return file;
}
