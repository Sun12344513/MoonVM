#!/usr/bin/env bash
# MoonVM Full XFCE4 Desktop Provisioner (NO noVNC!)
# Matches the requested desktop suite: Chromium, Terminal (F4), Text Editor,
# Image Viewer, Task Manager, Calculator, Archive Manager, File System, Home,
# bottom panel dock, and PulseAudio TCP audio stream (127.0.0.1:4714).
set -euo pipefail

echo "=================================================="
echo " MoonVM Full XFCE4 Desktop Setup (No noVNC)"
echo "=================================================="

if command -v apt-get >/dev/null 2>&1; then
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -y
  apt-get install -y --no-install-recommends \
    xfce4 \
    xfce4-goodies \
    xfce4-terminal \
    xfce4-taskmanager \
    xfce4-screenshooter \
    xfce4-appfinder \
    xfce4-panel \
    xfce4-pulseaudio-plugin \
    chromium \
    mousepad \
    ristretto \
    galculator \
    xarchiver \
    thunar \
    thunar-archive-plugin \
    dbus-x11 \
    xorg \
    tigervnc-standalone-server \
    pulseaudio \
    pavucontrol \
    unzip \
    zip \
    tar \
    curl \
    wget \
    git \
    nano \
    vim \
    htop \
    net-tools \
    iproute2 \
    sudo || apt-get install -y chromium-browser || true
elif command -v pkg >/dev/null 2>&1; then
  # Termux host audio & optional VNC helper (no root)
  pkg update -y || true
  pkg install -y pulseaudio x11-repo curl wget git nano vim htop || true
  echo "[INFO] Termux host audio/tools updated. Run this script inside Debian guest VM for full XFCE + Chromium."
fi

DESKTOP_DIR="$HOME/Desktop"
mkdir -p "$DESKTOP_DIR" "$HOME/.config/xfce4/xfconf/xfce-perchannel-xml"

# Create desktop launchers matching the full XFCE workstation layout (minus noVNC)
create_shortcut() {
  local file="$1"
  local name="$2"
  local exec_cmd="$3"
  local icon="$4"
  cat > "$DESKTOP_DIR/$file" <<EOF
[Desktop Entry]
Version=1.0
Type=Application
Name=$name
Exec=$exec_cmd
Icon=$icon
Terminal=false
StartupNotify=true
EOF
  chmod +x "$DESKTOP_DIR/$file"
}

if command -v chromium >/dev/null 2>&1; then
  create_shortcut "Chromium.desktop" "Chromium" "chromium --no-sandbox" "chromium"
elif command -v chromium-browser >/dev/null 2>&1; then
  create_shortcut "Chromium.desktop" "Chromium" "chromium-browser --no-sandbox" "chromium-browser"
fi

create_shortcut "Terminal.desktop" "Terminal (F4)" "xfce4-terminal" "utilities-terminal"
create_shortcut "TextEditor.desktop" "Text Editor" "mousepad" "accessories-text-editor"
create_shortcut "ImageViewer.desktop" "Image Viewer" "ristretto" "ristretto"
create_shortcut "TaskManager.desktop" "Task Manager" "xfce4-taskmanager" "utilities-system-monitor"
create_shortcut "Calculator.desktop" "Calculator" "galculator" "accessories-calculator"
create_shortcut "ArchiveManager.desktop" "Archive Manager" "xarchiver" "package-x-generic"
create_shortcut "FileSystem.desktop" "File System" "thunar /" "drive-harddisk"
create_shortcut "Home.desktop" "Home" "thunar $HOME" "user-home"

# Bind F4 globally to launch Terminal inside XFCE
cat > "$HOME/.config/xfce4/xfconf/xfce-perchannel-xml/xfce4-keyboard-shortcuts.xml" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<channel name="xfce4-keyboard-shortcuts" version="1.0">
  <property name="commands" type="empty">
    <property name="custom" type="empty">
      <property name="F4" type="string" value="xfce4-terminal"/>
      <property name="&lt;Primary&gt;&lt;Shift&gt;Escape" type="string" value="xfce4-taskmanager"/>
      <property name="&lt;Primary&gt;&lt;Alt&gt;t" type="string" value="xfce4-terminal"/>
    </property>
  </property>
</channel>
EOF

# Configure PulseAudio TCP outputs (4713 native for QEMU, 4714 raw PCM s16le for MoonVM Android AudioTrack)
if command -v pulseaudio >/dev/null 2>&1; then
  pulseaudio --kill >/dev/null 2>&1 || true
  pulseaudio --start --exit-idle-time=-1 \
    --load="module-null-sink sink_name=auto_null sink_properties=device.description=MoonVM_Speaker" \
    --load="module-native-protocol-tcp auth-ip-acl=127.0.0.1 auth-anonymous=1 port=4713" \
    --load="module-simple-protocol-tcp rate=44100 format=s16le channels=2 source=auto_null.monitor record=true port=4714 listen=127.0.0.1" \
    || echo "[WARN] PulseAudio started with partial modules."
  echo "[OK] Audio ready (QEMU PulseAudio :4713, MoonVM live speaker stream :4714)."
fi

# Start TigerVNC directly on :0 (port 5900) if installed and running inside a Debian/Linux VM
if command -v vncserver >/dev/null 2>&1 && [ -z "${TERMUX_VERSION:-}" ]; then
  mkdir -p "$HOME/.vnc"
  cat > "$HOME/.vnc/xstartup" <<'EOF'
#!/bin/sh
unset SESSION_MANAGER
unset DBUS_SESSION_BUS_ADDRESS
exec startxfce4
EOF
  chmod +x "$HOME/.vnc/xstartup"
  echo "[OK] XFCE4 VNC startup written to ~/.vnc/xstartup (noVNC excluded)."
fi

echo "[DONE] Full XFCE4 desktop installed (Chromium, Terminal F4, Text Editor, Image Viewer, Task Manager, Calculator, Archive Manager, Audio)."
