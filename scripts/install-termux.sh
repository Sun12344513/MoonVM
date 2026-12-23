#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

echo "=== MoonVM Android Termux Installer ==="
ARCH="$(uname -m)"
echo "[INFO] Detected architecture: $ARCH"
pkg update -y || echo "[WARN] pkg update returned non-zero; continuing."

install_if_available() {
  local pkg_name="$1"
  if pkg list-all 2>/dev/null | grep -q "^${pkg_name}/"; then
    pkg install -y "$pkg_name" || echo "[WARN] Failed installing $pkg_name"
  else
    echo "[MISSING] Package '$pkg_name' unavailable in current repo."
  fi
}

install_if_available openssh
install_if_available netcat-openbsd
install_if_available qemu-utils
install_if_available qemu-common
install_if_available qemu-system-aarch64-headless
install_if_available qemu-system-x86-64-headless
install_if_available nodejs-lts

if command -v termux-setup-storage >/dev/null 2>&1; then
  termux-setup-storage || echo "[WARN] Grant storage permission manually if prompted."
fi

MOONVM_ROOT="$HOME/MoonVM"
mkdir -p "$MOONVM_ROOT"/{VirtualDisks,ISO,Backups,Snapshots,logs,config}
echo "[DONE] Start SSH with ./scripts/start-termux.sh and connect MoonVM Android to 127.0.0.1:8022 (user: $(whoami))."
