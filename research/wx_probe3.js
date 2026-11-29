const fs=require("fs");
const urls=JSON.parse(fs.readFileSync("research/wx_urls.json","utf8"));
console.log("count:",urls.length);
urls.slice(0,6).forEach((u,i)=>{
  const q=u.includes("?")?u.slice(u.indexOf("?")):"(no query)";
  const path=u.replace(/\?.*$/,"");
  console.log(`[${i}] tail=${JSON.stringify(q)} | lastSegment=${path.split("/").pop()}`);
});
const html=fs.readFileSync("research/wx_pc-chrome.html","utf8");
let p=-1,c=0;
while((p=html.indexOf("mpvideo",p+1))>=0 && c<4){
  console.log("--- mpvideo ctx:",JSON.stringify(html.slice(p-260,p+220)).slice(0,520));
  c++;
}
