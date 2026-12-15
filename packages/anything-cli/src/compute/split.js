// Parallel sub-task dispatch: split work into chunks, run each on an assigned node, collect results.
export function chunk(items, parts) {
  const out = Array.from({ length: Math.min(parts, items.length) || 1 }, () => []);
  items.forEach((item, i) => out[i % out.length].push(item));
  return out;
}

// `nodes` are async functions (chunk) => result; a failed node's chunk is retried on the next node.
export async function runParallel(items, nodes) {
  const chunks = chunk(items, nodes.length);
  return Promise.all(chunks.map(async (c, i) => {
    for (let tries = 0; tries < nodes.length; tries++) {
      try {
        return await nodes[(i + tries) % nodes.length](c);
      } catch {
        // try the next node
      }
    }
    throw new Error('all nodes failed for a chunk');
  }));
}
