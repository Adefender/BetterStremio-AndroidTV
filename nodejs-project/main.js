// Entry point for the embedded Node.js runtime (nodejs-mobile).
//
// 1. Serves the bundled BetterStremio web UI on http://127.0.0.1:11480 (like the
//    `--webui-url=http://localhost:8080` dev server used with stremio-shell-ng),
//    injecting /android-shell.js so the UI sees a shell transport.
// 2. Starts Stremio's own streaming server (server.js) on 127.0.0.1:11470.
//
// argv: node main.js <filesDir> <cacheDir> <server.js, downloaded by the app (ServerFile.kt)>
'use strict';

const http = require('http');
const fs = require('fs');
const path = require('path');

const filesDir = process.argv[2] || __dirname;
const cacheDir = process.argv[3] || path.join(filesDir, 'cache');
const serverPath = process.argv[4] || path.join(__dirname, 'server.js');

const WEB_PORT = 11480;
const WEB_ROOT = path.join(__dirname, 'web');
const SHIM_PATH = path.join(__dirname, 'android-shell.js');

process.env.APP_PATH = process.env.APP_PATH || path.join(filesDir, 'stremio-server');
process.env.HOME = process.env.HOME || filesDir;
process.env.TMPDIR = process.env.TMPDIR || cacheDir;
process.env.NO_CORS = '1';
// Nothing to discover on the TV itself; avoids SSDP/mDNS scanning.
process.env.CASTING_DISABLED = '1';

for (const dir of [process.env.APP_PATH, cacheDir]) {
    try { fs.mkdirSync(dir, { recursive: true }); } catch (e) { /* exists */ }
}

process.on('uncaughtException', (err) => {
    console.error('[main] uncaughtException', err && err.stack || err);
});
process.on('unhandledRejection', (err) => {
    console.error('[main] unhandledRejection', err && err.stack || err);
});

const MIME = {
    '.html': 'text/html; charset=utf-8',
    '.js': 'text/javascript; charset=utf-8',
    '.mjs': 'text/javascript; charset=utf-8',
    '.css': 'text/css; charset=utf-8',
    '.json': 'application/json; charset=utf-8',
    '.wasm': 'application/wasm',
    '.svg': 'image/svg+xml',
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.gif': 'image/gif',
    '.webp': 'image/webp',
    '.ico': 'image/x-icon',
    '.woff': 'font/woff',
    '.woff2': 'font/woff2',
    '.ttf': 'font/ttf',
    '.otf': 'font/otf',
    '.txt': 'text/plain; charset=utf-8',
    '.webmanifest': 'application/manifest+json',
};

// Reported to the native app on /android-status. null = not checked yet.
const status = { serverPortBusy: null };

let indexHtml = null;
function getIndexHtml() {
    if (indexHtml === null) {
        const raw = fs.readFileSync(path.join(WEB_ROOT, 'index.html'), 'utf8');
        // Must run before the app bundle so useShell() finds window.chrome.webview.
        indexHtml = raw.replace(/<head([^>]*)>/i, '<head$1><script src="/android-shell.js"></script>');
    }
    return indexHtml;
}

const webServer = http.createServer((req, res) => {
    try {
        const url = new URL(req.url, 'http://127.0.0.1');
        let pathname = decodeURIComponent(url.pathname);

        if (pathname === '/android-status') {
            res.writeHead(200, { 'Content-Type': MIME['.json'], 'Cache-Control': 'no-store' });
            return res.end(JSON.stringify(status));
        }
        if (pathname === '/android-shell.js') {
            res.writeHead(200, { 'Content-Type': MIME['.js'], 'Cache-Control': 'no-cache' });
            return fs.createReadStream(SHIM_PATH).pipe(res);
        }
        // The files are already on the device. Its cache would only show the old UI after an app update;
        // a 404 also makes the browser drop one that is installed.
        if (pathname === '/service-worker.js') {
            res.writeHead(404);
            return res.end('Not found');
        }
        if (pathname === '/' || pathname === '/index.html') {
            res.writeHead(200, { 'Content-Type': MIME['.html'], 'Cache-Control': 'no-cache' });
            return res.end(getIndexHtml());
        }

        const filePath = path.normalize(path.join(WEB_ROOT, pathname));
        if (!filePath.startsWith(WEB_ROOT)) {
            res.writeHead(403);
            return res.end();
        }
        fs.stat(filePath, (err, stat) => {
            if (err || !stat.isFile()) {
                res.writeHead(404);
                return res.end('Not found');
            }
            const type = MIME[path.extname(filePath).toLowerCase()] || 'application/octet-stream';
            // Commit-hashed bundle paths can be cached forever.
            const cache = /\/[0-9a-f]{40}\//.test(pathname) ? 'public, max-age=31536000, immutable' : 'no-cache';
            res.writeHead(200, { 'Content-Type': type, 'Content-Length': stat.size, 'Cache-Control': cache });
            fs.createReadStream(filePath).pipe(res);
        });
    } catch (e) {
        res.writeHead(500);
        res.end(String(e));
    }
});

webServer.listen(WEB_PORT, '127.0.0.1', () => {
    console.log('[main] web UI on http://127.0.0.1:' + WEB_PORT);
});

// The official "android" server.js build expects a native `android_bridge` binding that
// the official app links into Node. It is only used to run ffmpeg/ffprobe natively for
// HLS transcoding. We play files directly with ExoPlayer, so provide a stub that makes
// those requests fail fast instead of hanging.
const realLinkedBinding = process._linkedBinding;
const bridgeListeners = {};
const androidBridgeStub = {
    dispatch(event, data) {
        let payload = {};
        try { payload = JSON.parse(data); } catch (e) { /* ignore */ }
        if (event === 'ffmpeg' || event === 'ffprobe') {
            const reply = bridgeListeners[event + ':result'];
            const result = { id: payload.id, error: 'ffmpeg is not available in BetterStremio for Android TV' };
            if (reply) setImmediate(() => reply(JSON.stringify(result)));
        }
    },
    setListener(event, cb) {
        bridgeListeners[event] = cb;
    },
};
process._linkedBinding = function (name) {
    if (name === 'android_bridge') return androidBridgeStub;
    return realLinkedBinding.apply(this, arguments);
};

console.log('[main] node', process.version, process.platform, process.arch, 'APP_PATH=' + process.env.APP_PATH);

// server.js hard-codes port 11470. If another app (the official Stremio app's background
// ServerService) already holds it, our UI would silently use that server instead.
// Detect it so the native side can warn.
function isPortFree(port) {
    return new Promise((resolve) => {
        const probe = require('net').createServer();
        probe.once('error', () => resolve(false));
        probe.listen(port, () => probe.close(() => resolve(true)));
    });
}

// Appears under this name only once it is complete.
function serverFile() {
    return new Promise((resolve) => {
        const look = () => fs.existsSync(serverPath) ? resolve() : setTimeout(look, 500);
        look();
    });
}

serverFile().then(() => isPortFree(11470)).then((free) => {
    status.serverPortBusy = !free;
    if (!free) console.error('[main] port 11470 is already in use by another app; the UI will use that server');
    try {
        require(serverPath);
        console.log('[main] server.js loaded');
    } catch (e) {
        console.error('[main] failed to start server.js', e && e.stack || e);
    }
});
