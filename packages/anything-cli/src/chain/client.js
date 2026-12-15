import { createPublicClient, createWalletClient, http, defineChain, parseAbi } from 'viem';
import { privateKeyToAccount } from 'viem/accounts';

export const ABI = parseAbi([
  'function reward(bytes32 rewardId, address worker, uint256 amount)',
  'function transfer(address to, uint256 amount) returns (bool)',
  'function balanceOf(address) view returns (uint256)',
  'function rewarded(bytes32) view returns (bool)',
]);

// The chain is a parameter: a SKALE chain (gas-free for users) for the testnet, or the
// project's own chain later. Nothing here is tied to one network.
export function chainOf({ id, name, rpcUrl }) {
  return defineChain({ id, name, nativeCurrency: { name: 'sFUEL', symbol: 'sFUEL', decimals: 18 }, rpcUrls: { default: { http: [rpcUrl] } } });
}

export function clients({ chain, privateKey }) {
  const transport = http(chain.rpcUrls.default.http[0]);
  return {
    pub: createPublicClient({ chain, transport }),
    wallet: privateKey ? createWalletClient({ chain, transport, account: privateKeyToAccount(privateKey) }) : null,
  };
}

// Amounts are bigint base units from the ledger; no number conversion on the way to the chain.
export async function payReward({ wallet, pub, token, rewardId, worker, units }) {
  if (typeof units !== 'bigint') throw new Error('units must be a bigint');
  const hash = await wallet.writeContract({ address: token, abi: ABI, functionName: 'reward', args: [`0x${rewardId}`, worker, units] });
  return pub.waitForTransactionReceipt({ hash });
}
