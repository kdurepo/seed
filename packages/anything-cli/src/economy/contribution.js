import { createHash } from 'node:crypto';

// A contribution is proven when the independent verifiers recompute the same result hash.
// The reward id derives from (task, worker, result), so the same work cannot be paid twice.
export const hashResult = (result) => createHash('sha256').update(JSON.stringify(result)).digest('hex');

export function verifyContribution({ taskId, worker, result, verifierHashes, quorum = 2 }) {
  const expected = hashResult(result);
  const agree = verifierHashes.filter((h) => h === expected).length;
  if (agree < quorum) return { ok: false, reason: `only ${agree} of ${quorum} verifiers agree` };
  return { ok: true, rewardId: createHash('sha256').update(`${taskId}:${worker}:${expected}`).digest('hex') };
}

// Splits `total` units by integer weights; the remainder goes to the first worker so nothing is lost.
export function splitReward(total, weights) {
  const sum = weights.reduce((a, b) => a + BigInt(b), 0n);
  if (sum <= 0n) throw new Error('weights must be positive');
  const shares = weights.map((w) => (total * BigInt(w)) / sum);
  shares[0] += total - shares.reduce((a, b) => a + b, 0n);
  return shares;
}
