import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createInvite, redeemInvite } from '../src/net/invite.js';
import { Channel, LocalBus, newChannelKey, seal, open } from '../src/chat/channel.js';

const secret = 'issuer-secret';

test('invite redeems once, expires, and rejects tampering', () => {
  const used = new Set();
  const code = createInvite({ networkId: 'net1', peers: ['/ip4/10.0.0.2/tcp/4001'], secret, now: 1000, ttlMs: 500 });
  assert.deepEqual(redeemInvite(code, { secret, used, now: 1200 }), { networkId: 'net1', peers: ['/ip4/10.0.0.2/tcp/4001'] });
  assert.throws(() => redeemInvite(code, { secret, used, now: 1200 }), /already used/);
  const fresh = createInvite({ networkId: 'net1', peers: ['/ip4/10.0.0.2/tcp/4001'], secret, now: 1000, ttlMs: 500 });
  assert.throws(() => redeemInvite(fresh, { secret, used: new Set(), now: 2000 }), /expired/);
  assert.throws(() => redeemInvite(fresh.slice(0, -2) + 'xx', { secret, used: new Set(), now: 1100 }), /signature/);
  assert.throws(() => createInvite({ networkId: 'n', peers: [], secret }), /1 to 3/);
});

test('channel delivers sealed messages only to members with the key', () => {
  const bus = new LocalBus();
  const key = newChannelKey();
  const a = new Channel({ name: 'dev', key, bus, self: 'a' });
  const b = new Channel({ name: 'dev', key, bus, self: 'b' });
  const outsider = new Channel({ name: 'dev', key: newChannelKey(), bus, self: 'x' });
  a.send('hello');
  assert.deepEqual(b.log, [{ author: 'a', text: 'hello' }]);
  assert.deepEqual(outsider.log, []);
  assert.throws(() => open(newChannelKey(), seal(key, 't', 'a')));
});
