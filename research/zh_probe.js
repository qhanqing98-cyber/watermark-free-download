// 知乎专栏文章探针（v1.7.0 知乎平台）
// 用法: node research/zh_probe.js
//
// 复刻 ZhihuLinkResolver 的取 id 规则 + 复现「纯 HTTP 一律 403（zse-ck 挑战页）」这一结论。
// 正文 DOM 的选择器（.Post-RichTextContainer / h1.Post-Title / .AuthorInfo-name）
// 是在桌面浏览器（未登录）里用 querySelector 实测过的，见 docs/TESTING.md。
const fs = require('fs')
const path = require('path')

// ---- 1. 链接 / id 提取（与 ZhihuLinkResolver 同一套规则） ----
const SAMPLE = '【GPT-6.3 Astra——一个人工智能写给全国普通大学生的一封信】 https://zhuanlan.zhihu.com/p/2117264340617381184?share_code=R4QS06o84hwi&utm_psn=2119090807537979862'
const URL_RE = /https?:\/\/[^\s，,。、"'<>）)】\[\]]+/g
const ARTICLE_RE = /^https?:\/\/zhuanlan\.zhihu\.com\/p\/(\d+)/
const urls = (SAMPLE.match(URL_RE) || [])
const id = urls.length ? (urls[0].match(ARTICLE_RE) || [])[1] : null
console.log('extractUrls ->', urls)
console.log('id ->', id, id === '2117264340617381184' ? 'OK' : 'MISMATCH')
const negatives = [
  'https://www.zhihu.com/question/123/answer/456',
  'https://www.zhihu.com/people/xxx',
  'https://zhuanlan.zhihu.com/p/abc',
]
for (const u of negatives) console.log('  不该匹配:', u, '->', ARTICLE_RE.test(u) ? 'MATCH(错)' : 'no match OK')

// ---- 2. 纯 HTTP 实测（应 403，且是 zse-ck 挑战页而不是正文） ----
;(async () => {
  const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36'
  const url = 'https://zhuanlan.zhihu.com/p/2117264340617381184'
  try {
    const r = await fetch(url, { headers: { 'User-Agent': UA, 'Accept-Language': 'zh-CN,zh;q=0.9' }, redirect: 'manual' })
    const t = await r.text()
    console.log(`\nGET ${url}`)
    console.log(`  -> HTTP ${r.status}  ${t.length} 字节  content-type=${r.headers.get('content-type')}`)
    console.log(`  zh-zse-ck=${t.includes('zh-zse-ck')}  含正文=${t.includes('Post-RichTextContainer')}  set-cookie=${r.headers.get('set-cookie')}`)
    console.log('  => 纯 HTTP 拿不到正文，必须 WebView 过挑战（与 PITFALLS #32 一致）')
  } catch (e) {
    console.log('  fetch 失败:', e.message)
  }

  // ---- 3. 本地已提取的正文样本：检查段落结构（模拟 innerText 规整后的样子） ----
  const md = path.join(__dirname, '..', '知乎_GPT-6.3 Astra_写给全国普通大学生的一封信.md')
  if (fs.existsSync(md)) {
    const s = fs.readFileSync(md, 'utf8')
    const body = s.split('\n---\n')[1] || ''
    const paras = body.split(/\n+/).map(x => x.trim()).filter(x => x && !x.startsWith('#'))
    console.log(`\n本地正文样本：${s.length} 字符 / ${paras.length} 段 / 首段「${paras[0].slice(0, 30)}…」`)
  } else {
    console.log('\n(没有本地正文样本，跳过)')
  }
})()
