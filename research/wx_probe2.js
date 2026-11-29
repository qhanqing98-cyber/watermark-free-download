const fs=require("fs");
const html=fs.readFileSync("research/wx_pc-chrome.html","utf8");
console.log("html len:",html.length);
// 作者 / 公众号
const nick=(html.match(/var nickname = "([^"]*)"/)||html.match(/id="js_name">([^<]*)</)||[])[1];
const author=(html.match(/var author = "([^"]*)"/)||[])[1];
const cdn=(html.match(/var msg_cdn_url = "([^"]*)"/)||[])[1];
console.log("nickname:",JSON.stringify(nick),"| author:",JSON.stringify(author));
console.log("msg_cdn_url:",cdn&&cdn.slice(0,120));
// 正文区块
const start=html.indexOf('id="js_content"');
const endMark=html.indexOf('rich_media_area_extra',start);
const body=html.slice(start, endMark>0?endMark:start+400000);
console.log("content len:",body.length);
// 提取所有 img 标签
const imgs=[...body.matchAll(/<img[^>]*>/g)].map(m=>m[0]);
console.log("img tags:",imgs.length);
const urls=[];
for(const t of imgs){
  const ds=(t.match(/data-src="([^"]*)"/)||[])[1];
  const src=(t.match(/\ssrc="([^"]*)"/)||[])[1];
  const dt=(t.match(/data-type="([^"]*)"/)||[])[1];
  const u=ds||src||"";
  if(u) urls.push({u,dt,hasDS:!!ds});
}
console.log("with url:",urls.length);
urls.slice(0,4).forEach(o=>console.log("  ",o.dt||"?",o.hasDS?"[data-src]":"[src]",o.u.slice(0,150)));
// 视频
const videos=[...html.matchAll(/<iframe[^>]*(?:mpvideo|v\.qq\.com)[^>]*>/g)].map(m=>m[0].slice(0,200));
console.log("video iframes:",videos.length); videos.forEach(v=>console.log("  ",v));
console.log("mpvideo mentions:",(html.match(/mpvideo/g)||[]).length);
console.log("base64 imgs:",urls.filter(o=>o.u.startsWith("data:")).length);
// 去重
const uniq=[...new Set(urls.map(o=>o.u))];
console.log("unique urls:",uniq.length);
fs.writeFileSync("research/wx_urls.json",JSON.stringify(urls.map(o=>o.u),"utf8",2),"utf8");
