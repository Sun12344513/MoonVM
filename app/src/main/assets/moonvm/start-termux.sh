#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

MOONVM_ROOT="$HOME/MoonVM"
LOG_DIR="$MOONVM_ROOT/logs"
CONFIG_DIR="$MOONVM_ROOT/config"
SERVER_JS="$MOONVM_ROOT/server/moonvm-server.mjs"
PID_FILE="$LOG_DIR/automation-server.pid"
TOKEN_FILE="$CONFIG_DIR/server.token"

mkdir -p "$MOONVM_ROOT"/{VirtualDisks/Debian12,ISOs,Snapshots,Backups,logs,config,server}

AVAIL_MB="$(awk '/MemAvailable/{print int($2/1024)}' /proc/meminfo 2>/dev/null || echo 0)"
echo "[MoonVM] Free RAM: ${AVAIL_MB} MB"
if [ "$AVAIL_MB" -gt 0 ] && [ "$AVAIL_MB" -lt 768 ]; then
  echo "[WARN] Low RAM headroom (<768 MB). Use 256-512 MB VMs."
fi

# Primary service: Local MoonVM Automation Server (127.0.0.1:7788)
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_SERVER="$SCRIPT_DIR/../server/moonvm-server.mjs"
if [ ! -f "$SERVER_JS" ] && [ -f "$REPO_SERVER" ]; then
  cp "$REPO_SERVER" "$SERVER_JS"
fi

FORCE_RESTART=0
if [ "${1:-}" = "--restart" ]; then
  FORCE_RESTART=1
fi

if [ "$FORCE_RESTART" -eq 1 ]; then
  echo "[MoonVM] Restarting Automation Server..."
  if [ -f "$PID_FILE" ]; then
    OLD_PID="$(cat "$PID_FILE" 2>/dev/null || true)"
    if [ -n "$OLD_PID" ] && kill -0 "$OLD_PID" 2>/dev/null; then
      kill "$OLD_PID" 2>/dev/null || true
    fi
    rm -f "$PID_FILE"
  fi
  if command -v pkill >/dev/null 2>&1; then
    pkill -f "moonvm-server.mjs" 2>/dev/null || true
  fi
  sleep 0.6
fi

if [ -f "$PID_FILE" ]; then
  EXISTING_PID="$(cat "$PID_FILE" 2>/dev/null || true)"
  if [ -n "$EXISTING_PID" ] && kill -0 "$EXISTING_PID" 2>/dev/null; then
    echo "[MoonVM] Automation Server already running (PID $EXISTING_PID)."
  else
    rm -f "$PID_FILE"
  fi
fi

if [ ! -f "$PID_FILE" ] && [ -f "$SERVER_JS" ] && command -v node >/dev/null 2>&1; then
  nohup node "$SERVER_JS" > "$LOG_DIR/automation-server.log" 2>&1 &
  NEW_PID=$!
  echo "$NEW_PID" > "$PID_FILE"
  for _ in 1 2 3 4 5 6 7 8 9 10; do
    if curl -fsS http://127.0.0.1:7788/api/health >/dev/null 2>&1; then
      echo "[MoonVM] Automation Server ONLINE at http://127.0.0.1:7788 (PID $NEW_PID)"
      break
    fi
    sleep 0.5
  done
  if [ -f "$TOKEN_FILE" ]; then
    echo "[MoonVM] Token file: $TOKEN_FILE"
  fi
else
  if ! command -v node >/dev/null 2>&1; then
    echo "[WARN] Node.js not found. Run ./scripts/setup-termux-server.sh first."
  elif [ ! -f "$SERVER_JS" ]; then
    echo "[WARN] $SERVER_JS not found. Run ./scripts/setup-termux-server.sh first."
  fi
fi

# Optional secondary troubleshooting tool: SSHD (non-fatal)
if command -v sshd >/dev/null 2>&1; then
  pgrep -x sshd >/dev/null 2>&1 || sshd || echo "[WARN] Optional sshd failed to start; Automation Server works without SSH."
fi
echo "[MoonVM] Startup complete."
