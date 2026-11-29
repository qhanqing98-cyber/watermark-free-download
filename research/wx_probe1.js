const fs=require("fs");
const URL0="https://mp.weixin.qq.com/s/Xrrm2wwUxt0XS2iypm38cg";
const UAS={
 "pc-chrome":"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
 "android":"Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36",
 "wechat-ua":"Mozilla/5.0 (Linux; Android 13; SM-S9080 Build/TP1A.220624.014; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/119.0.0.0 Mobile Safari/537.36 MMWEBID/2247 MicroMessenger/8.0.47.2560(0x28002F30) WeChat/arm64 Weixin NetType/WIFI Language/zh_CN ABI/arm64",
 "no-ua":null,
};
(async()=>{
 for(const [k,ua] of Object.entries(UAS)){
  const h={"Accept":"text/html,application/xhtml+xml,*/*;q=0.8","Accept-Language":"zh-CN,zh;q=0.9"};
  if(ua) h["User-Agent"]=ua;
  const r=await fetch(URL0,{redirect:"follow",headers:h});
  const html=await r.text();
  fs.writeFileSync(`research/wx_${k}.html`,html,"utf8");
  const title=(html.match(/var msg_title = "([^"]*)"/)||html.match(/<meta property="og:title" content="([^"]*)"/)||[])[1];
  console.log(k.padEnd(12),"status",r.status,"len",html.length,
    "| js_content:",html.includes('id="js_content"'),
    "| msg_title:",JSON.stringify(title),
    "| imgs:",(html.match(/<img/g)||[]).length,
    "| data-src:",(html.match(/data-src=/g)||[]).length,
    "| verify:",/环境异常|请在微信客户端打开/.test(html));
 }
})();
