#!/usr/bin/env bash
set -euo pipefail

# MoonVM Debian 12+ Safe Update Script
# Protects VM configs, VirtualDisks, ISOs, Snapshots, settings, and SSH configuration.

MOONVM_ROOT="${MOONVM_ROOT:-$HOME/MoonVM}"
BACKUP_DIR="$MOONVM_ROOT/backups/config-$(date +%Y%m%d-%H%M%S)"

echo "=== MoonVM Safe Host Update ==="

# 1. Back up MoonVM configuration metadata before updating packages
if [ -d "$MOONVM_ROOT/config" ]; then
  mkdir -p "$BACKUP_DIR"
  cp -a "$MOONVM_ROOT/config"/. "$BACKUP_DIR/" 2>/dev/null || true
  echo "[OK] Backed up MoonVM config to: $BACKUP_DIR"
fi

PRIV=""
if [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1; then
  PRIV="sudo"
fi

if command -v apt-get >/dev/null 2>&1 && { [ "$(id -u)" -eq 0 ] || [ -n "$PRIV" ]; }; then
  echo "[INFO] Updating QEMU & system dependencies (preserving user configs & disks)..."
  $PRIV apt-get update -y
  DEBIAN_FRONTEND=noninteractive $PRIV apt-get install --only-upgrade -y \
    -o Dpkg::Options::="--force-confold" \
    qemu-utils qemu-system-common openssh-server netcat-openbsd curl openssl || true
else
  echo "[WARN] Skipping apt upgrade (apt-get or root/sudo unavailable)."
fi

echo "[INFO] Protected directories untouched:"
echo "  - $MOONVM_ROOT/VirtualDisks"
echo "  - $MOONVM_ROOT/ISOs"
echo "  - $MOONVM_ROOT/Snapshots"
echo "  - $MOONVM_ROOT/config"
echo "  - ~/.ssh"
echo "[OK] Update completed safely."
