const fs=require("fs");
const d=JSON.parse(fs.readFileSync("research/wb_live.json","utf8")).data;
console.log("=== live_photo ===");
console.log(JSON.stringify(d.live_photo,null,1).slice(0,1200));
console.log("\n=== live_photo_video_data ===");
console.log(JSON.stringify(d.live_photo_video_data,null,1).slice(0,2000));
console.log("\n=== bid:",d.bid,"| pic_num:",d.pic_num,"| mblogtype:",JSON.stringify(d.mblogtype));
console.log("=== pics[0].pid:",d.pics[0].pid);
