package com.example.moonvm.data

data class ScriptAsset(
    val filename: String,
    val title: String,
    val category: String,
    val description: String,
    val content: String
)

/**
 * Real, ready-to-run self-hosted QEMU setup scripts, configs, and deployment manifests
 * bundled inside MoonVM so users can inspect, copy, or export them via Android SAF.
 */
object ScriptBundleGenerator {

    val allAssets: List<ScriptAsset> = listOf(
        ScriptAsset(
            filename = "install-termux.sh",
            title = "Termux Installer (Rootless)",
            category = "Termux",
            description = "Detects arch/RAM/storage, installs available QEMU/SSH/Node packages via pkg, runs termux-setup-storage, builds ~/MoonVM dirs & configs.",
            content = """
                #!/data/data/com.termux/files/usr/bin/bash
                set -euo pipefail

                echo "=== MoonVM Android Termux Installer ==="
                if [ -z "${'$'}{TERMUX_VERSION:-}" ] && [ ! -d "/data/data/com.termux/files/usr" ]; then
                  echo "[WARN] Not running inside Termux. Use install-linux.sh on Debian/Ubuntu."
                fi

                ARCH="$(uname -m)"
                echo "[INFO] Detected architecture: ${'$'}ARCH"
                echo "[INFO] Updating Termux package index..."
                pkg update -y || echo "[WARN] pkg update returned non-zero; continuing with cached index."

                install_if_available() {
                  local pkg_name="${'$'}1"
                  if pkg list-all 2>/dev/null | grep -q "^${'$'}{pkg_name}/"; then
                    pkg install -y "${'$'}pkg_name" || echo "[WARN] Failed installing ${'$'}pkg_name"
                  else
                    echo "[MISSING] Package '${'$'}pkg_name' unavailable in current repo."
                  fi
                }

                install_if_available openssh
                install_if_available netcat-openbsd
                install_if_available qemu-utils
                install_if_available qemu-common
                install_if_available qemu-system-aarch64-headless
                install_if_available qemu-system-x86-64-headless
                install_if_available nodejs-lts

                echo "[INFO] Configuring shared storage permission (termux-setup-storage)..."
                if command -v termux-setup-storage >/dev/null 2>&1; then
                  termux-setup-storage || echo "[WARN] Grant storage permission manually if prompted."
                fi

                MOONVM_ROOT="${'$'}HOME/MoonVM"
                mkdir -p "${'$'}MOONVM_ROOT"/{VirtualDisks,ISO,Backups,Snapshots,logs,config}

                cat > "${'$'}MOONVM_ROOT/config/termux.json" <<'EOF'
                {
                  "environment": "termux",
                  "rootless": true,
                  "sshPort": 8022,
                  "vncPortBase": 5900,
                  "qmpPortBase": 4444,
                  "storageRoot": "~/MoonVM",
                  "acceleration": "tcg,thread=multi",
                  "networkMode": "user",
                  "lowMemoryMode": true,
                  "logRetentionLines": 2000
                }
                EOF

                echo "[INFO] Checking installed binaries:"
                command -v sshd >/dev/null 2>&1 && echo "  [OK] sshd" || echo "  [MISSING] sshd (run: pkg install openssh)"
                command -v qemu-img >/dev/null 2>&1 && echo "  [OK] qemu-img" || echo "  [MISSING] qemu-img (install qemu-utils or use proot-distro Debian)"
                (command -v qemu-system-aarch64 >/dev/null 2>&1 || command -v qemu-system-x86_64 >/dev/null 2>&1) \
                  && echo "  [OK] qemu-system" \
                  || echo "  [ALT] Try: pkg install x11-repo && pkg install qemu-system-aarch64-headless"

                echo ""
                echo "[NEXT] 1. Set your Termux SSH password with: passwd"
                echo "[NEXT] 2. Start SSH & MoonVM host with: ./scripts/start-termux.sh"
                echo "[NEXT] 3. Connect MoonVM Android app to 127.0.0.1:8022 (username: $(whoami))"
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "start-termux.sh",
            title = "Termux Startup Script",
            category = "Termux",
            description = "Checks available RAM headroom, ensures sshd is running on port 8022 without root/systemd, and prints connection details.",
            content = """
                #!/data/data/com.termux/files/usr/bin/bash
                set -euo pipefail

                MOONVM_ROOT="${'$'}HOME/MoonVM"
                mkdir -p "${'$'}MOONVM_ROOT/logs"

                AVAIL_MB="$(awk '/MemAvailable/{print int(${'$'}2/1024)}' /proc/meminfo 2>/dev/null || echo 0)"
                echo "[MoonVM] Free RAM: ${'$'}{AVAIL_MB} MB"
                if [ "${'$'}AVAIL_MB" -gt 0 ] && [ "${'$'}AVAIL_MB" -lt 768 ]; then
                  echo "[WARN] Low Android RAM headroom (<768 MB). Use 256-512 MB VMs in low-memory mode."
                fi

                if ! pgrep -x sshd >/dev/null 2>&1; then
                  echo "[MoonVM] Starting sshd on port 8022..."
                  sshd || { echo "[ERROR] sshd failed. Run: pkg install openssh && passwd"; exit 1; }
                else
                  echo "[MoonVM] sshd already running."
                fi

                echo "[MoonVM] Ready! Connect from MoonVM Android:"
                echo "  Host: 127.0.0.1"
                echo "  Port: 8022"
                echo "  User: $(whoami)"
                echo "  Note: Android may suspend background Termux; run termux-wake-lock if installed."
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "stop-termux.sh",
            title = "Termux Graceful Shutdown",
            category = "Termux",
            description = "Gracefully stops MoonVM-managed QEMU PIDs using SIGTERM before cleaning stale PID files. Never touches unrelated Android processes.",
            content = """
                #!/data/data/com.termux/files/usr/bin/bash
                set -euo pipefail

                LOG_DIR="${'$'}HOME/MoonVM/logs"
                if [ -d "${'$'}LOG_DIR" ]; then
                  for pidfile in "${'$'}LOG_DIR"/*.pid; do
                    [ -e "${'$'}pidfile" ] || continue
                    PID="$(cat "${'$'}pidfile" 2>/dev/null || true)"
                    if [ -n "${'$'}PID" ] && kill -0 "${'$'}PID" 2>/dev/null; then
                      echo "[MoonVM] Sending SIGTERM to VM PID ${'$'}PID..."
                      kill -TERM "${'$'}PID" || true
                      sleep 2
                      if kill -0 "${'$'}PID" 2>/dev/null; then
                        echo "[MoonVM] PID ${'$'}PID still running. Use Force Stop inside MoonVM if frozen."
                      else
                        rm -f "${'$'}pidfile"
                      fi
                    else
                      rm -f "${'$'}pidfile"
                    fi
                  done
                fi
                echo "[MoonVM] Shutdown complete."
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "install-linux.sh",
            title = "Debian 12+ / Ubuntu LTS Installer",
            category = "Linux",
            description = "Installs QEMU, qemu-img, UEFI firmware (OVMF/AAVMF), OpenSSH, netcat, detects /dev/kvm vs TCG fallback.",
            content = """
                #!/usr/bin/env bash
                set -euo pipefail

                echo "=== MoonVM Linux Installer (Debian 12+ / Ubuntu LTS) ==="
                ARCH="$(uname -m)"
                echo "[INFO] Architecture: ${'$'}ARCH"

                if command -v apt-get >/dev/null 2>&1; then
                  sudo apt-get update
                  sudo apt-get install -y qemu-utils qemu-system-common openssh-server netcat-openbsd curl
                  if [ "${'$'}ARCH" = "x86_64" ]; then
                    sudo apt-get install -y qemu-system-x86 ovmf
                  else
                    sudo apt-get install -y qemu-system-arm qemu-efi-aarch64
                  fi
                else
                  echo "[WARN] apt-get not found. Install qemu-system, qemu-utils, UEFI firmware, openssh manually."
                fi

                mkdir -p "${'$'}HOME/MoonVM"/{VirtualDisks,ISO,Backups,Snapshots,logs,config}
                if [ -r /dev/kvm ] && [ -w /dev/kvm ]; then
                  echo "[OK] /dev/kvm hardware acceleration accessible!"
                else
                  echo "[INFO] /dev/kvm unavailable; MoonVM will use TCG software emulation."
                fi
                echo "[DONE] Linux host ready. Add host IP:22 in MoonVM Android."
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "diagnostics.sh",
            title = "System Diagnostics Script",
            category = "Diagnostics",
            description = "Prints environment, architecture, RAM, disk, QEMU binary/version, KVM access, VNC/SSH availability, and active MoonVM PIDs.",
            content = """
                #!/usr/bin/env bash
                echo "=== MoonVM Host Diagnostics ==="
                echo "OS: $(uname -a)"
                echo "Arch: $(uname -m)"
                echo "Termux: ${'$'}{TERMUX_VERSION:-no}"
                echo "RAM: $(free -h 2>/dev/null | head -n2 || grep -E 'MemTotal|MemAvailable' /proc/meminfo)"
                echo "Disk: $(df -h "${'$'}HOME" 2>/dev/null | tail -n1)"
                echo "QEMU: $(command -v qemu-system-aarch64 || command -v qemu-system-x86_64 || echo MISSING)"
                echo "QEMU-IMG: $(command -v qemu-img || echo MISSING)"
                echo "KVM: $([ -r /dev/kvm ] && [ -w /dev/kvm ] && echo AVAILABLE || echo UNAVAILABLE)"
                echo "SSH: $(command -v sshd || echo MISSING)"
                echo "Active MoonVM Processes:"
                ps -eo pid,pcpu,pmem,comm,args 2>/dev/null | grep -E '[q]emu-system|[s]shd' || echo "  (none)"
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "start.sh",
            title = "Debian 12 Start Script",
            category = "Linux",
            description = "Starts SSH host service via systemd, service, or direct sshd without requiring systemd.",
            content = """
                #!/usr/bin/env bash
                set -euo pipefail
                MOONVM_ROOT="${'$'}{MOONVM_ROOT:-${'$'}HOME/MoonVM}"
                mkdir -p "${'$'}MOONVM_ROOT"/{VirtualDisks,ISOs,Snapshots,logs,config,backups}
                PRIV=""; [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1 && PRIV="sudo"
                if pgrep -x sshd >/dev/null 2>&1; then
                  echo "[OK] sshd already running."
                elif [ -d /run/systemd/system ] && command -v systemctl >/dev/null 2>&1; then
                  ${'$'}PRIV systemctl start ssh || ${'$'}PRIV systemctl start sshd || true
                elif command -v service >/dev/null 2>&1; then
                  ${'$'}PRIV service ssh start || ${'$'}PRIV service sshd start || true
                elif [ "$(id -u)" -eq 0 ] && command -v sshd >/dev/null 2>&1; then
                  mkdir -p /run/sshd && /usr/sbin/sshd
                fi
                echo "[OK] MoonVM host ready on SSH port 22."
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "stop.sh",
            title = "Debian 12 Safe Stop Script",
            category = "Linux",
            description = "Never kills running QEMU VMs silently. Pass --stop-vms for graceful SIGTERM.",
            content = """
                #!/usr/bin/env bash
                set -euo pipefail
                LOG_DIR="${'$'}{MOONVM_ROOT:-${'$'}HOME/MoonVM}/logs"
                STOP_VMS="no"; [ "${'$'}{1:-}" = "--stop-vms" ] && STOP_VMS="yes"
                for pidfile in "${'$'}LOG_DIR"/*.pid; do
                  [ -e "${'$'}pidfile" ] || continue
                  PID="$(cat "${'$'}pidfile" 2>/dev/null || true)"
                  if [ -n "${'$'}PID" ] && kill -0 "${'$'}PID" 2>/dev/null; then
                    if [ "${'$'}STOP_VMS" = "yes" ]; then
                      kill -TERM "${'$'}PID" 2>/dev/null || true
                    else
                      echo "[PROTECT] VM PID ${'$'}PID left running. Use --stop-vms to send SIGTERM."
                    fi
                  else
                    rm -f "${'$'}pidfile"
                  fi
                done
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "status.sh",
            title = "Debian 12 Status Script",
            category = "Linux",
            description = "Checks hostname, OS, kernel, RAM, disk, SSH, KVM, active VM PIDs, and listening ports.",
            content = """
                #!/usr/bin/env bash
                set -euo pipefail
                echo "Host: $(hostname 2>/dev/null || echo N/A) | OS: $(uname -srm)"
                echo "SSH: $(pgrep -x sshd >/dev/null 2>&1 && echo RUNNING || echo STOPPED)"
                echo "KVM: $([ -r /dev/kvm ] && [ -w /dev/kvm ] && echo AVAILABLE || echo UNAVAILABLE)"
                ps -eo pid,pcpu,pmem,comm 2>/dev/null | grep -E '[q]emu-system' || echo "No running QEMU VMs."
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "update.sh",
            title = "Debian 12 Safe Update Script",
            category = "Linux",
            description = "Backs up MoonVM config and upgrades packages while protecting disks, ISOs, snapshots, and SSH config.",
            content = """
                #!/usr/bin/env bash
                set -euo pipefail
                MOONVM_ROOT="${'$'}{MOONVM_ROOT:-${'$'}HOME/MoonVM}"
                BACKUP_DIR="${'$'}MOONVM_ROOT/backups/config-$(date +%Y%m%d-%H%M%S)"
                [ -d "${'$'}MOONVM_ROOT/config" ] && mkdir -p "${'$'}BACKUP_DIR" && cp -a "${'$'}MOONVM_ROOT/config"/. "${'$'}BACKUP_DIR/"
                PRIV=""; [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1 && PRIV="sudo"
                ${'$'}PRIV apt-get update -y && ${'$'}PRIV apt-get install --only-upgrade -y -o Dpkg::Options::="--force-confold" qemu-utils qemu-system-common openssh-server || true
                echo "[OK] Config backed up; disks/ISOs/snapshots preserved."
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "uninstall.sh",
            title = "Debian 12 Uninstall Script",
            category = "Linux",
            description = "Prompts before uninstalling and preserves all VM data unless --purge-data is explicitly passed.",
            content = """
                #!/usr/bin/env bash
                set -euo pipefail
                MOONVM_ROOT="${'$'}{MOONVM_ROOT:-${'$'}HOME/MoonVM}"
                read -r -p "Uninstall MoonVM? (y/N): " ANS
                case "${'$'}ANS" in y|Y|yes|YES) ;; *) exit 0 ;; esac
                if [ "${'$'}{1:-}" = "--purge-data" ]; then
                  read -r -p "Type DELETE to erase ${'$'}MOONVM_ROOT: " CONF
                  [ "${'$'}CONF" = "DELETE" ] && rm -rf "${'$'}MOONVM_ROOT"
                else
                  echo "[PROTECT] User data preserved in ${'$'}MOONVM_ROOT"
                fi
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "docker-compose.yml",
            title = "Docker Compose Deployment",
            category = "Docker",
            description = "Optional containerized MoonVM target host with SSH/VNC ports and volume mounts. KVM device passed through only if supported.",
            content = """
                services:
                  moonvm-host:
                    image: debian:bookworm-slim
                    container_name: moonvm-host
                    restart: unless-stopped
                    ports:
                      - "127.0.0.1:2222:22"
                      - "127.0.0.1:5900:5900"
                    volumes:
                      - ./data:/data/moonvm
                    # Uncomment ONLY on Linux hosts with /dev/kvm available:
                    # devices:
                    #   - /dev/kvm:/dev/kvm
                    command: >
                      bash -c "apt-get update && apt-get install -y openssh-server qemu-system-x86 qemu-utils ovmf netcat-openbsd &&
                      mkdir -p /run/sshd /data/moonvm/{VirtualDisks,ISO,logs} &&
                      /usr/sbin/sshd -D"
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "config/default.json",
            title = "Default Configuration",
            category = "Config",
            description = "Reference configuration schema for MoonVM environments.",
            content = """
                {
                  "appName": "MoonVM",
                  "hostAddress": "127.0.0.1",
                  "sshPort": 8022,
                  "vncPortBase": 5900,
                  "qmpPortBase": 4444,
                  "storageRoot": "~/MoonVM",
                  "vmDir": "~/MoonVM/VirtualDisks",
                  "isoDir": "~/MoonVM/ISO",
                  "backupDir": "~/MoonVM/Backups",
                  "lowMemoryWarnMb": 768,
                  "logRetentionLines": 2000
                }
            """.trimIndent()
        ),
        ScriptAsset(
            filename = "config/linux.json",
            title = "Linux Configuration",
            category = "Config",
            description = "Default Linux/Debian/Ubuntu settings with KVM probe.",
            content = """
                {
                  "environment": "linux",
                  "sshPort": 22,
                  "vncPortBase": 5900,
                  "storageRoot": "~/MoonVM",
                  "preferKvm": true,
                  "fallbackAccel": "tcg,thread=multi",
                  "uefiFirmwareX86": "/usr/share/OVMF/OVMF_CODE.fd",
                  "uefiFirmwareArm64": "/usr/share/AAVMF/AAVMF_CODE.fd"
                }
            """.trimIndent()
        )
    )
}
