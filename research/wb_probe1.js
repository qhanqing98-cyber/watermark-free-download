const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const H={"User-Agent":UA_M,"Accept":"application/json, text/plain, */*","Referer":"https://m.weibo.cn/","Accept-Language":"zh-CN,zh;q=0.9"};
async function j(url){ const r=await fetch(url,{headers:H}); const t=await r.text(); let d=null; try{d=JSON.parse(t);}catch(e){} return {r,t,d}; }
(async()=>{
  // 1) 公开时间线，拿几条微博
  for(const cid of ["102803","102803_ctg1_8999_-_ctg1_8999_home"]){
    const {r,t,d}=await j(`https://m.weibo.cn/api/container/getIndex?containerid=${cid}&openApp=0`);
    console.log("== container",cid,"status",r.status,"len",t.length,"json",!!d);
    if(!d) { console.log("   head:",JSON.stringify(t.slice(0,200))); continue; }
    const cards=(d.data&&d.data.cards)||[];
    console.log("   cards:",cards.length,"| ok:",d.ok);
    const blogs=[];
    for(const c of cards){
      const m=c.mblog;
      if(m) blogs.push({id:m.id, mid:m.mid, bid:m.bid, text:(m.text||"").replace(/<[^>]+>/g,"").slice(0,40), pics:(m.pics||[]).length, hasPage:!!m.page_info});
    }
    console.log("   mblogs:",blogs.length);
    blogs.slice(0,6).forEach(b=>console.log("    ",JSON.stringify(b)));
    if(blogs.length){ require("fs").writeFileSync("research/wb_ids.json",JSON.stringify(blogs,null,1),"utf8"); break; }
  }
})();
