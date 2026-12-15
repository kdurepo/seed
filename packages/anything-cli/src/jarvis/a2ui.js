// Minimal A2UI-style surface messages: a surface is a tree of components the agent fills in.
const ALLOWED = new Set(['Text', 'Card', 'Row', 'Column', 'Button', 'ProgressRing', 'TaskGraph', 'Image']);

export function surface(id, children) {
  return { type: 'surface', id, children: children.map(validate) };
}

function validate(node) {
  if (!ALLOWED.has(node.component)) throw new Error(`component not in catalog: ${node.component}`);
  return { ...node, children: (node.children ?? []).map(validate) };
}

// A conversation turn: the agent answers with components, never raw HTML.
export function message(role, children) {
  if (!['user', 'assistant', 'peer'].includes(role)) throw new Error(`unknown role: ${role}`);
  return { type: 'message', role, children: children.map(validate) };
}
