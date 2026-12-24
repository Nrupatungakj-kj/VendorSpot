(function () {
  var isLocalhost = location.hostname === 'localhost' || location.hostname === '127.0.0.1';
  if ('serviceWorker' in navigator && (window.isSecureContext || isLocalhost)) {
    window.addEventListener('load', function () {
      navigator.serviceWorker.register('/sw.js', { updateViaCache: 'none' }).catch(function () {});
    });
  }

  var statusPill = document.getElementById('networkStatusPill');
  var msgOnline = statusPill ? (statusPill.getAttribute('data-online') || 'Connected') : 'Connected';
  var msgOffline = statusPill ? (statusPill.getAttribute('data-offline') || 'No internet connection') : 'No internet connection';
  var msgRestored = statusPill ? (statusPill.getAttribute('data-restored') || 'Connection restored') : 'Connection restored';
  var restoreTimer = null;

  var offlineMain = document.querySelector('main[data-offline-page="true"]');
  var isOfflinePage = !!offlineMain;
  var retryBtn = document.getElementById('retryConnectionBtn');
  var retryStatus = document.getElementById('offlineRetryStatus');
  var msgReconnecting = retryStatus ? (retryStatus.getAttribute('data-reconnecting') || 'Checking connection...') : 'Checking connection...';
  var msgUnavailable = retryStatus ? (retryStatus.getAttribute('data-unavailable') || 'Server is currently unavailable. Please try again shortly.') : 'Server is currently unavailable. Please try again shortly.';
  var msgRestoring = retryStatus ? (retryStatus.getAttribute('data-restoring') || 'Connection restored. Loading page...') : 'Connection restored. Loading page...';

  var RECOVERY_COOLDOWN_MS = 3000;
  var RECOVERY_TS_KEY = 'vendorspot_last_recovery_ts';
  var isChecking = false;

  function renderNetworkState(state) {
    if (!statusPill) return;
    if (state === 'offline') {
      statusPill.textContent = msgOffline;
      statusPill.className = 'net-pill net-offline';
    } else if (state === 'restored') {
      statusPill.textContent = msgRestored;
      statusPill.className = 'net-pill net-restored';
      clearTimeout(restoreTimer);
      restoreTimer = setTimeout(function () {
        renderNetworkState('online');
      }, 3500);
    } else {
      statusPill.textContent = msgOnline;
      statusPill.className = 'net-pill net-online';
    }
  }

  function isSafePublicPath(pathname) {
    return pathname === '/'
      || pathname === '/zones'
      || pathname === '/zones/map';
  }

  function getSafeRecoveryTarget() {
    if (isSafePublicPath(window.location.pathname)) {
      return window.location.pathname + window.location.search + window.location.hash;
    }
    try {
      var params = new URLSearchParams(window.location.search);
      var returnTo = params.get('returnTo');
      if (returnTo && returnTo.charAt(0) === '/' && returnTo.indexOf('//') !== 0) {
        var parsed = new URL(returnTo, window.location.origin);
        if (parsed.origin === window.location.origin && isSafePublicPath(parsed.pathname)) {
          return parsed.pathname + parsed.search + parsed.hash;
        }
      }
    } catch (e) {}
    return '/';
  }

  function checkServerReachable(timeoutMs) {
    var ms = timeoutMs || 4000;
    var controller = (typeof AbortController !== 'undefined') ? new AbortController() : null;
    var timer = controller ? setTimeout(function () { controller.abort(); }, ms) : null;
    var opts = {
      method: 'GET',
      cache: 'no-store',
      credentials: 'omit',
      headers: { 'Accept': 'application/json' }
    };
    if (controller) {
      opts.signal = controller.signal;
    }
    return fetch('/health?_=' + Date.now(), opts)
      .then(function (res) {
        if (timer) clearTimeout(timer);
        if (!res || !res.ok) return false;
        var ct = res.headers ? (res.headers.get('content-type') || '') : '';
        if (ct.indexOf('application/json') === -1) return false;
        return res.json().then(function (body) {
          return !!(body && body.status === 'ok');
        }).catch(function () {
          return false;
        });
      })
      .catch(function () {
        if (timer) clearTimeout(timer);
        return false;
      });
  }

  function canAutoRecoverNow() {
    try {
      var last = parseInt(sessionStorage.getItem(RECOVERY_TS_KEY) || '0', 10);
      if (last && (Date.now() - last) < RECOVERY_COOLDOWN_MS) {
        return false;
      }
    } catch (e) {}
    return true;
  }

  function markRecoveryAttempt() {
    try {
      sessionStorage.setItem(RECOVERY_TS_KEY, String(Date.now()));
    } catch (e) {}
  }

  function attemptRecovery(manualTrigger) {
    if (isChecking) return;
    if (!manualTrigger && isOfflinePage && !canAutoRecoverNow()) {
      return;
    }
    isChecking = true;
    if (retryBtn) retryBtn.disabled = true;
    if (retryStatus) retryStatus.textContent = msgReconnecting;

    checkServerReachable(4000).then(function (reachable) {
      isChecking = false;
      if (reachable) {
        renderNetworkState('restored');
        if (isOfflinePage) {
          if (retryStatus) retryStatus.textContent = msgRestoring;
          markRecoveryAttempt();
          window.location.replace(getSafeRecoveryTarget());
          return;
        }
      } else {
        renderNetworkState('offline');
        if (retryStatus) retryStatus.textContent = msgUnavailable;
      }
      if (retryBtn) retryBtn.disabled = false;
    });
  }

  renderNetworkState(navigator.onLine ? 'online' : 'offline');
  window.addEventListener('offline', function () {
    renderNetworkState('offline');
    if (retryStatus) retryStatus.textContent = '';
  });
  window.addEventListener('online', function () {
    attemptRecovery(false);
  });

  if (retryBtn) {
    retryBtn.addEventListener('click', function () {
      attemptRecovery(true);
    });
  }

  // If the offline fallback page was loaded/reloaded while the browser reports online,
  // verify actual server reachability once and recover automatically (with cooldown guard).
  if (isOfflinePage && navigator.onLine) {
    attemptRecovery(false);
  }

  // Prevent misleading offline form submissions (never queue DB mutations offline)
  document.addEventListener('submit', function (e) {
    var form = e.target;
    if (!navigator.onLine && form && (form.method || '').toUpperCase() === 'POST') {
      e.preventDefault();
      var offlineWarn = statusPill ? (statusPill.getAttribute('data-offline-submit') || msgOffline) : msgOffline;
      alert(offlineWarn);
    }
  });

  // Notify SW on logout to ensure no non-shell cache remains
  var logoutForm = document.querySelector('form[action$="/logout"]');
  if (logoutForm && navigator.serviceWorker && navigator.serviceWorker.controller) {
    logoutForm.addEventListener('submit', function () {
      try {
        navigator.serviceWorker.controller.postMessage({ type: 'CLEAR_AUTH_STATE' });
      } catch (e) {}
    });
  }

  // Install prompt support (Android Chrome, Desktop Chrome/Edge) + manual instructions fallback
  var deferredPrompt = null;
  var installBtn = document.getElementById('pwaInstallBtn');
  var manualHint = document.getElementById('pwaManualHint');

  window.addEventListener('beforeinstallprompt', function (e) {
    e.preventDefault();
    deferredPrompt = e;
    if (installBtn) {
      installBtn.style.display = 'inline-flex';
    }
  });

  if (installBtn) {
    installBtn.addEventListener('click', function () {
      if (deferredPrompt) {
        deferredPrompt.prompt();
        deferredPrompt.userChoice.finally(function () {
          deferredPrompt = null;
          installBtn.style.display = 'none';
        });
      } else if (manualHint) {
        manualHint.style.display = manualHint.style.display === 'none' ? 'block' : 'none';
      }
    });
  }
})();
