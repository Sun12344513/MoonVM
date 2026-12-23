#!/usr/bin/env bash
set -euo pipefail

# MoonVM Debian 12+ Host Startup Script (does not require systemd)

MOONVM_ROOT="${MOONVM_ROOT:-$HOME/MoonVM}"
mkdir -p "$MOONVM_ROOT"/{VirtualDisks,ISOs,Snapshots,logs,config,backups}

echo "=== Starting MoonVM Host Services ==="

# Ensure SSH runtime dir exists for Debian/containers
if [ "$(id -u)" -eq 0 ] && [ ! -d /run/sshd ]; then
  mkdir -p /run/sshd
  chmod 0755 /run/sshd
fi

PRIV=""
if [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1; then
  PRIV="sudo"
fi

# Start SSH daemon via systemd, service, or direct binary
if pgrep -x sshd >/dev/null 2>&1; then
  echo "[OK] sshd is already running."
elif [ -d /run/systemd/system ] && command -v systemctl >/dev/null 2>&1 && { [ "$(id -u)" -eq 0 ] || [ -n "$PRIV" ]; }; then
  echo "[INFO] Starting ssh via systemctl..."
  $PRIV systemctl start ssh || $PRIV systemctl start sshd || true
elif command -v service >/dev/null 2>&1 && { [ "$(id -u)" -eq 0 ] || [ -n "$PRIV" ]; }; then
  echo "[INFO] Starting ssh via service..."
  $PRIV service ssh start || $PRIV service sshd start || true
elif command -v sshd >/dev/null 2>&1 && [ "$(id -u)" -eq 0 ]; then
  echo "[INFO] Starting sshd directly..."
  /usr/sbin/sshd
else
  echo "[WARN] sshd is not running and cannot be started without root/sudo."
fi

AVAIL_MB="$(awk '/MemAvailable/{print int($2/1024)}' /proc/meminfo 2>/dev/null || echo 0)"
echo "[INFO] Available RAM: ${AVAIL_MB} MB"
echo "[INFO] Storage Root: $MOONVM_ROOT"
echo "[INFO] Host IPs: $(hostname -I 2>/dev/null || echo N/A)"
echo "[OK] MoonVM host ready for Android client connection (SSH port 22)."
