/*
 * Injected into every page of gamer520.com.
 *
 *  1. removes ad / promo blocks and blocks popup windows
 *  2. neutralises the site's "don't scrape me" debugger trap
 *  3. finds QR codes, reports them to the app, marks recognised ones
 *  4. turns a long press on any image into a QR recognition request
 */
(function () {
  'use strict';

  var W = window;
  var VERSION = 3;

  if (W.__G520 && W.__G520.version >= VERSION) {
    try { W.__G520.rescan(false); } catch (e) {}
    return;
  }

  var cfg = W.__G520Cfg || { adblock: true, autoScan: true };
  var API = W.G520App || null;

  function send(name, payload) {
    try {
      if (API && typeof API[name] === 'function') API[name](JSON.stringify(payload));
    } catch (e) {}
  }

  // ---------------------------------------------------------------- site traps
  try {
    var nativeAlert = W.alert;
    W.alert = function (msg) {
      if (msg && String(msg).indexOf('扒') >= 0) return; // anti-scraping alert
      try { if (nativeAlert) nativeAlert.call(W, msg); } catch (e) {}
    };
  } catch (e) {}

  try { W.close = function () {}; } catch (e) {}

  try {
    W.open = function (url) {
      try {
        // only follow a window.open that comes from a real tap
        if (url && W.navigator && W.navigator.userActivation &&
            W.navigator.userActivation.isActive) {
          W.location.href = url;
        }
      } catch (e) {}
      return null;
    };
  } catch (e) {}

  // The "立即下载" button uses target=_blank; always keep it inside this WebView.
  document.addEventListener('click', function (e) {
    try {
      var node = e.target;
      while (node && node.nodeType === 1 && node.tagName !== 'A') node = node.parentNode;
      if (!node || node.tagName !== 'A') return;
      if (node.getAttribute('target') !== '_blank') return;
      var href = node.getAttribute('href') || '';
      if (/^https?:/i.test(href)) node.setAttribute('target', '_self');
    } catch (err) {}
  }, true);

  // ---------------------------------------------------------------- ad hiding
  var AD_SELECTOR = [
    '.widget-adss', '.widget_ads', '.adsbg', '.asr', 'ins.adsbygoogle',
    'iframe[src*="googlesyndication"]', 'iframe[src*="doubleclick"]',
    'iframe[src*="adservice"]', 'iframe[src*="adsystem"]',
    '.popup-signup', '#popup-signup', '.dimmer', '.rollbar',
    '.brand-badge-card', '.float-ad', '.floating-ad', '.fixed-ad',
    '[id*="adsbygoogle"]', '[class*="adsbygoogle"]',
    'a[href*="bobopai.com"]', 'a[href*="laoquzhang.com"]',
    '.site-notice', '.notice-bar', '.notice-popup'
  ].join(',');

  var AD_CSS = AD_SELECTOR + '{display:none !important;height:0 !important;' +
      'min-height:0 !important;margin:0 !important;padding:0 !important;' +
      'overflow:hidden !important;}';

  function baseCss() {
    var el = document.getElementById('g520-style');
    if (el) return el;
    el = document.createElement('style');
    el.id = 'g520-style';
    el.textContent =
        '.g520-qr-ok{outline:3px solid #22c55e !important;outline-offset:3px !important;' +
        'border-radius:6px !important;box-shadow:0 0 0 6px rgba(34,197,94,.16) !important;}' +
        '.g520-press{outline:3px solid #f59e0b !important;outline-offset:3px !important;}';
    (document.head || document.documentElement).appendChild(el);
    return el;
  }

  function hideAds() {
    try {
      var nodes = document.querySelectorAll(AD_SELECTOR);
      for (var i = 0; i < nodes.length; i++) {
        if (nodes[i] && nodes[i].style) {
          nodes[i].style.setProperty('display', 'none', 'important');
        }
      }
    } catch (e) {}
  }

  function applyAdblock(on) {
    try {
      var el = document.getElementById('g520-adblock');
      if (on) {
        if (!el) {
          el = document.createElement('style');
          el.id = 'g520-adblock';
          el.textContent = AD_CSS;
          (document.head || document.documentElement).appendChild(el);
        }
        hideAds();
      } else if (el && el.parentNode) {
        el.parentNode.removeChild(el);
      }
    } catch (e) {}
  }

  // ---------------------------------------------------------------- QR scanning
  var QR_HINT = /(qrserver|qr-code|qrcode|qr_code|erweima|ewm|\u4e8c\u7ef4\u7801|\u626b\u4e00\u626b)/i;

  function absolute(u) {
    try { return new URL(u, location.href).href; } catch (e) { return u || ''; }
  }

  function imageSrc(img) {
    var src = img.currentSrc || img.src || '';
    if (!src || src.indexOf('data:') === 0) {
      src = img.getAttribute('data-src') || img.getAttribute('data-original') ||
            img.getAttribute('data-lazy-src') || img.getAttribute('src') || '';
    }
    if (!src || src.indexOf('data:') === 0) return '';
    return absolute(src);
  }

  function collect(includeMaybe) {
    var list = [];
    var seen = {};
    var imgs = document.images || [];
    for (var i = 0; i < imgs.length; i++) {
      var img = imgs[i];
      var src = imageSrc(img);
      if (!src || seen[src]) continue;

      var hint = QR_HINT.test(
          src + ' ' + (img.alt || '') + ' ' + (img.id || '') + ' ' +
          (img.className || '') +
          ' ' + ((img.parentNode && img.parentNode.className) || ''));
      var rect = img.getBoundingClientRect();
      var square = rect.width >= 60 &&
          Math.abs(rect.width - rect.height) <= Math.max(4, rect.width * 0.12);

      if (!hint && !(includeMaybe && square)) continue;

      seen[src] = 1;
      list.push({
        src: src,
        alt: String(img.alt || '').slice(0, 100),
        strong: hint ? 1 : 0
      });
      if (list.length >= 24) break;
    }
    return list;
  }

  function scan(includeMaybe, force) {
    try {
      if (!force && cfg.autoScan === false) return;
      var list = collect(includeMaybe === true);
      if (list.length) send('scan', list);
    } catch (e) {}
  }

  // ---------------------------------------------------------------- long press
  var pressTimer = null;
  var pressTarget = null;
  var startX = 0;
  var startY = 0;

  function imageOf(node) {
    while (node && node.nodeType === 1) {
      if (node.tagName === 'IMG') return node;
      node = node.parentNode;
    }
    return null;
  }

  function longPress(img) {
    if (!img) return;
    var src = imageSrc(img);
    if (!src) return;
    try {
      img.classList.add('g520-press');
      setTimeout(function () { img.classList.remove('g520-press'); }, 900);
    } catch (e) {}
    send('longPress', { src: src, alt: String(img.alt || '').slice(0, 100) });
  }

  document.addEventListener('touchstart', function (e) {
    if (!e.touches || e.touches.length !== 1) return;
    var img = imageOf(e.target);
    if (!img) return;
    pressTarget = img;
    startX = e.touches[0].clientX;
    startY = e.touches[0].clientY;
    clearTimeout(pressTimer);
    pressTimer = setTimeout(function () {
      if (pressTarget) longPress(pressTarget);
      pressTarget = null;
    }, 450);
  }, { passive: true });

  document.addEventListener('touchmove', function (e) {
    if (!pressTarget || !e.touches || !e.touches.length) return;
    if (Math.abs(e.touches[0].clientX - startX) > 12 ||
        Math.abs(e.touches[0].clientY - startY) > 12) {
      clearTimeout(pressTimer);
      pressTarget = null;
    }
  }, { passive: true });

  document.addEventListener('touchend', function () {
    clearTimeout(pressTimer);
    pressTarget = null;
  }, { passive: true });

  document.addEventListener('contextmenu', function (e) {
    var img = imageOf(e.target);
    if (img) {
      e.preventDefault();
      e.stopPropagation();
      longPress(img);
    }
  }, true);

  // ---------------------------------------------------------------- page hooks
  function mark(src, ok) {
    try {
      var imgs = document.images || [];
      for (var i = 0; i < imgs.length; i++) {
        if (imageSrc(imgs[i]) === src) {
          imgs[i].classList.add(ok ? 'g520-qr-ok' : 'g520-press');
        }
      }
    } catch (e) {}
  }

  W.__G520 = {
    version: VERSION,
    rescan: function (force) {
      try {
        baseCss();
        applyAdblock(cfg.adblock !== false);
        scan(true, force !== false);
      } catch (e) {}
    },
    setAdblock: function (on) {
      cfg.adblock = !!on;
      applyAdblock(!!on);
    },
    setConfig: function (next) {
      if (!next) return;
      if (typeof next.autoScan === 'boolean') cfg.autoScan = next.autoScan;
      if (typeof next.adblock === 'boolean') {
        cfg.adblock = next.adblock;
        applyAdblock(next.adblock);
      }
      if (next.autoScan) scan(true, true);
    },
    mark: mark
  };

  baseCss();
  applyAdblock(cfg.adblock !== false);

  setTimeout(function () { scan(true, false); }, 300);
  setTimeout(function () { scan(false, false); }, 1600);
  setTimeout(function () { scan(false, false); }, 4200);

  var scanTimer = null;
  try {
    new MutationObserver(function () {
      if (cfg.adblock !== false) hideAds();
      if (cfg.autoScan === false) return;
      clearTimeout(scanTimer);
      scanTimer = setTimeout(function () { scan(false, false); }, 800);
    }).observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) {}

  W.addEventListener('load', function () {
    baseCss();
    applyAdblock(cfg.adblock !== false);
    scan(true, false);
  });
  W.addEventListener('pageshow', function () { scan(false, false); });
})();
