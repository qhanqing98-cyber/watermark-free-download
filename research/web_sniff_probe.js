// 通用网页嗅探（v1.8.0）的纯逻辑探针：
//   1) 复刻 WebSniff.kindOf 的归类规则（应该抓 / 不该抓）
//   2) 用公开的 TS 型 HLS 测试流，复刻 HlsDownloader 的 master→变体→分片 解析，
//      真下 2 个分片看是不是 MPEG-TS（首字节 0x47）
// 用法: node research/web_sniff_probe.js
const UA = 'Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36'

const FILE_EXTS = ['.mp4', '.m4v', '.mov', '.webm', '.flv', '.mkv']
function kindOf(url) {
  const lower = String(url || '').toLowerCase()
  if (lower.startsWith('blob:') || lower.startsWith('data:')) return null
  if (!lower.startsWith('http://') && !lower.startsWith('https://')) return null
  const path = lower.split('?')[0].split('#')[0]
  if (path.endsWith('.m3u8')) return 'hls'
  if (lower.includes('.m3u8')) return 'hls'
  for (const e of FILE_EXTS) if (path.endsWith(e)) return 'file'
  return null
}
function extOf(url) {
  const path = String(url).toLowerCase().split('?')[0].split('#')[0]
  for (const e of FILE_EXTS) if (path.endsWith(e)) return e.slice(1)
  return 'mp4'
}

const cases = [
  ['https://x.com/a/b.mp4?token=1', 'file'],
  ['https://x.com/a/b.M3U8?sign=xx', 'hls'],
  ['https://x.com/a/b.webm', 'file'],
  ['https://x.com/a/b.ts', null],
  ['https://x.com/a/b.jpg', null],
  ['https://x.com/play?url=https://a/b.m3u8', 'hls'],
  ['blob:https://x.com/123', null],
  ['data:video/mp4;base64,xx', null],
]
let bad = 0
for (const [u, want] of cases) {
  const got = kindOf(u)
  if (got !== want) bad++
  console.log(`kindOf(${u}) = ${got}  期望 ${want} ${got === want ? 'OK' : 'MISMATCH'}`)
}
console.log(bad ? `有 ${bad} 条不符` : '归类用例全部通过')

function resolve(base, rel) { try { return new URL(rel, base).toString() } catch { return rel } }
function pickVariant(text, baseUrl) {
  const lines = text.split(/\r?\n/)
  let best = null, bestBw = -1
  for (let i = 0; i < lines.length; i++) {
    const l = lines[i].trim()
    if (!l.startsWith('#EXT-X-STREAM-INF')) continue
    const m = l.match(/BANDWIDTH=(\d+)/)
    const bw = m ? parseInt(m[1], 10) : 0
    let next = null
    for (let j = i + 1; j < lines.length; j++) { const t = lines[j].trim(); if (t && !t.startsWith('#')) { next = t; break } }
    if (next && bw > bestBw) { bestBw = bw; best = resolve(baseUrl, next) }
  }
  return best
}
function parseSegments(text, baseUrl) {
  const segs = []
  let keyUri = null
  for (const raw of text.split(/\r?\n/)) {
    const l = raw.trim()
    if (!l) continue
    if (l.startsWith('#EXT-X-KEY:')) {
      const method = (l.match(/METHOD=([^,]+)/) || [])[1]
      keyUri = method === 'AES-128' ? resolve(baseUrl, (l.match(/URI="([^"]+)"/) || [])[1] || '') : null
    } else if (l.startsWith('#EXT-X-MAP')) return null
    else if (!l.startsWith('#')) segs.push({ url: resolve(baseUrl, l), keyUri })
  }
  return segs
}

;(async () => {
  const master = 'https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8'
  const r1 = await fetch(master, { headers: { 'User-Agent': UA } })
  const t1 = await r1.text()
  console.log(`\nmaster -> HTTP ${r1.status} ${t1.length}B 含 STREAM-INF=${t1.includes('#EXT-X-STREAM-INF')}`)
  const variant = pickVariant(t1, master)
  console.log('选中的最高码率变体:', variant)
  const r2 = await fetch(variant, { headers: { 'User-Agent': UA } })
  const t2 = await r2.text()
  const segs = parseSegments(t2, variant)
  console.log(`变体 -> HTTP ${r2.status} 分片数=${segs ? segs.length : 'null(fMP4/不支持)'} 加密=${segs && segs[0].keyUri ? segs[0].keyUri : '无'}`)
  if (segs && segs.length) {
    let ok = 0
    for (const s of segs.slice(0, 2)) {
      const b = Buffer.from(await (await fetch(s.url, { headers: { 'User-Agent': UA } })).arrayBuffer())
      const sync = b[0] === 0x47
      if (sync) ok++
      console.log(`  分片 ${s.url.split('/').pop()} ${b.length}B 首字节=0x${b[0].toString(16)} TS同步=${sync}`)
    }
    console.log(ok === 2 ? 'OK：分片是 MPEG-TS，顺序拼接即可成 .ts' : '!! 分片不是 TS')
  }
})().catch(e => console.log('ERR', e.message))
