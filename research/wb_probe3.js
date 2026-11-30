const fs=require("fs");
const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const jar=new Map();
for(const [k,v] of JSON.parse(fs.readFileSync("research/wb_cookies.json","utf8"))) jar.set(k,v);
function ck(){ return [...jar.entries()].map(([k,v])=>k+"="+v).join("; "); }
async function req(url,extra={}){
  const h={"User-Agent":UA_M,"Accept":"application/json, text/plain, */*","Accept-Language":"zh-CN,zh;q=0.9",
    "Referer":"https://m.weibo.cn/","MWeibo-Pwa":"1","X-Requested-With":"XMLHttpRequest","Cookie":ck(),...extra};
  const r=await fetch(url,{headers:h,redirect:"follow"});
  const t=await r.text();
  return {status:r.status,t,url:r.url,ct:r.headers.get("content-type")};
}
(async()=>{
  console.log("cookies:",[...jar.keys()].join(","));
  const tl=await req("https://m.weibo.cn/api/container/getIndex?containerid=102803&openApp=0");
  console.log("[timeline]",tl.status,tl.ct,"len",tl.t.length,"json?",tl.t.trim().startsWith("{"));
  if(tl.t.trim().startsWith("{")){
    const d=JSON.parse(tl.t);
    const cards=(d.data&&d.data.cards)||[];
    const blogs=[];
    for(const c of cards){const m=c.mblog;if(m)blogs.push({id:m.id,mid:m.mid,bid:m.bid,pics:(m.pics||[]).length,page:(m.page_info||{}).type||"",text:(m.text||"").replace(/<[^>]+>/g,"").slice(0,30)});}
    console.log("  cards",cards.length,"mblogs",blogs.length);
    blogs.slice(0,10).forEach(b=>console.log("   ",JSON.stringify(b)));
    fs.writeFileSync("research/wb_ids.json",JSON.stringify(blogs,null,1),"utf8");
  } else {
    console.log("  head:",JSON.stringify(tl.t.slice(0,200)));
  }
  // 顺便试 hotSearch
  const hs=await req("https://weibo.com/ajax/side/hotSearch",{"Referer":"https://weibo.com/"});
  console.log("[hotSearch]",hs.status,hs.ct,"len",hs.t.length,hs.t.slice(0,120));
})();
