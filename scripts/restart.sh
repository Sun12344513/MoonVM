#!/usr/bin/env bash
set -euo pipefail

# MoonVM Debian 12+ Restart Script (restarts host SSH without stopping running VMs)

echo "=== Restarting MoonVM Host SSH Service ==="

PRIV=""
if [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1; then
  PRIV="sudo"
fi

if [ -d /run/systemd/system ] && command -v systemctl >/dev/null 2>&1 && { [ "$(id -u)" -eq 0 ] || [ -n "$PRIV" ]; }; then
  $PRIV systemctl restart ssh || $PRIV systemctl restart sshd
elif command -v service >/dev/null 2>&1 && { [ "$(id -u)" -eq 0 ] || [ -n "$PRIV" ]; }; then
  $PRIV service ssh restart || $PRIV service sshd restart
else
  echo "[WARN] No supported service manager or root/sudo privilege found. Running start.sh fallback."
  bash "$(dirname "$0")/start.sh"
fi

echo "[OK] Restart completed. Running QEMU VMs were NOT stopped."
