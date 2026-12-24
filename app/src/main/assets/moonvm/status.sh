#!/usr/bin/env bash
set -euo pipefail

# MoonVM Debian 12+ Status Script

MOONVM_ROOT="${MOONVM_ROOT:-$HOME/MoonVM}"
LOG_DIR="$MOONVM_ROOT/logs"

echo "=== MoonVM Host Status ==="
echo "Hostname : $(hostname 2>/dev/null || echo N/A)"
echo "OS       : $(. /etc/os-release 2>/dev/null && printf '%s' "${PRETTY_NAME:-$NAME}" || uname -s)"
echo "Kernel   : $(uname -r)"
echo "Arch     : $(uname -m)"
echo "Uptime   : $(uptime -p 2>/dev/null || echo N/A)"
echo "RAM      : $(free -h 2>/dev/null | awk '/^Mem:/{print $7" free / "$2" total"}' || echo N/A)"
echo "Disk     : $(df -h "$MOONVM_ROOT" 2>/dev/null | tail -n1 | awk '{print $4" free / "$2" total"}' || echo N/A)"
echo "SSH      : $(pgrep -x sshd >/dev/null 2>&1 && echo RUNNING || echo STOPPED)"
echo "KVM      : $([ -r /dev/kvm ] && [ -w /dev/kvm ] && echo AVAILABLE || echo UNAVAILABLE)"

echo ""
echo "Managed VM PIDs:"
FOUND=0
if [ -d "$LOG_DIR" ]; then
  for pidfile in "$LOG_DIR"/*.pid; do
    [ -e "$pidfile" ] || continue
    PID="$(cat "$pidfile" 2>/dev/null || true)"
    VM_NAME="$(basename "$pidfile" .pid)"
    if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
      echo "  [RUNNING] $VM_NAME (PID $PID)"
      FOUND=1
    else
      echo "  [STALE]   $VM_NAME (PID file stale)"
      FOUND=1
    fi
  done
fi
[ "$FOUND" -eq 0 ] && echo "  (none)"

echo ""
echo "Listening Virtualization Ports (22, 8022, 5900-5910, 4444):"
(ss -ltnp 2>/dev/null || netstat -ltnp 2>/dev/null || true) | grep -E ':(22|8022|590[0-9]|5910|4444) ' || echo "  (none visible)"
