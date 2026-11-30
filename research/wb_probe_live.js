const fs=require("fs");
const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const H={"User-Agent":UA_M,"Referer":"https://m.weibo.cn/","Accept":"application/json","MWeibo-Pwa":"1","X-Requested-With":"XMLHttpRequest"};
(async()=>{
  const id="5368534952577898";
  const r=await fetch(`https://m.weibo.cn/statuses/show?id=${id}`,{headers:H});
  const t=await r.text();
  fs.writeFileSync("research/wb_live.json",t,"utf8");
  const j=JSON.parse(t);
  const d=j.data||j;
  console.log("status",r.status,"len",t.length,"| ok",j.ok,"| mblogid",d.mblogid,"| mid",d.mid);
  console.log("user:",d.user&&d.user.screen_name);
  console.log("text:",(d.text||"").replace(/<[^>]+>/g,"").slice(0,60));
  console.log("top keys:",Object.keys(d).join(","));
  console.log("pics?",Array.isArray(d.pics),"len",(d.pics||[]).length);
  console.log("pic_ids:",JSON.stringify(d.pic_ids));
  console.log("pic_infos?",!!d.pic_infos,"| keys",d.pic_infos?Object.keys(d.pic_infos).length:0);
  console.log("page_info.type:",d.page_info&&d.page_info.type,"object_type:",d.page_info&&d.page_info.object_type);
  console.log("mix_media_info:",d.mix_media_info?JSON.stringify(d.mix_media_info).slice(0,200):"无");
  if(d.pics&&d.pics[0]){
    console.log("\n=== pics[0] 全字段 ===");
    console.log(JSON.stringify(d.pics[0],null,1).slice(0,1500));
  }
  if(d.pic_infos){
    const k=Object.keys(d.pic_infos)[0];
    console.log("\n=== pic_infos[first] 全字段 ===");
    console.log(JSON.stringify(d.pic_infos[k],null,1).slice(0,2000));
  }
})();
