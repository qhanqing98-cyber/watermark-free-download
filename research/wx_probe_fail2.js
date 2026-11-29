const fs=require("fs");
const html=fs.readFileSync("research/wx_fail.html","utf8");
function ctx(key,n=3,before=120,after=420){
  let p=-1,c=0;
  while((p=html.indexOf(key,p+1))>=0 && c<n){
    console.log(`--- ${key} @${p}:`, JSON.stringify(html.slice(p-before,p+after)));
    c++;
  }
}
ctx("picture_page_info_list",3,80,500);
console.log();
ctx("live_photo",2,150,250);
console.log();
ctx("js_content",2,200,300);
