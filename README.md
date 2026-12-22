# Phone Gate

An Android app that lets an AI coding agent debug your phone over MCP, **only while you have it switched on**, and **only over your Tailscale network**.

> **Status: early.** It works on a real Android 17 phone, but it is new and only lightly tested. Expect rough edges.

## How it works

The MCP server runs inside the app on the phone. No computer-side software is needed beyond an MCP client.

| Switch | What is running |
|---|---|
| **OFF** (default, and after every reboot) | No server, no open port, no debug connection |
| **ON** | The app connects to the phone's own wireless debugging and serves on its Tailscale address |

## Security model

- Binds only to the Tailscale address on the VPN interface. There is no fallback to other interfaces.
- Every request needs a secret token, and must come from a Tailscale address.
- Risky actions ask on the phone first. No answer within 45 seconds means no.
- The agent cannot approve its own requests. Touch and typing are blocked while a request is waiting, or while Phone Gate is on screen.
- Turning it on, and allowing everything for 15 minutes, need your fingerprint or PIN.
- It turns itself off when Tailscale drops, after a minute without the debug connection, or after 30 minutes without use.

An approved shell command has full adb-level power over the phone. Only connect agents you trust.

Taps are free while it is on, so an agent can press buttons inside your other apps.

## Tools

| Works right away | Asks you first |
|---|---|
| `screenshot`, `ui_dump`, `current_app`, `device_info`, `logcat`, `crash_log`, `list_apps`, `app_info`, `launch_app`, `tap`, `tap_text`, `swipe`, `type_text`, `key` | `shell`, `install_apk`, `uninstall_app`, `force_stop`, `clear_app_data`, `settings_put`, `read_file`, `write_file` |

The MCP server is written for this app and has no MCP library in it. It speaks both the `2026-07-28` version and the older ones that start with `initialize`.

## Setup

1. Install the APK from [Releases](../../releases) and follow the pairing steps in the app.
2. Under **Connect Claude Code**, share the command to your computer and run it there once.
3. Turn the switch on when you want to use it. If Claude Code is already open, use `/mcp` to reconnect.

## Requirements

- Android 11 or newer, with Developer options turned on. No root needed.
- Tailscale on the phone and the computer.
- The phone must be on Wi-Fi, because Android's wireless debugging needs it.

## Building

All builds run in GitHub Actions. Signed APKs are attached to [Releases](../../releases).

## License

Apache-2.0
