import { createCipheriv, createDecipheriv, randomBytes } from 'node:crypto';

// Messages are sealed with AES-256-GCM using a per-channel key shared out of band
// (distributed to members when they redeem an invite). The bus only sees ciphertext.
export function newChannelKey() {
  return randomBytes(32);
}

export function seal(key, text, author) {
  const iv = randomBytes(12);
  const cipher = createCipheriv('aes-256-gcm', key, iv);
  const data = Buffer.concat([cipher.update(JSON.stringify({ author, text }), 'utf8'), cipher.final()]);
  return { iv: iv.toString('base64'), data: data.toString('base64'), tag: cipher.getAuthTag().toString('base64') };
}

export function open(key, envelope) {
  const decipher = createDecipheriv('aes-256-gcm', key, Buffer.from(envelope.iv, 'base64'));
  decipher.setAuthTag(Buffer.from(envelope.tag, 'base64'));
  const plain = Buffer.concat([decipher.update(Buffer.from(envelope.data, 'base64')), decipher.final()]);
  return JSON.parse(plain.toString('utf8'));
}

// A transport-agnostic channel. `bus` is any pub/sub with publish(topic, msg) and
// subscribe(topic, fn); the libp2p GossipSub transport implements the same two calls.
export class Channel {
  constructor({ name, key, bus, self }) {
    this.name = name;
    this.key = key;
    this.bus = bus;
    this.self = self;
    this.log = [];
    bus.subscribe(name, (envelope) => {
      try {
        const m = open(key, envelope);
        this.log.push(m);
        this.onMessage?.(m);
      } catch {
        // wrong key or tampered envelope: dropped
      }
    });
  }

  send(text) {
    this.bus.publish(this.name, seal(this.key, text, this.self));
  }
}

export class LocalBus {
  constructor() {
    this.handlers = new Map();
  }
  subscribe(topic, fn) {
    this.handlers.set(topic, [...(this.handlers.get(topic) ?? []), fn]);
  }
  publish(topic, msg) {
    for (const fn of this.handlers.get(topic) ?? []) fn(msg);
  }
}
