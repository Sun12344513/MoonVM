#!/usr/bin/env bash
set -euo pipefail

# MoonVM Debian 12+ Stop Script
# SAFETY: Never kills running QEMU VMs silently. Pass --stop-vms to send SIGTERM to MoonVM-managed VMs.

MOONVM_ROOT="${MOONVM_ROOT:-$HOME/MoonVM}"
LOG_DIR="$MOONVM_ROOT/logs"
STOP_VMS="no"

for arg in "$@"; do
  case "$arg" in
    --stop-vms) STOP_VMS="yes" ;;
    --help|-h)
      echo "Usage: bash scripts/stop.sh [--stop-vms]"
      exit 0
      ;;
  esac
done

echo "=== MoonVM Stop ==="
ACTIVE_COUNT=0
if [ -d "$LOG_DIR" ]; then
  for pidfile in "$LOG_DIR"/*.pid; do
    [ -e "$pidfile" ] || continue
    PID="$(cat "$pidfile" 2>/dev/null || true)"
    VM_NAME="$(basename "$pidfile" .pid)"
    if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
      ACTIVE_COUNT=$((ACTIVE_COUNT + 1))
      if [ "$STOP_VMS" = "yes" ]; then
        echo "[INFO] Sending graceful SIGTERM to VM '$VM_NAME' (PID $PID)..."
        kill -TERM "$PID" 2>/dev/null || true
      else
        echo "[PROTECT] VM '$VM_NAME' is still RUNNING (PID $PID). Not terminated."
      fi
    else
      rm -f "$pidfile"
    fi
  done
fi

if [ "$ACTIVE_COUNT" -gt 0 ] && [ "$STOP_VMS" != "yes" ]; then
  echo ""
  echo "[WARN] $ACTIVE_COUNT running VM(s) were left intact to prevent data loss."
  echo "       Stop VMs gracefully from the MoonVM app, or re-run with: bash scripts/stop.sh --stop-vms"
  exit 0
fi

echo "[OK] MoonVM stop completed."
