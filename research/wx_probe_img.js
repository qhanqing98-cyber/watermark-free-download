const fs=require("fs");
const urls=JSON.parse(fs.readFileSync("research/wx_urls.json","utf8"));
const u0=urls[1];
const noQ=u0.replace(/\?.*$/,"");
const variants={
 "as-is /640?wx_fmt": u0,
 "as-is no-referer": u0,
 "/640 -> /0": noQ.replace(/\/640$/,"/0")+"?"+u0.split("?")[1],
 "no query": noQ,
 "no query, /0": noQ.replace(/\/640$/,"/0"),
 "change wx_fmt->png? (keep path)": noQ+"/0?wx_fmt=png",
};
const UA="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
function dims(buf){
  if(buf[0]===0xFF&&buf[1]===0xD8){let i=2;while(i<buf.length){if(buf[i]!==0xFF){i++;continue;}const m=buf[i+1];if(m>=0xC0&&m<=0xCF&&m!==0xC4&&m!==0xC8&&m!==0xCC)return {t:"jpeg",w:buf.readUInt16BE(i+7),h:buf.readUInt16BE(i+5)};const l=buf.readUInt16BE(i+2);i+=2+l;}return {t:"jpeg"};}
  if(buf.slice(0,8).equals(Buffer.from([0x89,0x50,0x4E,0x47,0x0D,0x0A,0x1A,0x0A]))) return {t:"png",w:buf.readUInt32BE(16),h:buf.readUInt32BE(20)};
  if(buf.slice(0,4).toString()==="RIFF"&&buf.slice(8,12).toString()==="WEBP") return {t:"webp"};
  return {t:"?"};
}
(async()=>{
 for(const [name,u] of Object.entries(variants)){
  const noRef = name.includes("no-referer");
  const h={"User-Agent":UA};
  if(!noRef) h["Referer"]="https://mp.weixin.qq.com/";
  try{
    const r=await fetch(u,{headers:h});
    const b=Buffer.from(await r.arrayBuffer());
    const d=dims(b);
    console.log(name.padEnd(32), r.status, (b.length/1024).toFixed(0)+"KB", r.headers.get("content-type"), JSON.stringify(d), u.slice(-40));
    if(r.status===200 && name==="as-is /640?wx_fmt") fs.writeFileSync("research/wx_img_640.jpg",b);
    if(r.status===200 && name.startsWith("/640 -> /0")) fs.writeFileSync("research/wx_img_0.jpg",b);
  }catch(e){console.log(name,"ERR",e.message);}
 }
})();
