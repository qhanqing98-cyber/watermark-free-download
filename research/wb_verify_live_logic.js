// 复刻 Kotlin 新版 WeiboStatus：原图改写 + 实况映射/兜底
const fs=require("fs");
const d=JSON.parse(fs.readFileSync("research/wb_live.json","utf8")).data;
const SIZES=new Set(["orj360","orj480","orj1080","thumb150","thumbnail","square","small","bmiddle","mw690","mw1024","mw2000","wap180","wap320","wap720","original","large"]);
const preferHttps=u=>u.startsWith("http://")?"https://"+u.slice(7):u;
function toOriginalImage(best){
  const m=best.match(/^(https?:\/\/[a-z0-9.]*sinaimg\.cn\/)([a-z0-9._]+)(\/.*)$/i);
  if(!m) return best;
  const [,host,seg,rest]=m;
  if(!SIZES.has(seg.toLowerCase())) return best;
  return host+"large"+rest;
}
const wrap=usid=>"https://video.weibo.com/media/play?livephoto="+encodeURIComponent("https://livephoto.us.sinaimg.cn/"+usid+".mov");
function buildLiveMap(d){
  const out={};
  const m=d.live_photo_video_data||{};
  for(const pid of Object.keys(m)){
    const o=m[pid]||{};
    const usid=o.usid_hd||o.usid||"";
    if(usid) out[pid]=wrap(usid);
  }
  return out;
}
function leftovers(d,liveMap){
  const arr=d.live_photo||[]; const used=new Set(Object.values(liveMap));
  return arr.map(preferHttps).filter(u=>u&&!used.has(u));
}
const liveMap=buildLiveMap(d);
const left=leftovers(d,liveMap);
console.log("pics:",d.pics.length,"| 映射:",Object.keys(liveMap).length,"| 兜底条数:",left.length);
let li=0;
const items=d.pics.map((pic,i)=>{
  const urls=[];
  for(const k of ["large","original","largest","bmiddle","url"]){
    const v=pic[k]; if(typeof v==="string"&&v.startsWith("http"))urls.push(v);
    else if(v&&typeof v==="object"&&v.url)urls.push(v.url);
  }
  const cleaned=[...new Set(urls.map(preferHttps))];
  const best=toOriginalImage(cleaned[0]);
  const live=liveMap[pic.pid]|| (left[li++]||"");
  return {pid:pic.pid.slice(-8),url:best,cands:cleaned.filter(u=>u!==best),live:!!live,liveUrl:live};
});
console.log("图片项:",items.length,"| 带实况的:",items.filter(i=>i.live).length);
items.forEach((it,i)=>console.log(`  [${i}] ${it.pid} -> ${it.url.replace("https://","")} | 候选${it.cands.length} | live=${it.live}`));
// 实网验证：原图与实况都能下
const UA="Mozilla/5.0 (Linux; Android 13) Chrome/119.0.0.0 Mobile Safari/537.36";
function dims(b){ if(b[0]===0xFF&&b[1]===0xD8){let i=2;while(i<b.length){if(b[i]!==0xFF){i++;continue;}const m=b[i+1];if(m>=0xC0&&m<=0xCF&&m!==0xC4&&m!==0xC8&&m!==0xCC)return b.readUInt16BE(i+7)+"x"+b.readUInt16BE(i+5);const l=b.readUInt16BE(i+2);i+=2+l;}return "jpeg";} return "?"; }
(async()=>{
  console.log("\n=== 实网抽查 ===");
  for(const it of [items[0],items[4]]){
    const r=await fetch(it.url,{headers:{"User-Agent":UA,"Referer":"https://weibo.com/"}});
    const b=Buffer.from(await r.arrayBuffer());
    console.log(`  原图 ${it.pid}: ${r.status} ${(b.length/1024/1024).toFixed(2)}MB ${dims(b)}`);
  }
  for(const it of items.filter(x=>x.live).slice(0,3)){
    const r=await fetch(it.liveUrl,{headers:{"User-Agent":UA,"Referer":"https://weibo.com/"}});
    const b=Buffer.from(await r.arrayBuffer());
    console.log(`  实况 ${it.pid}: ${r.status} ${(b.length/1024).toFixed(0)}KB ${r.headers.get("content-type")} magic=${JSON.stringify(b.slice(4,8).toString())}`);
  }
})();
