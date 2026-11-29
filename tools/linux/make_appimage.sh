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
  tool="$work/appimagetool"
  curl -fsSL -o "$tool" "https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-$arch.AppImage"
  chmod +x "$tool"
fi
label=$([ "$arch" = "aarch64" ] && echo arm64 || echo x64)
target="$out/Visual-Pakku-$version-linux-$label.AppImage"
# extract-and-run: CI runners have no FUSE
APPIMAGE_EXTRACT_AND_RUN=1 ARCH="$arch" "$tool" --no-appstream "$app" "$target"
echo "$target"
