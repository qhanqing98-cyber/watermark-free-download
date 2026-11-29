const fs=require("fs");
const UA="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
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
function jpegSize(buf){let i=2;while(i<buf.length){if(buf[i]!==0xFF){i++;continue;}const m=buf[i+1];if(m>=0xC0&&m<=0xCF&&m!==0xC4&&m!==0xC8&&m!==0xCC){return {h:buf.readUInt16BE(i+5),w:buf.readUInt16BE(i+7)};}const len=buf.readUInt16BE(i+2);i+=2+len;}return {};}
(async()=>{
  const r=await fetch("https://xhslink.cn/o/8ze4kOA2k0d",{redirect:"follow",headers:{"User-Agent":UA}});
  const html=await r.text(); const st=extractState(html); const n=st.noteData.data.noteData;
  console.log("note:",n.noteId,"| user:",JSON.stringify(n.user).slice(0,400));
  console.log("desc:",JSON.stringify((n.desc||"").slice(0,120)));
  console.log("interactInfo:",JSON.stringify(n.interactInfo));
  // 批量下载原图（不带 Referer）
  let ok=0,tot=0;
  for(const it of n.imageList){
    const u=`https://sns-img-bd.xhscdn.com/${it.fileId}`;
    const rr=await fetch(u,{headers:{"User-Agent":UA}});
    const bb=Buffer.from(await rr.arrayBuffer()); tot+=bb.length;
    const d=jpegSize(bb); if(rr.status===200&&d.w) ok++;
    console.log("  ",String(it.width)+"x"+it.height,"->",rr.status,d.w+"x"+d.h,(bb.length/1024).toFixed(0)+"KB", it.livePhoto?"LIVEPHOTO":"", JSON.stringify(it.stream)==="{}"?"":"HAS_STREAM");
  }
  console.log("[batch]",ok+"/"+n.imageList.length,"orig ok | total",(tot/1024/1024).toFixed(2)+"MB");
  // 不带 token
  const noTok=await fetch(`https://www.xiaohongshu.com/explore/${n.noteId}`,{redirect:"follow",headers:{"User-Agent":UA}});
  const h2=await noTok.text(); const st2=extractState(h2); const n2=st2&&st2.noteData&&st2.noteData.data&&st2.noteData.data.noteData;
  console.log("[no-token /explore] final:",noTok.url.slice(0,70),"note:",n2?"YES":"NULL");
  // 原始 h5 url 与原件谁更大 / 是否同一图
  const h5=n.imageList[0].url;
  const c1=Buffer.from(await (await fetch(h5,{headers:{"User-Agent":UA}})).arrayBuffer());
  const c2=Buffer.from(await (await fetch(`https://sns-img-bd.xhscdn.com/${n.imageList[0].fileId}`,{headers:{"User-Agent":UA}})).arrayBuffer());
  console.log("[cmp img0] h5:",c1.length,"orig:",c2.length,"same?",c1.equals(c2));
})();
