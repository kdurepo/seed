# Sensors (design only, not implemented)

Anything Sensors connects a watch or other sensor as an optional input. Nothing in the core
depends on it, so it can be added later without changing the network, chat or ledger.

- **Interface**: a sensor is a source of named readings `{ source, kind, value, unit, at }`.
- **Transports**: BLE for nearby devices, WebSocket for devices that can reach the daemon.
- **Boundary**: readings enter through one adapter in the daemon and appear to agents as an
  MCP tool (`sensors_read`). Raw readings stay on the user's node unless the user shares them.
- **Private network**: readings never leave the private network.
- **Consent**: each source is enabled per device by the user and can be revoked at any time.
