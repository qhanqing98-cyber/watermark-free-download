const fs=require("fs");
const UAPC="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
const jar=new Map(JSON.parse(fs.readFileSync("research/wb_cookies.json","utf8")));
const ck=()=>[...jar.entries()].map(([k,v])=>k+"="+v).join("; ");
async function j(u,ref="https://weibo.com/"){
  const r=await fetch(u,{headers:{"User-Agent":UAPC,"Referer":ref,"Cookie":ck(),"Accept":"application/json, text/plain, */*","X-Requested-With":"XMLHttpRequest"},redirect:"follow"});
  const t=await r.text(); let d=null; try{d=JSON.parse(t);}catch(e){}
  return {status:r.status,t,d};
}
(async()=>{
  const urls=[
    ["hottimeline","https://weibo.com/ajax/feed/hottimeline?since_id=0&refresh=0&group_id=102803&containerid=102803&extparam=discover&max_id=0&count=12&has_video=false&has_gif=false&has_video_filter=false&lang=zh-CN"],
    ["hot_band","https://weibo.com/ajax/statuses/hot_band"],
    ["searchband","https://weibo.com/ajax/statuses/searchband?containerid=102803"],
  ];
  for(const [name,u] of urls){
    const r=await j(u);
    console.log(`\n== ${name} -> ${r.status} len=${r.t.length} json=${!!r.d}`);
    if(!r.d){ console.log("   head:",JSON.stringify(r.t.slice(0,160))); continue; }
    console.log("   top keys:",Object.keys(r.d).join(","));
    const s=JSON.stringify(r.d);
    const bids=[...new Set([...s.matchAll(/"mblogid":"([A-Za-z0-9]+)"/g)].map(m=>m[1]))];
    const picCount=[...s.matchAll(/"pic_num":(\d+)/g)].map(m=>+m[1]);
    console.log("   mblogids:",bids.length,"| pic_num 分布:",JSON.stringify(picCount.slice(0,12)));
    if(bids.length){ fs.writeFileSync(`research/wb_ids_${name}.json`,JSON.stringify(bids.slice(0,20)),"utf8"); }
  }
})();
