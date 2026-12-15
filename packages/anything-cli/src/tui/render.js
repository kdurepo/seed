// Draws A2UI components as terminal text, so the Jarvis screen sits beside OpenCode in the
// same terminal. Output is plain lines with ANSI colour; width is the pane width in columns.
import { halfBlocks } from './image.js';

const C = { reset: '\x1b[0m', dim: '\x1b[2m', cyan: '\x1b[36m', green: '\x1b[32m', amber: '\x1b[33m', bold: '\x1b[1m' };
const strip = (s) => s.replace(/\x1b\[[0-9;]*m/g, '');
const pad = (s, w) => s + ' '.repeat(Math.max(0, w - [...strip(s)].length));

export function wrap(text, width) {
  const out = [];
  for (const para of String(text).split('\n')) {
    let line = '';
    for (const word of para.split(/\s+/).filter(Boolean)) {
      if ([...(line + ' ' + word).trim()].length > width && line) { out.push(line); line = word; }
      else line = (line + ' ' + word).trim();
    }
    out.push(line);
  }
  return out;
}

// `actions` collects buttons in order so a number key can trigger them.
export function renderNode(node, width, actions = []) {
  const kids = () => (node.children ?? []).flatMap((c) => renderNode(c, width, actions));
  switch (node.component) {
    case 'Text':
      return wrap(node.text ?? '', width);
    case 'Button': {
      actions.push(node);
      return [`${C.amber}[${actions.length}] ${node.text ?? ''}${C.reset}`];
    }
    case 'ProgressRing': {
      const cells = Math.max(4, Math.min(20, width - 8));
      const filled = Math.round((Number(node.value) || 0) / 100 * cells);
      return [`${C.green}${'█'.repeat(filled)}${C.dim}${'░'.repeat(cells - filled)}${C.reset} ${Math.round(Number(node.value) || 0)}%`];
    }
    case 'Image':
      try {
        return halfBlocks(node.src, width, node.rows ?? 12);
      } catch {
        return [`${C.dim}[image]${C.reset}`];
      }
    case 'Card': {
      const inner = Math.max(8, width - 4);
      const body = (node.children ?? []).flatMap((c) => renderNode(c, inner, actions));
      return [`${C.cyan}╭${'─'.repeat(inner + 2)}╮${C.reset}`, ...body.map((l) => `${C.cyan}│${C.reset} ${pad(l, inner)} ${C.cyan}│${C.reset}`), `${C.cyan}╰${'─'.repeat(inner + 2)}╯${C.reset}`];
    }
    case 'Row':
      return [(node.children ?? []).map((c) => renderNode(c, width, actions).join(' ')).join('  ')];
    default:
      return kids();
  }
}
