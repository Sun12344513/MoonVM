#!/usr/bin/env bash
set -euo pipefail

# MoonVM Debian 12+ / Ubuntu LTS Automated Installer
# Adapts automatically to root vs sudo vs non-root, systemd vs non-systemd, KVM vs TCG.

MOONVM_ROOT="${MOONVM_ROOT:-$HOME/MoonVM}"
LOG_DIR="$MOONVM_ROOT/logs"
CONFIG_DIR="$MOONVM_ROOT/config"

echo "=== MoonVM Automated Installer (Debian 12+ / Ubuntu LTS) ==="

OS_NAME="Unknown"
if [ -f /etc/os-release ]; then
  . /etc/os-release
  OS_NAME="${PRETTY_NAME:-${NAME:-Linux}}"
fi
ARCH="$(uname -m)"
KERNEL="$(uname -r)"
echo "[INFO] OS: $OS_NAME | Kernel: $KERNEL | Arch: $ARCH"

# Detect privilege runner without assuming sudo exists
PRIV=""
if [ "$(id -u)" -eq 0 ]; then
  echo "[INFO] Running as root."
elif command -v sudo >/dev/null 2>&1; then
  PRIV="sudo"
  echo "[INFO] Using sudo for package installation."
else
  echo "[WARN] Not root and 'sudo' not installed. Package installation may be skipped."
fi

# Detect systemd (do NOT assume it exists, e.g. containers/WSL/custom init)
HAS_SYSTEMD="no"
if [ -d /run/systemd/system ] && command -v systemctl >/dev/null 2>&1; then
  HAS_SYSTEMD="yes"
fi
echo "[INFO] systemd available: $HAS_SYSTEMD"

# Install required dependencies if apt-get is available and privileges allow
if command -v apt-get >/dev/null 2>&1; then
  if [ "$(id -u)" -eq 0 ] || [ -n "$PRIV" ]; then
    echo "[INFO] Updating apt package index..."
    $PRIV apt-get update -y
    BASE_PKGS=(qemu-utils qemu-system-common openssh-server netcat-openbsd curl openssl iproute2)
    if [ "$ARCH" = "x86_64" ] || [ "$ARCH" = "amd64" ]; then
      ARCH_PKGS=(qemu-system-x86 ovmf)
    elif [ "$ARCH" = "aarch64" ] || [ "$ARCH" = "arm64" ]; then
      ARCH_PKGS=(qemu-system-arm qemu-efi-aarch64)
    else
      ARCH_PKGS=(qemu-system-misc)
    fi
    echo "[INFO] Installing: ${BASE_PKGS[*]} ${ARCH_PKGS[*]}"
    DEBIAN_FRONTEND=noninteractive $PRIV apt-get install -y "${BASE_PKGS[@]}" "${ARCH_PKGS[@]}"
  else
    echo "[WARN] Skipping apt-get install (no root/sudo). Run manually as root:"
    echo "  apt-get update && apt-get install -y qemu-utils qemu-system-common qemu-system-x86 ovmf openssh-server netcat-openbsd curl openssl iproute2"
  fi
else
  echo "[WARN] apt-get not found. Please install QEMU, qemu-img, OVMF/AAVMF, openssh-server, nc, curl manually."
fi

# Initialize directories & preserve existing data
echo "[INFO] Initializing MoonVM directories under $MOONVM_ROOT..."
mkdir -p "$MOONVM_ROOT"/{VirtualDisks,ISOs,Snapshots,logs,config,backups}
chmod 750 "$MOONVM_ROOT" "$CONFIG_DIR" 2>/dev/null || true

# Write default host config only if missing (never overwrite existing config)
if [ ! -f "$CONFIG_DIR/host.json" ]; then
  cat > "$CONFIG_DIR/host.json" <<EOF
{
  "platform": "linux",
  "storageRoot": "$MOONVM_ROOT",
  "sshPort": 22,
  "vncPortBase": 5900,
  "qmpPortBase": 4444,
  "preferKvm": true,
  "fallbackAccel": "tcg,thread=multi"
}
EOF
  echo "[INFO] Created default config: $CONFIG_DIR/host.json"
else
  echo "[INFO] Preserving existing config: $CONFIG_DIR/host.json"
fi

# Verify KVM availability
if [ -r /dev/kvm ] && [ -w /dev/kvm ]; then
  echo "[OK] /dev/kvm hardware acceleration available."
else
  echo "[INFO] /dev/kvm unavailable; QEMU will automatically fall back to TCG software emulation."
fi

# Verify installed tools
echo "[INFO] Verifying installation:"
for bin in qemu-img sshd nc curl openssl ss; do
  if command -v "$bin" >/dev/null 2>&1; then
    echo "  [OK] $bin ($(command -v "$bin"))"
  else
    echo "  [MISSING] $bin"
  fi
done
if command -v qemu-system-x86_64 >/dev/null 2>&1; then
  echo "  [OK] qemu-system-x86_64 ($(qemu-system-x86_64 --version | head -n1))"
elif command -v qemu-system-aarch64 >/dev/null 2>&1; then
  echo "  [OK] qemu-system-aarch64 ($(qemu-system-aarch64 --version | head -n1))"
else
  echo "  [MISSING] qemu-system binary"
fi

echo ""
echo "[DONE] Next steps:"
echo "  1. Start SSH host service: bash scripts/start.sh"
echo "  2. Run full diagnostics:   bash scripts/diagnostics.sh"
echo "  3. Add this host IP:22 inside MoonVM Android app."
