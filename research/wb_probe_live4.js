const fs=require("fs");
const d=JSON.parse(fs.readFileSync("research/wb_live.json","utf8")).data;
const UA="Mozilla/5.0 (Linux; Android 13) Chrome/119.0.0.0 Mobile Safari/537.36";
const wrap=u=>`https://video.weibo.com/media/play?livephoto=${encodeURIComponent("https://livephoto.us.sinaimg.cn/"+u+".mov")}`;
(async()=>{
  const pid=Object.keys(d.live_photo_video_data)[0];
  const v=d.live_photo_video_data[pid];
  const r=await fetch(wrap(v.usid),{headers:{"User-Agent":UA,"Referer":"https://weibo.com/"}});
  const b=Buffer.from(await r.arrayBuffer());
  fs.writeFileSync("research/wb_live_sample.mp4",b);
  console.log("live 片段:",r.status,(b.length/1024).toFixed(0)+"KB",r.headers.get("content-type"));
})();
