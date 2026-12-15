import { test } from 'node:test';
import assert from 'node:assert/strict';
import { connectP2P } from '../src/net/connect.js';

test('without a channel key the daemon stays local; a private network needs its key', async () => {
  assert.equal(await connectP2P({ network: 'public' }), null);
  await assert.rejects(connectP2P({ network: 'private', channelKey: Buffer.alloc(32).toString('base64') }), /networkKey/);
});

test('with a channel key it joins and can stop', async () => {
  const p = await connectP2P({ network: 'public', channelKey: Buffer.alloc(32, 1).toString('base64') });
  assert.equal(p.settings.channelName, 'general');
  await p.stop();
});
