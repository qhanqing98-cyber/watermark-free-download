const fs=require("fs");
const html=fs.readFileSync("research/wx_pc-chrome.html","utf8");
function line(tag){ const i=html.indexOf(tag); return i<0?"(missing)":JSON.stringify(html.slice(i,i+160)); }
["var msg_title","var nickname","var msg_cdn_url","var msg_desc","var author","id=\"js_content\"","rich_media_area_extra","js_pc_qr_code","rich_media_tool","id=\"activity-name\""].forEach(t=>console.log(t.padEnd(24),">",line(t)));
console.log("\n各标记出现次数:");
["rich_media_area_extra","js_pc_qr_code","rich_media_tool","id=\"js_content\"","<img"].forEach(t=>console.log(" ",t.padEnd(24),(html.split(t).length-1)));
console.log("\n<meta> 头:");
[...html.matchAll(/<meta[^>]+(?:property|name)="(og:title|og:image|og:description|twitter:title|description)"[^>]*>/g)].forEach(m=>console.log("  ",m[0].slice(0,180)));
console.log("\nimg 样例（含全部属性）:");
const s=html.indexOf('id="js_content"');
const seg=html.slice(s, html.indexOf("rich_media_area_extra", s));
const first=[...seg.matchAll(/<img[^>]*>/g)].slice(0,3);
first.forEach(t=>console.log("  ",t[0].slice(0,300)));
