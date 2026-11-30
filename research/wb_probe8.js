const fs=require("fs");
const UAPC="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
const jar=new Map(JSON.parse(fs.readFileSync("research/wb_cookies.json","utf8")));
const ck=()=>[...jar.entries()].map(([k,v])=>k+"="+v).join("; ");
async function j(u){ const r=await fetch(u,{headers:{"User-Agent":UAPC,"Referer":"https://weibo.com/","Cookie":ck(),"Accept":"application/json, text/plain, */*","X-Requested-With":"XMLHttpRequest"},redirect:"follow"}); const t=await r.text(); let d=null;try{d=JSON.parse(t);}catch(e){} return {status:r.status,t,d}; }
(async()=>{
  for(const u of [
    "https://weibo.com/ajax/statuses/mymblog?uid=2803301701&page=1&feature=0",
    "https://weibo.com/ajax/profile/info?uid=2803301701",
  ]){
    const r=await j(u);
    console.log("==",u.slice(0,70),"->",r.status,"len",r.t.length);
    if(!r.d){console.log("   head:",JSON.stringify(r.t.slice(0,150)));continue;}
    console.log("   keys:",Object.keys(r.d).join(","));
    const s=r.t;
    const blogs=[...s.matchAll(/"mblogid":"([A-Za-z0-9]+)"[^}]{0,4000}?"pic_num":(\d+)/g)].map(m=>({bid:m[1],pics:+m[2]}));
    console.log("   entries:",blogs.length, JSON.stringify(blogs.slice(0,10)));
    if(blogs.length){ fs.writeFileSync("research/wb_pics_ids.json",JSON.stringify(blogs,null,1),"utf8");
      fs.writeFileSync("research/wb_mymblog.json",r.t,"utf8"); }
  }
})();
