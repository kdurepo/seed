import { renderNode } from './render.js';

// The right-hand pane. It listens to the daemon, keeps the conversation and the named
// surfaces, and repaints. Number keys press the buttons shown in the pane.
export function createPanel({ out = process.stdout, width = () => out.columns ?? 40, post }) {
  const turns = [];
  const surfaces = new Map();
  let actions = [];
  let typing = null; // null: number keys press buttons; string: a line being typed

  function paint() {
    const w = Math.max(20, width() - 1);
    actions = [];
    const lines = [];
    for (const t of turns) {
      lines.push(...t.children.flatMap((c) => renderNode(c, w - 2, actions)).map((l) => (t.role === 'user' ? `\x1b[36m›\x1b[0m ${l}` : `  ${l}`)));
    }
    for (const s of surfaces.values()) lines.push(...s.children.flatMap((c) => renderNode(c, w, actions)));
    const prompt = typing === null ? '' : `\n\x1b[36m›\x1b[0m ${typing}\x1b[7m \x1b[0m`;
    out.write('\x1b[2J\x1b[H' + lines.slice(-(out.rows ?? 40) + 2).join('\n') + prompt);
  }

  return {
    receive(msg) {
      if (msg.type === 'message') turns.push(msg);
      else if (msg.type === 'surface') surfaces.set(msg.id, msg);
      paint();
    },
    // Enter starts a line, Enter sends it, Esc cancels. Outside a line, digits press buttons.
    press(key) {
      if (typing !== null) {
        if (key === '\r') { if (typing.trim()) post('/chat', { text: typing }); typing = null; }
        else if (key === '\x1b') typing = null;
        else if (key === '\x7f') typing = typing.slice(0, -1);
        else if (key >= ' ') typing += key;
        return paint();
      }
      if (key === '\r') { typing = ''; return paint(); }
      const button = actions[Number(key) - 1];
      if (button) post('/action', { name: button.action ?? 'button', id: button.id });
    },
    paint,
  };
}

// Connects to the daemon's /events stream (Server-Sent Events) and feeds the panel.
export async function run({ port, out = process.stdout, input = process.stdin }) {
  const base = `http://127.0.0.1:${port}`;
  const post = (path, body) => fetch(base + path, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) }).catch(() => {});
  const panel = createPanel({ out, post });
  out.on?.('resize', () => panel.paint());
  if (input.isTTY) {
    input.setRawMode(true);
    input.on('data', (k) => {
      if (k.toString() === '\x03') process.exit(0);
      panel.press(k.toString());
    });
  }
  const res = await fetch(base + '/events');
  const dec = new TextDecoder();
  let buf = '';
  for await (const chunk of res.body) {
    buf += dec.decode(chunk, { stream: true });
    let i;
    while ((i = buf.indexOf('\n\n')) >= 0) {
      const frame = buf.slice(0, i);
      buf = buf.slice(i + 2);
      if (frame.startsWith('data: ')) panel.receive(JSON.parse(frame.slice(6)));
    }
  }
}
