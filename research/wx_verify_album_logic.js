// 逐行等价复刻 Kotlin 新版 WechatArticle：先图文正文，再图片消息（图集）
const fs=require("fs");
const NAMED={amp:"&",lt:"<",gt:">",quot:'"',apos:"'",nbsp:" ",middot:"·",hellip:"…",mdash:"—",ndash:"–",ldquo:"“",rdquo:"”",lsquo:"‘",rsquo:"’",times:"×"};
function decode(s){return s.replace(/&(#x?[0-9a-fA-F]+|[a-zA-Z]+);/g,(m,b)=>{if(/^#x/i.test(b)){const c=parseInt(b.slice(2),16);return isNaN(c)?m:String.fromCodePoint(c);}if(b[0]==="#"){const c=parseInt(b.slice(1),10);return isNaN(c)?m:String.fromCodePoint(c);}return NAMED[b.toLowerCase()]??m;});}
function unescapeJs(s){return decode(s.replace(/\\x26/g,"&").replace(/\\u0026/g,"&").replace(/\\\//g,"/").replace(/\\\\\//g,"/"));}
function attr(tag,name){const re=new RegExp("\\b"+name.replace(/[.*+?^${}()|[\]\\]/g,"\\$&")+"\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");const m=tag.match(re);return m?(m[1]||m[2]||m[3]||null):null;}
function first(re,src){const m=src.match(re);return m&&m[1]&&m[1].trim()?m[1]:null;}
function splitObjects(text){const out=[];let depth=0,start=-1,inStr=false,quote=" ",esc=false;for(let i=0;i<text.length;i++){const c=text[i];if(inStr){if(esc)esc=false;else if(c==="\\")esc=true;else if(c===quote)inStr=false;continue;}if(c==="'"||c==='"'){inStr=true;quote=c;continue;}if(c==="{"){if(depth===0)start=i;depth++;}else if(c==="}"){depth--;if(depth===0&&start>=0){out.push(text.slice(start,i+1));start=-1;}}}return out;}
function matchBracket(text,start){let depth=0,inStr=false,quote=" ",esc=false;for(let i=start;i<text.length;i++){const c=text[i];if(inStr){if(esc)esc=false;else if(c==="\\")esc=true;else if(c===quote)inStr=false;continue;}if(c==="'"||c==='"'){inStr=true;quote=c;}else if(c==="[")depth++;else if(c==="]"){depth--;if(depth===0)return i+1;}}return -1;}
function extOf(u){if(/wx_fmt=png/i.test(u))return "png";if(/wx_fmt=gif/i.test(u))return "gif";if(/wx_fmt=jpe?g/i.test(u))return "jpg";if(/wx_fmt=webp/i.test(u))return "webp";return "";}
const TITLE=[/var\s+msg_title\s*=\s*'([^']*)'/,/var\s+msg_title\s*=\s*"([^"]*)"/,/<meta\s+property="og:title"\s+content="([^"]*)"/,/<meta\s+name="twitter:title"\s+content="([^"]*)"/,/id="activity-name"[^>]*>[\s\S]{0,200}?<span[^>]*>([^<]*)<\/span>/];
const NICK=[/var\s+nickname\s*=\s*htmlDecode\("([^"]*)"\)/,/var\s+nickname\s*=\s*'([^']*)'/,/id="js_name"[^>]*>\s*([^<]*?)\s*</,/nick_name:\s*'([^']*)'/];
const AVA=[/round_head_img:\s*'([^']*)'/,/<meta\s+property="og:image"\s+content="([^"]*)"/];
function firstOf(pats,src){for(const p of pats){const v=first(p,src);if(v)return v;}return null;}

function parseContentImages(html){
  const cs=html.indexOf('id="js_content"'); if(cs<0) return null;
  const em=html.indexOf("rich_media_area_extra",cs);
  const ce=em>cs?em:Math.min(html.length,cs+2000000);
  const body=html.slice(cs,ce);
  const items=[];
  for(const m of body.matchAll(/<img\b[^>]*>/gi)){
    const t=m[0]; const raw=attr(t,"data-src")||attr(t,"src"); if(!raw) continue;
    const url=decode(raw).trim(); if(url.startsWith("data:")||!url) continue;
    if(!url.includes("qpic.cn")) continue;
    const original=url.replace(/\/640(?=\?|$)/,"/0");
    const w=parseInt(attr(t,"data-w")||"0",10)||0, r=parseFloat(attr(t,"data-ratio")||"0")||0;
    items.push({url:original,cand:[url].filter(u=>u!==original),w,h:(w>0&&r>0)?Math.trunc(w*r):0,ext:extOf(url)});
  }
  const seen=new Set(); const d=items.filter(i=>seen.has(i.url)?false:(seen.add(i.url),true));
  return d.length?d:null;
}
function parseAlbum(html){
  const mk=html.indexOf("picture_page_info_list: [");
  if(mk<0) return null;
  const as=mk+"picture_page_info_list: [".length-1;
  const ae=matchBracket(html,as); if(ae<0) return null;
  const arr=html.slice(as,ae);
  const buckets=splitObjects(arr);
  const items=[];
  for(const b of buckets){
    const cdn=first(/cdn_url:\s*'([^']*)'/,b); const cdnU=cdn?unescapeJs(cdn):"";
    const show=/show_original:\s*true/.test(b);
    const orig=first(/original_info:\s*\{[\s\S]{0,800}?cdn_url:\s*'([^']*)'/,b); const origU=orig?unescapeJs(orig):"";
    const wm=first(/watermark_info:\s*\{[\s\S]{0,600}?cdn_url:\s*'([^']*)'/,b);
    const isQr=/is_qr_code:\s*'1'/.test(b);
    const w=parseInt((b.match(/width:\s*'(\d+)'\s*\*\s*1/)||[])[1]||"0",10)||0;
    const h=parseInt((b.match(/height:\s*'(\d+)'\s*\*\s*1/)||[])[1]||"0",10)||0;
    if(isQr) continue;
    const primary=(show&&origU)?origU:cdnU;
    if(!primary) continue;
    items.push({url:primary,usedOriginal:primary===origU&&!!origU,cand:[cdnU].filter(u=>u&&u!==primary),w,h,ext:extOf(cdnU||primary),hasWm:!!wm});
    console.log("   item:",primary===origU?"original_info":"cdn_url",`${w}x${h}`,"watermark版本存在:",!!wm, primary.slice(0,52));
  }
  return items.length?items:null;
}
for(const f of ["research/wx_fail.html","research/wx_pc-chrome.html"]){
  const html=fs.readFileSync(f,"utf8");
  const title=firstOf(TITLE,html); const author=firstOf(NICK,html);
  const av=firstOf(AVA,html);
  console.log("=====",f);
  console.log("  title:",JSON.stringify(title?unescapeJs(title).trim():null));
  console.log("  author:",JSON.stringify(author?unescapeJs(author).trim():null),"| avatar:",av?unescapeJs(av).slice(0,50):"(无)");
  const items=parseContentImages(html)||parseAlbum(html);
  console.log("  页面形态:",html.includes('id="js_content"')?"article":"picture_message","| 图片:",items?items.length:0);
  if(items&&items.length<=5) items.forEach((i,n)=>console.log(`   [${n}] ${i.url.slice(-40)} ${i.w}x${i.h} ${i.ext} 候选${i.cand.length}`));
}
