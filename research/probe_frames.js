const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright-core');

const BASE = 'C:/Users/丘汉清/AppData/Local/ms-playwright';
function findChrome() {
  const dirs = fs.readdirSync(BASE).filter(d => /^chromium-\d+$/.test(d)).sort().reverse();
  for (const d of dirs) for (const sub of ['chrome-win', 'chrome-win64']) {
    const p = path.join(BASE, d, sub, 'chrome.exe');
    if (fs.existsSync(p)) return p;
  }
  return null;
}

const OUT = 'C:/Users/Public/dltc/tmp';
const TARGETS = [
  ['play', 'http://127.0.0.1:8899/part_play.mp4', 2],
  ['dl',   'http://127.0.0.1:8899/part_dl.mp4',   2],
  ['play10', 'http://127.0.0.1:8899/part_play.mp4', 10],
  ['dl10',   'http://127.0.0.1:8899/part_dl.mp4',   10],
];

(async () => {
  const exe = findChrome();
  console.log('chrome =', exe);
  const browser = await chromium.launch({
    executablePath: exe,
    headless: true,
    args: ['--autoplay-policy=no-user-gesture-required', '--allow-file-access-from-files'],
  });
  const page = await browser.newPage();
  page.on('console', m => console.log('  [console]', m.text()));
  await page.goto('http://127.0.0.1:8899/view.html', { waitUntil: 'load' });

  const codecs = await page.evaluate(() => {
    const v = document.createElement('video');
    return {
      h264: v.canPlayType('video/mp4; codecs="avc1.42E01E"'),
      h265: v.canPlayType('video/mp4; codecs="hvc1"'),
      mp4: v.canPlayType('video/mp4'),
    };
  });
  console.log('codec support =', JSON.stringify(codecs));

  for (const [name, url, sec] of TARGETS) {
    try {
      const r = await page.evaluate(([u, s]) => window.grab(u, s), [url, sec]);
      const file = path.join(OUT, 'f_' + name + '.png');
      fs.writeFileSync(file, Buffer.from(r.data.split(',')[1], 'base64'));
      console.log(name, '-> ' + file, r.w + 'x' + r.h);
    } catch (e) {
      console.log(name, 'FAILED:', e.message);
    }
  }
  await browser.close();
})();
