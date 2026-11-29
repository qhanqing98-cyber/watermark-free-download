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

// ★ 这段就是将来放进 Android WebView 的注入脚本（通过 addInitScript 模拟早期注入）
const HOOK_JS = `
(function () {
  if (window.__DY_HOOKED__) return;
  window.__DY_HOOKED__ = true;
  window.__DY_CAPTURED__ = null;
  window.__DY_HITS__ = [];

  function isDetail(u){ return String(u).indexOf('/aweme/detail') >= 0 || String(u).indexOf('aweme/v1/web/aweme/detail') >= 0; }

  function report(text, url) {
    try {
      if (!text) return;
      if (String(text).indexOf('aweme_detail') < 0) return;
      window.__DY_HITS__.push(String(url).slice(0,80));
      if (window.__DY_CAPTURED__) return;
      window.__DY_CAPTURED__ = text;
      if (window.DYBridge && window.DYBridge.onData) { window.DYBridge.onData(text); }
      console.log('DYHOOK_OK len=' + text.length);
    } catch (e) {}
  }

  try {
    var XO = XMLHttpRequest.prototype.open, XS = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function (m, u) { this.__dy_u = u; return XO.apply(this, arguments); };
    XMLHttpRequest.prototype.send = function () {
      var self = this;
      this.addEventListener('load', function () {
        try {
          if (!isDetail(self.__dy_u)) return;
          var t = '';
          if (self.responseType === '' || self.responseType === 'text') t = self.responseText;
          else if (self.responseType === 'json') t = JSON.stringify(self.response);
          report(t, self.__dy_u);
        } catch (e) {}
      });
      return XS.apply(this, arguments);
    };
  } catch (e) { console.log('xhr hook fail ' + e); }

  try {
    var OF = window.fetch;
    if (OF) {
      window.fetch = function () {
        var args = arguments, self = this;
        return OF.apply(self, args).then(function (res) {
          try {
            var u = (typeof args[0] === 'string') ? args[0] : (args[0] && args[0].url) || '';
            if (isDetail(u)) { res.clone().text().then(function (t) { report(t, u); }).catch(function(){}); }
          } catch (e) {}
          return res;
        });
      };
    }
  } catch (e) {}
})();
`;

async function newPage(browser) {
  const ctx = await browser.newContext({ userAgent: UA_PC, viewport: { width: 1440, height: 900 }, locale: 'zh-CN' });
  const page = await ctx.newPage();
  await page.addInitScript({ content: HOOK_JS });   // 等价于 Android 的早注入
  return { ctx, page };
}

(async () => {
  const browser = await chromium.launch({
    executablePath: findChrome(), headless: true,
    args: ['--disable-blink-features=AutomationControlled', '--no-sandbox', '--disable-dev-shm-usage'],
  });

  // ========== 阶段1：验证纯 JS hook 能否拦截 detail ==========
  console.log('===== 阶段1: 纯 JS hook 拦截验证 =====');
  {
    const { ctx, page } = await newPage(browser);
    page.on('console', m => { if (m.text().includes('DYHOOK')) console.log('  [console]', m.text()); });
    await page.goto('https://www.douyin.com/video/7665659219877580066', { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => {});
    await page.waitForTimeout(12000);
    const r = await page.evaluate(() => ({
      hooked: !!window.__DY_HOOKED__,
      captured: window.__DY_CAPTURED__ ? window.__DY_CAPTURED__.length : 0,
      hits: window.__DY_HITS__ || [],
    }));
    console.log('  hooked =', r.hooked, '| captured len =', r.captured, '| hits =', JSON.stringify(r.hits));
    if (r.captured) {
      const cap = await page.evaluate(() => window.__DY_CAPTURED__);
      fs.writeFileSync(path.join(__dirname, 'hook_captured.json'), cap, 'utf8');
      console.log('  ✅ hook 拦截成功，已保存 hook_captured.json');
    } else {
      console.log('  ❌ hook 未拦截到数据');
    }
    await ctx.close();
  }

  // ========== 阶段2：从首页 feed 找图文作品 ==========
  console.log('\n===== 阶段2: 寻找图文作品 =====');
  {
    const { ctx, page } = await newPage(browser);
    const feeds = [];
    page.on('response', async res => {
      if (!/tab\/feed|aweme\/v1\/web\/tab/.test(res.url())) return;
      try { feeds.push(await res.text()); } catch (e) {}
    });
    await page.goto('https://www.douyin.com/', { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => {});
    await page.waitForTimeout(9000);
    for (let i = 0; i < 4; i++) { await page.mouse.wheel(0, 3000); await page.waitForTimeout(2500); }

    const imgIds = new Set();
    const allTypes = {};
    for (const f of feeds) {
      try {
        const j = JSON.parse(f);
        const list = j.aweme_list || (j.data && j.data.aweme_list) || [];
        for (const a of list) {
          allTypes[a.aweme_type] = (allTypes[a.aweme_type] || 0) + 1;
          if (a.aweme_type === 68 || (a.images && a.images.length)) imgIds.add(a.aweme_id);
        }
      } catch (e) {}
    }
    console.log('  feed 抓取批次数 =', feeds.length);
    console.log('  aweme_type 分布 =', JSON.stringify(allTypes));
    console.log('  图文作品数 =', imgIds.size);
    const ids = [...imgIds].slice(0, 3);
    console.log('  图文ID =', ids);
    fs.writeFileSync(path.join(__dirname, 'image_ids.json'), JSON.stringify(ids), 'utf8');
    await ctx.close();

    // 用图文 ID 验证 images 结构
    if (ids.length) {
      console.log('\n===== 阶段3: 验证图文 images 结构 =====');
      const { ctx: c2, page: p2 } = await newPage(browser);
      let cap = null;
      p2.on('console', m => { if (m.text().includes('DYHOOK')) console.log('  [console]', m.text()); });
      await p2.goto(`https://www.douyin.com/video/${ids[0]}`, { waitUntil: 'domcontentloaded', timeout: 60000 }).catch(e => {});
      await p2.waitForTimeout(12000);
      cap = await p2.evaluate(() => window.__DY_CAPTURED__);
      if (cap) {
        fs.writeFileSync(path.join(__dirname, 'image_detail.json'), cap, 'utf8');
        const d = JSON.parse(cap).aweme_detail;
        console.log('  aweme_type =', d.aweme_type, '| is 图文 =', !!(d.images && d.images.length));
        console.log('  desc =', (d.desc || '').slice(0, 40));
        console.log('  author =', d.author && d.author.nickname);
        if (d.images) {
          console.log('  images.count =', d.images.length);
          console.log('  images[0] keys =', Object.keys(d.images[0]).join(', '));
          console.log('  images[0].url_list[0] =', d.images[0].url_list && d.images[0].url_list[0]);
          console.log('  images[0].download_url_list =', JSON.stringify(d.images[0].download_url_list || null));
        }
      } else {
        console.log('  ❌ 图文未捕获');
      }
      await c2.close();
    }
  }

  await browser.close();
})();
