#!/usr/bin/env node
import { createInterface } from 'node:readline/promises';
import { stdin, stdout, argv, exit } from 'node:process';
import { loadConfig, saveConfig, validateNetwork } from './config.js';
import { launchOpenCode } from './opencode.js';
import { initProject } from './opencode/init.js';
import { startDaemon } from './daemon.js';
import { Channel } from './chat/channel.js';
import { run as runPanel } from './tui/panel.js';
import { launchSplit } from './tui/split.js';
import { launchChromium } from './browser/launch.js';
import { connectP2P } from './net/connect.js';

export async function chooseNetwork(rl) {
  stdout.write('Choose your network\n  1) Public Network  - global P2P, token rewards\n  2) Private Network - invited members only\n');
  const answer = (await rl.question('> ')).trim();
  if (answer === '1' || answer === 'public') return 'public';
  if (answer === '2' || answer === 'private') return 'private';
  throw new Error('no network chosen');
}

export async function main(args = argv.slice(2), { home, launch = launchOpenCode, split = process.env.TMUX_DISABLE ? null : launchSplit } = {}) {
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

  if (command === 'panel') {
    await runPanel({ port: process.env.ANYTHING_PORT ?? 7077 });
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

  // The Jarvis screen runs beside OpenCode; labels come from the user's own config, not from code.
  const p2p = await connectP2P(config);
  const jarvis = await startDaemon({ port: config.port ?? 7077, strings: config.strings ?? {}, Channel, launchBrowser: launchChromium, p2p: p2p?.settings ?? null });
  const { port } = jarvis;
  const env = { ...process.env, ANYTHING_NETWORK: config.network, ANYTHING_PORT: String(port) };
  try {
    // Split the terminal: OpenCode left, Jarvis pane right. Without tmux, run OpenCode alone.
    if (split) {
      const self = `node ${JSON.stringify(argv[1])} panel`;
      return await split({ opencode: 'opencode', panel: self, env: { ANYTHING_PORT: String(port), ANYTHING_NETWORK: config.network } });
    }
    return await launch({ env });
  } finally {
    await jarvis.close();
    await p2p?.stop();
  }
}

const isMain = import.meta.url === `file://${argv[1]}`;
if (isMain) {
  main().then((code) => exit(Number(code) || 0)).catch((err) => {
    stdout.write(`anything: ${err.message}\n`);
    exit(1);
  });
}
