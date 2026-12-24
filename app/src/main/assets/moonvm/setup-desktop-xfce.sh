#!/usr/bin/env bash
# MoonVM Full XFCE4 Desktop Provisioner (NO noVNC!)
# Matches the requested desktop suite: blue XFCE wallpaper with mouse emblem,
# bottom panel dock, Chromium, Terminal (F4), Text Editor, Image Viewer,
# Task Manager, Calculator, Archive Manager, File System, Home, and PulseAudio TCP.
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
    xfdesktop4 \
    desktop-base \
    chromium \
    mousepad \
    ristretto \
    galculator \
    xarchiver \
    thunar \
    thunar-archive-plugin \
    dbus-x11 \
    xorg \
    xinit \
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
  pkg update -y || true
  pkg install -y pulseaudio x11-repo curl wget git nano vim htop xorriso || true
  echo "[INFO] Termux host audio/tools updated (plus xorriso for cloud-init seed ISO)."
  echo "[INFO] Run this script inside your Debian guest VM for full XFCE blue desktop + Chromium."
fi

DESKTOP_DIR="$HOME/Desktop"
XFCONF_DIR="$HOME/.config/xfce4/xfconf/xfce-perchannel-xml"
mkdir -p "$DESKTOP_DIR" "$XFCONF_DIR" "$HOME/.local/share/backgrounds"

# Create blue XFCE-style desktop wallpaper (SVG works natively on xfdesktop4, plus fallback to system xfce-blue)
WALLPAPER_PATH="$HOME/.local/share/backgrounds/moonvm-xfce-blue.svg"
cat > "$WALLPAPER_PATH" <<'EOF'
<svg xmlns="http://www.w3.org/2000/svg" width="1280" height="800" viewBox="0 0 1280 800">
  <defs>
    <radialGradient id="bg" cx="50%" cy="48%" r="68%">
      <stop offset="0%" stop-color="#1E90CC"/>
      <stop offset="55%" stop-color="#1473AD"/>
      <stop offset="100%" stop-color="#0B4A77"/>
    </radialGradient>
  </defs>
  <rect width="1280" height="800" fill="url(#bg)"/>
  <g transform="translate(640,400)" fill="#07131D" opacity="0.88">
    <ellipse cx="0" cy="10" rx="52" ry="30"/>
    <circle cx="-38" cy="-20" r="14"/>
    <circle cx="-18" cy="-26" r="11"/>
    <circle cx="48" cy="-4" r="12"/>
    <path d="M-50 18 Q-95 45 -112 20" stroke="#07131D" stroke-width="6" fill="none" stroke-linecap="round"/>
  </g>
</svg>
EOF

# Prefer Debian's crisp official xfce-blue wallpaper when available
if [ -f "/usr/share/backgrounds/xfce/xfce-blue.jpg" ]; then
  WALLPAPER_USE="/usr/share/backgrounds/xfce/xfce-blue.jpg"
elif [ -f "/usr/share/images/desktop-base/default" ]; then
  WALLPAPER_USE="$WALLPAPER_PATH"
else
  WALLPAPER_USE="$WALLPAPER_PATH"
fi

# Configure xfdesktop4 to apply the blue wallpaper cleanly across Virtual-1 / monitor0
cat > "$XFCONF_DIR/xfce4-desktop.xml" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<channel name="xfce4-desktop" version="1.0">
  <property name="backdrop" type="empty">
    <property name="screen0" type="empty">
      <property name="monitor0" type="empty">
        <property name="workspace0" type="empty">
          <property name="color-style" type="int" value="0"/>
          <property name="image-style" type="int" value="5"/>
          <property name="last-image" type="string" value="$WALLPAPER_USE"/>
        </property>
      </property>
      <property name="monitorVirtual-1" type="empty">
        <property name="workspace0" type="empty">
          <property name="color-style" type="int" value="0"/>
          <property name="image-style" type="int" value="5"/>
          <property name="last-image" type="string" value="$WALLPAPER_USE"/>
        </property>
      </property>
    </property>
  </property>
