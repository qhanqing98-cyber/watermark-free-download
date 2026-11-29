const fs = require('fs');

const file = process.argv[2] || 'detail_sample.json';
let raw = JSON.parse(fs.readFileSync(file, 'utf8'));
let d = raw.aweme_detail || (raw.aweme_details && raw.aweme_details[0]) || raw;
const v = d.video || {};

function short(u) { return String(u).replace(/^https:\/\//, '').slice(0, 92); }

function dump(name, arr) {
  if (!arr) { console.log('--- ' + name + ': (无此字段)'); return; }
  console.log('--- ' + name + ' (' + arr.length + ' 条) ---');
  arr.forEach((u, i) => {
    const wm = /watermark=1/.test(u);
    console.log('  [' + i + '] ' + (wm ? '★带水印' : '  干净 ') + '  ' + short(u));
  });
}

console.log('aweme_id=' + d.aweme_id + '  aweme_type=' + d.aweme_type);
console.log('has_watermark(video)=' + v.has_watermark);
console.log('');
dump('video.play_addr.url_list', v.play_addr && v.play_addr.url_list);
dump('video.play_addr_h264.url_list', v.play_addr_h264 && v.play_addr_h264.url_list);
dump('video.download_addr.url_list', v.download_addr && v.download_addr.url_list);
dump('video.download_suffix_logo_addr.url_list', v.download_suffix_logo_addr && v.download_suffix_logo_addr.url_list);

console.log('');
console.log('=== bit_rate 各档 play_addr 水印情况 ===');
(v.bit_rate || []).forEach((r, i) => {
  const list = (r.play_addr && r.play_addr.url_list) || [];
  const bad = list.filter(u => /watermark=1/.test(u)).length;
  console.log('  [' + i + '] rate=' + r.bit_rate + ' gear=' + (r.gear_name || '') +
    ' 档内 ' + list.length + ' 条，其中带水印 ' + bad + ' 条');
});

console.log('');
console.log('=== share_url ===');
console.log('  ' + String(d.share_url || '(无)').slice(0, 160));

console.log('');
const all = JSON.stringify(d);
const cnt = (all.match(/watermark=1/g) || []).length;
console.log('=== 全 JSON 中 watermark=1 出现 ' + cnt + ' 次 ===');
const set = new Set();
for (const m of all.matchAll(/https:[^"]{0,240}watermark=1[^"]{0,140}/g)) {
  const s = m[0].replace(/\\u0026/g, '&').replace(/\\\//g, '/');
  const k = s.slice(0, 70);
  if (!set.has(k)) { set.add(k); console.log('  • ' + s.slice(0, 175)); }
  if (set.size >= 12) break;
}

console.log('');
console.log('=== images 字段 ===');
console.log('  存在=' + !!d.images + ' 数量=' + (d.images ? d.images.length : 0));
