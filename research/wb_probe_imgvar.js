const fs=require("fs");
const d=JSON.parse(fs.readFileSync("research/wb_live.json","utf8")).data;
const pid=d.pics[0].pid;
const UA="Mozilla/5.0 (Linux; Android 13) Chrome/119.0.0.0 Mobile Safari/537.36";
const variants={
  "mw2000(当前用的)": `https://wx1.sinaimg.cn/mw2000/${pid}.jpg`,
  "large": `https://wx1.sinaimg.cn/large/${pid}.jpg`,
  "original": `https://wx1.sinaimg.cn/original/${pid}.jpg`,
  "orj360": `https://wx1.sinaimg.cn/orj360/${pid}.jpg`,
  "bmiddle": `https://wx1.sinaimg.cn/bmiddle/${pid}.jpg`,
  "mw690": `https://wx1.sinaimg.cn/mw690/${pid}.jpg`,
  "thumbnail": `https://wx1.sinaimg.cn/thumbnail/${pid}.jpg`,
};
function dims(b){ if(b[0]===0xFF&&b[1]===0xD8){let i=2;while(i<b.length){if(b[i]!==0xFF){i++;continue;}const m=b[i+1];if(m>=0xC0&&m<=0xCF&&m!==0xC4&&m!==0xC8&&m!==0xCC)return b.readUInt16BE(i+7)+"x"+b.readUInt16BE(i+5);const l=b.readUInt16BE(i+2);i+=2+l;}return "jpeg";} return "?";}
(async()=>{
  let n=0;
  for(const [name,u] of Object.entries(variants)){
    try{
      const r=await fetch(u,{headers:{"User-Agent":UA,"Referer":"https://weibo.com/"}});
      const b=Buffer.from(await r.arrayBuffer());
      console.log(name.padEnd(18), r.status, (b.length/1024).toFixed(0)+"KB", dims(b), r.headers.get("content-type"));
      if(r.status===200){ fs.writeFileSync(`research/wb_var_${n}.jpg`,b); console.log("    -> research/wb_var_"+n+".jpg ("+name+")"); n++; }
    }catch(e){ console.log(name,"ERR",e.message); }
  }
  // 实况 .mov 能不能直接下
  const movUrl=decodeURIComponent(d.live_photo[0].split("livephoto=")[1]);
  console.log("\n=== live .mov:",movUrl);
  const r=await fetch(movUrl,{headers:{"User-Agent":UA,"Referer":"https://weibo.com/"}});
  const b=Buffer.from(await r.arrayBuffer());
  console.log("   ",r.status,(b.length/1024/1024).toFixed(2)+"MB",r.headers.get("content-type"),"magic:",JSON.stringify(b.slice(4,12).toString()));
  if(r.status===200) fs.writeFileSync("research/wb_live0.mov",b);
  // 包装层 video.weibo.com/media/play?livephoto=... 会怎么响应
  const r2=await fetch(d.live_photo[0],{headers:{"User-Agent":UA,"Referer":"https://weibo.com/"}});
  const t2=await r2.text();
  console.log("   wrapper:",r2.status,r2.headers.get("content-type"),"len",t2.length,"| head:",JSON.stringify(t2.slice(0,160)));
})();
