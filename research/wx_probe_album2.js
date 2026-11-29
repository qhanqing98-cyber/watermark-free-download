const fs=require("fs");
const html=fs.readFileSync("research/wx_fail.html","utf8");
const s=html.indexOf("picture_page_info_list: [");
let depth=0,end=-1;
for(let p=s+18;p<html.length;p++){const c=html[p];if(c==="[")depth++;else if(c==="]"){depth--;if(depth===0){end=p+1;break;}}}
const arr=html.slice(s,end);
// 与 Kotlin 相同的「顶层对象切分」算法
function splitObjects(text){
  const out=[]; let depth=0,start=-1,inStr=false,quote=" ",esc=false;
  for(let i=0;i<text.length;i++){
    const c=text[i];
    if(inStr){ if(esc) esc=false; else if(c==="\\") esc=true; else if(c===quote) inStr=false; continue; }
    if(c==="'"||c==='"'){ inStr=true; quote=c; continue; }
    if(c==="{"){ if(depth===0) start=i; depth++; }
    else if(c==="}"){ depth--; if(depth===0&&start>=0){ out.push(text.slice(start,i+1)); start=-1; } }
  }
  return out;
}
const items=splitObjects(arr);
console.log("顶层对象数:",items.length);
const unesc=u=>u.replace(/\\x26/g,"&").replace(/&amp;/g,"&").replace(/\\\//g,"/");
const g=(t,re)=>{const m=t.match(re);return m?unesc(m[1]):"";};
const UA="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
function dims(b){
  if(b[0]===0xFF&&b[1]===0xD8){let i=2;while(i<b.length){if(b[i]!==0xFF){i++;continue;}const m=b[i+1];if(m>=0xC0&&m<=0xCF&&m!==0xC4&&m!==0xC8&&m!==0xCC)return (b.readUInt16BE(i+7))+"x"+(b.readUInt16BE(i+5));const l=b.readUInt16BE(i+2);i+=2+l;}return "jpeg?";}
  if(b.slice(0,8).equals(Buffer.from([0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A]))) return b.readUInt32BE(16)+"x"+b.readUInt32BE(20);
  if(b.slice(0,4).toString()==="RIFF") return "webp";
  return "?";
}
(async()=>{
 let ok=0;
 for(const [i,t] of items.entries()){
  const cdn=g(t,/cdn_url:\s*'([^']+)'/);
  const orig=g(t,/original_info:\s*\{[\s\S]{0,800}?cdn_url:\s*'([^']*)'/);
  const show=/show_original:\s*true/.test(t);
  const wm=g(t,/watermark_info:\s*\{[\s\S]{0,500}?cdn_url:\s*'([^']*)'/);
  const w=g(t,/width:\s*'(\d+)'\s*\*\s*1/), h=g(t,/height:\s*'(\d+)'\s*\*\s*1/);
  const primary=(show&&orig)?orig:cdn;
  const r=await fetch(primary,{headers:{"User-Agent":UA}});
  const b=Buffer.from(await r.arrayBuffer());
  if(r.status===200) ok++;
  console.log(`[${i}] 选中=${show&&orig?"original":"cdn"} ${r.status} ${(b.length/1024/1024).toFixed(2)}MB ${dims(b)} 记录=${w}x${h} | 有水印候选=${wm?"有(排除)":"无"}`);
  if(r.status===200) fs.writeFileSync(`research/wx_album_${i}.bin`,b);
 }
 console.log(`\n批量: ${ok}/${items.length} 可取原图`);
})();
