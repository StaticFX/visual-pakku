#!/usr/bin/env bash
# Packs the jpackage app image (./gradlew :desktop:createDistributable) into an AppImage, which runs
# on any Linux distribution without installing. Used by the release workflow.
#
#   tools/linux/make_appimage.sh <app image dir> <version> <x86_64|aarch64> <output dir>
#
# Downloads appimagetool (into a temp dir) if it isn't on PATH.
set -euo pipefail
src="$1"; version="$2"; arch="$3"; out="$4"
root="$(cd "$(dirname "$0")/../.." && pwd)"
work="$(mktemp -d)"
app="$work/AppDir"
mkdir -p "$app" "$out"

cp -a "$src" "$app/visual-pakku"
cat > "$app/AppRun" <<'RUN'
#!/bin/sh
HERE="$(dirname "$(readlink -f "$0")")"
exec "$HERE/visual-pakku/bin/Visual Pakku" "$@"
RUN
chmod +x "$app/AppRun"
cat > "$app/visual-pakku.desktop" <<DESKTOP
[Desktop Entry]
Type=Application
Name=Visual Pakku
Comment=Minecraft modpack manager built on Pakku
Exec=visual-pakku
Icon=visual-pakku
Categories=Game;
Terminal=false
X-AppImage-Version=$version
DESKTOP
cp "$root/desktop/src/main/resources/icons/app-256.png" "$app/visual-pakku.png"
cp "$app/visual-pakku.png" "$app/.DirIcon"

tool="$(command -v appimagetool || true)"
if [ -z "$tool" ]; then
  # a fixed release, checked against its published SHA-256: the "continuous" build changes under us
  appimagetool_version=1.9.1
  case "$arch" in
    x86_64)  appimagetool_sha256=ed4ce84f0d9caff66f50bcca6ff6f35aae54ce8135408b3fa33abfc3cb384eb0 ;;
    aarch64) appimagetool_sha256=f0837e7448a0c1e4e650a93bb3e85802546e60654ef287576f46c71c126a9158 ;;
    *) echo "no pinned appimagetool for $arch" >&2; exit 1 ;;
  esac
  tool="$work/appimagetool"
  curl -fsSL -o "$tool" "https://github.com/AppImage/appimagetool/releases/download/$appimagetool_version/appimagetool-$arch.AppImage"
  echo "$appimagetool_sha256  $tool" | sha256sum -c - >/dev/null || { echo "appimagetool checksum mismatch" >&2; exit 1; }
  chmod +x "$tool"
fi
label=$([ "$arch" = "aarch64" ] && echo arm64 || echo x64)
target="$out/Visual-Pakku-$version-linux-$label.AppImage"
# extract-and-run: CI runners have no FUSE
APPIMAGE_EXTRACT_AND_RUN=1 ARCH="$arch" "$tool" --no-appstream "$app" "$target"
echo "$target"
