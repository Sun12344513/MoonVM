# MoonVM — Your Virtual Computer, Everywhere.

Local-First automated virtual machine platform for **Android + Termux** (with optional self-hosted Linux/Docker & SSH troubleshooting support).

## Architecture
- **MoonVM Android App** (`app/`): Jetpack Compose Material 3 control plane — Welcome/Initialization checklist, Dashboard, Virtual Machines, Official OS Library (Linux + BYO Windows ISO), Remote Display (native RFB/VNC), Files (SAF/SFTP), Storage, ISO Images, Snapshots, Network, Automation Center, Diagnostics, Error Center, Logs, Settings, and secondary SSH Terminal.
- **MoonVM Local Automation Server** (`server/moonvm-server.mjs`): Zero-dependency Node.js REST + RFC 6455 WebSocket server running locally on `127.0.0.1:7788` inside Termux. Handles QEMU process lifecycle, QMP TCP control, QCOW2 creation, streaming HTTPS ISO downloads with SHA-256 verification, and persistent `~/MoonVM/config/state.json` — **no external SSH server required**.
- **Security**: Bearer API token stored in `~/MoonVM/config/server.token` on Termux and encrypted locally via Android Keystore (`SecretVault`) on Android. Never uploaded to Firestore. Full API docs: [`docs/LOCAL_API.md`](docs/LOCAL_API.md).

## Quick Start (Android + Termux Automation Server, Zero Root)
```bash
bash scripts/setup-termux-server.sh
```
This installs `nodejs-lts`, `curl`, and QEMU packages, copies `server/moonvm-server.mjs` to `~/MoonVM/server/`, starts the server on `http://127.0.0.1:7788`, and prints your Bearer token. Paste the token into **MoonVM Android → Initialize / Settings**.

Daily control:
- Start server: `bash scripts/start-termux.sh`
- Stop server safely (preserves running QEMU VMs): `bash scripts/stop-termux.sh`
- Optional automatic launch from Android app: add `allow-external-apps = true` to `~/.termux/termux.properties` and run `termux-reload-settings`.

## Optional Secondary Mode (Self-Hosted Debian 12+ / Ubuntu LTS / SSH)
```bash
bash scripts/install.sh
bash scripts/start.sh
bash scripts/status.sh
bash scripts/diagnostics.sh
```
Maintenance commands:
- Stop safely: `bash scripts/stop.sh` (or `--stop-vms` for graceful SIGTERM)
- Restart SSH host service: `bash scripts/restart.sh`
- Safe update (backs up configs, protects disks/ISOs/snapshots/SSH): `bash scripts/update.sh`
- Uninstall (preserves VM data by default): `bash scripts/uninstall.sh`
