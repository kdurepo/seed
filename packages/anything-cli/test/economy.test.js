import { test } from 'node:test';
import assert from 'node:assert/strict';
import { Ledger, parseAmount, formatAmount, ONE } from '../src/economy/ledger.js';
import { verifyContribution, hashResult, splitReward } from '../src/economy/contribution.js';
import { runParallel, chunk } from '../src/compute/split.js';

test('amounts are exact BigInt and round-trip', () => {
  assert.equal(parseAmount('12'), 12n * ONE);
  assert.equal(parseAmount('0.1') + parseAmount('0.2'), parseAmount('0.3'));
  assert.equal(formatAmount(parseAmount('3.25')), '3.25');
  assert.throws(() => parseAmount('1.0000000000000000001'), /invalid/);
});

test('ledger pays a reward once and blocks overdrafts', () => {
  const l = new Ledger();
  l.reward('r1', 'a', 5n);
  assert.throws(() => l.reward('r1', 'a', 5n), /already paid/);
  assert.throws(() => l.transfer('a', 'b', 6n), /insufficient/);
  l.transfer('a', 'b', 2n);
  assert.equal(l.balance('a'), 3n);
  assert.equal(l.balance('b'), 2n);
});

test('contribution needs a verifier quorum and has a stable reward id', () => {
  const result = { rows: 3 };
  const good = hashResult(result);
  assert.equal(verifyContribution({ taskId: 't', worker: 'w', result, verifierHashes: [good, 'x'] }).ok, false);
  const a = verifyContribution({ taskId: 't', worker: 'w', result, verifierHashes: [good, good] });
  const b = verifyContribution({ taskId: 't', worker: 'w', result, verifierHashes: [good, good, 'x'] });
  assert.ok(a.ok);
  assert.equal(a.rewardId, b.rewardId);
});

test('reward split loses nothing', () => {
  const shares = splitReward(100n, [1, 1, 1]);
  assert.equal(shares.reduce((a, b) => a + b, 0n), 100n);
});

test('parallel run retries a failed chunk on another node', async () => {
  const ok = async (c) => c.length;
  const bad = async () => { throw new Error('down'); };
  assert.deepEqual(chunk([1, 2, 3, 4], 2), [[1, 3], [2, 4]]);
  assert.deepEqual(await runParallel([1, 2, 3, 4], [ok, bad]), [2, 2]);
});
