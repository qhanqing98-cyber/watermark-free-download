const fs=require("fs");
const html=fs.readFileSync("research/wx_fail.html","utf8");
const startKey="picture_page_info_list: [";
const s=html.indexOf(startKey);
let depth=0,end=-1;
for(let p=s+startKey.length-1;p<html.length;p++){const c=html[p];if(c==="[")depth++;else if(c==="]"){depth--;if(depth===0){end=p+1;break;}}}
const arrText=html.slice(s,end);
// 按顶层 item 粗切：每个 item 以 "\n},\n{" 分隔
const items=arrText.split(/\n\},\s*\n\{/).map(t=>t);
console.log("粗切 item 数:",items.length);
function unesc(u){ return u.replace(/\\x26/g,"&").replace(/&amp;/g,"&").replace(/\\\//g,"/"); }
function grab(t,re){ const m=t.match(re); return m?unesc(m[1]):""; }
const UA="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
function dims(buf){
  if(buf[0]===0xFF&&buf[1]===0xD8){let i=2;while(i<buf.length){if(buf[i]!==0xFF){i++;continue;}const m=buf[i+1];if(m>=0xC0&&m<=0xCF&&m!==0xC4&&m!==0xC8&&m!==0xCC)return {t:"jpeg",w:buf.readUInt16BE(i+7),h:buf.readUInt16BE(i+5)};const l=buf.readUInt16BE(i+2);i+=2+l;}return {t:"jpeg"};}
  if(buf.slice(0,8).equals(Buffer.from([0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A]))) return {t:"png",w:buf.readUInt32BE(16),h:buf.readUInt32BE(20)};
  if(buf.slice(0,4).toString()==="RIFF"&&buf.slice(8,12).toString()==="webp") return {t:"webp"};
  return {t:"?"};
}
(async()=>{
  for(const [i,t] of items.entries()){
    const cdn=grab(t,/cdn_url:\s*'([^']+)'/);
    const wm=grab(t,/watermark_info:\s*\{[\s\S]*?cdn_url:\s*'([^']*)'/);
    const orig=grab(t,/original_info:\s*\{[\s\S]*?cdn_url:\s*'([^']*)'/);
    const show=/show_original:\s*true/.test(t);
    const w=grab(t,/width:\s*'(\d+)'\s*\*\s*1/), h=grab(t,/height:\s*'(\d+)'\s*\*\s*1/);
    const size=grab(t,/file_size:\s*'(\d+)'\s*\*\s*1/);
    console.log(`\n[item ${i}] 记录尺寸 ${w}x${h} | show_original=${show} | file_size=${size}`);
    for(const [name,u] of [["cdn_url",cdn],["original",orig],["watermark",wm]]){
      if(!u){console.log("   ",name,"(空)");continue;}
      try{
        const r=await fetch(u,{headers:{"User-Agent":UA}});
        const b=Buffer.from(await r.arrayBuffer());
        console.log("   ",name.padEnd(10),r.status,(b.length/1024/1024).toFixed(2)+"MB",r.headers.get("content-type"),JSON.stringify(dims(b)),u.slice(0,60));
        if(r.status===200 && name==="cdn_url" && i===0) fs.writeFileSync("research/wx_album_cdn.jpg",b);
        if(r.status===200 && name==="original" && i===0) fs.writeFileSync("research/wx_album_orig.bin",b);
      }catch(e){console.log("   ",name,"ERR",e.message);}
    }
  }
})();
