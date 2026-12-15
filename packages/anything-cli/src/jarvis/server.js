import { createServer } from 'node:http';
import { PAGE_HTML } from './page.js';

// Local Jarvis screen server. The agent pushes A2UI surfaces; the browser renders them.
// Binds to loopback only; nothing is exposed to the network.
export function createJarvisServer({ port = 7077, host = '127.0.0.1', strings = {} } = {}) {
  const clients = new Set();
  const messages = [];
  const events = [];
  const listeners = new Set();
  const chatListeners = new Set();
  const actionListeners = new Set();

  const readJson = (req, res, handle) => {
    let body = '';
    req.on('data', (c) => { body += c; if (body.length > 65536) req.destroy(); });
    req.on('end', () => {
      try {
        handle(JSON.parse(body));
        res.writeHead(204).end();
      } catch {
        res.writeHead(400).end();
      }
    });
  };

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
      res.end(PAGE_HTML);
      return;
    }
    if (req.url === '/strings') {
      res.writeHead(200, { 'content-type': 'application/json' });
      res.end(JSON.stringify(strings));
      return;
    }
    if (req.method === 'POST' && req.url === '/chat') {
      return readJson(req, res, ({ text }) => {
        if (typeof text !== 'string' || !text.trim()) throw new Error('empty');
        for (const fn of chatListeners) fn(text);
      });
    }
    if (req.method === 'POST' && req.url === '/action') {
      return readJson(req, res, (action) => { for (const fn of actionListeners) fn(action); });
    }
    if (req.method === 'POST' && req.url === '/agent-event') {
      let body = '';
      req.on('data', (c) => { body += c; if (body.length > 65536) req.destroy(); });
      req.on('end', () => {
        try {
          events.push(JSON.parse(body));
          for (const fn of listeners) fn(events.at(-1));
          res.writeHead(204).end();
        } catch {
          res.writeHead(400).end();
        }
      });
      return;
    }
    res.writeHead(404).end();
  });

  return {
    server,
    events,
    onAgentEvent(fn) { listeners.add(fn); },
    onUserMessage(fn) { chatListeners.add(fn); },
    onAction(fn) { actionListeners.add(fn); },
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
      return new Promise((resolve) => { server.close(resolve); server.closeAllConnections(); });
    },
  };
}
