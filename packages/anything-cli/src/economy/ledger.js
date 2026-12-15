// Token ledger on BigInt base units (1 ANY = 10^18 units). No floats anywhere in money math.
export const DECIMALS = 18n;
export const ONE = 10n ** DECIMALS;

export function parseAmount(text) {
  const m = /^(\d+)(?:\.(\d{1,18}))?$/.exec(String(text));
  if (!m) throw new Error(`invalid amount: ${text}`);
  return BigInt(m[1]) * ONE + BigInt((m[2] ?? '').padEnd(18, '0') || '0');
}

export function formatAmount(units) {
  const whole = units / ONE;
  const frac = (units % ONE).toString().padStart(18, '0').replace(/0+$/, '');
  return frac ? `${whole}.${frac}` : `${whole}`;
}

// Append-only entries; a reward id can be paid once, so replaying a result never pays twice.
export class Ledger {
  constructor() {
    this.balances = new Map();
    this.entries = [];
    this.paid = new Set();
  }

  balance(account) {
    return this.balances.get(account) ?? 0n;
  }

  reward(rewardId, account, units) {
    if (typeof units !== 'bigint' || units <= 0n) throw new Error('reward must be a positive bigint');
    if (this.paid.has(rewardId)) throw new Error('reward already paid');
    this.paid.add(rewardId);
    this.balances.set(account, this.balance(account) + units);
    this.entries.push({ kind: 'reward', rewardId, account, units });
  }

  transfer(from, to, units) {
    if (typeof units !== 'bigint' || units <= 0n) throw new Error('transfer must be a positive bigint');
    if (this.balance(from) < units) throw new Error('insufficient balance');
    this.balances.set(from, this.balance(from) - units);
    this.balances.set(to, this.balance(to) + units);
    this.entries.push({ kind: 'transfer', from, to, units });
  }
}
