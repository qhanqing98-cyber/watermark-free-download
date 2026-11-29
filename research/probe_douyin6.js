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
  const typeCount = {};

  page.on('response', async res => {
    const u = res.url();
    if (!/\/aweme\/v1\/web\/(aweme\/related|tab\/feed|aweme\/post|search)/.test(u)) return;
    try {
      const t = await res.text();
      const j = JSON.parse(t);
      const list = j.aweme_list || (j.data && j.data.aweme_list) || [];
      for (const a of list) {
        typeCount[a.aweme_type] = (typeCount[a.aweme_type] || 0) + 1;
        if (a.aweme_type === 68 || (a.images && a.images.length)) imgIds.add(a.aweme_id);
      }
      if (list.length) console.log('  feed from', u.split('?')[0], 'items=' + list.length, 'aweme_type样例=' + list.map(x => x.aweme_type).join(','));
    } catch (e) {}
  });

  console.log('=== 加载视频页，等待相关推荐接口 ===');
  await page.goto('https://www.douyin.com/video/7665659219877580066', { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => {});
  await page.waitForTimeout(12000);
  for (let i = 0; i < 5; i++) { await page.mouse.wheel(0, 2500); await page.waitForTimeout(3000); }

  console.log('\naweme_type 分布:', JSON.stringify(typeCount));
  const ids = [...imgIds].slice(0, 3);
  console.log('找到图文 ID:', ids);

  if (ids.length) {
    console.log('\n=== 验证图文 detail 结构（/video/ 路径）===');
    const c2 = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
    const p2 = await c2.newPage();
    let cap = null;
    p2.on('response', async res => {
      if (!res.url().includes('/aweme/v1/web/aweme/detail/')) return;
      if (cap) return;
      try { cap = await res.text(); } catch (e) {}
    });
    await p2.goto(`https://www.douyin.com/video/${ids[0]}`, { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => {});
    await p2.waitForTimeout(13000);
    if (cap) {
      fs.writeFileSync(path.join(__dirname, 'image_detail.json'), cap, 'utf8');
      const d = JSON.parse(cap).aweme_detail;
      console.log('  ✅ /video/ 路径可用');
      console.log('  aweme_type =', d.aweme_type, '| images =', d.images ? d.images.length : 0);
      console.log('  desc =', (d.desc || '').slice(0, 40), '| author =', d.author && d.author.nickname);
      console.log('  aweme_type_tags =', JSON.stringify(d.aweme_type_tags || null).slice(0, 120));
      if (d.images && d.images.length) {
        const im = d.images[0];
        console.log('  images[0] 字段 =', Object.keys(im).join(', '));
        console.log('  images[0].url_list[0] =', im.url_list && im.url_list[0]);
        console.log('  images[0].download_url_list[0] =', im.download_url_list && im.download_url_list[0]);
        const all = d.images.map(x => (x.url_list && x.url_list[0]) || '').join('\n');
        fs.writeFileSync(path.join(__dirname, 'image_urls.txt'), all, 'utf8');
        console.log('  全部图片直链已存 image_urls.txt');
      }
    } else {
      console.log('  ❌ 未捕获到 detail');
    }
    await c2.close();
  }

  await browser.close();
})();
