const fs=require("fs");
const d=JSON.parse(fs.readFileSync("research/wb_live.json","utf8")).data;
const UA="Mozilla/5.0 (Linux; Android 13) Chrome/119.0.0.0 Mobile Safari/537.36";
const wrap=usid=>`https://video.weibo.com/media/play?livephoto=${encodeURIComponent("https://livephoto.us.sinaimg.cn/"+usid+".mov")}`;
(async()=>{
  const pids=Object.keys(d.live_photo_video_data);
  console.log("live_photo_video_data 条目:",pids.length,"| pics:",d.pics.length,"| live_photo 数组:",d.live_photo.length);
  for(const pid of pids.slice(0,3)){
    const v=d.live_photo_video_data[pid];
    for(const key of ["usid","usid_hd"]){
      if(!v[key]) continue;
      const url=wrap(v[key]);
      const r=await fetch(url,{headers:{"User-Agent":UA,"Referer":"https://weibo.com/"}});
      const b=Buffer.from(await r.arrayBuffer());
      const magic=b.slice(4,12).toString();
      console.log(`  ${pid.slice(-8)} ${key.padEnd(8)} -> ${r.status} ${(b.length/1024).toFixed(0)}KB ${r.headers.get("content-type")} magic=${JSON.stringify(magic)}`);
      if(r.status===200 && key==="usid_hd") fs.writeFileSync("research/wb_live_hd.mov",b);
    }
  }
  // 数组里的包装 URL 是否与 pid 映射一致？逐个解出 usid 比对
  const arrUsids=d.live_photo.map(u=>decodeURIComponent(u.split("livephoto=")[1]).split("/").pop().replace(".mov",""));
  const mapUsids=pids.flatMap(p=>[d.live_photo_video_data[p].usid,d.live_photo_video_data[p].usid_hd].filter(Boolean));
  console.log("\n数组里的 usid 数:",arrUsids.length,"| 映射表里的 usid 数:",mapUsids.length);
  console.log("  数组里有、映射表没有:",arrUsids.filter(u=>!mapUsids.includes(u)).length);
  console.log("  映射表里有、数组没有:",mapUsids.filter(u=>!arrUsids.includes(u)).length);
})();
