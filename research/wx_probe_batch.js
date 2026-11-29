const fs=require("fs");
const urls=JSON.parse(fs.readFileSync("research/wx_urls.json","utf8"));
const UA="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
function dims(buf){
  if(buf[0]===0xFF&&buf[1]===0xD8){let i=2;while(i<buf.length){if(buf[i]!==0xFF){i++;continue;}const m=buf[i+1];if(m>=0xC0&&m<=0xCF&&m!==0xC4&&m!==0xC8&&m!==0xCC)return {t:"jpeg",w:buf.readUInt16BE(i+7),h:buf.readUInt16BE(i+5)};const l=buf.readUInt16BE(i+2);i+=2+l;}return {t:"jpeg"};}
  if(buf.slice(0,8).equals(Buffer.from([0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A]))) return {t:"png",w:buf.readUInt32BE(16),h:buf.readUInt32BE(20)};
  if(buf.slice(0,4).toString()==="RIFF"&&buf.slice(8,12).toString()==="webp") return {t:"webp"};
  if(buf.slice(0,3).toString()==="GIF") return {t:"gif"};
  return {t:"?"};
}
function orig(u){ return u.replace(/\/640(?=\?|$)/, "/0"); }
(async()=>{
  let ok=0, bigger=0, total=0, fails=[];
  for(const [i,u] of urls.entries()){
    const src=u, dst=orig(u);
    const a=Buffer.from(await (await fetch(src,{headers:{"User-Agent":UA}})).arrayBuffer());
    const rb=await fetch(dst,{headers:{"User-Agent":UA}});
    const b=Buffer.from(await rb.arrayBuffer());
    const da=dims(a), db=dims(b);
    total+=b.length;
    const grew = db.w>da.w||db.h>da.h;
    if(rb.status===200 && db.t) ok++;
    if(grew) bigger++;
    if(i<5||i===urls.length-1||rb.status!==200) console.log(`[${i}]`,src.split("/").pop().slice(0,18),"->",rb.status,
      `${da.w||0}x${da.h||0}(${(a.length/1024).toFixed(0)}KB) => ${db.w||0}x${db.h||0}(${(b.length/1024).toFixed(0)}KB)`, db.t, JSON.stringify(u.slice(u.indexOf("?"))));
  }
  console.log(`\n[批量] ${ok}/${urls.length} 原图可取 | 尺寸变大 ${bigger}/${urls.length} | 合计 ${(total/1024/1024).toFixed(2)}MB`);
})();
