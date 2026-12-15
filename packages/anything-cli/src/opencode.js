import { spawn } from 'node:child_process';

// Launches the OpenCode TUI in the current terminal. Anything adds no UI of its own.
export function launchOpenCode({ cwd = process.cwd(), env = process.env } = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn('opencode', [cwd], { stdio: 'inherit', env, shell: process.platform === 'win32' });
    child.on('error', reject);
    child.on('exit', (code) => resolve(code ?? 0));
  });
}
