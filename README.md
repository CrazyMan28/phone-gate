# Phone Gate

An Android app that lets an AI coding agent debug your phone over MCP, **only while you have it switched on**, and **only over your Tailscale network**.

> **Status: early.** Milestone 1 checks that an app can reach the phone's own wireless debugging service on Android 17. The MCP tools are not built yet.

## How it works

The MCP server runs inside the app on the phone. No computer-side software is needed beyond an MCP client.

| Switch | What is running |
|---|---|
| **OFF** (default, and after every reboot) | No server, no open port, no debug connection |
| **ON** | The app connects to the phone's own wireless debugging and serves on its Tailscale address |

## Security model

- Binds only to the Tailscale address on the VPN interface. There is no fallback to other interfaces.
- Every request needs a secret token, and must come from a Tailscale address.
- Planned: risky actions ask on the phone first, and the agent cannot approve its own requests.

An approved shell command has full adb-level power over the phone. Only connect agents you trust.

## Requirements

- Android 11 or newer, with Developer options turned on. No root needed.
- Tailscale on the phone and the computer.
- The phone must be on Wi-Fi, because Android's wireless debugging needs it.

## Building

All builds run in GitHub Actions. Signed APKs are attached to [Releases](../../releases).

## License

Apache-2.0
