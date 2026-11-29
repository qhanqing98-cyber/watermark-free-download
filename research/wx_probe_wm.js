const fs=require("fs");
const html=fs.readFileSync("research/wx_fail.html","utf8");
const s=html.indexOf("picture_page_info_list: [");
let depth=0,end=-1;
for(let p=s+18;p<html.length;p++){const c=html[p];if(c==="[")depth++;else if(c==="]"){depth--;if(depth===0){end=p+1;break;}}}
const arr=html.slice(s,end);
const unesc=u=>u.replace(/\\x26/g,"&").replace(/&amp;/g,"&").replace(/\\\//g,"/");
const wm=unesc((arr.match(/watermark_info:\s*\{[\s\S]{0,500}?cdn_url:\s*'([^']*)'/)||[])[1]||"");
const UA="Mozilla/5.0 (Linux; Android 13) Chrome/119.0.0.0 Mobile Safari/537.36";
(async()=>{
  const r=await fetch(wm,{headers:{"User-Agent":UA}});
  const b=Buffer.from(await r.arrayBuffer());
  fs.writeFileSync("research/wx_album0_wm.jpg",b);
  console.log("watermark 版:",r.status,(b.length/1024).toFixed(0)+"KB");
})();
