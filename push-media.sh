#!/usr/bin/env bash
# Push custom OG Launcher media (MP4 backdrops, JPG/PNG posters, BGM MP3, cards/, heroes/)
# to app-scoped external storage on an Android TV via ADB.
#
# Usage:
#   ./push-media.sh <tv_ip> [media_dir]
#
# Example:
#   ./push-media.sh 192.168.1.50 ./media
set -euo pipefail

TV_IP="${1:?Usage: $0 <tv_ip> [media_dir]}"
SRC_DIR="${2:-./media}"
DEST_ROOT="/sdcard/Android/data/com.dinesh.oglauncher/files"

if ! command -v adb >/dev/null 2>&1; then
  echo "Error: 'adb' not found in PATH. Install Android Platform Tools first." >&2
  exit 1
fi

adb connect "${TV_IP}:5555"
# ADB owns the folders it creates, and on the TCL G09 the launcher cannot open them without o+rx.
# The leading 2 (setgid) keeps the storage group on new files; without it adb push fails.
adb -s "${TV_IP}:5555" shell "mkdir -p ${DEST_ROOT}/cards ${DEST_ROOT}/heroes && chmod 2775 ${DEST_ROOT}/cards ${DEST_ROOT}/heroes"

push_file() {
  local src="$1"
  local dst="$2"
  echo "Pushing $(basename "$src") -> $dst"
  adb -s "${TV_IP}:5555" push "$src" "$dst" >/dev/null
}

for f in "$SRC_DIR"/*; do
  [ -f "$f" ] || continue
  base="$(basename "$f")"
  lower="$(echo "$base" | tr '[:upper:]' '[:lower:]')"
  dest=""
  case "$lower" in
    bgm.mp3|og.mp3|*.mp3) dest="${DEST_ROOT}/bgm.mp3" ;;
    home.mp4|dragon.mp4|cinema.mp4) dest="${DEST_ROOT}/${lower}" ;;
    home.jpg|dragon.jpg|katana.jpg|cinema.jpg|apps.jpg|home.png|cinema.png|apps.png) dest="${DEST_ROOT}/${lower}" ;;
  esac
  if [ -n "$dest" ]; then
    push_file "$f" "$dest"
  fi
done

if [ -d "$SRC_DIR/cards" ]; then
  for f in "$SRC_DIR/cards"/*; do
    [ -f "$f" ] || continue
    push_file "$f" "${DEST_ROOT}/cards/$(basename "$f")"
  done
fi

if [ -d "$SRC_DIR/heroes" ]; then
  for f in "$SRC_DIR/heroes"/*; do
    [ -f "$f" ] || continue
    push_file "$f" "${DEST_ROOT}/heroes/$(basename "$f")"
  done
fi

echo "Done! Long-press any card -> 'Refresh Custom Artwork' or press Home to reload."
