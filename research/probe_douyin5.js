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

  const bodies = [];
  const apiUrls = new Set();
  page.on('response', async res => {
    const u = res.url();
    if (!/\/aweme\/v1\/web\//.test(u)) return;
    apiUrls.add(u.split('?')[0]);
    const ct = res.headers()['content-type'] || '';
    if (!/json/.test(ct)) return;
    try {
      const t = await res.text();
      if (t.includes('aweme_list') || /"images"\s*:/.test(t)) bodies.push({ u, t });
    } catch (e) {}
  });

  console.log('=== 打开抖音首页并滚动 ===');
  await page.goto('https://www.douyin.com/', { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => console.log('goto err', e.message));
  await page.waitForTimeout(9000);
  for (let i = 0; i < 12; i++) { await page.mouse.wheel(0, 3200); await page.waitForTimeout(2200); }

  console.log('捕获到候选接口:', [...apiUrls].slice(0, 20).join('\n  '));
  console.log('候选数据体数量:', bodies.length);

  const typeCount = {};
  const imgIds = new Set();
  let sampleListKeys = null;
  for (const b of bodies) {
    try {
      const j = JSON.parse(b.t);
      const list = j.aweme_list || (j.data && j.data.aweme_list) || [];
      if (list.length && !sampleListKeys) sampleListKeys = Object.keys(list[0]).slice(0, 12);
      for (const a of list) {
        typeCount[a.aweme_type] = (typeCount[a.aweme_type] || 0) + 1;
        if (a.aweme_type === 68 || (a.images && a.images.length)) imgIds.add(a.aweme_id);
      }
    } catch (e) {}
  }
  console.log('aweme_type 分布:', JSON.stringify(typeCount));
  console.log('图文作品ID:', [...imgIds].slice(0, 5));

  // 顺带从 DOM 找 note 链接
  const noteLinks = await page.evaluate(() =>
    [...document.querySelectorAll('a[href*="/note/"]')].map(a => a.getAttribute('href')).slice(0, 10));
  console.log('DOM 中 /note/ 链接:', noteLinks);

  const ids = [...imgIds].slice(0, 3);
  fs.writeFileSync(path.join(__dirname, 'image_ids.json'), JSON.stringify(ids), 'utf8');

  if (ids.length) {
    console.log('\n=== 用图文 ID 验证 /video/ 路径 ===');
    const c2 = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
    const p2 = await c2.newPage();
    let cap = null;
    p2.on('response', async res => {
      if (!res.url().includes('/aweme/v1/web/aweme/detail/')) return;
      if (cap) return;
      try { cap = await res.text(); } catch (e) {}
    });
    await p2.goto(`https://www.douyin.com/video/${ids[0]}`, { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => {});
    await p2.waitForTimeout(12000);
    if (cap) {
      fs.writeFileSync(path.join(__dirname, 'image_detail.json'), cap, 'utf8');
      const d = JSON.parse(cap).aweme_detail;
      console.log('  aweme_type =', d.aweme_type, '| 是图文 =', !!(d.images && d.images.length));
      console.log('  desc =', (d.desc || '').slice(0, 40));
      console.log('  author =', d.author && d.author.nickname);
      if (d.images && d.images.length) {
        console.log('  images 数量 =', d.images.length);
        console.log('  images[0] 字段 =', Object.keys(d.images[0]).join(', '));
        console.log('  images[0].url_list[0] =', d.images[0].url_list[0]);
        console.log('  images[0].download_url_list =', JSON.stringify(d.images[0].download_url_list || null));
      }
    } else {
      console.log('  ❌ /video/ 路径对图文未返回 detail');
      console.log('  改试 /note/ 路径...');
      const p3 = await c2.newPage();
      let cap2 = null;
      p3.on('response', async res => {
        if (!res.url().includes('/aweme/v1/web/aweme/detail/')) return;
        if (cap2) return;
        try { cap2 = await res.text(); } catch (e) {}
      });
      await p3.goto(`https://www.douyin.com/note/${ids[0]}`, { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => {});
      await p3.waitForTimeout(12000);
      if (cap2) {
        const d = JSON.parse(cap2).aweme_detail;
        fs.writeFileSync(path.join(__dirname, 'image_detail.json'), cap2, 'utf8');
        console.log('  ✅ /note/ 有效 | aweme_type =', d.aweme_type, '| images =', d.images ? d.images.length : 0);
        if (d.images && d.images.length) {
          console.log('  images[0].url_list[0] =', d.images[0].url_list[0]);
          console.log('  images[0].download_url_list =', JSON.stringify((d.images[0].download_url_list || []).slice(0, 1)));
        }
      } else {
        console.log('  ❌ /note/ 也未返回');
      }
    }
    await c2.close();
  }

  await browser.close();
})();
