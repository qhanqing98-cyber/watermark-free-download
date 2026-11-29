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

async function detailOf(browser, id) {
  const ctx = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
  const page = await ctx.newPage();
  await page.addInitScript(() => { Object.defineProperty(navigator, 'webdriver', { get: () => undefined }); });
  const out = { id, detail: null, url: null, captured: false };
  page.on('response', async res => {
    if (!res.url().includes('/aweme/v1/web/aweme/detail/')) return;
    out.url = res.url();
    if (out.captured) return;
    try {
      const t = await res.text();
      const j = JSON.parse(t);
      const d = j.aweme_detail || (Array.isArray(j.aweme_details) ? j.aweme_details[0] : null);
      if (d) { out.detail = d; out.captured = true; }
    } catch (e) {}
  });
  try { await page.goto(`https://www.douyin.com/video/${id}`, { waitUntil: 'domcontentloaded', timeout: 60000 }); }
  catch (e) {}
  await page.waitForTimeout(9000);
  await ctx.close();
  return out;
}

function summarize(o) {
  const d = o.detail;
  if (!d) return `  ${o.id}  ❌ 未捕获 (url=${o.url ? 'yes' : 'no'})`;
  const isImg = !!(d.images && d.images.length) || d.aweme_type === 68;
  let s = `  ${o.id}  type=${d.aweme_type} ${isImg ? '【图文】' : '【视频】'} desc="${(d.desc || '').slice(0, 30)}" author=${d.author && d.author.nickname}`;
  if (isImg) {
    s += `\n      images.count=${d.images.length}`;
    s += `\n      images[0].url_list[0]=${d.images[0].url_list[0]}`;
    if (d.images[0].download_url_list) s += `\n      images[0].download_url_list[0]=${d.images[0].download_url_list[0]}`;
  } else if (d.video) {
    if (d.video.play_addr && d.video.play_addr.url_list) s += `\n      play_addr[0]=${d.video.play_addr.url_list[0]}`;
    if (d.video.bit_rate) s += `\n      bit_rate=${d.video.bit_rate.map(b => b.gear_name + '/' + (b.play_addr && b.play_addr.url_list[0] ? 'url' : 'no')).join(', ')}`;
  }
  return s;
}

(async () => {
  const browser = await chromium.launch({
    executablePath: findChrome(), headless: true,
    args: ['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'],
  });

  const ids = process.argv.slice(2);
  const list = ids.length ? ids : ['7665659219877580066'];

  const results = [];
  for (const id of list) {
    console.log(`\n---> 解析 ${id}`);
    const o = await detailOf(browser, id);
    results.push(o);
    console.log(summarize(o));
  }

  // 保存第一个成功的完整 detail 供字段分析
  const ok = results.find(r => r.detail && (r.detail.images && r.detail.images.length));
  const okv = results.find(r => r.detail);
  const save = ok || okv;
  if (save) {
    fs.writeFileSync(path.join(__dirname, 'detail_sample.json'), JSON.stringify(save.detail, null, 2), 'utf8');
    console.log(`\n完整样本已保存 detail_sample.json (${ok ? '图文' : '视频'}) id=${save.id}`);
    if (save.url) fs.writeFileSync(path.join(__dirname, 'detail_url.txt'), save.url, 'utf8');
  }
  await browser.close();
})();
