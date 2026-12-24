#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

echo "=================================================="
echo " MoonVM Local Automation Server Setup (Termux)"
echo "=================================================="

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
MOONVM_ROOT="$HOME/MoonVM"
SERVER_DIR="$MOONVM_ROOT/server"
LOG_DIR="$MOONVM_ROOT/logs"
CONFIG_DIR="$MOONVM_ROOT/config"
TOKEN_FILE="$CONFIG_DIR/server.token"
PID_FILE="$LOG_DIR/automation-server.pid"

ARCH="$(uname -m)"
echo "[INFO] Detected CPU architecture: $ARCH"
mkdir -p "$MOONVM_ROOT"/{VirtualDisks/Debian12,ISOs,Snapshots,Backups,logs,config,server}

if command -v pkg >/dev/null 2>&1; then
  echo "[INFO] Updating Termux packages..."
  pkg update -y || echo "[WARN] pkg update returned non-zero; continuing."
  for p in nodejs-lts curl qemu-utils qemu-common qemu-system-aarch64-headless qemu-system-x86-64-headless xorriso netcat-openbsd pulseaudio; do
    if pkg list-all 2>/dev/null | grep -q "^${p}/"; then
      echo "[INFO] Installing $p..."
      pkg install -y "$p" || echo "[WARN] Failed installing $p"
    else
      echo "[SKIP] Package $p not available in current repo."
    fi
  done
else
  echo "[INFO] Non-Termux environment detected; expecting node & qemu installed via OS package manager."
fi

if ! command -v node >/dev/null 2>&1; then
  echo "[ERROR] Node.js is required to run moonvm-server.mjs. Install nodejs-lts first." >&2
  exit 1
fi

if [ -f "$REPO_ROOT/server/moonvm-server.mjs" ]; then
  cp "$REPO_ROOT/server/moonvm-server.mjs" "$SERVER_DIR/moonvm-server.mjs"
  chmod 644 "$SERVER_DIR/moonvm-server.mjs"
  echo "[OK] Copied moonvm-server.mjs to $SERVER_DIR/moonvm-server.mjs"
elif [ -f "$SERVER_DIR/moonvm-server.mjs" ]; then
  echo "[OK] Using existing $SERVER_DIR/moonvm-server.mjs"
else
  echo "[ERROR] moonvm-server.mjs not found in $REPO_ROOT/server or $SERVER_DIR." >&2
  exit 1
fi

if command -v termux-setup-storage >/dev/null 2>&1; then
  termux-setup-storage || echo "[WARN] Storage permission not granted automatically; run termux-setup-storage later if needed."
fi

# Start server (reuses stop/start logic)
if [ -f "$PID_FILE" ]; then
  OLD_PID="$(cat "$PID_FILE" 2>/dev/null || true)"
  if [ -n "$OLD_PID" ] && kill -0 "$OLD_PID" 2>/dev/null; then
    echo "[INFO] Stopping previous Automation Server (PID $OLD_PID)..."
    kill -TERM "$OLD_PID" || true
    sleep 1
  fi
  rm -f "$PID_FILE"
fi

echo "[INFO] Starting MoonVM Local Automation Server on http://127.0.0.1:7788 ..."
nohup node "$SERVER_DIR/moonvm-server.mjs" > "$LOG_DIR/automation-server.log" 2>&1 &
SERVER_PID=$!
echo "$SERVER_PID" > "$PID_FILE"

for _ in 1 2 3 4 5 6 7 8 9 10; do
  if curl -fsS http://127.0.0.1:7788/api/health >/dev/null 2>&1; then
    echo "[OK] MoonVM Automation Server is ONLINE (PID $SERVER_PID)."
    break
  fi
  sleep 0.5
done

echo ""
echo "--------------------------------------------------"
echo " API URL:    http://127.0.0.1:7788"
echo " Token File: $TOKEN_FILE"
if [ -f "$TOKEN_FILE" ]; then
  echo " Bearer Token: $(cat "$TOKEN_FILE")"
fi
echo " Log File:   $LOG_DIR/automation-server.log"
echo "--------------------------------------------------"
echo "Paste the Bearer Token above into MoonVM Android -> Initialize / Settings."
echo "Note: For automatic RUN_COMMAND launching from Android, add:"
echo "  allow-external-apps = true"
echo "to ~/.termux/termux.properties and run: termux-reload-settings"
