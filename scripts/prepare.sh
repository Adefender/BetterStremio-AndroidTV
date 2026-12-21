#!/usr/bin/env bash
# Gathers everything the APK bundles but the repo does not commit:
#   - Stremio's streaming server (server.js, official "android" build from dl.strem.io)
#   - nodejs-mobile's libnode.so + headers
#   - the BetterStremio web UI, built in production mode from its own repo
# Then copies them where Gradle picks them up (app/libnode, app/src/main/assets-gen).
#
# Usage: scripts/prepare.sh [--rebuild-web]
# Env:   BETTERSTREMIO_DIR (default M:/Git/BetterStremio)
#        SERVER_VERSION    (default v4.20.12)
#        NODEJS_MOBILE_VERSION (default v18.20.4)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
CACHE="$ROOT/.cache"
BETTERSTREMIO_DIR="${BETTERSTREMIO_DIR:-M:/Git/BetterStremio}"
SERVER_VERSION="${SERVER_VERSION:-v4.20.12}"
NODEJS_MOBILE_VERSION="${NODEJS_MOBILE_VERSION:-v18.20.4}"
REBUILD_WEB=0
[ "${1:-}" = "--rebuild-web" ] && REBUILD_WEB=1

mkdir -p "$CACHE/server"

# 1. server.js: Stremio's own server, downloaded from Stremio. Never committed.
SERVER_JS="$CACHE/server/server-android-$SERVER_VERSION.js"
if [ ! -s "$SERVER_JS" ]; then
    echo "> Downloading server.js $SERVER_VERSION (android build)"
    curl -sSL --fail -o "$SERVER_JS.tmp" "https://dl.strem.io/server/$SERVER_VERSION/android/server.js"
    mv "$SERVER_JS.tmp" "$SERVER_JS"
fi

# 2. nodejs-mobile prebuilt runtime.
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

# 3. Web UI: production build of BetterStremio, written into our cache (not its repo).
WEB_OUT="$CACHE/web"
if [ "$REBUILD_WEB" = 1 ] || [ ! -f "$WEB_OUT/index.html" ]; then
    echo "> Building web UI from $BETTERSTREMIO_DIR"
    rm -rf "$WEB_OUT"
    (cd "$BETTERSTREMIO_DIR" && node node_modules/webpack/bin/webpack.js --mode production --output-path "$WEB_OUT")
fi

# 4. Assemble the node project assets.
DEST="$ROOT/app/src/main/assets-gen/nodejs-project"
rm -rf "$ROOT/app/src/main/assets-gen"
mkdir -p "$DEST"
cp "$ROOT/nodejs-project/main.js" "$ROOT/nodejs-project/android-shell.js" "$DEST/"
cp "$SERVER_JS" "$DEST/server.js"
mkdir -p "$DEST/web"
(cd "$WEB_OUT" && find . -type f ! -name '*.map' -print0 | \
    while IFS= read -r -d '' f; do mkdir -p "$DEST/web/$(dirname "$f")"; cp "$f" "$DEST/web/$f"; done)

echo "> Assets ready: $(du -sh "$DEST" | cut -f1) in app/src/main/assets-gen/nodejs-project"
