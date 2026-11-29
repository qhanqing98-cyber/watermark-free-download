const fs=require("fs");
const html=fs.readFileSync("research/wx_fail.html","utf8");
const startKey="picture_page_info_list: [";
const s=html.indexOf(startKey);
let depth=0,end=-1;
for(let p=s+startKey.length-1;p<html.length;p++){
  const c=html[p];
  if(c==="[")depth++; else if(c==="]"){depth--;if(depth===0){end=p+1;break;}}
}
const arrText=html.slice(s,end);
fs.writeFileSync("research/wx_album_array.txt",arrText,"utf8");
// 按顶层 { 到 } 切 item（粗切：靠 "}," 分隔，忽略嵌套里的）
console.log("keys 统计:");
const keys=new Map();
for(const m of arrText.matchAll(/([A-Za-z_][A-Za-z0-9_]*)\s*:/g)) keys.set(m[1],(keys.get(m[1])||0)+1);
console.log([...keys.entries()].map(([k,v])=>k+"×"+v).join(", "));
console.log("\n=== 全文（压缩空行）===");
console.log(arrText.replace(/\n\s*/g,"\n").slice(0,7000));
