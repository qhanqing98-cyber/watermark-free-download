const fs=require("fs");
const U="https://mp.weixin.qq.com/s/dgFimNaDO5x7HX5mPyS7Cg";
const UA="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
(async()=>{
  const r=await fetch(U,{redirect:"follow",headers:{"User-Agent":UA,"Accept":"text/html,*/*"}});
  const html=await r.text();
  fs.writeFileSync("research/wx_fail.html",html,"utf8");
  console.log("status",r.status,"len",html.length,"final",r.url);
  const probes=["js_content","rich_media_content","appmsg_type","msg_title","nickname","mpvideo","wxv_","picture_page_info_list","video_page_info","js_video","js_article","rich_media_area_primary","appmsg_content","js_image_content","gallery","live_photo"];
  probes.forEach(p=>console.log("  ",p.padEnd(26),(html.split(p).length-1)));
  console.log("\n--- 关键变量 ---");
  ["var msg_title","var appmsg_type","var nickname","var msg_cdn_url","var msg_link","var appmsgid","var itemidx","var is_temp_url","var type ="].forEach(t=>{
    const i=html.indexOf(t); console.log(" ",t.padEnd(20),i<0?"(missing)":JSON.stringify(html.slice(i,i+120)));
  });
  console.log("\n--- <h1 / title ---");
  const t=html.match(/<title>([^<]*)<\/title>/); console.log("  <title>:",t&&t[1]);
  const og=html.match(/<meta property="og:title" content="([^"]*)"/); console.log("  og:title:",og&&og[1]);
  const acname=html.match(/id="activity-name"[^>]*>([\s\S]{0,120})/); console.log("  activity-name:",acname&&JSON.stringify(acname[1]));
  console.log("\n--- body 开头 600 字符（去 script/style 后）---");
  const noScript=html.replace(/<script[\s\S]*?<\/script>/g,"").replace(/<style[\s\S]*?<\/style>/g,"");
  const bodyStart=noScript.indexOf("<body");
  console.log(JSON.stringify(noScript.slice(bodyStart, bodyStart+700)));
})();
