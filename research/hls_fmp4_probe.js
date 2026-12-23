// HLS fMP4 / BYTERANGE 支持（v1.9.0）的纯逻辑探针：
//   拿 Apple 公开的 fMP4 示例流（#EXT-X-MAP + #EXT-X-BYTERANGE，全部分片都在同一个 main.mp4 里）：
//   master → 最高码率变体 → 解析 EXT-X-MAP(BYTERANGE) / EXT-X-BYTERANGE 分片 →
//   用 Range 请求取初始化段 + 前 2 个分片 → 看状态码 / 字节数 / 头部 box（ftyp）是否正确。
// 用法: node research/hls_fmp4_probe.js
const UA = 'Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36'
const MASTER = 'https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8'

const hdr = { 'User-Agent': UA }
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
// 与 HlsDownloader.parsePlaylist 同一套状态机
function parsePlaylist(text, baseUrl) {
  const segs = []
  let init = null, keyUri = null, seqBase = 0, pending = null, lastRangeEnd = 0
  for (const raw of text.split(/\r?\n/)) {
    const l = raw.trim()
    if (!l) continue
    if (l.startsWith('#EXT-X-MEDIA-SEQUENCE:')) seqBase = parseInt(l.split(':')[1], 10) || 0
    else if (l.startsWith('#EXT-X-KEY:')) {
      const method = (l.match(/METHOD=([^,]+)/) || [])[1]
      if (method === 'AES-128') keyUri = resolve(baseUrl, (l.match(/URI="([^"]+)"/) || [])[1] || '')
      else if (method && method !== 'NONE') return { error: 'unsupported-encryption:' + method }
    } else if (l.startsWith('#EXT-X-MAP:')) {
      init = { url: resolve(baseUrl, (l.match(/URI="([^"]+)"/) || [])[1]), range: parseRange((l.match(/BYTERANGE="([^"]+)"/) || [])[1]) }
    } else if (l.startsWith('#EXT-X-BYTERANGE:')) {
      const v = l.split(':')[1].trim()
      const [lenS, offS] = v.split('@')
      pending = { length: parseInt(lenS, 10), offset: offS !== undefined ? parseInt(offS, 10) : lastRangeEnd }
    } else if (!l.startsWith('#')) {
      if (pending) { lastRangeEnd = pending.offset + pending.length }
      segs.push({ url: resolve(baseUrl, l), seq: seqBase + segs.length, range: pending })
      pending = null
    }
  }
  return { init, segs }
}
function parseRange(s) {
  if (!s) return null
  const [lenS, offS] = s.trim().split('@')
  return { length: parseInt(lenS, 10), offset: offS !== undefined ? parseInt(offS, 10) : 0 }
}
async function getRange(url, range) {
  const headers = { ...hdr }
  if (range) headers.Range = `bytes=${range.offset}-${range.offset + range.length - 1}`
  const r = await fetch(url, { headers })
  const b = Buffer.from(await r.arrayBuffer())
  return { status: r.status, bytes: b }
}

;(async () => {
  const t0 = await (await fetch(MASTER, { headers: hdr })).text()
  const variant = pickVariant(t0, MASTER)
  console.log('最高码率变体:', variant)
  const t1 = await (await fetch(variant, { headers: hdr })).text()
  const p = parsePlaylist(t1, variant)
  if (p.error) { console.log('解析失败:', p.error); return }
  console.log(`EXT-X-MAP: ${p.init ? p.init.url.split('/').pop() + ' range=' + JSON.stringify(p.init.range) : '无'}`)
  console.log(`分片数=${p.segs.length}  前 3 个: ${p.segs.slice(0, 3).map(s => JSON.stringify(s.range)).join(' ')}`)

  const init = await getRange(p.init.url, p.init.range)
  console.log(`\n初始化段 -> HTTP ${init.status} ${init.bytes.length}B (期望 ${p.init.range.length}) ftyp@4=${init.bytes.slice(4, 8).toString('latin1')}`)
  const seg1 = await getRange(p.segs[0].url, p.segs[0].range)
  console.log(`分片1 -> HTTP ${seg1.status} ${seg1.bytes.length}B (期望 ${p.segs[0].range.length}) 头8字节=${seg1.bytes.slice(0, 8).toString('hex')}`)
  const seg2 = await getRange(p.segs[1].url, p.segs[1].range)
  console.log(`分片2 -> HTTP ${seg2.status} ${seg2.bytes.length}B (期望 ${p.segs[1].range.length})`)

  const joined = Buffer.concat([init.bytes, seg1.bytes, seg2.bytes])
  console.log(`\n拼起来: ${joined.length}B  ftyp 存在=${joined.indexOf('ftyp') >= 0}  moov=${joined.indexOf('moov') >= 0}  moof=${joined.indexOf('moof') >= 0}`)
  const ok = init.status === 206 && init.bytes.length === p.init.range.length && seg1.bytes.length === p.segs[0].range.length
  console.log(ok ? 'OK：Range 请求 206 且字节数一致；init + 分片顺序拼 = fMP4' : '!! 有不对的地方')
})().catch(e => console.log('ERR', e.message))
