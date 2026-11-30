const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const H={"User-Agent":UA_M,"Referer":"https://m.weibo.cn/","Accept":"application/json","MWeibo-Pwa":"1","X-Requested-With":"XMLHttpRequest"};
(async()=>{
  for(const id of ["RtKyJcjmT","5370904892934391"]){
    const r=await fetch(`https://m.weibo.cn/statuses/show?id=${id}`,{headers:H});
    const t=await r.text();
    let d=null;try{d=JSON.parse(t);}catch(e){}
    console.log(`id=${id} -> ${r.status} len=${t.length} ok=${d?d.ok:"(not json)"} mblogid=${d&&d.data?d.data.mblogid:"-"}`);
  }
})();
