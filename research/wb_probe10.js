const fs=require("fs");
const d=JSON.parse(fs.readFileSync("research/wb_status.json","utf8"));
console.log("top keys:",Object.keys(d).join(","));
console.log("user:",JSON.stringify({name:d.user.screen_name,avatar:!!d.user.avatar_hd}));
console.log("text:",(d.text||"").replace(/<[^>]+>/g,"").slice(0,80));
console.log("pics:",JSON.stringify(d.pics));
console.log("pic_num:",d.pic_num,"| pic_ids:",JSON.stringify(d.pic_ids));
console.log("page_info keys:",d.page_info?Object.keys(d.page_info).join(","):"(无)");
if(d.page_info){
  const p=d.page_info;
  console.log("  type:",p.type,"| object_type:",p.object_type,"| url:",p.page_url||p.url);
  console.log("  title:",JSON.stringify(p.title||p.content1));
  console.log("  media_info:",JSON.stringify(p.media_info||null).slice(0,300));
  console.log("  urls:",JSON.stringify(p.urls||null).slice(0,300));
}
console.log("\nmix_media_info:",JSON.stringify(d.mix_media_info||null).slice(0,300));
console.log("retweeted_status:",d.retweeted_status?("有, pics="+((d.retweeted_status.pics||[]).length)):"无");
