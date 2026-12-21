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

    // ---- Visible D-pad focus ----------------------------------------------------------
    var style = document.createElement('style');
    style.textContent = [
        // Only for keyboard/D-pad focus; mouse and touch stay unchanged.
        ':focus-visible { outline: 3px solid #7b5bf5 !important; outline-offset: 2px !important; }',
        'html.android-tv *:focus-visible { box-shadow: 0 0 0 3px rgba(123, 91, 245, 0.55) !important; }',
    ].join('\n');
    (document.head || document.documentElement).appendChild(style);
    document.documentElement.classList.add('android-tv');
})();
