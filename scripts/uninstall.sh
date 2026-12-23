#!/usr/bin/env bash
set -euo pipefail

# MoonVM Debian 12+ Uninstall Script
# Preserves all VM disks, ISOs, snapshots, and configs by default unless --purge-data is explicitly passed.

MOONVM_ROOT="${MOONVM_ROOT:-$HOME/MoonVM}"
PURGE_DATA="no"
ASSUME_YES="no"

for arg in "$@"; do
  case "$arg" in
    --purge-data) PURGE_DATA="yes" ;;
    --yes|-y) ASSUME_YES="yes" ;;
    --help|-h)
      echo "Usage: bash scripts/uninstall.sh [--purge-data] [--yes]"
      exit 0
      ;;
  esac
done

echo "=== MoonVM Uninstall ==="
echo "Target directory: $MOONVM_ROOT"

if [ "$ASSUME_YES" != "yes" ]; then
  read -r -p "Proceed with MoonVM uninstall? (y/N): " ANSWER
  case "$ANSWER" in
    y|Y|yes|YES) ;;
    *) echo "Cancelled."; exit 0 ;;
  esac
fi

# Stop any active MoonVM VM processes gracefully only after warning
bash "$(dirname "$0")/stop.sh" || true

if [ "$PURGE_DATA" = "yes" ]; then
  if [ "$ASSUME_YES" != "yes" ]; then
    read -r -p "DANGER: Delete ALL virtual disks, ISOs, snapshots, and configs in $MOONVM_ROOT? Type 'DELETE': " CONFIRM
    if [ "$CONFIRM" != "DELETE" ]; then
      echo "Data purge cancelled. Files preserved."
      exit 0
    fi
  fi
  rm -rf "$MOONVM_ROOT"
  echo "[OK] Removed $MOONVM_ROOT."
else
  echo "[PROTECT] All VM disks, ISOs, snapshots, and configs preserved in: $MOONVM_ROOT"
fi

echo "[INFO] System packages (qemu, openssh-server) were kept installed. Remove manually via apt-get if desired."
