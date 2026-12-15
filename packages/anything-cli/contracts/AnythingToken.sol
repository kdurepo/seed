// SPDX-License-Identifier: MIT
pragma solidity >=0.8.24 <0.10.0;

// Reward token for verified contributions. A reward id (hash of task, worker and result)
// can be minted once, so replaying the same proof never pays twice.
contract AnythingToken {
    string public constant name = "Anything";
    string public constant symbol = "ANY";
    uint8 public constant decimals = 18;

    address public immutable verifier;
    uint256 public totalSupply;
    mapping(address => uint256) public balanceOf;
    mapping(bytes32 => bool) public rewarded;

    event Transfer(address indexed from, address indexed to, uint256 value);
    event Rewarded(bytes32 indexed rewardId, address indexed worker, uint256 amount);

    constructor(address verifier_) {
        verifier = verifier_;
    }

    function reward(bytes32 rewardId, address worker, uint256 amount) external {
        require(msg.sender == verifier, "only verifier");
        require(!rewarded[rewardId], "already rewarded");
        rewarded[rewardId] = true;
        totalSupply += amount;
        balanceOf[worker] += amount;
        emit Rewarded(rewardId, worker, amount);
        emit Transfer(address(0), worker, amount);
    }

    function transfer(address to, uint256 amount) external returns (bool) {
        require(balanceOf[msg.sender] >= amount, "insufficient balance");
        balanceOf[msg.sender] -= amount;
        balanceOf[to] += amount;
        emit Transfer(msg.sender, to, amount);
        return true;
    }
}
