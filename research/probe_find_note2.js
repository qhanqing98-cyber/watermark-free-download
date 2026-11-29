// 多关键词捞图文作品（aweme_type=68/150 或含 images 字段）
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
    try{ if(!txt) return; if(txt.indexOf('aweme') < 0) return;
      window.__HITS__.push(txt); }catch(e){}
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
      try{ var u=(typeof a[0]==='string')?a[0]:(a[0]&&a[0].url)||'';
        if(u.indexOf('/aweme/')>=0) r.clone().text().then(scan).catch(function(){}); }catch(e){}
      return r;
    });
  };
})();
`;

const QUERIES = ['壁纸', '穿搭', '美食教程', '情感语录'];

(async () => {
  const browser = await chromium.launch({
    executablePath: findChrome(), headless: true,
    args: ['--disable-blink-features=AutomationControlled'],
  });
  const ctx = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
  await ctx.addInitScript(HOOK);
  const page = await ctx.newPage();
  let found = null;

  for (const q of QUERIES) {
    const url = 'https://www.douyin.com/search/' + encodeURIComponent(q);
    console.log('=== 搜索「' + q + '」 ===');
    try { await page.goto(url, { waitUntil: 'domcontentloaded', timeout: 40000 }); }
    catch (e) { console.log('  goto fail ' + e.message); continue; }
    for (let i = 0; i < 6; i++) { await page.mouse.wheel(0, 1400).catch(() => {}); await page.waitForTimeout(1400); }

    const stat = await page.evaluate(() => {
      const all = [];
      for (const t of (window.__HITS__ || [])) {
        try {
          const j = JSON.parse(t);
          const push = (a) => { if (a) all.push({ id: a.aweme_id, type: a.aweme_type, imgs: a.images ? a.images.length : 0, desc: (a.desc || '').slice(0, 30) }); };
          if (j.aweme_list) j.aweme_list.forEach(push);
          if (j.aweme_detail) push(j.aweme_detail);
          if (j.data && j.data.aweme_list) j.data.aweme_list.forEach(push);
        } catch (e) {}
      }
      return all;
    });
    const notes = stat.filter(a => a.type === 68 || a.type === 150 || a.imgs > 0);
    console.log('  条目=' + stat.length + ' 图文=' + notes.length);
    stat.slice(0, 8).forEach(a => console.log('    type=' + a.type, a.imgs ? 'IMGx' + a.imgs : '', a.id, a.desc));
    if (notes.length) { found = notes[0]; fs.writeFileSync('note_ids.json', JSON.stringify({ query: q, all: notes }, null, 2)); console.log('  ★ 找到图文: ' + JSON.stringify(notes[0])); break; }
    await page.evaluate(() => { window.__HITS__ = []; });
  }

  if (found) {
    console.log('\n=== 抓取图文作品 detail: ' + found.id + ' ===');
    const detail = await page.evaluate(async (id) => {
      window.__HITS__ = [];
      location.href = 'https://www.douyin.com/note/' + id;
      return true;
    }, found.id).catch(() => false);
    await page.waitForTimeout(12000);
    const hits = await page.evaluate(() => window.__HITS__ || []);
    console.log('  捕获块 = ' + hits.length);
    let saved = 0;
    for (const t of hits) {
      if (t.indexOf('"images"') >= 0) {
        fs.writeFileSync('note_detail.json', t);
        saved++;
        console.log('  ★ 已保存 note_detail.json (' + t.length + ' 字节)');
        break;
      }
    }
    if (!saved) console.log('  未捕获到 images 结构');
  }
  await browser.close();
})();
