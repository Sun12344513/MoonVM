#!/usr/bin/env bash
# MoonVM Full Debian 12 Bookworm XFCE4 Desktop Provisioner (NO noVNC!)
# Strict retry/error handling (no `|| true` on mandatory packages),
# Wine launcher + MIME associations, conditional desktop shortcuts, hotkeys,
# PulseAudio TCP audio, and real binary verification before writing desktop-ready.
set -uo pipefail

MARKER="/var/lib/moonvm/desktop-ready"
STATUS_TXT="/var/lib/moonvm/status"
STATUS_JSON="/var/lib/moonvm/desktop-status.json"
LOG_FILE="/var/log/moonvm-desktop-setup.log"

echo "=================================================="
echo " MoonVM Full Debian 12 XFCE4 Desktop Setup"
echo " (No noVNC • Strict Verification Gate)"
echo "=================================================="

MISSING_CORE=()
MISSING_OPTIONAL=()
WINE_READY="false"

apt_recover() {
  dpkg --configure -a || true
  apt-get install -f -y || true
}

apt_retry() {
  local desc="$1"
  shift
  local attempt=1
  while [ "$attempt" -le 3 ]; do
    echo "[INFO] ($attempt/3) $desc"
    if "$@"; then
      return 0
    fi
    echo "[WARN] Attempt $attempt failed: $desc"
    apt_recover
    attempt=$((attempt + 1))
    sleep 3
  done
  echo "[ERROR] Exhausted retries: $desc"
  return 1
}

write_status_json() {
  local state="$1"
  local mc mo
  mc=$(printf '"%s",' "${MISSING_CORE[@]+"${MISSING_CORE[@]}"}" | sed 's/,$//')
  mo=$(printf '"%s",' "${MISSING_OPTIONAL[@]+"${MISSING_OPTIONAL[@]}"}" | sed 's/,$//')
  if mkdir -p /var/lib/moonvm 2>/dev/null; then
    printf '{"state":"%s","updatedAt":"%s","arch":"%s","wineReady":%s,"soberCompatible":false,"soberNote":"Incompatible under TCG without Vulkan passthrough","missingCore":[%s],"missingOptional":[%s]}\n' \
      "$state" "$(date -u +"%Y-%m-%dT%H:%M:%SZ")" "$(dpkg --print-architecture 2>/dev/null || uname -m)" "$WINE_READY" "$mc" "$mo" > "$STATUS_JSON"
    echo "$state" > "$STATUS_TXT"
  fi
}

