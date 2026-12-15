import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { chainOf, ABI, payReward } from '../src/chain/client.js';

const require = createRequire(import.meta.url);

test('the token contract compiles and exposes the functions the client calls', () => {
  const solc = require('solc');
  const source = readFileSync(new URL('../contracts/AnythingToken.sol', import.meta.url), 'utf8');
  const out = JSON.parse(solc.compile(JSON.stringify({
    language: 'Solidity',
    sources: { 'AnythingToken.sol': { content: source } },
    settings: { outputSelection: { '*': { '*': ['abi'] } } },
  })));
  assert.equal((out.errors ?? []).filter((e) => e.severity === 'error').length, 0);
  const names = out.contracts['AnythingToken.sol'].AnythingToken.abi.map((x) => x.name);
  for (const fn of ['reward', 'transfer', 'balanceOf', 'rewarded']) assert.ok(names.includes(fn), fn);
  assert.equal(ABI.filter((x) => x.type === 'function').length, 4);
});

test('chain definition takes its network from parameters and rewards need bigint units', async () => {
  const chain = chainOf({ id: 1234, name: 'test', rpcUrl: 'http://127.0.0.1:8545' });
  assert.equal(chain.id, 1234);
  await assert.rejects(payReward({ units: 5 }), /bigint/);
});
