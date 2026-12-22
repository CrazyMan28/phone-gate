# Phone Gate

Native Android app: an on-device MCP server that only runs while the owner has it switched on, reachable only over Tailscale.

## Rules
- **Builds run in GitHub Actions only.** Do not install or run an Android build locally.
- `main` is protected. Every change goes through a pull request with a green `build` check.
- **This repo is public.** Never commit IP addresses, device or tailnet names, tokens, or signing keys.
- Never bind a server to `0.0.0.0` or to a non-Tailscale interface.
- New MCP tools need approval by default. Only tools on the explicit allow list run without asking.

## Stack
Kotlin, Compose, Material 3, Hilt. Package `dev.kihi.phonegate`, `minSdk 30`, `compileSdk 37`.

`targetSdk` is deliberately 36: targeting 37 turns on local-network restrictions that can block the app's connection to the phone's own debug service.

## Release
Merging to `main` builds a signed APK and publishes a GitHub Release. Signing secrets live in the `release` environment, which only `main` can use.
