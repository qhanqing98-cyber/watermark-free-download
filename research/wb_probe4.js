const fs=require("fs");
const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const jar=new Map();
function absorb(res){
  for(const line of (res.headers.getSetCookie?res.headers.getSetCookie():[])){
    const f=line.split(";")[0].trim(); const i=f.indexOf("="); if(i>0) jar.set(f.slice(0,i),f.slice(i+1));
  }
}
function ck(){ return [...jar.entries()].map(([k,v])=>k+"="+v).join("; "); }
async function raw(url,opts={}){
  const h={"User-Agent":UA_M,...(opts.headers||{})};
  if(jar.size) h["Cookie"]=ck();
  const r=await fetch(url,{method:opts.method||"GET",headers:h,body:opts.body,redirect:"follow"});
  absorb(r);
  return {status:r.status,t:await r.text(),ct:r.headers.get("content-type"),url:r.url};
}
const APIH={"Referer":"https://m.weibo.cn/","Accept":"application/json, text/plain, */*","MWeibo-Pwa":"1","X-Requested-With":"XMLHttpRequest","Accept-Language":"zh-CN,zh;q=0.9"};
(async()=>{
  // 访客票据
  const fp=JSON.stringify({os:"1",browser:"Chrome119",fonts:"undefined",screenInfo:"1920*1080*24",plugins:""});
  const g=await raw("https://passport.weibo.com/visitor/genvisitor",{method:"POST",headers:{"Content-Type":"application/x-www-form-urlencoded","Referer":"https://passport.weibo.com/visitor/visitor"},body:"cb=gen_callback&fp="+encodeURIComponent(fp)});
  const tid=(g.t.match(/"tid":"([^"]+)"/)||[])[1];
  console.log("tid:",tid?"ok":"FAIL");
  if(tid) await raw(`https://passport.weibo.com/visitor/visitor?a=incarnate&t=${encodeURIComponent(tid)}&w=2&c=095&gc=&cb=cross_domain&from=weibo&_rand=${Math.random()}`,{headers:{"Referer":"https://passport.weibo.com/visitor/visitor"}});
  console.log("cookies:",[...jar.keys()].join(","));
  fs.writeFileSync("research/wb_cookies.json",JSON.stringify([...jar.entries()]),"utf8");

  const tl=await raw("https://m.weibo.cn/api/container/getIndex?containerid=102803&openApp=0",{headers:APIH});
  console.log("[timeline]",tl.status,tl.ct,"len",tl.t.length,"json?",tl.t.trim().startsWith("{"));
  if(!tl.t.trim().startsWith("{")){ console.log("  head:",JSON.stringify(tl.t.slice(0,200))); return; }
  const d=JSON.parse(tl.t);
  const cards=(d.data&&d.data.cards)||[];
  const blogs=[];
  for(const c of cards){const m=c.mblog;if(m)blogs.push({id:m.id,mid:m.mid,bid:m.bid,pics:(m.pics||[]).length,page:(m.page_info||{}).type||"",text:(m.text||"").replace(/<[^>]+>/g,"").slice(0,36)});}
  console.log("  cards",cards.length,"mblogs",blogs.length);
  blogs.slice(0,10).forEach(b=>console.log("   ",JSON.stringify(b)));
  fs.writeFileSync("research/wb_ids.json",JSON.stringify(blogs,null,1),"utf8");
})();
