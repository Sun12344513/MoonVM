# MoonVM Local Automation Server API

The MoonVM Local Automation Server (`server/moonvm-server.mjs`) runs locally inside Android Termux (or Linux) using only Node.js built-in modules — zero external npm dependencies, zero SSH server requirement for core VM operations.

- **Bind address:** `http://127.0.0.1:7788` (loopback only)
- **WebSocket stream:** `ws://127.0.0.1:7788/ws?token=<TOKEN>`
- **State directory:** `~/MoonVM/` (`VirtualDisks/`, `ISOs/`, `Snapshots/`, `Backups/`, `logs/`, `config/state.json`, `config/server.token`)

## Authentication

All endpoints **except** `GET /api/health` require a valid 48-hex-character Bearer token stored in `~/MoonVM/config/server.token` (auto-generated on first boot and verified with `crypto.timingSafeEqual`).

```http
Authorization: Bearer <server.token>
```

For WebSocket `/ws`, pass `?token=<server.token>` in the query string (or the `Authorization: Bearer` header).

In the MoonVM Android app, the token is stored strictly on-device in Android Keystore (`SecretVault`) and is never uploaded to Firestore.

## REST Endpoints

### Health & System
| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/health` | Public | Returns `{ ok: true, server: "moonvm-automation", version: "2.0.0", tokenRequired: true }`. |
| `GET` | `/api/system` | Bearer | Returns host platform, Termux flag, arch, CPU cores/usage, RAM, disk, KVM flag, QEMU availability/version, VM counts, storage root, and dependency list. |
| `GET` | `/api/system/dependencies` | Bearer | Lists required/optional binaries (`qemu-img`, `qemu-system-aarch64`, `qemu-system-x86_64`, `curl`, etc.) and install status. |
| `POST` | `/api/system/dependencies` | Bearer | Starts async `pkg install -y` (Termux) or `apt-get install -y` (Linux) task. Returns `202 { taskId }`. |

### ISO Management
| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/isos` | Bearer | Lists downloaded ISO files in `~/MoonVM/ISOs/` with size and SHA-256 metadata. |
| `POST` | `/api/isos/download` | Bearer | Streams an HTTPS ISO download with `.part` staging, allowlist enforcement (unless `allowCustomHttps: true`), speed/ETA progress, and SHA-256 verification. Body: `{ url, filename, sha256?, allowCustomHttps? }`. Returns `202 { taskId, ... }`. |

### Virtual Machines
| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/vms` | Bearer | Syncs live PID states and returns `{ vms: [...] }`. |
| `POST` | `/api/vms/create` | Bearer | Creates QCOW2/raw disk via `qemu-img`, allocates unique VNC/QMP/SSH-forward ports, optionally starts QEMU (`autoStart`). Body: `{ name, osPreset?, architecture?, cpuCores?, ramMb?, diskGb?, diskFormat?, isoPath?, firmware?, headless?, autoStart? }`. Returns `201 { vm, taskId }`. |
| `POST` | `/api/vms/start` | Bearer | Spawns QEMU with duplicate-PID guard. Body: `{ id }`. |
| `POST` | `/api/vms/stop` | Bearer | Sends `SIGTERM` (or `SIGKILL` if `force: true`). Body: `{ id, force? }`. |
| `POST` | `/api/vms/pause` | Bearer | Sends QMP `stop`. Body: `{ id }`. |
| `POST` | `/api/vms/resume` | Bearer | Sends QMP `cont`. Body: `{ id }`. |
| `POST` | `/api/vms/restart` | Bearer | Sends QMP `system_reset`. Body: `{ id }`. |
| `POST` | `/api/vms/eject-iso` | Bearer | Detaches `isoPath` from VM metadata for post-install boot. Body: `{ id }`. |
| `POST` | `/api/vms/delete` | Bearer | Refuses (`409`) if VM PID is still alive. Optionally deletes disk file if `deleteDisk: true`. Body: `{ id, deleteDisk? }`. |
| `GET` | `/api/vms/:id/console` | Bearer | Returns `{ id, status, pid, vncHost, vncPort, vncDisplay, qmpPort, sshForwardPort }`. |
| `GET` | `/api/vms/:id/logs` | Bearer | Returns last 16 KB of the VM's QEMU stdout/stderr log file. |

### Storage, Snapshots, Network & Automation
| Method | Path | Auth | Description |
| --- | --- | --- | --- |
| `GET` | `/api/storage` | Bearer | Lists files under `VirtualDisks`, `ISOs`, `Snapshots`, `logs`, and `tmp` with `inUseBy` annotations. |
| `GET` | `/api/snapshots?vmId=...` | Bearer | Runs `qemu-img snapshot -l` on the VM disk image. |
| `POST` | `/api/snapshots` | Bearer | Creates/restores/deletes a QCOW2 snapshot. Body: `{ vmId, name, action: "create" | "restore" | "delete" }`. |
| `GET` | `/api/network` | Bearer | Returns local `os.networkInterfaces()` and allocated VM port mappings. |
| `GET` | `/api/automation` | Bearer | Lists background tasks (`tasks`) and recent activity entries (`activities`). |
| `POST` | `/api/automation/cancel` | Bearer | Cancels an active ISO download task. Body: `{ taskId }`. |

## WebSocket Events (`/ws`)

On connect, the server sends:
```json
{ "type": "welcome", "system": { "...": "..." } }
```

During operation, the server broadcasts JSON frames:
- `{ "type": "vm", "vm": { ... } }` — VM created or lifecycle status changed
- `{ "type": "task", "task": { id, type, title, status, progressPct, message, speedBps, etaSec, error, startedAt } }` — progress updates for dependency install, ISO download, or VM creation
- `{ "type": "log", "ts": "...", "level": "INFO|WARN|ERROR", "message": "..." }` — server and QEMU lifecycle log lines

## Termux Notes & Limits

- **No root / sudo / systemd / KVM assumed:** Runs purely in Termux user space (`TCG` software emulation on Android unless hardware virtualization is exposed).
- **Android background launch (`RUN_COMMAND`):** To let the Android app launch Termux bootstrap automatically, the user must install Termux (`com.termux`), grant `com.termux.permission.RUN_COMMAND`, add `allow-external-apps = true` to `~/.termux/termux.properties`, and run `termux-reload-settings`. Otherwise, MoonVM displays the one-line copyable command fallback honestly.
- **Stop behavior:** `scripts/stop-termux.sh` stops the Automation Server gracefully and warns about active QEMU VM PIDs without silently killing running guest operating systems.
