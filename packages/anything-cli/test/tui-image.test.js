import { test } from 'node:test';
import assert from 'node:assert/strict';
import jpeg from 'jpeg-js';
import { halfBlocks } from '../src/tui/image.js';
import { renderNode } from '../src/tui/render.js';

function solid(w, h, [r, g, b]) {
  const data = Buffer.alloc(w * h * 4);
  for (let i = 0; i < w * h; i++) data.set([r, g, b, 255], i * 4);
  return 'data:image/jpeg;base64,' + jpeg.encode({ data, width: w, height: h }, 90).data.toString('base64');
}

test('a JPEG becomes coloured half-block rows that fit the pane', () => {
  const lines = halfBlocks(solid(40, 20, [255, 0, 0]), 20, 6);
  assert.ok(lines.length <= 6 && lines.length >= 1);
  assert.match(lines[0], /\x1b\[38;2;\d+;\d+;\d+m/);
  assert.ok(lines[0].includes('▀'));
});

test('the Image component renders a picture, and falls back when the data is bad', () => {
  assert.ok(renderNode({ component: 'Image', src: solid(16, 16, [0, 255, 0]) }, 16)[0].includes('▀'));
  assert.match(renderNode({ component: 'Image', src: 'data:image/jpeg;base64,AAAA' }, 16)[0], /image/);
});
