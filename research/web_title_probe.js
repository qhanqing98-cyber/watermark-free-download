// 嗅探标题提取探针：从 WebSniffer.kt 取出 PROBE_JS，在模拟 DOM 上跑，确认不会把播放器按钮当标题。
// 覆盖：抖音播放器控件（添加至稍后再看 / 清屏 / 连播 / 倍速）+ 真实描述、抖音精选两张卡片各自标题、只有控件时不能出按钮文字。
// 用法: node research/web_title_probe.js   （需要 playwright-core 与本地 chromium，同其他 probe）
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

const kt = fs.readFileSync(
  path.join(__dirname, '..', 'DouyinDL/app/src/main/java/com/pcxx/douyindl/platform/web/WebSniffer.kt'),
  'utf8'
);
const m = kt.match(/val PROBE_JS = """([\s\S]*?)"""\.trimIndent\(\)/);
if (!m) { console.log('找不到 PROBE_JS'); process.exit(1); }
const rawLines = m[1].split(/\r?\n/);
const minIndent = Math.min(...rawLines.filter(l => l.trim()).map(l => l.match(/^ */)[0].length));
const PROBE_JS = rawLines.map(l => l.slice(minIndent)).join('\n');
console.log('PROBE_JS 字符数:', PROBE_JS.length);

const cases = [
  {
    name: 'A: 播放器控件噪音 + 同容器真实描述',
    html: `<div class="player" style="width:400px;height:300px">
      <video src="https://v.example.com/a/index.m3u8" style="width:300px;height:200px"></video>
      <div class="controls"><span>添加至稍后再看</span><span>清屏</span><span>连播</span><span>智能</span><span>倍速</span><span>全屏</span></div>
      <div class="info">
        <div class="desc">以"师傅"的视角代入《功夫熊猫》"严厉的背后，是一场持续多年的悔恨"#功夫熊猫 #抖音精选 #第一视角 #独白</div>
        <div class="author">@小永之剪 · 11月19日</div>
      </div>
    </div>`,
    expectContains: '功夫熊猫',
  },
  {
    name: 'B: 抖音精选两张卡片各自标题（剥掉时长/点赞数/@作者·日期）',
    html: `<div class="card" data-aweme-id="1" style="width:300px;height:200px">
        <div>12:33 2820 我挑战30天不吃东西 一旦挑战不成功，就要被剃光头（请勿模仿）#野兽先生 #mrbeast #奇葩挑战 @综艺大挑战 · 1天前</div>
        <video src="https://v.example.com/a/index.m3u8" style="width:200px;height:100px"></video>
      </div>
      <div class="card" data-aweme-id="2" style="width:300px;height:200px">
        <div>10:10 2077 以"师傅"的视角代入《功夫熊猫》“严厉的背后，是一场持续多年的悔恨”#功夫熊猫 #抖音精选 #第一视角 #独白 @小永之剪 · 11月19日</div>
        <video src="https://v.example.com/b/index.m3u8" style="width:200px;height:100px"></video>
      </div>`,
    expectVideos: 2,
    expectVideoTitles: ['我挑战30天', '功夫熊猫'],
  },
  {
    name: 'C: 只有控件没有描述（不能返回「添加至稍后再看」）',
    html: `<div class="player" style="width:400px;height:300px">
      <video src="https://v.example.com/c/index.m3u8" style="width:300px;height:200px"></video>
      <div><span>添加至稍后再看</span><span>清屏</span><span>连播</span><span>倍速</span></div>
    </div>`,
    notContains: '稍后再看',
  },
];

(async () => {
  const browser = await chromium.launch({ executablePath: findChrome(), headless: true, args: ['--no-sandbox'] });
  const page = await browser.newPage();
  let bad = 0;
  for (const c of cases) {
    await page.setContent(`<html><body>${c.html}</body></html>`);
    const out = JSON.parse(await page.evaluate(PROBE_JS));
    console.log('\n=== ' + c.name);
    console.log('title:', out.title);
    console.log('videoTitle:', out.videoTitle);
    console.log('videos:', JSON.stringify(out.videos));
    let ok = true;
    if (c.expectContains && !(out.videoTitle || '').includes(c.expectContains)) ok = false;
    if (c.expectVideos && out.videos.length !== c.expectVideos) ok = false;
    if (c.notContains && (out.videoTitle || '').includes(c.notContains)) ok = false;
    if (c.expectVideos === 2 && out.videos[0].title === out.videos[1].title) ok = false;
    if (c.expectVideoTitles) {
      c.expectVideoTitles.forEach((s, i) => {
        if (!((out.videos[i] && out.videos[i].title) || '').includes(s)) ok = false;
      });
    }
    console.log(ok ? 'PASS' : 'FAIL');
    if (!ok) bad++;
  }
  await browser.close();
  console.log(bad ? `\n${bad} 条用例不符` : '\n全部通过');
  process.exitCode = bad ? 1 : 0;
})().catch(e => { console.log('ERR', e.message); process.exitCode = 1; });
