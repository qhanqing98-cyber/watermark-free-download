const fs=require("fs");
const html=fs.readFileSync("research/wx_fail.html","utf8");
const s=html.indexOf("picture_page_info_list: [");
let depth=0,end=-1;
for(let p=s+18;p<html.length;p++){const c=html[p];if(c==="[")depth++;else if(c==="]"){depth--;if(depth===0){end=p+1;break;}}}
const arr=html.slice(s,end);
const unesc=u=>u.replace(/\\x26/g,"&").replace(/&amp;/g,"&");
const orig=unesc((arr.match(/original_info:\s*\{[\s\S]{0,800}?cdn_url:\s*'([^']*)'/)||[])[1]);
const UA="Mozilla/5.0 (Linux; Android 13) Chrome/119.0.0.0 Mobile Safari/537.36";
(async()=>{
  for(const [name,u] of [["http 原样",orig],["https 改协议",orig.replace(/^http:/,"https:")]]){
    try{
      const r=await fetch(u,{headers:{"User-Agent":UA}});
      const b=Buffer.from(await r.arrayBuffer());
      console.log(name.padEnd(14),r.status,(b.length/1024/1024).toFixed(2)+"MB",r.headers.get("content-type"));
    }catch(e){console.log(name.padEnd(14),"ERR",e.message);}
  }
  // 头像 http/https
  const av=(html.match(/round_head_img:\s*'([^']*)'/)||[])[1];
  if(av){
    for(const [n,u] of [["头像 http",unesc(av)],["头像 https",unesc(av).replace(/^http:/,"https:")]]){
      try{const r=await fetch(u,{headers:{"User-Agent":UA}});console.log(n.padEnd(14),r.status,r.headers.get("content-type"));}
      catch(e){console.log(n.padEnd(14),"ERR",e.message);}
    }
  }
})();
