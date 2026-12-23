#!/usr/bin/env bash
set -euo pipefail

# MoonVM Host Environment Diagnostics (Debian 12+ / Ubuntu / Termux)

MOONVM_ROOT="${MOONVM_ROOT:-$HOME/MoonVM}"

echo "=== MoonVM System Diagnostics ==="
echo "HOSTNAME=$(hostname 2>/dev/null || echo N/A)"
echo "OS_NAME=$(. /etc/os-release 2>/dev/null && printf '%s' "${PRETTY_NAME:-$NAME}" || uname -s 2>/dev/null || echo N/A)"
echo "KERNEL=$(uname -r 2>/dev/null || echo N/A)"
echo "UNAME=$(uname -sm 2>/dev/null || echo N/A)"
echo "CPUMODEL=$(awk -F: '/model name|Hardware|Processor/{sub(/^[ \t]+/,"",$2); print $2; exit}' /proc/cpuinfo 2>/dev/null || echo N/A)"
echo "CORES=$(nproc 2>/dev/null || echo 0)"
echo "TERMUX=${TERMUX_VERSION:+yes}"
echo "ROOT=$([ "$(id -u 2>/dev/null)" = "0" ] && echo yes || echo no)"
echo "SUDO=$(command -v sudo >/dev/null 2>&1 && echo yes || echo no)"
echo "SYSTEMD=$([ -d /run/systemd/system ] && command -v systemctl >/dev/null 2>&1 && echo yes || echo no)"
echo "DOCKER=$(command -v docker >/dev/null 2>&1 && echo yes || echo no)"
QEMU_BIN="$(command -v qemu-system-x86_64 || command -v qemu-system-aarch64 || echo missing)"
echo "QEMU=$QEMU_BIN"
echo "QEMU_VER=$([ "$QEMU_BIN" != "missing" ] && "$QEMU_BIN" --version 2>/dev/null | head -n1 || echo N/A)"
echo "QEMU_MACHINES=$([ "$QEMU_BIN" != "missing" ] && "$QEMU_BIN" -machine help 2>/dev/null | awk 'NR>1{print $1}' | head -n 12 | paste -sd, - || echo N/A)"
echo "QEMU_ACCELS=$([ "$QEMU_BIN" != "missing" ] && "$QEMU_BIN" -accel help 2>/dev/null | awk 'NR>1{print $1}' | paste -sd, - || echo N/A)"
echo "KVM=$([ -r /dev/kvm ] && [ -w /dev/kvm ] && echo yes || echo no)"
echo "SSH=$(command -v sshd || command -v ssh || echo missing)"
echo "MEMTOTAL_KB=$(awk '/MemTotal/{print $2}' /proc/meminfo 2>/dev/null || echo 0)"
echo "MEMAVAIL_KB=$(awk '/MemAvailable/{print $2}' /proc/meminfo 2>/dev/null || echo 0)"
echo "DISK=$(df -h "$HOME" 2>/dev/null | tail -n1 || echo N/A)"
echo "STORAGE_ROOT=$MOONVM_ROOT"
echo "STORAGE_WRITABLE=$([ -w "$MOONVM_ROOT" ] && echo yes || echo no)"
echo "IFACES=$(ip -brief addr 2>/dev/null | awk '{print $1":"$3}' | paste -sd, - || echo N/A)"
MISSING=""
for cmd in qemu-img nc curl openssl ss; do
  command -v "$cmd" >/dev/null 2>&1 || MISSING="${MISSING}${cmd},"
done
echo "MISSING_DEPS=${MISSING%,}"
