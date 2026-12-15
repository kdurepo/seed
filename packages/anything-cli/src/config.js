import { mkdir, readFile, writeFile } from 'node:fs/promises';
import { homedir } from 'node:os';
import { join } from 'node:path';

export const NETWORKS = ['public', 'private'];

export function configPath(home = homedir()) {
  return join(home, '.anything', 'config.json');
}

export async function loadConfig(home) {
  try {
    return JSON.parse(await readFile(configPath(home), 'utf8'));
  } catch {
    return null;
  }
}

export async function saveConfig(config, home) {
  const file = configPath(home);
  await mkdir(join(file, '..'), { recursive: true });
  await writeFile(file, JSON.stringify(config, null, 2) + '\n', { mode: 0o600 });
  return file;
}

export function validateNetwork(value) {
  if (!NETWORKS.includes(value)) {
    throw new Error(`unknown network "${value}" (expected: ${NETWORKS.join(', ')})`);
  }
  return value;
}
