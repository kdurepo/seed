import { spawn } from 'node:child_process';

// OpenCode on the left, the Jarvis pane on the right, in one terminal window (tmux).
export function tmuxArgs({ session = 'anything', opencode, panel, ratio = 40, env = {} }) {
  const e = Object.entries(env).flatMap(([k, v]) => ['-e', `${k}=${v}`]);
  return [
    ['new-session', '-d', '-s', session, ...e, opencode],
    ['split-window', '-h', '-t', session, '-l', `${ratio}%`, ...e, panel],
    ['select-pane', '-t', `${session}:.0`],
    ['set-option', '-t', session, 'mouse', 'on'],
    ['attach-session', '-t', session],
  ];
}

const run = (args) => new Promise((resolve, reject) => {
  const c = spawn('tmux', args, { stdio: 'inherit' });
  c.on('error', reject);
  c.on('exit', (code) => resolve(code ?? 0));
});

export async function launchSplit(opts) {
  await run(['kill-session', '-t', opts.session ?? 'anything']).catch(() => {});
  let code = 0;
  for (const args of tmuxArgs(opts)) code = await run(args);
  return code;
}
