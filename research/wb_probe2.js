const fs=require("fs");
const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const jar=new Map();
function setCookies(res){
  const raw=res.headers.getSetCookie?res.headers.getSetCookie():[];
  for(const line of raw){
    const first=line.split(";")[0].trim();
    const i=first.indexOf("=");
    if(i>0) jar.set(first.slice(0,i),first.slice(i+1));
  }
  // 也兜一下普通 set-cookie
  const single=res.headers.get("set-cookie");
  if(single && raw.length===0){ const line=single.split(";")[0].trim(); const i=line.indexOf("="); if(i>0) jar.set(line.slice(0,i),line.slice(i+1)); }
}
function cookieHeader(){ return [...jar.entries()].map(([k,v])=>k+"="+v).join("; "); }
async function req(url,opts={}){
  const h={"User-Agent":UA_M,"Accept":"*/*","Accept-Language":"zh-CN,zh;q=0.9",...(opts.headers||{})};
  if(jar.size) h["Cookie"]=cookieHeader();
  const r=await fetch(url,{method:opts.method||"GET",headers:h,body:opts.body,redirect:"follow"});
  setCookies(r);
  const t=await r.text();
  return {status:r.status,t,url:r.url};
}
(async()=>{
  // 1) genvisitor 拿 tid
  const fp=JSON.stringify({os:"1",browser:"Chrome119",fonts:"undefined",screenInfo:"1920*1080*24",plugins:""});
  const g=await req("https://passport.weibo.com/visitor/genvisitor",{
    method:"POST",
    headers:{"Content-Type":"application/x-www-form-urlencoded","Referer":"https://passport.weibo.com/visitor/visitor"},
    body:"cb=gen_callback&fp="+encodeURIComponent(fp),
  });
  console.log("[genvisitor]",g.status,g.t.slice(0,220));
  const tid=(g.t.match(/"tid":"([^"]+)"/)||[])[1];
  console.log("  tid:",tid?tid.slice(0,20)+"...":"(none)");
  if(!tid) return;
  // 2) incarnate 换 cookie
  const v=await req(`https://passport.weibo.com/visitor/visitor?a=incarnate&t=${encodeURIComponent(tid)}&w=2&c=095&gc=&cb=cross_domain&from=weibo&_rand=${Math.random()}`,{
    headers:{"Referer":"https://passport.weibo.com/visitor/visitor"},
  });
  console.log("[incarnate]",v.status,v.t.slice(0,200));
  console.log("  cookies:",[...jar.keys()].join(", "));
  // 3) 带 cookie 请求时间线
  const tl=await req("https://m.weibo.cn/api/container/getIndex?containerid=102803&openApp=0",{headers:{"Referer":"https://m.weibo.cn/","Accept":"application/json"}});
  console.log("[timeline]",tl.status,"len",tl.t.length,"json?",tl.t.startsWith("{"));
  try{
    const d=JSON.parse(tl.t);
    const cards=(d.data&&d.data.cards)||[];
    const blogs=[];
    for(const c of cards){ const m=c.mblog; if(m) blogs.push({id:m.id,mid:m.mid,bid:m.bid,pics:(m.pics||[]).length,page:(m.page_info||{}).type||"",text:(m.text||"").replace(/<[^>]+>/g,"").slice(0,30)}); }
    console.log("  cards:",cards.length,"mblogs:",blogs.length);
    blogs.slice(0,8).forEach(b=>console.log("   ",JSON.stringify(b)));
    fs.writeFileSync("research/wb_ids.json",JSON.stringify(blogs,null,1),"utf8");
    fs.writeFileSync("research/wb_cookies.json",JSON.stringify([...jar.entries()]),"utf8");
  }catch(e){ console.log("  parse fail:",e.message, JSON.stringify(tl.t.slice(0,160))); }
})();
