// 多滚推荐流，专门找图文作品（aweme_type=68 / 150）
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
  window.__ITEM__ = [];
  function scan(txt){
    try{
      if(!txt || txt.indexOf('aweme_list') < 0) return;
      window.__HITS__.push(txt);
      var j = JSON.parse(txt);
      var list = j.aweme_list || (j.data && j.data.aweme_list) || [];
      for (var i=0;i<list.length;i++){
        var a=list[i];
        window.__ITEM__.push({id:a.aweme_id, t:a.aweme_type, imgs:(a.images?a.images.length:0), desc:(a.desc||'').slice(0,26)});
      }
    }catch(e){}
  }
  var XO=XMLHttpRequest.prototype.open, XS=XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open=function(m,u){this.__u=u;return XO.apply(this,arguments);};
  XMLHttpRequest.prototype.send=function(){var s=this;this.addEventListener('load',function(){
    try{if(s.responseType===''||s.responseType==='text')scan(s.responseText);}catch(e){}});
    return XS.apply(this,arguments);};
  var OF=window.fetch;
  if(OF)window.fetch=function(){var a=arguments;return OF.apply(this,a).then(function(r){
    try{var u=(typeof a[0]==='string')?a[0]:(a[0]&&a[0].url)||'';
      if(u.indexOf('/aweme/v1/web/')>=0)r.clone().text().then(scan).catch(function(){});}catch(e){}
    return r;});};
})();
`;

(async () => {
  const browser = await chromium.launch({
    executablePath: findChrome(), headless: true,
    args: ['--disable-blink-features=AutomationControlled'],
  });
  const ctx = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
  await ctx.addInitScript(HOOK);
  const page = await ctx.newPage();

  await page.goto('https://www.douyin.com/?recommend=1', { waitUntil: 'domcontentloaded', timeout: 40000 }).catch(e => console.log('goto: ' + e.message));
  console.log('开始滚动…');

  for (let i = 0; i < 22; i++) {
    await page.mouse.wheel(0, 1600).catch(() => {});
    await page.waitForTimeout(1600);
    const s = await page.evaluate(() => {
      const n = window.__ITEM__.length;
      const notes = window.__ITEM__.filter(a => a.t === 68 || a.t === 150 || a.imgs > 0);
      return { n, notes: notes.length, last: notes.slice(-1)[0] || null };
    });
    if (i % 4 === 0 || s.notes) console.log('  轮次' + i + ': 作品=' + s.n + ' 图文=' + s.notes + (s.last ? ' ★' + JSON.stringify(s.last) : ''));
    if (s.notes) break;
  }

  const items = await page.evaluate(() => window.__ITEM__);
  const notes = items.filter(a => a.t === 68 || a.t === 150 || a.imgs > 0);
  console.log('');
  console.log('总共抓到作品 = ' + items.length + ', 其中图文 = ' + notes.length);
  const types = {};
  items.forEach(a => types[a.t] = (types[a.t] || 0) + 1);
  console.log('aweme_type 分布: ' + JSON.stringify(types));

  if (notes.length) {
    fs.writeFileSync('note_ids.json', JSON.stringify(notes, null, 2));
    const id = notes[0].id;
    console.log('★ 图文样本 id = ' + id + '，开始抓 detail…');
    await page.evaluate((x) => { window.__HITS__ = []; location.href = 'https://www.douyin.com/note/' + x; }, id).catch(() => {});
    await page.waitForTimeout(14000);
    const hits = await page.evaluate(() => window.__HITS__ || []);
    for (const t of hits) {
      if (t.indexOf('"images"') >= 0) {
        fs.writeFileSync('note_detail.json', t);
        console.log('★ 已保存 note_detail.json (' + t.length + ' 字节)');
        break;
      }
    }
  } else {
    fs.writeFileSync('all_items.json', JSON.stringify(items));
    console.log('（没捞到图文，已把全部作品写入 all_items.json）');
  }
  await browser.close();
})();
