import { createServer } from 'node:http';

// Local Jarvis screen server. The agent pushes A2UI messages; the browser renders them.
// Binds to loopback only; nothing is exposed to the network.
export function createJarvisServer({ port = 7077, host = '127.0.0.1' } = {}) {
  const clients = new Set();
  const messages = [];

  const server = createServer((req, res) => {
    if (req.url === '/events') {
      res.writeHead(200, { 'content-type': 'text/event-stream', 'cache-control': 'no-cache' });
      res.write(messages.map((m) => `data: ${JSON.stringify(m)}\n\n`).join(''));
      clients.add(res);
      req.on('close', () => clients.delete(res));
      return;
    }
    if (req.url === '/' || req.url === '/index.html') {
      res.writeHead(200, { 'content-type': 'text/html; charset=utf-8' });
      res.end('<!doctype html><meta charset="utf-8"><title>Anything</title><main id="jarvis"></main>');
      return;
    }
    res.writeHead(404).end();
  });

  return {
    server,
    push(message) {
      messages.push(message);
      const line = `data: ${JSON.stringify(message)}\n\n`;
      for (const res of clients) res.write(line);
    },
    listen() {
      return new Promise((resolve) => server.listen(port, host, () => resolve(server.address())));
    },
    close() {
      for (const res of clients) res.end();
      return new Promise((resolve) => server.close(resolve));
    },
  };
}
