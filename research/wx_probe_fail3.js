const fs=require("fs");
const html=fs.readFileSync("research/wx_fail.html","utf8");
// 1) nickname / 作者相关
["nick_name","nickname","user_name:","author_name","brand_name","writer","js_name","profile_nickname"].forEach(k=>{
  let p=html.indexOf(k); if(p<0){console.log(k.padEnd(18),"(missing)");return;}
  console.log(k.padEnd(18),JSON.stringify(html.slice(Math.max(0,p-60),p+140)).slice(0,240));
});
// 2) 图集数组：取第一段 picture_page_info_list: [ ... ]
const startKey="picture_page_info_list: [";
const s=html.indexOf(startKey);
console.log("\narray start @",s);
if(s>0){
  // 粗配对：找下一个 "\n                ]" 结束（数括号）
  let depth=0,end=-1;
  for(let p=s+startKey.length-1;p<html.length;p++){
    const c=html[p];
    if(c==="[")depth++; else if(c==="]"){depth--;if(depth===0){end=p+1;break;}}
  }
  const arrText=html.slice(s,end);
  console.log("array text len:",arrText.length);
  const urls=[...arrText.matchAll(/cdn_url:\s*'([^']+)'/g)].map(m=>m[1]);
  const widths=[...arrText.matchAll(/width:\s*'(\d+)'\s*\*\s*1/g)].map(m=>m[1]);
  const heights=[...arrText.matchAll(/height:\s*'(\d+)'\s*\*\s*1/g)].map(m=>m[1]);
  const qr=[...arrText.matchAll(/is_qr_code:\s*'(\d)'\s*\*\s*1/g)].map(m=>m[1]);
  console.log("cdn_url 数量:",urls.length,"| widths:",widths.length,"| heights:",heights.length,"| qr flags:",qr.length);
  urls.forEach((u,i)=>console.log(`  [${i}] qr=${qr[i]} ${widths[i]}x${heights[i]} ${u.slice(-46)}`));
  console.log("\n第一项完整文本:");
  const firstItem=arrText.slice(0,arrText.indexOf("},")+2);
  console.log(firstItem.replace(/\s+/g," ").slice(0,600));
}
