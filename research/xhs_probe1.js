const fs=require("fs");
const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const links=["https://xhslink.cn/o/4rAM5Iqp0vu","https://xhslink.cn/o/8ze4kOA2k0d"];
(async()=>{
 for(let i=0;i<links.length;i++){
  const r=await fetch(links[i],{redirect:"follow",headers:{"User-Agent":UA_M,"Accept":"text/html,*/*"}});
  const html=await r.text();
  fs.writeFileSync(`research/xhs_${i}.html`,html,"utf8");
  // 找出 __INITIAL_STATE__ 赋值片段
  const idx=html.indexOf("__INITIAL_STATE__");
  console.log("=== link",i,"final:",r.url.slice(0,90));
  console.log("  state at",idx);
  if(idx>=0){
    console.log("  ctx:",JSON.stringify(html.slice(idx-40,idx+120)));
    // 尝试定位 imageList 每次出现位置
    let p=-1,c=0;
    while((p=html.indexOf("imageList",p+1))>=0 && c<6){console.log("  imageList@",p,":",JSON.stringify(html.slice(p-60,p+200)));c++;}
    let q=-1,d=0;
    while((q=html.indexOf("noteId",q+1))>=0 && d<4){console.log("  noteId@",q,":",JSON.stringify(html.slice(q-30,q+90)));d++;}
  }
 }
})();
