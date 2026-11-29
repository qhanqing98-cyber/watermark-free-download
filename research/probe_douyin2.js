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

const UA_IOS = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1';
const UA_ANDROID = 'Mozilla/5.0 (Linux; Android 13; SM-S9080 Build/TP1A.220624.014; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/119.0.0.0 Mobile Safari/537.36';
const UA_PC = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36';

function attach(page, tag, store) {
  page.on('response', async res => {
    const u = res.url();
    if (!/aweme|detail|iteminfo|api/.test(u)) return;
    const ct = res.headers()['content-type'] || '';
    if (!/json|javascript/.test(ct)) return;
    try {
      const t = await res.text();
      if (/aweme_detail|play_addr|url_list|aweme_list/.test(t)) {
        store.push({ tag, url: u, len: t.length, body: t });
        console.log(`  [${tag}] DATA HIT ${u.slice(0, 130)} len=${t.length}`);
      }
    } catch (e) {}
  });
  page.on('response', async res => {
    const u = res.url();
    if (/aweme\/v1\/web\/aweme\/detail|\/aweme\/detail|iteminfo/.test(u)) {
      console.log(`  [${tag}] DETAIL-API status=${res.status()} ${u.slice(0, 150)}`);
    }
  });
}

(async () => {
  const browser = await chromium.launch({
    executablePath: findChrome(),
    headless: true,
    args: ['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'],
  });

  const store = [];

  // ---------- 阶段 A：从抖音首页抓真实视频 ID ----------
  const ctxPc = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
  const home = await ctxPc.newPage();
  console.log('=== 阶段A: 打开抖音首页抓真实ID ===');
  try { await home.goto('https://www.douyin.com/', { waitUntil: 'domcontentloaded', timeout: 60000 }); }
  catch (e) { console.log('home goto err:', e.message); }
  await home.waitForTimeout(10000);
  const info = await home.evaluate(() => {
    const s = new Set();
    document.querySelectorAll('a[href*="/video/"]').forEach(a => {
      const m = (a.getAttribute('href') || '').match(/\/video\/(\d+)/); if (m) s.add(m[1]);
    });
    const html = document.documentElement.innerHTML;
    const m2 = html.match(/\/video\/(\d{15,})/g) || [];
    m2.forEach(x => s.add(x.replace('/video/', '')));
    return { hrefIds: [...s].slice(0, 8), title: document.title, text: document.body.innerText.slice(0, 200) };
  });
  console.log('  标题:', info.title);
  console.log('  页面文本:', info.text.replace(/\n+/g, ' | ').slice(0, 180));
  console.log('  抓到ID:', info.hrefIds);

  // ---------- 阶段 B：用真实 ID 测各条路径 ----------
  const ids = info.hrefIds.length ? info.hrefIds : ['7515818901818133818'];
  const testId = ids[0];
  console.log(`\n=== 阶段B: 用 ID ${testId} 测试三条路径 ===`);

  for (const [tag, ua, url] of [
    ['分享页-iOS', UA_IOS, `https://www.iesdouyin.com/share/video/${testId}/`],
    ['分享页-Android', UA_ANDROID, `https://www.iesdouyin.com/share/video/${testId}/`],
    ['PC详情页', UA_PC, `https://www.douyin.com/video/${testId}`],
  ]) {
    console.log(`\n---> ${tag}: ${url}`);
    const c = await browser.newContext({
      userAgent: ua,
      viewport: ua === UA_PC ? { width: 1440, height: 900 } : { width: 390, height: 844 },
      isMobile: ua !== UA_PC, hasTouch: ua !== UA_PC, locale: 'zh-CN',
    });
    const p = await c.newPage();
    await p.addInitScript(() => { Object.defineProperty(navigator, 'webdriver', { get: () => undefined }); });
    attach(p, tag, store);
    try { await p.goto(url, { waitUntil: 'domcontentloaded', timeout: 60000 }); }
    catch (e) { console.log('  goto err:', e.message); }
    await p.waitForTimeout(9000);
    const t = await p.evaluate(() => document.body ? document.body.innerText.slice(0, 200).replace(/\n+/g, ' | ') : '');
    console.log('  页面文本:', t);
    await c.close();
  }

  console.log(`\n===== 数据命中总计: ${store.length} =====`);
  if (store.length) {
    const best = store.sort((a, b) => b.len - a.len)[0];
    fs.writeFileSync(path.join(__dirname, 'probe_hit2.json'), best.body, 'utf8');
    console.log('  最优命中来源:', best.tag, best.url.slice(0, 120));
  }
  await browser.close();
})();
