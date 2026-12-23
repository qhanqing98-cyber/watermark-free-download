// 复刻 update/Updater.kt 的解析 / 版本比较逻辑，并对真实 GitHub Releases 做一次实网校验。
// 用法: node research/upd_verify.js
const REPO = 'qhanqing98-cyber/watermark-free-download'
const UA = 'wushuiyin-update-check' // 与 Updater.UA 一致
const LATEST = `https://api.github.com/repos/${REPO}/releases/latest`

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
  const resp = await fetch(LATEST, {
    headers: { Accept: 'application/vnd.github+json', 'User-Agent': UA },
  })
  console.log(`\nGET ${LATEST}\n  -> HTTP ${resp.status} rate-remaining=${resp.headers.get('x-ratelimit-remaining')}`)
  if (!resp.ok) { console.log('  !! 非 200，Updater.fetchLatest 会抛 HTTP ' + resp.status); return }
  const json = await resp.json()
  // 与 Updater.fetchLatest 同一套字段读取
  const tag = String(json.tag_name || '').trim().replace(/^[vV]/, '')
  const assets = Array.isArray(json.assets) ? json.assets : []
  const apk = assets.find(a => String(a.name || '').toLowerCase().endsWith('.apk'))
  console.log(`  tag_name=${json.tag_name} -> versionName=${tag}`)
  console.log(`  body=${JSON.stringify((json.body || '').slice(0, 60))}...`)
  console.log(`  assets=${assets.map(a => `${a.name} (${a.size})`).join(', ') || '(none)'}`)
  if (!apk) { console.log('  !! 没有 .apk 附件，Updater.fetchLatest 会抛错'); return }
  console.log(`  apkUrl=${apk.browser_download_url}`)
  console.log(`  isNewer(${tag}, 1.6.0) = ${isNewer(tag, '1.6.0')}（当前版本 1.6.0 时应该为 false）`)

  // 模拟 App 的下载：同一 UA、不带 token、跟随重定向，看状态码 / 大小 / 是不是 zip(PK)
  const r2 = await fetch(apk.browser_download_url, { headers: { 'User-Agent': UA } })
  const buf = Buffer.from(await r2.arrayBuffer())
  const pk = buf[0] === 0x50 && buf[1] === 0x4b
  console.log(`\nGET browser_download_url (未登录, UA=${UA})\n  -> HTTP ${r2.status} content-type=${r2.headers.get('content-type')} bytes=${buf.length} 期望=${apk.size} PK头=${pk}`)
  if (r2.status === 200 && buf.length === apk.size && pk) console.log('  OK：未登录可下载、大小一致、是 APK(zip)')
  else console.log('  !! 下载校验不通过')
})().catch(e => { console.log('ERR', e.message); process.exitCode = 1 })
