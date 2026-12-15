import { createNode, dial, gossipBus } from './node.js';

// Joins the P2P network described by the user's config. Without a channel key there is
// no channel to join, so the daemon runs locally only.
// config: { network, channel, channelKey (base64), networkKey (base64, private only), peers: [multiaddr] }
export async function connectP2P(config) {
  if (!config.channelKey) return null;
  const psk = config.network === 'private' && config.networkKey ? Buffer.from(config.networkKey, 'base64') : undefined;
  if (config.network === 'private' && !psk) throw new Error('private network needs a networkKey in the config');
  const node = await createNode({ psk });
  for (const addr of config.peers ?? []) await dial(node, addr).catch(() => {});
  return {
    settings: { bus: gossipBus(node), channelName: config.channel ?? 'general', key: Buffer.from(config.channelKey, 'base64'), self: node.peerId.toString().slice(-8) },
    stop: () => node.stop(),
  };
}
