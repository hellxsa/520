/* Functional test for assets/inject.js against the real gamer520 pages (jsdom). */
const fs = require('fs');
const path = require('path');
const { JSDOM } = require('jsdom');

const INJECT = fs.readFileSync('D:/520/Gamer520App/app/src/main/assets/inject.js', 'utf8');
const QR_PAGE = fs.readFileSync('D:/520/jsdomtest/qrpage.html', 'utf8');
const INDEX_PAGE = fs.readFileSync('D:/520/jsdomtest/index.html', 'utf8');

let failures = 0;

function check(name, ok, extra) {
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${extra === undefined ? '' : '  ->  ' + extra}`);
  if (!ok) failures++;
}

function load(html, url) {
  const dom = new JSDOM(html, {
    url,
    runScripts: 'outside-only',
    pretendToBeVisual: true,
  });
  const w = dom.window;
  const capture = { scans: [], presses: [], alerts: [], opens: 0 };
  w.G520App = {
    scan: (json) => capture.scans.push(...JSON.parse(json)),
    longPress: (json) => capture.presses.push(JSON.parse(json)),
    log: () => {},
  };
  w.__G520Cfg = { adblock: true, autoScan: true };
  w.alert = (msg) => capture.alerts.push(msg);
  w.eval(INJECT);
  return { dom, w, capture };
}

// ---------------------------------------------------------------- QR page
const qr = load(QR_PAGE, 'https://520.gamers520.com/42423.html');
const qrDoc = qr.w.document;
qr.w.__G520.rescan(true);

const reported = qr.capture.scans.filter((item) => item.src.includes('qrserver.com'));
check('QR page: 3 QR images reported', reported.length === 3, reported.length);

const decoded = reported.map((item) => {
  const u = new URL(item.src);
  return u.searchParams.get('data');
});
console.log('   extracted targets:');
decoded.forEach((d) => console.log('     ' + d));
check('baidu link extracted with pwd',
  decoded.some((d) => d === 'https://pan.baidu.com/s/1RiEdoriDSzb1idnNlYR2GQ?pwd=wpn4'));
check('quark link extracted',
  decoded.some((d) => d === 'https://pan.quark.cn/s/dff2a5a094c6'));
check('xunlei link extracted',
  decoded.some((d) => d && d.startsWith('https://pan.xunlei.com/')));
check('all reported items carry the hint flag',
  reported.every((item) => item.strong === 1));

// ad hiding
const adStyle = qrDoc.getElementById('g520-adblock');
check('adblock stylesheet injected', !!adStyle);
const promo = qrDoc.querySelector('.brand-badge-card');
const promoLink = qrDoc.querySelector('a[href*="laoquzhang.com"]');
check('promo card hidden', !promo || promo.style.display === 'none', promo && promo.style.display);
check('laoquzhang promo link hidden',
  !promoLink || promoLink.style.display === 'none', promoLink && promoLink.style.display);

// anti-scrape neutralisation
qr.w.alert('不要扒我了');
check('anti-scrape alert swallowed', qr.capture.alerts.length === 0, qr.capture.alerts.length);
qr.w.alert('普通提示');
check('normal alert still works', qr.capture.alerts.length === 1, qr.capture.alerts.length);
check('window.open blocked without a user gesture', qr.w.open('https://ad.example.com') === null);

// long press -> bridge
const qrImg = qrDoc.querySelector('.bdp-qrcode-box img');
const touch = new qr.w.Event('touchstart', { bubbles: true });
touch.touches = [{ clientX: 20, clientY: 20 }];
qrImg.dispatchEvent(touch);

setTimeout(() => {
  check('long press reports the image', qr.capture.presses.length === 1,
    JSON.stringify(qr.capture.presses.map((p) => p.src)));
  check('long press payload is the QR url',
    qr.capture.presses.length > 0 && qr.capture.presses[0].src.includes('qrserver.com'));

  // ---------------------------------------------------------------- index page
  const idx = load(INDEX_PAGE, 'https://www.gamer520.com/');
  const idxDoc = idx.w.document;
  idx.w.__G520.rescan(true);
  check('index: adblock stylesheet injected', !!idxDoc.getElementById('g520-adblock'));
  const rollbar = idxDoc.querySelector('.rollbar');
  check('index: floating rollbar hidden', !rollbar || rollbar.style.display === 'none');
  const popup = idxDoc.querySelector('#popup-signup');
  check('index: login popup hidden', !popup || popup.style.display === 'none');
  check('index: no QR false positives',
    idx.capture.scans.filter((s) => s.strong === 1).length === 0,
    JSON.stringify(idx.capture.scans.slice(0, 3)));
  check('index: rescan api exists', typeof idx.w.__G520.rescan === 'function');
  check('index: setAdblock toggles off',
    (idx.w.__G520.setAdblock(false), !idxDoc.getElementById('g520-adblock')));

  qr.dom.window.close();
  idx.dom.window.close();

  console.log(failures === 0 ? '\nALL TESTS PASSED' : `\n${failures} TEST(S) FAILED`);
  process.exit(failures === 0 ? 0 : 1);
}, 700);
