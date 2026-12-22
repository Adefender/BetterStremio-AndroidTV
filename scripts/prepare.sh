#!/usr/bin/env bash
# Gathers everything the APK bundles but the repo does not commit:
#   - nodejs-mobile's libnode.so + headers
#   - the BetterStremio web UI, built in production mode from its published source
# Stremio's server.js is not among them: the app downloads it itself (ServerFile.kt).
# Then copies them where Gradle picks them up (app/libnode, app/src/main/assets-gen).
#
# Usage: scripts/prepare.sh [--rebuild-web]
# Env:   BETTERSTREMIO_DIR (default M:/Git/BetterStremio)
#        WEB_REF           (default origin/development; use a commit that is pushed)
#        NODEJS_MOBILE_VERSION (default v18.20.4)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CACHE="$ROOT/.cache"
BETTERSTREMIO_DIR="${BETTERSTREMIO_DIR:-M:/Git/BetterStremio}"
WEB_REF="${WEB_REF:-origin/development}"
NODEJS_MOBILE_VERSION="${NODEJS_MOBILE_VERSION:-v18.20.4}"
REBUILD_WEB=0
[ "${1:-}" = "--rebuild-web" ] && REBUILD_WEB=1

mkdir -p "$CACHE"

# 1. nodejs-mobile prebuilt runtime.
NM_DIR="$CACHE/nodejs-mobile-$NODEJS_MOBILE_VERSION"
if [ ! -f "$NM_DIR/bin/arm64-v8a/libnode.so" ]; then
    echo "> Downloading nodejs-mobile $NODEJS_MOBILE_VERSION"
    curl -sSL --fail -o "$CACHE/nodejs-mobile.zip" \
        "https://github.com/nodejs-mobile/nodejs-mobile/releases/download/$NODEJS_MOBILE_VERSION/nodejs-mobile-$NODEJS_MOBILE_VERSION-android.zip"
    rm -rf "$NM_DIR" && mkdir -p "$NM_DIR"
    unzip -q "$CACHE/nodejs-mobile.zip" -d "$NM_DIR"
    rm "$CACHE/nodejs-mobile.zip"
fi
rm -rf "$ROOT/app/libnode"
mkdir -p "$ROOT/app/libnode"
cp -r "$NM_DIR/bin" "$NM_DIR/include" "$ROOT/app/libnode/"

# 2. Web UI: production build of a published BetterStremio commit, so that the source of what a release contains is public
#    (the GPL asks for it). It is built in a clone of our own; only node_modules is shared, through a link.
WEB_OUT="$CACHE/web"
WEB_SRC="$CACHE/web-src"
if [ "$REBUILD_WEB" = 1 ] || [ ! -f "$WEB_OUT/index.html" ]; then
    COMMIT="$(git -C "$BETTERSTREMIO_DIR" rev-parse "$WEB_REF")"
    echo "> Building web UI from BetterStremio $COMMIT"
    [ -d "$WEB_SRC/.git" ] || git clone -q --no-checkout "$BETTERSTREMIO_DIR" "$WEB_SRC"
    git -C "$WEB_SRC" fetch -q "$BETTERSTREMIO_DIR" "$WEB_REF"
    git -C "$WEB_SRC" checkout -q --detach "$COMMIT"
    if [ ! -e "$WEB_SRC/node_modules" ]; then
        powershell -NoProfile -Command "New-Item -ItemType Junction -Path '$(cygpath -w "$WEB_SRC")\\node_modules' -Target '$(cygpath -w "$BETTERSTREMIO_DIR")\\node_modules' | Out-Null"
    fi
    rm -rf "$WEB_OUT"
    (cd "$WEB_SRC" && node node_modules/webpack/bin/webpack.js --mode production --output-path "$(cygpath -m "$WEB_OUT")")
fi

# 3. Assemble the node project assets.
DEST="$ROOT/app/src/main/assets-gen/nodejs-project"
rm -rf "$ROOT/app/src/main/assets-gen"
mkdir -p "$DEST"
cp "$ROOT/nodejs-project/main.js" "$ROOT/nodejs-project/android-shell.js" "$DEST/"
mkdir -p "$DEST/web"
(cd "$WEB_OUT" && find . -type f ! -name '*.map' -print0 | \
    while IFS= read -r -d '' f; do mkdir -p "$DEST/web/$(dirname "$f")"; cp "$f" "$DEST/web/$f"; done)

echo "> Assets ready: $(du -sh "$DEST" | cut -f1) in app/src/main/assets-gen/nodejs-project"
