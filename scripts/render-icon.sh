#!/usr/bin/env bash
# Renders the app icon's PNG from its source, webadmin/public/favicon.svg (openspec change app-icon, design.md,
# decision 2). Only the home-screen icon of the web UI is a PNG; the frame's launcher icons are vector drawables that
# checkAppIcon compares with the source. The corners are filled with the tile's colour, because iOS expects an opaque
# square and applies its own mask. Run it after changing favicon.svg and commit the PNG with it.
# Needs Inkscape 1.x.
set -euo pipefail

root="$(cd "$(dirname "$0")/.." && pwd)"
src="$root/webadmin/public/favicon.svg"
out="$root/webadmin/public/apple-touch-icon.png"

command -v inkscape > /dev/null || { echo "Inkscape 1.x not found (see the head of this script)" >&2; exit 1; }
# Inkscape prints GTK warnings also when all is well, so its output is shown only when it fails. It can end with 0
# without having written the file.
log=$(mktemp)
png=$(mktemp --suffix=.png)
trap 'rm -f "$log" "$png"' EXIT
if ! inkscape "$src" --export-width=180 --export-height=180 --export-type=png \
  --export-background="#151514" --export-background-opacity=1 --export-filename="$png" > "$log" 2>&1 ||
  [ ! -s "$png" ]; then
  cat "$log" >&2
  echo "Inkscape could not render $src" >&2
  exit 1
fi
cat "$png" > "$out"
echo "wrote $out"
