const fs=require("fs");
const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const jar=new Map(JSON.parse(fs.readFileSync("research/wb_cookies.json","utf8")));
function ck(){ return [...jar.entries()].map(([k,v])=>k+"="+v).join("; "); }
const APIH={"Referer":"https://m.weibo.cn/","Accept":"application/json, text/plain, */*","MWeibo-Pwa":"1","X-Requested-With":"XMLHttpRequest","Accept-Language":"zh-CN,zh;q=0.9","Cookie":ck()};
async function j(u,extra={}){ const r=await fetch(u,{headers:{...APIH,...extra},redirect:"follow"}); const t=await r.text(); let d=null;try{d=JSON.parse(t);}catch(e){} return {status:r.status,t,d}; }
(async()=>{
  const tl=await j("https://m.weibo.cn/api/container/getIndex?containerid=102803&openApp=0");
  console.log("[102803 body]",tl.t);
  for(const u of [
    "https://m.weibo.cn/api/container/getIndex?containerid=106003type%3D25%26t%3D3%26disable_hot%3D1%26filter_type%3Drealtimehot",
    "https://m.weibo.cn/api/container/getIndex?containerid=100103type%3D1%26q%3D%E7%BE%8E%E5%A5%B3&page_type=searchall",
    "https://weibo.com/ajax/side/hotSearch",
  ]){
    const r=await j(u,{"Referer":"https://weibo.com/"});
    console.log("\n==",u.slice(0,90),"->",r.status,"len",r.t.length);
    console.log("   body head:",JSON.stringify(r.t.slice(0,300)));
  }
})();
