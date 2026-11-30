// 逐行等价复刻 Kotlin 的 WeiboStatus（图片顺序 / 视频 / 混合媒体 / 转发 / 文本清洗）
const fs=require("fs");
const NAMED={amp:"&",lt:"<",gt:">",quot:'"',apos:"'",nbsp:" ",middot:"·",hellip:"…",mdash:"—",ndash:"–",ldquo:"“",rdquo:"”",lsquo:"‘",rsquo:"’",times:"×"};
function decode(s){return s.replace(/&(#x?[0-9a-fA-F]+|[a-zA-Z]+);/g,(m,b)=>{if(/^#x/i.test(b)){const c=parseInt(b.slice(2),16);return isNaN(c)?m:String.fromCodePoint(c);}if(b[0]==="#"){const c=parseInt(b.slice(1),10);return isNaN(c)?m:String.fromCodePoint(c);}return NAMED[b.toLowerCase()]??m;});}
const preferHttps=u=>u.startsWith("http://")?"https://"+u.slice(7):u;
function extOf(u){const p=u.split("?")[0].toLowerCase();if(p.endsWith(".png"))return"png";if(p.endsWith(".gif"))return"gif";if(p.endsWith(".webp"))return"webp";if(p.endsWith(".mp4"))return"mp4";return"jpg";}
function cleanText(raw){if(!raw)return"";return decode(raw.replace(/<[^>]+>/g," ")).replace(/\s+/g," ").replace(/全文$/,"").trim();}
function itemFromPic(pic){
  const ordered=[];
  for(const k of ["large","original","largest","bmiddle","url"]){
    const v=pic[k];
    if(typeof v==="string"&&v.startsWith("http"))ordered.push(v);
    else if(v&&typeof v==="object"&&typeof v.url==="string"&&v.url)ordered.push(v.url);
  }
  const cleaned=[...new Set(ordered.map(preferHttps))];
  if(!cleaned.length)return null;
  return {kind:"IMAGE",url:cleaned[0],candidates:cleaned.slice(1),ext:extOf(cleaned[0])};
}
function imagesOf(d){const out=[];if(Array.isArray(d.pics))for(const p of d.pics){const it=itemFromPic(p||{});if(it)out.push(it);}
  if(d.pic_infos&&typeof d.pic_infos==="object")for(const k of Object.keys(d.pic_infos)){const it=itemFromPic(d.pic_infos[k]||{});if(it)out.push(it);} return out;}
function videoOf(d){
  const page=d.page_info; if(!page)return null;
  const urls=new Set();
  if(page.media_info){for(const k of ["stream_url_hd","stream_url"]){const u=page.media_info[k];if(u)urls.add(u);}}
  if(page.urls&&typeof page.urls==="object")for(const k of Object.keys(page.urls)){const v=page.urls[k];
    if(typeof v==="string"&&v.startsWith("http"))urls.add(v);
    else if(v&&typeof v==="object"){const u=v.url||v.mp4_url;if(u)urls.add(u);}}
  const cleaned=[...new Set([...urls].map(preferHttps))];
  if(!cleaned.length)return null;
  return {kind:"VIDEO",url:cleaned[0],candidates:cleaned.slice(1),ext:"mp4"};
}
function mixMediaOf(d){
  const mix=d.mix_media_info&&d.mix_media_info.items; if(!Array.isArray(mix))return[];
  const out=[];
  for(const item of mix){ if(!item||!item.data)continue; const type=item.type,data=item.data;
    if(type==="video"){const m=data.media_info;const u=(m&&(m.stream_url_hd||m.stream_url))||"";if(u)out.push({kind:"VIDEO",url:preferHttps(u),candidates:[],ext:"mp4"});}
    else{const ordered=[];for(const k of ["large","original","url"]){const v=data[k];
      if(typeof v==="string"&&v.startsWith("http"))ordered.push(v);
      else if(v&&typeof v==="object"&&v.url)ordered.push(v.url);}
      const cleaned=[...new Set(ordered.map(preferHttps))];
      if(cleaned.length)out.push({kind:"IMAGE",url:cleaned[0],candidates:cleaned.slice(1),ext:extOf(cleaned[0])});}}
  return out;
}
function parse(json,fallbackId){
  let root; try{root=JSON.parse(json);}catch(e){return null;}
  let d=null;
  if("ok" in root){ if(root.ok!==1) return null; d=(root.data&&typeof root.data==="object")?root.data:root; }
  else if(root.data) d=root.data; else d=root;
  if(!d)return null;
  const id=["mblogid","mid","idstr","id"].map(k=>d[k]&&String(d[k])).find(v=>v&&v.trim())||fallbackId;
  const user=d.user||{};
  const author=user.screen_name||"";
  const avatar=["avatar_hd","profile_image_url","avatar_large"].map(k=>user[k]||"").find(v=>v)||"";
  const desc=cleanText(d.text||"");
  let items=[...imagesOf(d)]; const v=videoOf(d); if(v)items.push(v); items=items.concat(mixMediaOf(d));
  if(!items.length){const rt=d.retweeted_status; if(rt){items=items.concat(imagesOf(rt)); const rv=videoOf(rt); if(rv)items.push(rv); items=items.concat(mixMediaOf(rt));}}
  const seen=new Set(); const distinct=items.filter(i=>seen.has(i.url)?false:(seen.add(i.url),true));
  if(!distinct.length)return null;
  const cover=(d.page_info&&d.page_info.page_pic&&d.page_info.page_pic.url)||"";
  return {id,author,avatar:preferHttps(avatar),desc:desc.slice(0,60),cover:preferHttps(cover),items:distinct};
}
// A) 真实样本：视频微博
const real=parse(fs.readFileSync("research/wb_status.json","utf8"),"RtKyJcjmT");
console.log("=== 真实样本（人民日报视频微博）");
console.log("  id:",real.id,"| 作者:",real.author,"| 头像https:",real.avatar.startsWith("https://"));
console.log("  描述:",JSON.stringify(real.desc));
console.log("  媒体:",real.items.length,"项");
real.items.forEach(i=>console.log(`   ${i.kind} ${i.url.slice(0,80)} 候选${i.candidates.length}`));
// B) 合成样本：验证多图字段兼容顺序与去重（★ 非真实数据，仅验证逻辑）
const synth={ok:1,data:{mblogid:"AbCdEfGhI",user:{screen_name:"测试号",avatar_hd:"http://tvax1.sinaimg.cn/x.jpg"},
  text:"<a>@某人</a> 三张图 &amp; 转发测试",
  pics:[
    {pid:"1",url:"http://ww1.sinaimg.cn/orj360/a.jpg",large:{url:"http://ww1.sinaimg.cn/large/a.jpg"},original:{url:"http://ww1.sinaimg.cn/original/a.jpg"}},
    {pid:"2",url:"http://ww1.sinaimg.cn/orj360/b.jpg",bmiddle:{url:"http://ww1.sinaimg.cn/bmiddle/b.jpg"}},
    {pid:"3",large:{url:"http://ww1.sinaimg.cn/large/c.gif"}}
  ]}};
const s=parse(JSON.stringify(synth),"x");
console.log("\n=== 合成样本（仅验证字段兼容顺序，非真实数据）");
console.log("  作者:",s.author,"| 描述:",JSON.stringify(s.desc),"| 图片:",s.items.length);
s.items.forEach(i=>console.log(`   ${i.kind} 首选=${i.url} 候选=${JSON.stringify(i.candidates)} ext=${i.ext}`));
// C) 合成样本：混合媒体 + 转发兜底
const synth2={ok:1,data:{mblogid:"MixTest01",user:{screen_name:"混合号"},text:"混合",
  mix_media_info:{items:[{type:"pic",data:{large:{url:"http://ww1.sinaimg.cn/large/m1.jpg"}}},
                          {type:"video",data:{media_info:{stream_url_hd:"http://f.video.weibocdn.com/m2.mp4"}}}]}}};
const m=parse(JSON.stringify(synth2),"y");
console.log("\n=== 合成样本：mix_media_info");
m.items.forEach(i=>console.log(`   ${i.kind} ${i.url}`));
const synth3={ok:1,data:{mblogid:"RtTest001",user:{screen_name:"转发号"},text:"转发正文",
  retweeted_status:{pics:[{large:{url:"http://ww1.sinaimg.cn/large/rt.jpg"}}]}}};
const r3=parse(JSON.stringify(synth3),"z");
console.log("\n=== 合成样本：转发兜底");
console.log("  items:",r3?r3.items.map(i=>i.kind+" "+i.url).join(" | "):"null");
