import { createLibp2p } from 'libp2p';
import { tcp } from '@libp2p/tcp';
import { noise } from '@chainsafe/libp2p-noise';
import { yamux } from '@chainsafe/libp2p-yamux';
import { identify } from '@libp2p/identify';
import { gossipsub } from '@chainsafe/libp2p-gossipsub';
import { preSharedKey } from '@libp2p/pnet';
import { multiaddr } from '@multiformats/multiaddr';

// pnet reads the swarm.key text format; we hand it a 32-byte key and wrap it here.
export const swarmKey = (key) =>
  new TextEncoder().encode(`/key/swarm/psk/1.0.0/\n/base16/\n${Buffer.from(key).toString('hex')}`);

const enc = new TextEncoder();
const dec = new TextDecoder();

// Builds a libp2p node. Private networks add a pre-shared key so only members can connect.
// `psk` is the 32-byte network key handed over when an invite is redeemed.
export async function createNode({ listen = '/ip4/127.0.0.1/tcp/0', psk } = {}) {
  const node = await createLibp2p({
    addresses: { listen: [listen] },
    transports: [tcp()],
    connectionEncrypters: [noise()],
    streamMuxers: [yamux()],
    connectionProtector: psk ? preSharedKey({ psk: swarmKey(psk) }) : undefined,
    services: {
      identify: identify(),
      pubsub: gossipsub({ allowPublishToZeroTopicPeers: true, emitSelf: false }),
    },
  });
  return node;
}

export const dial = (node, addr, ms = 5000) =>
  node.dial(multiaddr(addr), { signal: AbortSignal.timeout(ms) });

// Adapts GossipSub to the two-call bus that Channel expects.
export function gossipBus(node) {
  const handlers = new Map();
  node.services.pubsub.addEventListener('message', (evt) => {
    const { topic, data } = evt.detail;
    for (const fn of handlers.get(topic) ?? []) fn(JSON.parse(dec.decode(data)));
  });
  return {
    subscribe(topic, fn) {
      handlers.set(topic, [...(handlers.get(topic) ?? []), fn]);
      node.services.pubsub.subscribe(topic);
    },
    publish(topic, msg) {
      node.services.pubsub.publish(topic, enc.encode(JSON.stringify(msg))).catch(() => {});
    },
  };
}
