const fs=require("fs");
const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const UAPC="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
const jar=new Map(JSON.parse(fs.readFileSync("research/wb_cookies.json","utf8")));
const ck=()=>[...jar.entries()].map(([k,v])=>k+"="+v).join("; ");
(async()=>{
  const hs=await fetch("https://weibo.com/ajax/side/hotSearch",{headers:{"User-Agent":UAPC,"Referer":"https://weibo.com/","Cookie":ck(),"Accept":"application/json"}});
  const d=JSON.parse(await hs.text());
  const posts=[];
  const walk=(o)=>{ if(!o||typeof o!=="object")return;
    if(o.url && /weibo\.com\/\d+\/[A-Za-z0-9]+/.test(o.url)) posts.push(o.url);
    for(const v of Object.values(o)) walk(v); };
  walk(d);
  const uniq=[...new Set(posts)];
  console.log("热搜里抓到的微博链接:",uniq.length);
  uniq.slice(0,8).forEach(u=>console.log("  ",u));
  fs.writeFileSync("research/wb_posts.json",JSON.stringify(uniq.slice(0,10),null,1),"utf8");
  if(!uniq.length) return;
  // 取第一个的 uid + mblogid
  const m=uniq[0].match(/weibo\.com\/(\d+)\/([A-Za-z0-9]+)/);
  const [_,uid,bid]=m;
  console.log("\n样本 uid=",uid,"mblogid=",bid);
  const tests={
    "m.weibo.cn/statuses/show": `https://m.weibo.cn/statuses/show?id=${bid}`,
    "weibo.com/ajax/statuses/show": `https://weibo.com/ajax/statuses/show?id=${bid}`,
    "m.weibo.cn/detail HTML": `https://m.weibo.cn/detail/${bid}`,
    "weibo.com 桌面页": `https://weibo.com/${uid}/${bid}`,
  };
  for(const [name,u] of Object.entries(tests)){
    const r=await fetch(u,{headers:{"User-Agent":name.includes("m.weibo")?UA_M:UAPC,"Referer":name.includes("m.weibo")?"https://m.weibo.cn/":"https://weibo.com/","Cookie":ck(),"Accept":"*/*","MWeibo-Pwa":"1","X-Requested-With":"XMLHttpRequest"},redirect:"follow"});
    const t=await r.text();
    console.log(`\n== ${name} -> ${r.status} ${r.headers.get("content-type")} len=${t.length}`);
    console.log("   head:",JSON.stringify(t.slice(0,220)));
    if(name==="weibo.com/ajax/statuses/show" && t.trim().startsWith("{")){
      fs.writeFileSync("research/wb_status.json",t,"utf8");
      try{ const s=JSON.parse(t); console.log("   keys:",Object.keys(s).slice(0,25).join(",")); console.log("   pics:",(s.pics||[]).length,"| page_info.type:",(s.page_info||{}).type,"| user:",(s.user||{}).screen_name);}catch(e){}
    }
  }
})();
