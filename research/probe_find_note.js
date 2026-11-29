// 捞一条真实的图文作品（aweme_type=68），验证 images 各字段是否带水印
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

const HOOK = `
(function(){
  if (window.__NH__) return; window.__NH__ = true;
  window.__HITS__ = [];
  function scan(txt){
    try{
      if(!txt) return;
      if(txt.indexOf('aweme_type') < 0 && txt.indexOf('"images"') < 0) return;
      window.__HITS__.push(txt);
    }catch(e){}
  }
  var XO = XMLHttpRequest.prototype.open, XS = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function(m,u){ this.__u = u; return XO.apply(this, arguments); };
  XMLHttpRequest.prototype.send = function(){
    var s = this;
    this.addEventListener('load', function(){
      try{ if(s.responseType==='' || s.responseType==='text') scan(s.responseText); }catch(e){}
    });
    return XS.apply(this, arguments);
  };
  var OF = window.fetch;
  if (OF) window.fetch = function(){
    var a = arguments;
    return OF.apply(this, a).then(function(r){
      try{
        var u = (typeof a[0]==='string')?a[0]:(a[0]&&a[0].url)||'';
        if(u.indexOf('/aweme/')>=0) r.clone().text().then(scan).catch(function(){});
      }catch(e){}
      return r;
    });
  };
})();
`;

(async () => {
  const browser = await chromium.launch({
    executablePath: findChrome(),
    headless: true,
    args: ['--disable-blink-features=AutomationControlled', '--autoplay-policy=no-user-gesture-required'],
  });
  const ctx = await browser.newContext({
    userAgent: UA_PC,
    viewport: { width: 1440, height: 900 },
    locale: 'zh-CN',
  });
  await ctx.addInitScript(HOOK);
  const page = await ctx.newPage();

  const pages = [
    'https://www.douyin.com/search/%E5%9B%BE%E6%96%87%E5%88%86%E4%BA%AB',
    'https://www.douyin.com/?recommend=1',
  ];

  for (const url of pages) {
    console.log('=== 打开 ' + url + ' ===');
    try {
      await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 40000 });
    } catch (e) { console.log('  goto fail: ' + e.message); }
    // 滚动触发加载
    for (let i = 0; i < 5; i++) {
      await page.mouse.wheel(0, 1200).catch(() => {});
      await page.waitForTimeout(1500);
    }
    const n = await page.evaluate(() => (window.__HITS__ || []).length);
    console.log('  捕获响应块数 = ' + n);

    const found = await page.evaluate(() => {
      const out = [];
      for (const t of (window.__HITS__ || [])) {
        try {
          const m = t.match(/"aweme_type":\s*68/g);
          if (m) out.push({ type: 68, len: t.length, head: t.slice(0, 200) });
        } catch (e) {}
      }
      return out;
    });
    console.log('  含 aweme_type=68 的块 = ' + found.length);

    const all = await page.evaluate(() => {
      const res = [];
      for (const t of (window.__HITS__ || [])) {
        try {
          const j = JSON.parse(t);
          const list = j.aweme_list || (j.data && j.data.aweme_list) || null;
          if (list) for (const a of list) res.push({ id: a.aweme_id, type: a.aweme_type, hasImages: !!(a.images && a.images.length), desc: (a.desc || '').slice(0, 24) });
          // 单条 detail
          if (j.aweme_detail) res.push({ id: j.aweme_detail.aweme_id, type: j.aweme_detail.aweme_type, hasImages: !!(j.aweme_detail.images && j.aweme_detail.images.length), desc: '(detail)' });
        } catch (e) {}
      }
      return res;
    });
    console.log('  作品条目 = ' + all.length);
    const notes = all.filter(a => a.type === 68 || a.hasImages);
    console.log('  其中图文 = ' + notes.length);
    for (const a of all.slice(0, 25)) console.log('    ', a.type, a.id, a.hasImages ? 'IMAGES' : '', a.desc);
    if (notes.length) {
      fs.writeFileSync('note_ids.json', JSON.stringify(notes, null, 2));
      console.log('  ★ 找到图文样本，已写入 note_ids.json');
      const ids = await page.evaluate(() => window.__HITS__);
      fs.writeFileSync('note_raw.json', JSON.stringify(ids));
      break;
    }
    // 每轮把原始命中存下来，便于离线分析
    const hits = await page.evaluate(() => window.__HITS__);
    fs.writeFileSync('hits_' + Date.now() + '.json', JSON.stringify(hits));
  }

  await browser.close();
})();
