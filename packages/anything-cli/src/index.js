#!/usr/bin/env node
import { createInterface } from 'node:readline/promises';
import { stdin, stdout, argv, exit } from 'node:process';
import { loadConfig, saveConfig, validateNetwork } from './config.js';
import { launchOpenCode } from './opencode.js';
import { initProject } from './opencode/init.js';

export async function chooseNetwork(rl) {
  stdout.write('Choose your network\n  1) Public Network  - global P2P, token rewards\n  2) Private Network - invited members only\n');
  const answer = (await rl.question('> ')).trim();
  if (answer === '1' || answer === 'public') return 'public';
  if (answer === '2' || answer === 'private') return 'private';
  throw new Error('no network chosen');
}

export async function main(args = argv.slice(2), { home, launch = launchOpenCode } = {}) {
  const [command, value] = args;

  if (command === 'net' && value) {
    const config = (await loadConfig(home)) ?? {};
    config.network = validateNetwork(value);
    await saveConfig(config, home);
    stdout.write(`network set to ${config.network}\n`);
    return 0;
  }

  if (command === 'init') {
    stdout.write(`wrote ${await initProject(process.cwd())}\n`);
    return 0;
  }

  let config = await loadConfig(home);
  if (!config?.network) {
    const rl = createInterface({ input: stdin, output: stdout });
    try {
      config = { ...(config ?? {}), network: await chooseNetwork(rl) };
    } finally {
      rl.close();
    }
    await saveConfig(config, home);
  }

  stdout.write(`Anything: ${config.network} network. Starting OpenCode...\n`);
  return launch({ env: { ...process.env, ANYTHING_NETWORK: config.network } });
}

const isMain = import.meta.url === `file://${argv[1]}`;
if (isMain) {
  main().then((code) => exit(Number(code) || 0)).catch((err) => {
    stdout.write(`anything: ${err.message}\n`);
    exit(1);
  });
}
