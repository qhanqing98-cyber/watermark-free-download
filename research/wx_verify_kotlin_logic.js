// 逐行等价复刻 Kotlin 的 core/Html.kt + platform/wechat/WechatArticle.kt
const fs=require("fs");
const NAMED={amp:"&",lt:"<",gt:">",quot:'"',apos:"'",nbsp:" ",middot:"·",hellip:"…",mdash:"—",ndash:"–",ldquo:"“",rdquo:"”",lsquo:"‘",rsquo:"’",times:"×"};
function decode(input){
  return input.replace(/&(#x?[0-9a-fA-F]+|[a-zA-Z]+);/g, (m,body)=>{
    if(/^#x/i.test(body)){ const c=parseInt(body.slice(2),16); return isNaN(c)?m:String.fromCodePoint(c); }
    if(body.startsWith("#")){ const c=parseInt(body.slice(1),10); return isNaN(c)?m:String.fromCodePoint(c); }
    return NAMED[body.toLowerCase()] ?? m;
  });
}
function attr(tag,name){
  const re=new RegExp("\\b"+name.replace(/[.*+?^${}()|[\]\\]/g,"\\$&")+"\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
  const m=tag.match(re); if(!m) return null;
  return m[1] || m[2] || m[3] || null;
}
function first(re,src,group=1){ const m=src.match(re); return m&&m[group]&&m[group].trim()?m[group]:null; }
const TITLE=[/var\s+msg_title\s*=\s*'([^']*)'/, /var\s+msg_title\s*=\s*"([^"]*)"/, /<meta\s+property="og:title"\s+content="([^"]*)"/, /id="activity-name"[^>]*>[\s\S]{0,200}?<span[^>]*>([^<]*)<\/span>/];
const NICK=[/var\s+nickname\s*=\s*htmlDecode\("([^"]*)"\)/, /var\s+nickname\s*=\s*'([^']*)'/, /id="js_name"[^>]*>\s*([^<]*?)\s*</];
const IMG_TAG=/<img\b[^>]*>/gi;
const html=fs.readFileSync("research/wx_pc-chrome.html","utf8");

const contentStart=html.indexOf('id="js_content"');
console.log("contentStart:",contentStart);
const endMarker=html.indexOf("rich_media_area_extra",contentStart);
const contentEnd=endMarker>contentStart?endMarker:Math.min(html.length,contentStart+2000000);
const body=html.slice(contentStart,contentEnd);
console.log("body len:",body.length);

const title=decode(firstFirst(TITLE,html)||"").trim();
const author=decode(firstFirst(NICK,html)||"").trim();
const coverRaw=first(/var\s+msg_cdn_url\s*=\s*"([^"]*)"/,html);
const cover=coverRaw?decode(coverRaw).trim():"";
console.log("title:",JSON.stringify(title),"| author:",JSON.stringify(author),"| cover:",cover.slice(0,60));

const items=[]; let skipNonQpic=0, skipNoUrl=0;
for(const m of body.matchAll(IMG_TAG)){
  const tag=m[0];
  const raw=attr(tag,"data-src")||attr(tag,"src");
  if(!raw){ skipNoUrl++; continue; }
  const url=decode(raw).trim();
  if(url.startsWith("data:")||!url){ skipNoUrl++; continue; }
  if(!url.includes("qpic.cn")){ skipNonQpic++; continue; }
  const original=url.replace(/\/640(?=\?|$)/,"/0");
  const w=parseInt(attr(tag,"data-w")||"0",10)||0;
  const ratio=parseFloat(attr(tag,"data-ratio")||"0")||0;
  const h=(w>0&&ratio>0)?Math.trunc(w*ratio):0;
  const ext=/wx_fmt=png/i.test(url)?"png":/wx_fmt=gif/i.test(url)?"gif":(/wx_fmt=jpeg/i.test(url)||/wx_fmt=jpg/i.test(url))?"jpg":"";
  items.push({url:original,orig:url,w,h,ext});
}
const seen=new Set(); const distinct=items.filter(i=>seen.has(i.url)?false:(seen.add(i.url),true));
console.log("imgs:",items.length,"| distinct:",distinct.length,"| skipNonQpic:",skipNonQpic,"| skipNoUrl:",skipNoUrl);
distinct.slice(0,3).forEach((i,n)=>console.log(`  [${n}]`,i.url.slice(-52),`${i.w}x${i.h}`,i.ext,"| 640版候选:",i.orig!==i.url));
console.log("...");
const last=distinct[distinct.length-1];
console.log(`  [${distinct.length-1}]`,last.url.slice(-52),`${last.w}x${last.h}`,last.ext);
console.log("全部是 /0 结尾或含 wx_fmt:",distinct.every(i=>/\/0(\?|$)/.test(i.url)));

function firstFirst(pats,src){ for(const p of pats){ const v=first(p,src); if(v) return v; } return null; }