if command -v apt-get >/dev/null 2>&1; then
  if [ "$(id -u)" -eq 0 ]; then
    mkdir -p /var/lib/moonvm /var/log
    exec > >(tee -a "$LOG_FILE") 2>&1
    write_status_json "PREPARING"
  fi
  export DEBIAN_FRONTEND=noninteractive

  if ! apt_retry "apt-get update" apt-get update -y; then
    MISSING_CORE+=("apt-update")
    write_status_json "ERROR"
    exit 1
  fi

  CORE_DESKTOP=(
    xfce4 xfce4-goodies xfce4-session xfce4-panel xfdesktop4 xfwm4
    xfce4-settings xfce4-appfinder xfce4-terminal xfce4-taskmanager
    xfce4-screenshooter xfce4-power-manager xfce4-notifyd xfce4-pulseaudio-plugin
    thunar thunar-archive-plugin exo-utils gvfs gvfs-backends tumbler
    dbus-x11 xorg xinit lightdm lightdm-gtk-greeter
    xdg-utils xdg-user-dirs policykit-1 desktop-base
  )
  CORE_APPS=(
    chromium mousepad engrampa galculator
    libreoffice-writer libreoffice-calc libreoffice-impress
    gimp ristretto imagemagick ffmpeg
    pulseaudio pavucontrol alsa-utils libasound2-plugins
    gstreamer1.0-plugins-base gstreamer1.0-plugins-good gstreamer1.0-libav
  )
  CORE_TOOLS=(
    python3 git nano vim htop tmux curl wget unzip zip jq xterm
    net-tools iproute2 dnsutils iputils-ping traceroute whois procps sudo
    fonts-noto-core fonts-noto-color-emoji fonts-dejavu fonts-liberation fonts-roboto
    adwaita-icon-theme tango-icon-theme
  )
  OPTIONAL_PKGS=(
    flatpak bubblewrap xdg-desktop-portal zenity
    papirus-icon-theme p7zip-full unrar-free cabextract icoutils
    ripgrep neofetch
  )

  if ! apt_retry "Install core XFCE4 desktop" apt-get install -y --no-install-recommends "${CORE_DESKTOP[@]}"; then
    MISSING_CORE+=("xfce4-core")
  fi
  if ! apt_retry "Install core apps & audio" apt-get install -y --no-install-recommends "${CORE_APPS[@]}"; then
    MISSING_CORE+=("core-apps")
  fi
  if ! apt_retry "Install dev, network, fonts & themes" apt-get install -y --no-install-recommends "${CORE_TOOLS[@]}"; then
    MISSING_CORE+=("core-tools")
  fi

  for pkg in "${OPTIONAL_PKGS[@]}"; do
    if ! apt_retry "Install optional $pkg" apt-get install -y --no-install-recommends "$pkg"; then
      MISSING_OPTIONAL+=("$pkg")
    fi
  done

  if command -v flatpak >/dev/null 2>&1; then
    flatpak remote-add --if-not-exists flathub https://dl.flathub.org/repo/flathub.flatpakrepo || MISSING_OPTIONAL+=("flathub-remote")
  fi

  # Wine: wine32:i386 ONLY on amd64; never blindly on arm64
  DPKG_ARCH="$(dpkg --print-architecture 2>/dev/null || uname -m)"
  if [ "$DPKG_ARCH" = "amd64" ] || [ "$DPKG_ARCH" = "x86_64" ]; then
    if dpkg --add-architecture i386 && apt_retry "apt-get update (i386)" apt-get update -y && \
       apt_retry "Install Wine (amd64+i386)" apt-get install -y wine wine64 wine32:i386 wine64-preloader fonts-wine; then
      WINE_READY="true"
    else
      MISSING_OPTIONAL+=("wine")
    fi
  else
    if apt_retry "Install Wine (wine64)" apt-get install -y wine wine64 wine64-preloader fonts-wine; then
      WINE_READY="true"
    else
      MISSING_OPTIONAL+=("wine64")
    fi
  fi

  # Install Wine launcher & MIME associations so Engrampa never hijacks .exe/.msi/.lnk
  if [ "$(id -u)" -eq 0 ]; then
    cat > /usr/local/bin/moonvm-wine-launcher <<'WINEEOF'
#!/usr/bin/env bash
set -u
TARGET="${1:-}"
WINE_BIN="$(command -v wine64 || command -v wine || true)"
if [ -z "$WINE_BIN" ]; then
  MSG="Wine runtime is not installed or unsupported on architecture $(uname -m). Check MoonVM Diagnostics."
  command -v zenity >/dev/null 2>&1 && zenity --error --title="MoonVM Wine Launcher" --text="$MSG" || echo "[ERROR] $MSG" >&2
  exit 1
fi
export WINEPREFIX="${MOONVM_WINEPREFIX:-$HOME/.wine-moonvm}"
mkdir -p "$WINEPREFIX"
if [ -z "$TARGET" ]; then exec "$WINE_BIN" winefile; fi
case "${TARGET,,}" in
  *.msi) exec "$WINE_BIN" msiexec /i "$TARGET" ;;
  *.lnk) exec "$WINE_BIN" start /unix "$TARGET" ;;
  *)     exec "$WINE_BIN" "$TARGET" ;;
esac
WINEEOF
    chmod +x /usr/local/bin/moonvm-wine-launcher

    mkdir -p /usr/share/mime/packages /usr/share/applications
    cat > /usr/share/mime/packages/moonvm-windows.xml <<'MIMEEOF'
<?xml version="1.0" encoding="UTF-8"?>
<mime-info xmlns="http://www.freedesktop.org/standards/shared-mime-info">
  <mime-type type="application/x-ms-dos-executable"><comment>Windows Executable</comment><glob pattern="*.exe"/></mime-type>
  <mime-type type="application/x-msi"><comment>Windows Installer</comment><glob pattern="*.msi"/></mime-type>
  <mime-type type="application/x-ms-lnk"><comment>Windows Shortcut</comment><glob pattern="*.lnk"/></mime-type>
