const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright-core');

const BASE = 'C:/Users/丘汉清/AppData/Local/ms-playwright';

function findChrome() {
  const dirs = fs.readdirSync(BASE).filter(d => /^chromium-\d+$/.test(d)).sort().reverse();
  for (const d of dirs) {
    for (const sub of ['chrome-win', 'chrome-win64']) {
      const p = path.join(BASE, d, sub, 'chrome.exe');
      if (fs.existsSync(p)) return p;
    }
  }
  return null;
}

const UA_MOBILE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1';

(async () => {
  const exe = findChrome();
  console.log('chrome exe:', exe);
  if (!exe) { console.log('NO CHROME FOUND'); return; }

  const browser = await chromium.launch({
    executablePath: exe,
    headless: true,
    args: ['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'],
  });

  const ctx = await browser.newContext({
    userAgent: UA_MOBILE,
    viewport: { width: 390, height: 844 },
    deviceScaleFactor: 3,
    isMobile: true,
    hasTouch: true,
    locale: 'zh-CN',
  });

  const page = await ctx.newPage();
  await page.addInitScript(() => {
    Object.defineProperty(navigator, 'webdriver', { get: () => undefined });
  });

  const apiCalls = [];
  const hits = [];

  page.on('request', req => {
    const u = req.url();
    if (/\/aweme\/|\/api\/|detail|iteminfo/.test(u)) apiCalls.push(req.resourceType() + ' ' + u.slice(0, 180));
  });

  page.on('response', async res => {
    const u = res.url();
    const ct = (res.headers()['content-type'] || '');
    if (!/json|javascript|text\/plain/.test(ct) && !/\/aweme\//.test(u)) return;
    try {
      const t = await res.text();
      if (t.includes('aweme_detail') || t.includes('play_addr') || t.includes('"url_list"')) {
        hits.push({ url: u, len: t.length, body: t });
      }
    } catch (e) {}
  });

  const target = process.argv[2] || 'https://www.iesdouyin.com/share/video/7515818901818133818/';
  console.log('goto:', target);
  try {
    await page.goto(target, { waitUntil: 'domcontentloaded', timeout: 60000 });
  } catch (e) { console.log('goto error:', e.message); }
  await page.waitForTimeout(8000);

  console.log('\n===== 页面标题 =====');
  console.log(await page.title());

  console.log('\n===== 命中数据响应 =====', hits.length);
  hits.forEach(h => console.log('  HIT', h.url.slice(0, 150), 'len=' + h.len));

  console.log('\n===== 相关请求 =====', apiCalls.length);
  [...new Set(apiCalls)].slice(0, 40).forEach(x => console.log('  ' + x));

  if (hits.length) {
    const best = hits.sort((a, b) => b.len - a.len)[0];
    fs.writeFileSync(path.join(__dirname, 'probe_hit.json'), best.body, 'utf8');
    console.log('\n已保存最大命中 -> probe_hit.json');
    try {
      const j = JSON.parse(best.body);
      console.log('顶层 keys:', Object.keys(j).join(', '));
    } catch (e) { console.log('(非纯 JSON)'); }
  }

  const txt = await page.evaluate(() => (document.body ? document.body.innerText.slice(0, 600) : ''));
  console.log('\n===== 页面可见文本 =====');
  console.log(txt);

  await browser.close();
})();
