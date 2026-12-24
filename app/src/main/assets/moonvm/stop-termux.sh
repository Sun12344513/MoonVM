#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

LOG_DIR="$HOME/MoonVM/logs"
SERVER_PID_FILE="$LOG_DIR/automation-server.pid"

# Stop Automation Server gracefully first
if [ -f "$SERVER_PID_FILE" ]; then
  PID="$(cat "$SERVER_PID_FILE" 2>/dev/null || true)"
  if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
    echo "[MoonVM] Stopping Automation Server (PID $PID)..."
    kill -TERM "$PID" || true
    for _ in 1 2 3 4 5; do
      kill -0 "$PID" 2>/dev/null || break
      sleep 0.5
    done
    if kill -0 "$PID" 2>/dev/null; then
      echo "[WARN] Automation Server PID $PID still alive after SIGTERM."
    else
      rm -f "$SERVER_PID_FILE"
      echo "[OK] Automation Server stopped."
    fi
  else
    rm -f "$SERVER_PID_FILE"
  fi
else
  echo "[INFO] No automation-server.pid found."
fi

# Report running QEMU VM PIDs without silently killing guest OSes
ACTIVE_VMS=0
if [ -d "$LOG_DIR" ]; then
  for pidfile in "$LOG_DIR"/*.pid; do
    [ -e "$pidfile" ] || continue
    [ "$pidfile" = "$SERVER_PID_FILE" ] && continue
    PID="$(cat "$pidfile" 2>/dev/null || true)"
    if [ -n "$PID" ] && kill -0 "$PID" 2>/dev/null; then
      echo "[WARN] VM process still running: $(basename "$pidfile") (PID $PID). Stop it gracefully from MoonVM UI or QMP before killing."
      ACTIVE_VMS=$((ACTIVE_VMS + 1))
    else
      rm -f "$pidfile"
    fi
  done
fi

if [ "$ACTIVE_VMS" -gt 0 ]; then
  echo "[INFO] Preserved $ACTIVE_VMS running VM process(es) to prevent guest filesystem corruption."
fi
echo "[MoonVM] Shutdown complete."
