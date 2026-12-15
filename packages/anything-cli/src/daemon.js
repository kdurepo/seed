import { createJarvisServer } from './jarvis/server.js';
import { message } from './jarvis/a2ui.js';
import { BrowserView } from './browser/view.js';

// The daemon joins the parts: the Jarvis endpoint for the terminal pane, an optional P2P chat
// channel, and an on-demand browser the agent or the user can operate.
// `p2p` is { bus, channelName, key, self } or null; `launchBrowser` returns a Playwright-style browser.
export async function startDaemon({ port = 7077, strings = {}, p2p = null, launchBrowser = null, Channel }) {
  const jarvis = createJarvisServer({ port, strings });
  const address = await jarvis.listen();
  let view = null;
  let channel = null;

  if (p2p) {
    channel = new Channel({ name: p2p.channelName, key: p2p.key, bus: p2p.bus, self: p2p.self });
    // Other members' messages appear in the pane as they arrive.
    channel.onMessage = (m) => jarvis.push(message('peer', [{ component: 'Text', text: `${m.author}: ${m.text}` }]));
  }

  jarvis.onUserMessage((text) => {
    jarvis.push(message('user', [{ component: 'Text', text }]));
    if (channel) channel.send(text);
  });

  jarvis.onAction(async (action) => {
    if (!launchBrowser) return;
    if (action.name === 'browser.open' && typeof action.url === 'string') {
      view ??= new BrowserView({ launch: launchBrowser, push: (s) => jarvis.push(s) });
      await view.open(action.url);
    } else if (action.name === 'browser.click' && view) {
      await view.click(action.x, action.y);
    } else if (action.name === 'browser.type' && view) {
      await view.type(String(action.text ?? ''));
    }
  });

  return {
    jarvis,
    port: address.port,
    async close() {
      await view?.close();
      await jarvis.close();
    },
  };
}
