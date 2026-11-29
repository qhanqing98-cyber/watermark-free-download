const fs=require("fs");
const note=JSON.parse(fs.readFileSync("research/xhs_6a210edc000000003501e02f.json","utf8"));
const img=note.imageList[0];
const fileId=img.fileId;
const base=img.url.replace(/!.*$/,"");
const variants={
 "as-is (h5_1080jpg)": img.url,
 "strip-!suffix": base,
 "sns-img-bd": `https://sns-img-bd.xhscdn.com/${fileId}`,
 "sns-img-qc": `https://sns-img-qc.xhscdn.com/${fileId}`,
 "ci.xiaohongshu": `https://ci.xiaohongshu.com/${fileId}`,
 "sns-webpic-qc no-suffix": img.url.split("/").slice(0,4).join("/")+"/"+fileId,
};
function jpegSize(buf){
  let i=2;
  while(i<buf.length){
    if(buf[i]!==0xFF){i++;continue;}
    const m=buf[i+1];
    if(m>=0xC0&&m<=0xCF&&m!==0xC4&&m!==0xC8&&m!==0xCC){
      return {h:buf.readUInt16BE(i+5), w:buf.readUInt16BE(i+7)};
    }
    const len=buf.readUInt16BE(i+2); i+=2+len;
  }
  return {};
}
(async()=>{
 for(const [name,u] of Object.entries(variants)){
  try{
    const r=await fetch(u,{headers:{"User-Agent":"Mozilla/5.0 (Linux; Android 13) Chrome/119.0.0.0 Mobile Safari/537.36","Referer":"https://www.xiaohongshu.com/"}});
    const buf=Buffer.from(await r.arrayBuffer());
    const isJpg=buf[0]===0xFF&&buf[1]===0xD8;
    const dim=isJpg?jpegSize(buf):{};
    console.log(name.padEnd(24), r.status, (buf.length/1024).toFixed(0)+"KB", r.headers.get("content-type"), isJpg?`${dim.w}x${dim.h}`:"(not jpeg)", u.slice(0,80));
    if(r.status===200) fs.writeFileSync(`research/xhs_img_${Object.keys(variants).indexOf(name)}.jpg`, buf);
  }catch(e){console.log(name,"ERR",e.message);}
 }
})();