</channel>
EOF

# Configure top status bar + bottom launcher dock (no noVNC)
cat > "$XFCONF_DIR/xfce4-panel.xml" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<channel name="xfce4-panel" version="1.0">
  <property name="configver" type="int" value="2"/>
  <property name="panels" type="array">
    <value type="int" value="1"/>
    <value type="int" value="2"/>
    <property name="panel-1" type="empty">
      <property name="position" type="string" value="p=6;x=0;y=0"/>
      <property name="length" type="uint" value="100"/>
      <property name="position-locked" type="bool" value="true"/>
      <property name="size" type="uint" value="26"/>
      <property name="plugin-ids" type="array">
        <value type="int" value="1"/>
        <value type="int" value="2"/>
        <value type="int" value="3"/>
        <value type="int" value="4"/>
        <value type="int" value="5"/>
      </property>
    </property>
    <property name="panel-2" type="empty">
      <property name="position" type="string" value="p=10;x=0;y=0"/>
      <property name="length" type="uint" value="1"/>
      <property name="position-locked" type="bool" value="true"/>
      <property name="size" type="uint" value="44"/>
      <property name="plugin-ids" type="array">
        <value type="int" value="10"/>
        <value type="int" value="11"/>
        <value type="int" value="12"/>
        <value type="int" value="13"/>
        <value type="int" value="14"/>
      </property>
    </property>
  </property>
  <property name="plugins" type="empty">
    <property name="plugin-1" type="string" value="applicationsmenu"/>
    <property name="plugin-2" type="string" value="tasklist"/>
    <property name="plugin-3" type="string" value="separator">
      <property name="expand" type="bool" value="true"/>
      <property name="style" type="uint" value="0"/>
    </property>
    <property name="plugin-4" type="string" value="pulseaudio"/>
    <property name="plugin-5" type="string" value="clock"/>
    <property name="plugin-10" type="string" value="showdesktop"/>
    <property name="plugin-11" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="Terminal.desktop"/></property>
    </property>
    <property name="plugin-12" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="Chromium.desktop"/></property>
    </property>
    <property name="plugin-13" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="TextEditor.desktop"/></property>
    </property>
    <property name="plugin-14" type="string" value="launcher">
      <property name="items" type="array"><value type="string" value="Home.desktop"/></property>
    </property>
  </property>
</channel>
EOF

# Create desktop launchers matching the requested XFCE workstation layout (NO noVNC)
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
else
  create_shortcut "Chromium.desktop" "Chromium" "chromium --no-sandbox" "web-browser"
fi

create_shortcut "Terminal.desktop" "Terminal (F4)" "xfce4-terminal" "utilities-terminal"
create_shortcut "TextEditor.desktop" "Text Editor" "mousepad" "accessories-text-editor"
create_shortcut "ImageViewer.desktop" "Image Viewer" "ristretto" "ristretto"
create_shortcut "TaskManager.desktop" "Task Manager" "xfce4-taskmanager" "utilities-system-monitor"
create_shortcut "Calculator.desktop" "Calculator" "galculator" "accessories-calculator"
create_shortcut "ArchiveManager.desktop" "Archive Manager" "xarchiver" "package-x-generic"
create_shortcut "FileSystem.desktop" "File System" "thunar /" "drive-harddisk"
create_shortcut "Home.desktop" "Home" "thunar $HOME" "user-home"

# Bind F4, Ctrl+Shift+Esc, and Ctrl+Alt+T inside XFCE
cat > "$XFCONF_DIR/xfce4-keyboard-shortcuts.xml" <<'EOF'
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

# Write ~/.xinitrc so `startx` launches XFCE4 directly on QEMU virtio-gpu display (no noVNC)
cat > "$HOME/.xinitrc" <<'EOF'
#!/bin/sh
exec startxfce4
EOF
chmod +x "$HOME/.xinitrc"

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

echo "[DONE] Full XFCE4 desktop ready! Wallpaper: $WALLPAPER_USE"
echo "[NEXT] Inside the VM console, run: startx"
