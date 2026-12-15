import { test } from 'node:test';
import assert from 'node:assert/strict';
import { randomBytes } from 'node:crypto';
import { createNode, dial, gossipBus } from '../src/net/node.js';
import { Channel, newChannelKey } from '../src/chat/channel.js';

const until = async (fn, ms = 8000) => {
  const end = Date.now() + ms;
  while (Date.now() < end) {
    if (fn()) return true;
    await new Promise((r) => setTimeout(r, 100));
  }
  return false;
};

async function pair(psk) {
  const a = await createNode({ psk });
  const b = await createNode({ psk });
  
  
  await dial(b, a.getMultiaddrs()[0].toString());
  return [a, b];
}

test('two nodes exchange an encrypted channel message over GossipSub', async () => {
  const [a, b] = await pair();
  const key = newChannelKey();
  const ca = new Channel({ name: 'development', key, bus: gossipBus(a), self: 'a' });
  const cb = new Channel({ name: 'development', key, bus: gossipBus(b), self: 'b' });
  await until(() => a.services.pubsub.getSubscribers('development').length > 0);
  ca.send('hello');
  assert.ok(await until(() => cb.log.length === 1));
  assert.deepEqual(cb.log[0], { author: 'a', text: 'hello' });
  await a.stop();
  await b.stop();
});

test('private network refuses a node without the shared key', async () => {
  const psk = randomBytes(32);
  const [a, b] = await pair(psk);
  const outsider = await createNode();
  await assert.rejects(dial(outsider, a.getMultiaddrs()[0].toString()));
  await Promise.all([a.stop(), b.stop(), outsider.stop()]);
});
