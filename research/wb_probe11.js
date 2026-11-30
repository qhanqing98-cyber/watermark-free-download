const fs=require("fs");
const UAPC="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
const jar=new Map(JSON.parse(fs.readFileSync("research/wb_cookies.json","utf8")));
const ck=()=>[...jar.entries()].map(([k,v])=>k+"="+v).join("; ");
(async()=>{
  // 热搜榜的每条话题可能带 detail 链接，试试能否顺着拿到微博
  const r=await fetch("https://weibo.com/ajax/statuses/hot_band",{headers:{"User-Agent":UAPC,"Referer":"https://weibo.com/","Cookie":ck(),"Accept":"application/json"}});
  const d=JSON.parse(await r.text());
  const s=JSON.stringify(d);
  const links=[...new Set([...s.matchAll(/https?:\\?\/\\?\/weibo\.com\\?\/\d+\\?\/[A-Za-z0-9]+/g)].map(m=>m[0].replace(/\\/g,"")))];
  console.log("hot_band 里的微博链接:",links.length);
  links.slice(0,10).forEach(l=>console.log("  ",l));
  // 也看看 band_list 里的 note / word_scheme
  const band=(d.data&&d.data.band_list)||[];
  console.log("band_list:",band.length);
  band.slice(0,5).forEach(b=>console.log("   word:",b.word,"| note:",(b.note||"").slice(0,40),"| scheme:",(b.word_scheme||"").slice(0,60)));
})();
