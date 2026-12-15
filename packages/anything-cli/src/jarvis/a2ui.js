// Minimal A2UI-style surface messages: a surface is a tree of components the agent fills in.
const ALLOWED = new Set(['Text', 'Card', 'Row', 'Column', 'Button', 'ProgressRing', 'TaskGraph', 'Image']);

export function surface(id, children) {
  return { type: 'surface', id, children: children.map(validate) };
}

function validate(node) {
  if (!ALLOWED.has(node.component)) throw new Error(`component not in catalog: ${node.component}`);
  return { ...node, children: (node.children ?? []).map(validate) };
}
