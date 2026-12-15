import { test } from 'node:test';
import assert from 'node:assert/strict';
import { renderNode, wrap } from '../src/tui/render.js';
import { createPanel } from '../src/tui/panel.js';
import { tmuxArgs } from '../src/tui/split.js';

const plain = (lines) => lines.join('\n').replace(/\x1b\[[0-9;]*m/g, '');

test('wrap breaks on words and keeps lines within width', () => {
  assert.ok(wrap('aaa bbb ccc ddd', 7).every((l) => [...l].length <= 7));
});

test('components render as terminal text with numbered buttons', () => {
  const actions = [];
  const out = plain(renderNode({ component: 'Card', children: [
    { component: 'Text', text: 'hello' },
    { component: 'Row', children: [{ component: 'ProgressRing', value: 50 }, { component: 'Button', text: 'go', action: 'a' }] },
  ] }, 30, actions));
  assert.match(out, /hello/);
  assert.match(out, /50%/);
  assert.match(out, /\[1\] go/);
  assert.equal(actions.length, 1);
});

test('panel keeps turns and surfaces and presses buttons by number', () => {
  const written = [];
  const posted = [];
  const panel = createPanel({ out: { write: (s) => written.push(s), columns: 40, rows: 20 }, post: (...a) => posted.push(a) });
  panel.receive({ type: 'message', role: 'assistant', children: [{ component: 'Button', text: 'ok', action: 'approve', id: 'b1' }] });
  panel.receive({ type: 'surface', id: 's', children: [{ component: 'Text', text: 'panel text' }] });
  assert.match(plain(written.slice(-1)), /panel text/);
  panel.press('1');
  assert.deepEqual(posted[0], ['/action', { name: 'approve', id: 'b1' }]);
});

test('tmux layout puts OpenCode left and the Jarvis pane right, then attaches', () => {
  const steps = tmuxArgs({ opencode: 'opencode', panel: 'anything panel', env: { ANYTHING_PORT: '7077' } });
  assert.equal(steps[0][0], 'new-session');
  assert.ok(steps[1].includes('-h'));
  assert.deepEqual(steps.at(-1).slice(0, 1), ['attach-session']);
});