</mime-info>
MIMEEOF
    cat > /usr/share/applications/moonvm-wine-launcher.desktop <<'WDESK'
[Desktop Entry]
Version=1.0
Type=Application
Name=Run Windows Application (Wine)
Exec=/usr/local/bin/moonvm-wine-launcher %f
Icon=wine
Terminal=false
MimeType=application/x-ms-dos-executable;application/vnd.microsoft.portable-executable;application/x-msdownload;application/x-msi;application/x-ms-shortcut;application/x-ms-lnk;application/x-wine-extension-lnk;
Categories=Utility;Emulator;
WDESK
    command -v update-mime-database >/dev/null 2>&1 && update-mime-database /usr/share/mime || true
    command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database /usr/share/applications || true
  fi
elif command -v pkg >/dev/null 2>&1; then
  pkg update -y || true
  pkg install -y pulseaudio x11-repo curl wget git nano vim htop xorriso || true
  echo "[INFO] Termux host audio/tools updated (plus xorriso for cloud-init seed ISO)."
  echo "[INFO] Run this script inside your Debian guest VM for full XFCE blue desktop + suite."
  exit 0
fi

DESKTOP_DIR="$HOME/Desktop"
XFCONF_DIR="$HOME/.config/xfce4/xfconf/xfce-perchannel-xml"
mkdir -p "$DESKTOP_DIR" "$XFCONF_DIR" "$HOME/.local/share/backgrounds"

# Blue XFCE-style desktop wallpaper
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

if [ -f "/usr/share/backgrounds/xfce/xfce-blue.jpg" ]; then
  WALLPAPER_USE="/usr/share/backgrounds/xfce/xfce-blue.jpg"
else
  WALLPAPER_USE="$WALLPAPER_PATH"
fi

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

cat > "$HOME/.config/xfce4/helpers.rc" <<'EOF'
WebBrowser=chromium
FileManager=Thunar
TerminalEmulator=xfce4-terminal
EOF

# Conditional launcher creation — only if executable exists
create_shortcut_if_exists() {
  local file="$1"
  local name="$2"
  local exec_cmd="$3"
  local icon="$4"
  local bin_check="$5"
  if command -v "$bin_check" >/dev/null 2>&1; then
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
  fi
}

CHROME_BIN="$(command -v chromium || command -v chromium-browser || true)"
[ -n "$CHROME_BIN" ] && create_shortcut_if_exists "Chromium.desktop" "Chromium" "$CHROME_BIN --no-sandbox" "chromium" "$(basename "$CHROME_BIN")"
create_shortcut_if_exists "FileSystem.desktop" "File System" "thunar /" "drive-harddisk" "thunar"
create_shortcut_if_exists "Home.desktop" "Home" "thunar $HOME" "user-home" "thunar"
create_shortcut_if_exists "Terminal.desktop" "Terminal (F4)" "xfce4-terminal" "utilities-terminal" "xfce4-terminal"
create_shortcut_if_exists "TaskManager.desktop" "Task Manager" "xfce4-taskmanager" "utilities-system-monitor" "xfce4-taskmanager"
create_shortcut_if_exists "AllApps.desktop" "All Applications" "xfce4-appfinder" "applications-other" "xfce4-appfinder"
create_shortcut_if_exists "TextEditor.desktop" "Text Editor" "mousepad" "accessories-text-editor" "mousepad"
create_shortcut_if_exists "ArchiveManager.desktop" "Archive Manager" "engrampa" "package-x-generic" "engrampa"
create_shortcut_if_exists "Calculator.desktop" "Calculator" "galculator" "accessories-calculator" "galculator"
create_shortcut_if_exists "ImageViewer.desktop" "Image Viewer" "ristretto" "ristretto" "ristretto"
create_shortcut_if_exists "GIMP.desktop" "GIMP" "gimp" "gimp" "gimp"
create_shortcut_if_exists "LibreWriter.desktop" "LibreOffice Writer" "libreoffice --writer" "libreoffice-writer" "libreoffice"
create_shortcut_if_exists "LibreCalc.desktop" "LibreOffice Calc" "libreoffice --calc" "libreoffice-calc" "libreoffice"
create_shortcut_if_exists "LibreImpress.desktop" "LibreOffice Impress" "libreoffice --impress" "libreoffice-impress" "libreoffice"
if [ "$WINE_READY" = "true" ]; then
  create_shortcut_if_exists "WineLauncher.desktop" "Run Windows Application (Wine)" "/usr/local/bin/moonvm-wine-launcher" "wine" "moonvm-wine-launcher"
