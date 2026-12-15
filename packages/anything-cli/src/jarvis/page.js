// The Jarvis page holds no sentences of its own. It draws whatever surfaces the agent sends
// over the /events stream, using only the catalog components from a2ui.js.
export const PAGE_HTML = `<!doctype html>
<meta charset="utf-8">
<title>Anything</title>
<main id="jarvis"></main>
<script>
const root = document.getElementById('jarvis');
const render = (node) => {
  if (node.type === 'surface') {
    root.replaceChildren(...node.children.map(render));
    return document.createDocumentFragment();
  }
  const el = document.createElement(node.component === 'Text' ? 'p' : 'div');
  el.dataset.component = node.component;
  if (node.text != null) el.textContent = node.text;
  for (const child of node.children ?? []) el.append(render(child));
  return el;
};
const events = new EventSource('/events');
events.onmessage = (e) => render(JSON.parse(e.data));
</script>`;
