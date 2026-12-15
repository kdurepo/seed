import { createHmac, randomBytes, timingSafeEqual } from 'node:crypto';

const PREFIX = 'any1-';

const b64 = (buf) => Buffer.from(buf).toString('base64url');

// An invite carries only public facts. The issuer signs it with a secret that never leaves
// the issuing node, so a leaked code expires and can be used once.
export function createInvite({ networkId, peers, secret, ttlMs = 24 * 3600 * 1000, now = Date.now() }) {
  if (!Array.isArray(peers) || peers.length < 1 || peers.length > 3) {
    throw new Error('an invite needs 1 to 3 peer addresses');
  }
  const body = { n: networkId, p: peers, t: b64(randomBytes(12)), e: now + ttlMs };
  const payload = b64(JSON.stringify(body));
  return PREFIX + payload + '.' + sign(payload, secret);
}

function sign(payload, secret) {
  return createHmac('sha256', secret).update(payload).digest('base64url');
}

// `used` is the issuer's set of tokens already redeemed.
export function redeemInvite(code, { secret, used, now = Date.now() }) {
  if (!code.startsWith(PREFIX)) throw new Error('not an invite code');
  const [payload, sig] = code.slice(PREFIX.length).split('.');
  const expected = Buffer.from(sign(payload, secret));
  const given = Buffer.from(sig ?? '');
  if (expected.length !== given.length || !timingSafeEqual(expected, given)) {
    throw new Error('invite signature is not valid');
  }
  const body = JSON.parse(Buffer.from(payload, 'base64url').toString('utf8'));
  if (now > body.e) throw new Error('invite expired');
  if (used.has(body.t)) throw new Error('invite already used');
  used.add(body.t);
  return { networkId: body.n, peers: body.p };
}