fi

# Hotkeys: F2, F3, F4, Super+E, Super+B, Ctrl+Shift+Escape, Ctrl+Alt+T, Print
cat > "$XFCONF_DIR/xfce4-keyboard-shortcuts.xml" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<channel name="xfce4-keyboard-shortcuts" version="1.0">
  <property name="commands" type="empty">
    <property name="custom" type="empty">
      <property name="F2" type="string" value="xfce4-appfinder"/>
      <property name="F3" type="string" value="thunar"/>
      <property name="F4" type="string" value="xfce4-terminal"/>
      <property name="&lt;Super&gt;e" type="string" value="thunar"/>
      <property name="&lt;Super&gt;b" type="string" value="chromium --no-sandbox"/>
      <property name="&lt;Primary&gt;&lt;Shift&gt;Escape" type="string" value="xfce4-taskmanager"/>
      <property name="&lt;Primary&gt;&lt;Alt&gt;t" type="string" value="xfce4-terminal"/>
      <property name="Print" type="string" value="xfce4-screenshooter"/>
    </property>
  </property>
</channel>
EOF

# Default MIME handlers
if command -v xdg-mime >/dev/null 2>&1; then
  xdg-mime default chromium.desktop x-scheme-handler/http x-scheme-handler/https text/html 2>/dev/null || true
  xdg-mime default moonvm-wine-launcher.desktop application/x-ms-dos-executable application/vnd.microsoft.portable-executable application/x-msdownload application/x-msi application/x-ms-shortcut application/x-ms-lnk application/x-wine-extension-lnk 2>/dev/null || true
fi

cat > "$HOME/.xinitrc" <<'EOF'
#!/bin/sh
exec startxfce4
EOF
chmod +x "$HOME/.xinitrc"

# Configure PulseAudio TCP outputs (4713 QEMU native, 4714 raw PCM s16le for Android AudioTrack)
if command -v pulseaudio >/dev/null 2>&1; then
  pulseaudio --kill >/dev/null 2>&1 || true
  pulseaudio --start --exit-idle-time=-1 \
    --load="module-null-sink sink_name=auto_null sink_properties=device.description=MoonVM_Speaker" \
    --load="module-native-protocol-tcp auth-ip-acl=127.0.0.1 auth-anonymous=1 port=4713" \
    --load="module-simple-protocol-tcp rate=44100 format=s16le channels=2 source=auto_null.monitor record=true port=4714 listen=127.0.0.1" \
    || echo "[WARN] PulseAudio started with partial modules."
fi

# Strict readiness verification gate
for req in xfce4-session xfwm4 xfce4-panel xfdesktop xfce4-terminal xfce4-taskmanager thunar mousepad engrampa galculator ristretto libreoffice gimp ffmpeg pulseaudio lightdm; do
  if ! command -v "$req" >/dev/null 2>&1; then
    MISSING_CORE+=("bin:$req")
  fi
done
if ! command -v chromium >/dev/null 2>&1 && ! command -v chromium-browser >/dev/null 2>&1; then
  MISSING_CORE+=("bin:chromium")
fi

if [ "${#MISSING_CORE[@]}" -gt 0 ]; then
  echo "[ERROR] Mandatory desktop components missing: ${MISSING_CORE[*]}"
  write_status_json "ERROR"
  exit 2
fi

if [ "${#MISSING_OPTIONAL[@]}" -gt 0 ]; then
  echo "[WARN] Desktop ready in DEGRADED mode; missing optional: ${MISSING_OPTIONAL[*]}"
  write_status_json "DEGRADED"
else
  write_status_json "DESKTOP_READY"
fi

if [ "$(id -u)" -eq 0 ]; then
  date -u +"%Y-%m-%dT%H:%M:%SZ" > "$MARKER"
fi
echo "[DONE] Verified Debian 12 XFCE4 desktop ready! Wallpaper: $WALLPAPER_USE"
