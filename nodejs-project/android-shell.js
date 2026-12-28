// Injected into the BetterStremio web UI before the app bundle (see main.js).
//
// stremio-web's useShell() looks for `window.chrome.webview` (the WebView2 IPC that
// stremio-shell-ng exposes on Windows). We provide the same shape on top of the
// `AndroidShell` @JavascriptInterface, so the UI switches to ShellVideo and drives the
// native ExoPlayer with the mpv-style protocol, without any web UI changes.
(function () {
    'use strict';
    var native = window.AndroidShell;
    if (!native) return;

    var listeners = [];
    window.chrome = window.chrome || {};
    window.chrome.webview = {
        postMessage: function (message) {
            native.postMessage(typeof message === 'string' ? message : JSON.stringify(message));
        },
        addEventListener: function (type, listener) {
            if (type === 'message' && typeof listener === 'function') listeners.push(listener);
        },
        removeEventListener: function (type, listener) {
            listeners = listeners.filter(function (l) { return l !== listener; });
        },
    };

    // Called by native code with a JSON string.
    window.__androidShellDispatch = function (data) {
        listeners.slice().forEach(function (listener) {
            try { listener({ data: data }); } catch (e) { console.error('AndroidShell listener', e); }
        });
    };

    // ---- Back key support -------------------------------------------------------------
    // Native sends a real Escape key first (closes popups, menus, modals, the player).
    // Then it asks here whether anything reacted; if not, it navigates back or exits.
    var backMark = null;
    var observer = new MutationObserver(function (records) {
        if (backMark === null) return;
        for (var i = 0; i < records.length; i++) {
            if (records[i].removedNodes.length > 0) { backMark.changed = true; return; }
        }
    });
    function startObserver() {
        observer.observe(document.documentElement, { childList: true, subtree: true });
    }
    if (document.documentElement) startObserver();
    else document.addEventListener('DOMContentLoaded', startObserver);

    // Popups cancel the Escape keydown (preventDefault) instead of removing nodes.
    window.addEventListener('keydown', function (event) {
        if (backMark !== null && event.key === 'Escape') backMark.event = event;
    }, true);

    window.__androidBackBegin = function () {
        backMark = { changed: false, hash: location.hash };
    };
    // Returns 'handled', 'back' or 'exit'.
    window.__androidBackEnd = function () {
        var mark = backMark;
        backMark = null;
        if (!mark) return 'back';
        if (mark.changed || mark.hash !== location.hash) return 'handled';
        if (mark.event && mark.event.defaultPrevented) return 'handled';
        var route = location.hash.replace(/^#/, '').split('?')[0];
        if (route === '' || route === '/' || route === '/board') return 'exit';
        history.back();
        return 'back';
    };

    if (navigator.userAgent.indexOf('LumierePhone/') !== -1) phone();
    else tv();

    function tv() {
        // ---- Visible D-pad focus ----------------------------------------------------------
        var style = document.createElement('style');
        style.textContent = [
            // Only for keyboard/D-pad focus; mouse and touch stay unchanged.
            ':focus-visible { outline: 3px solid #7b5bf5 !important; outline-offset: 2px !important; }',
            'html.android-tv *:focus-visible { box-shadow: 0 0 0 3px rgba(123, 91, 245, 0.55) !important; }',
        ].join('\n');
        (document.head || document.documentElement).appendChild(style);
        document.documentElement.classList.add('android-tv');
    }

    // ---- Touch in the player ----------------------------------------------------------
    // The page's player is made for a mouse: a click pauses. On the phone a tap shows or hides the
    // controls, a double tap seeks (pauses in the middle), sliding up or down changes brightness (left)
    // or volume (right), and holding plays at 2x, which is the page's own.
    function phone() {
        var TAP_MS = 300, DOUBLE_MS = 280, SLOP = 12, EDGE = 0.1;
        var touch = null, lastTap = null, tapTimer = null;

        function invoke() {
            native.postMessage(JSON.stringify({ id: 0, type: 6, args: Array.prototype.slice.call(arguments) }));
        }
        function onVideo(target) {
            return location.hash.indexOf('#/player') === 0 && target.closest &&
                target.closest('[class*="player-container"]') !== null &&
                target.closest('[class*="video-layer"], [class*="buffering-layer"], [class*="background-layer"]') !== null;
        }
        function mouse(target, type, extra) {
            var options = { bubbles: true, cancelable: true, view: window, button: 0 };
            for (var key in extra) options[key] = extra[key];
            target.dispatchEvent(new MouseEvent(type, options));
        }
        function release() {
            if (touch && touch.pressed) mouse(touch.target, 'mouseup');
            if (touch) touch.pressed = false;
        }
        function toggleControls(target, wereHidden) {
            if (!target.isConnected) return;
            if (wereHidden) mouse(target, 'mousemove');
            // React turns this into the player's mouse leave, which hides them.
            else mouse(target, 'mouseout', { relatedTarget: null });
        }

        window.addEventListener('touchstart', function (event) {
            if (event.touches.length !== 1) { release(); touch = null; return; }
            if (!onVideo(event.target)) { touch = null; return; }
            var point = event.touches[0];
            var player = event.target.closest('[class*="player-container"]');
            touch = {
                target: event.target, x: point.clientX, y: point.clientY, at: Date.now(), moved: false, slide: null, pressed: true,
                hidden: /overlayHidden/.test(player.className),
            };
            // Closes open menus and starts the hold for 2x.
            mouse(event.target, 'mousedown');
        }, { capture: true, passive: true });

        window.addEventListener('touchmove', function (event) {
            if (!touch) return;
            event.preventDefault();
            var point = event.touches[0];
            var dx = point.clientX - touch.x, dy = point.clientY - touch.y;
            if (!touch.moved && Math.max(Math.abs(dx), Math.abs(dy)) > SLOP) {
                touch.moved = true;
                var held = Date.now() - touch.at > 400;
                if (!held) release();
                // Slides from the very top or bottom are Android's own.
                var inside = touch.y > innerHeight * EDGE && touch.y < innerHeight * (1 - EDGE);
                if (!held && inside && Math.abs(dy) > Math.abs(dx)) {
                    touch.slide = touch.x < innerWidth / 2 ? 'brightness' : 'volume';
                    touch.y = point.clientY;
                    dy = 0;
                    invoke('phone-slide', touch.slide, 'start');
                }
            }
            // A slide over 70% of the height covers the whole range.
            if (touch.slide) invoke('phone-slide', touch.slide, 'move', -dy / (innerHeight * 0.7));
        }, { capture: true, passive: false });

        window.addEventListener('touchend', function (event) {
            if (!touch) return;
            // No click follows, so the page doesn't pause.
            event.preventDefault();
            var ended = touch;
            release();
            touch = null;
            if (ended.slide) return invoke('phone-slide', ended.slide, 'end');
            if (ended.moved || Date.now() - ended.at > TAP_MS) return;
            var part = ended.x / innerWidth;
            var side = part < 0.35 ? 'back' : part > 0.65 ? 'forward' : 'middle';
            if (lastTap && Date.now() - lastTap.at < DOUBLE_MS && lastTap.side === side) {
                clearTimeout(tapTimer);
                // Further taps at the sides keep seeking.
                lastTap = side === 'middle' ? null : { at: Date.now() + 250, side: side };
                return invoke('phone-double-tap', side);
            }
            lastTap = { at: Date.now(), side: side };
            clearTimeout(tapTimer);
            tapTimer = setTimeout(function () { toggleControls(ended.target, ended.hidden); }, DOUBLE_MS);
        }, { capture: true, passive: false });

        window.addEventListener('touchcancel', function () {
            if (touch && touch.slide) invoke('phone-slide', touch.slide, 'end');
            release();
            touch = null;
        }, true);
        // Holding would open the desktop's right-click menu.
        window.addEventListener('contextmenu', function (event) {
            if (onVideo(event.target)) { event.preventDefault(); event.stopPropagation(); }
        }, true);
    }
})();
