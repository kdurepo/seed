// A conversation screen in the style of a chat assistant. The page ships no sentences:
// labels come from /strings (supplied by the daemon), and every reply is drawn from A2UI
// messages: { type: 'message', role, children } appends to the conversation and
// { type: 'surface', id, children } replaces a named side panel (for example the browser view).
export const PAGE_HTML = `<!doctype html>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Anything</title>
<style>
  :root { color-scheme: dark; --bg:#0b1220; --panel:#111a2e; --line:#23304d; --ink:#e6edf7; --info:#38bdf8; --attn:#f5b041; --ok:#34d399; }
  * { box-sizing: border-box; }
  p { margin: 0; }
  body { margin:0; height:100vh; display:grid; grid-template-columns: 1fr 360px; background:var(--bg); color:var(--ink); font:15px/1.55 system-ui, sans-serif; }
  #chat { display:flex; flex-direction:column; min-width:0; border-right:1px solid var(--line); }
  #log { flex:1; overflow:auto; padding:16px; display:flex; flex-direction:column; gap:12px; }
  .msg { max-width:80%; padding:10px 14px; border-radius:14px; background:var(--panel); border:1px solid var(--line); }
  .msg[data-role="user"] { align-self:flex-end; border-color:var(--info); }
  #form { display:flex; gap:8px; padding:12px; border-top:1px solid var(--line); }
  #input { flex:1; padding:10px 12px; border-radius:12px; border:1px solid var(--line); background:var(--panel); color:var(--ink); font:inherit; }
  button { border:1px solid var(--info); background:transparent; color:var(--info); border-radius:10px; padding:6px 12px; cursor:pointer; font:inherit; }
  [data-component="Card"] { border:1px solid var(--line); border-radius:12px; padding:10px; margin:6px 0; }
  [data-component="Row"] { display:flex; gap:8px; align-items:center; flex-wrap:wrap; }
  [data-component="Column"] { display:flex; flex-direction:column; gap:6px; }
  [data-component="Image"] { max-width:100%; border-radius:8px; cursor:crosshair; }
  [data-component="ProgressRing"] { width:48px; height:48px; border-radius:50%; background:conic-gradient(var(--ok) calc(var(--value) * 1%), var(--line) 0); }
  #side { display:flex; flex-direction:column; gap:12px; padding:12px; background:var(--panel); overflow:auto; }
  #side > section { border:1px solid var(--line); border-radius:12px; padding:8px; }
</style>
<div id="chat">
  <div id="log"></div>
  <form id="form"><input id="input" autocomplete="off"><button id="send"></button></form>
</div>
<aside id="side"></aside>
<script>
const $ = (id) => document.getElementById(id);
const act = (name, data) => fetch('/action', { method:'POST', headers:{'content-type':'application/json'}, body: JSON.stringify({ name, ...data }) });

const draw = (node) => {
  const tag = { Text:'p', Button:'button', Image:'img' }[node.component] ?? 'div';
  const el = document.createElement(tag);
  el.dataset.component = node.component;
  if (node.text != null) el.textContent = node.text;
  if (node.component === 'Image') {
    el.src = node.src;
    el.addEventListener('click', (e) => {
      const r = el.getBoundingClientRect();
      act('browser.click', { x: Math.round((e.clientX - r.left) * el.naturalWidth / r.width), y: Math.round((e.clientY - r.top) * el.naturalHeight / r.height) });
    });
  }
  if (node.component === 'Button') el.addEventListener('click', () => act(node.action ?? 'button', { id: node.id }));
  if (node.component === 'ProgressRing') el.style.setProperty('--value', node.value ?? 0);
  for (const child of node.children ?? []) el.append(draw(child));
  return el;
};

fetch('/strings').then((r) => r.json()).then((s) => {
  $('input').placeholder = s.placeholder ?? '';
  $('send').textContent = s.send ?? '';
});

$('form').addEventListener('submit', (e) => {
  e.preventDefault();
  const text = $('input').value.trim();
  if (!text) return;
  $('input').value = '';
  fetch('/chat', { method:'POST', headers:{'content-type':'application/json'}, body: JSON.stringify({ text }) });
});

const events = new EventSource('/events');
events.onmessage = (e) => {
  const m = JSON.parse(e.data);
  if (m.type === 'message') {
    const box = document.createElement('div');
    box.className = 'msg';
    box.dataset.role = m.role;
    for (const c of m.children ?? []) box.append(draw(c));
    $('log').append(box);
    $('log').scrollTop = $('log').scrollHeight;
  } else if (m.type === 'surface') {
    let panel = document.getElementById('panel-' + m.id);
    if (!panel) { panel = document.createElement('section'); panel.id = 'panel-' + m.id; $('side').append(panel); }
    panel.replaceChildren(...(m.children ?? []).map(draw));
  }
};
</script>`;
