#!/usr/bin/env bash
set -euo pipefail
ARCH="$(uname -m)"
if command -v apt-get >/dev/null 2>&1; then
  sudo apt-get update
  sudo apt-get install -y qemu-utils qemu-system-common openssh-server netcat-openbsd curl
  if [ "$ARCH" = "x86_64" ]; then
    sudo apt-get install -y qemu-system-x86 ovmf
  else
    sudo apt-get install -y qemu-system-arm qemu-efi-aarch64
  fi
fi
mkdir -p "$HOME/MoonVM"/{VirtualDisks,ISO,Backups,Snapshots,logs,config}
[ -r /dev/kvm ] && [ -w /dev/kvm ] && echo "[OK] KVM available" || echo "[INFO] KVM unavailable; TCG fallback active"
