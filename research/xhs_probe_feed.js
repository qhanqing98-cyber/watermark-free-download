const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
function extractState(html){
  const marker="window.__INITIAL_STATE__=";
  const i=html.indexOf(marker); if(i<0) return null;
  let start=i+marker.length, depth=0, inStr=false, esc=false, end=-1;
  for(let p=start;p<html.length;p++){
    const ch=html[p];
    if(inStr){ if(esc){esc=false;} else if(ch==="\\"){esc=true;} else if(ch==='"'){inStr=false;} continue; }
    if(ch==='"'){inStr=true;continue;}
    if(ch==="{"){depth++;} else if(ch==="}"){depth--; if(depth===0){end=p+1;break;}}
  }
  if(end<0) return null;
  return JSON.parse(html.slice(start,end).replace(/:undefined/g,":null"));
}
(async()=>{
  for(const u of ["https://www.xiaohongshu.com/explore","https://www.xiaohongshu.com/hot"]){
    try{
      const r=await fetch(u,{redirect:"follow",headers:{"User-Agent":UA_M,"Accept":"text/html,*/*"}});
      const html=await r.text();
      console.log("==",u,r.status,html.length,"state:",html.includes("__INITIAL_STATE__"));
      const st=extractState(html);
      if(!st){console.log("   no state"); continue;}
      console.log("   top:",Object.keys(st).join(","));
      const s=JSON.stringify(st);
      console.log("   contains video type:", s.includes(String.fromCharCode(34)+"type"+String.fromCharCode(34)+":"+String.fromCharCode(34)+"video"+String.fromCharCode(34)));
      const m=[...s.matchAll(/"noteId":"([0-9a-f]{24})"/g)].map(x=>x[1]);
      console.log("   noteIds:",[...new Set(m)].slice(0,6).join(","));
    }catch(e){console.log("==",u,"ERR",e.message);}
  }
})();
