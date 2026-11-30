const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const bid="RtKyJcjmT";
(async()=>{
  // A) 完全不带 cookie
  let r=await fetch(`https://m.weibo.cn/statuses/show?id=${bid}`,{headers:{"User-Agent":UA_M,"Referer":"https://m.weibo.cn/","Accept":"application/json","MWeibo-Pwa":"1","X-Requested-With":"XMLHttpRequest"}});
  let t=await r.text();
  console.log("[无cookie] m.weibo.cn/statuses/show ->",r.status,r.headers.get("content-type"),"len",t.length,"| ok:",t.slice(0,60));
  // B) 桌面 ajax 不带 cookie
  r=await fetch(`https://weibo.com/ajax/statuses/show?id=${bid}`,{headers:{"User-Agent":"Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/126","Referer":"https://weibo.com/","Accept":"application/json"}});
  t=await r.text();
  console.log("[无cookie] weibo.com/ajax/statuses/show ->",r.status,"len",t.length,"| head:",JSON.stringify(t.slice(0,80)));
})();
