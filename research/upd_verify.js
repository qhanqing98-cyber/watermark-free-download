// 复刻 update/Updater.kt 的解析 / 版本比较逻辑，并对真实 update.json 做一次实网校验。
// 用法: node research/upd_verify.js
const REPO = 'qhanqing98-cyber/watermark-free-download'
const UA = 'wushuiyin-update-check' // 与 Updater.UA 一致
// 与 Updater.UPDATE_SOURCES 同序：云服务器在前，GitHub 兜底
const UPDATE_URLS = [
  'https://app.elis0.cloud:8443/releases/update.json',
  `https://github.com/${REPO}/releases/latest/download/update.json`,
]

function versionParts(s) {
  return s.trim().replace(/^[vV]/, '').split('-')[0].split('+')[0]
    .split('.').map(x => parseInt(x, 10) || 0)
}
// 等价于 Updater.isNewer
function isNewer(remote, current) {
  const a = versionParts(remote), b = versionParts(current)
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    const x = a[i] || 0, y = b[i] || 0
    if (x !== y) return x > y
  }
  return false
}
// 等价于 Updater.hasUpdate：有 versionCode 就先比它
function hasUpdate(info, curCode, curName) {
  return info.versionCode > 0 ? info.versionCode > curCode : isNewer(info.versionName, curName)
}

const cases = [
  ['1.6.0', '1.5.1', true],
  ['1.5.1', '1.5.1', false],
  ['v1.6.0', '1.6.0', false],
  ['1.10.0', '1.9.9', true],
  ['1.6', '1.6.0', false],
  ['1.5.0', '1.5.1', false],
  ['1.6.0-beta', '1.6.0', false],
]
let bad = 0
for (const [r, c, expect] of cases) {
  const got = isNewer(r, c)
  if (got !== expect) bad++
  console.log(`isNewer(${r}, ${c}) = ${got}  期望 ${expect} ${got === expect ? 'OK' : 'MISMATCH'}`)
}
console.log(bad === 0 ? '版本比较用例全部通过' : `版本比较有 ${bad} 条不符`)
process.exitCode = bad === 0 ? 0 : 1

;(async () => {
  let best = null
  for (const url of UPDATE_URLS) {
    const resp = await fetch(url, { headers: { 'User-Agent': UA } })
    const text = await resp.text()
    console.log(`\nGET ${url}（不带 token，UA=${UA}）\n  -> HTTP ${resp.status} content-type=${resp.headers.get('content-type')}`)
    if (!resp.ok) { console.log('  !! 非 200：' + text.slice(0, 200)); continue }
    console.log('  body: ' + text.replace(/\s+/g, ' ').slice(0, 300))

    // 与 Updater.parseUpdateJson 同一套字段读取
    const json = JSON.parse(text)
    const info = {
      source: url,
      versionCode: parseInt(json.versionCode, 10) || 0,
      versionName: String(json.versionName || '').trim().replace(/^[vV]/, ''),
      notes: json.notes || '',
      apkUrl: String(json.url || '').trim(),
      apkName: String(json.url || '').split('?')[0].split('/').pop(),
      size: parseInt(json.size, 10) || 0,
    }
    console.log(`  -> versionCode=${info.versionCode} versionName=${info.versionName} apkName=${info.apkName} size=${info.size}`)
    console.log(`  hasUpdate(最新, 当前 versionCode=9 / 1.6.0) = ${hasUpdate(info, 9, '1.6.0')}（应该 false）`)
    console.log(`  hasUpdate(最新, 当前 versionCode=8 / 1.5.1) = ${hasUpdate(info, 8, '1.5.1')}（应该 true）`)
    if (!best || info.versionCode > best.versionCode) best = info
  }
  if (!best) { console.log('\n!! 两个更新源都不可用'); process.exitCode = 1; return }
  console.log(`\n采用（versionCode 最高）：${best.source} -> v${best.versionName}`)

  // 模拟 App 的下载：同一 UA、不带 token、跟随重定向，看状态码 / 大小 / 是不是 zip(PK)
  const r2 = await fetch(best.apkUrl, { headers: { 'User-Agent': UA } })
  const buf = Buffer.from(await r2.arrayBuffer())
  const pk = buf[0] === 0x50 && buf[1] === 0x4b
  console.log(`GET ${best.apkUrl}\n  -> HTTP ${r2.status} content-type=${r2.headers.get('content-type')} bytes=${buf.length} 期望=${best.size} PK头=${pk}`)
  if (r2.status === 200 && buf.length === best.size && pk) console.log('  OK：未登录可下载、大小一致、是 APK(zip)')
  else console.log('  !! 下载校验不通过')
})().catch(e => { console.log('ERR', e.message); process.exitCode = 1 })
