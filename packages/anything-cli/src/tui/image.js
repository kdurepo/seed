import jpeg from 'jpeg-js';

// Draws a JPEG data URL as coloured half-block cells (two pixels per character), so a picture
// shows in any terminal, including inside tmux. `cols` is the pane width, `maxRows` the height.
export function halfBlocks(dataUrl, cols, maxRows) {
  const bytes = Buffer.from(dataUrl.slice(dataUrl.indexOf(',') + 1), 'base64');
  const { width, height, data } = jpeg.decode(bytes, { useTArray: true });
  const outW = Math.max(1, Math.min(cols, width));
  const outH = Math.max(2, Math.min(maxRows * 2, Math.round(height * outW / width)) & ~1);
  const px = (x, y) => {
    const sx = Math.min(width - 1, Math.floor(x * width / outW));
    const sy = Math.min(height - 1, Math.floor(y * height / outH));
    const i = (sy * width + sx) * 4;
    return [data[i], data[i + 1], data[i + 2]];
  };
  const lines = [];
  for (let y = 0; y < outH; y += 2) {
    let line = '';
    for (let x = 0; x < outW; x++) {
      const [tr, tg, tb] = px(x, y);
      const [br, bg, bb] = px(x, y + 1);
      line += `\x1b[38;2;${tr};${tg};${tb}m\x1b[48;2;${br};${bg};${bb}m▀`;
    }
    lines.push(line + '\x1b[0m');
  }
  return lines;
}
