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
const UA_PC = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36';

(async () => {
  const browser = await chromium.launch({
    executablePath: findChrome(), headless: true,
    args: ['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'],
  });
  const ctx = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
  const page = await ctx.newPage();
  await page.addInitScript(() => { Object.defineProperty(navigator, 'webdriver', { get: () => undefined }); });

  const imgIds = new Set();
  const types = {};
  page.on('response', async res => {
    const u = res.url();
    if (!/\/aweme\/v1\/web\//.test(u)) return;
    try {
      const t = await res.text();
      if (!t.includes('aweme_list') && !/"aweme_type"/.test(t)) return;
      const j = JSON.parse(t);
      const walk = (obj) => {
        if (!obj || typeof obj !== 'object') return;
        if (Array.isArray(obj)) { obj.forEach(walk); return; }
        if (obj.aweme_id && obj.aweme_type !== undefined) {
          types[obj.aweme_type] = (types[obj.aweme_type] || 0) + 1;
          if (obj.aweme_type === 68 || (obj.images && obj.images.length)) imgIds.add(obj.aweme_id);
        }
        Object.values(obj).forEach(walk);
      };
      walk(j);
    } catch (e) {}
  });

  const urls = [
    'https://www.douyin.com/search/%E5%9B%BE%E6%96%87',
    'https://www.douyin.com/hot',
  ];
  for (const u of urls) {
    console.log('=== 打开', u);
    await page.goto(u, { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => console.log(' err', e.message));
    await page.waitForTimeout(10000);
    for (let i = 0; i < 4; i++) { await page.mouse.wheel(0, 2500); await page.waitForTimeout(2500); }
    console.log('  当前 aweme_type 分布:', JSON.stringify(types), '| 图文数:', imgIds.size);
    if (imgIds.size) break;
  }

  const ids = [...imgIds].slice(0, 3);
  console.log('\n图文 ID:', ids);
  fs.writeFileSync(path.join(__dirname, 'image_ids.json'), JSON.stringify(ids), 'utf8');

  if (ids.length) {
    const c2 = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
    const p2 = await c2.newPage();
    let cap = null;
    p2.on('response', async res => {
      if (!res.url().includes('/aweme/v1/web/aweme/detail/') || cap) return;
      try { cap = await res.text(); } catch (e) {}
    });
    await p2.goto(`https://www.douyin.com/video/${ids[0]}`, { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => {});
    await p2.waitForTimeout(13000);
    if (cap) {
      fs.writeFileSync(path.join(__dirname, 'image_detail.json'), cap, 'utf8');
      const d = JSON.parse(cap).aweme_detail;
      console.log('  解析成功: aweme_type=', d.aweme_type, '| images=', d.images ? d.images.length : 0);
      if (d.images && d.images.length) {
        console.log('  images[0] 字段:', Object.keys(d.images[0]).join(', '));
        console.log('  url_list[0]:', d.images[0].url_list && d.images[0].url_list[0]);
        console.log('  download_url_list[0]:', (d.images[0].download_url_list || [])[0]);
        d.images.forEach((im, i) => console.log(`   [${i}] ${(im.url_list || [])[0]}`));
      }
    } else {
      console.log('  ❌ 未捕获 detail');
    }
    await c2.close();
  }

  await browser.close();
})();
