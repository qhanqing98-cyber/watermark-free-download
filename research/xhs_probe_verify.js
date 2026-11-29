const fs=require("fs");
const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const UA_PC="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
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
  // 1) PC UA 也能拿到 note 数据吗
  const r=await fetch("https://xhslink.cn/o/8ze4kOA2k0d",{redirect:"follow",headers:{"User-Agent":UA_PC}});
  const html=await r.text(); const st=extractState(html);
  const n=st&&st.noteData&&st.noteData.data&&st.noteData.data.noteData;
  console.log("[PC UA] note:",n?n.noteId+" imgs="+n.imageList.length:"NULL","| html len",html.length);
  console.log("[PC UA] author nickName:",JSON.stringify(n&&n.user&&(n.user.nickname||n.user.nickName||n.user.name)));
  const u2=n&&n.user;
  if(u2) console.log("[PC UA] user keys:",Object.keys(u2).join(","), "| avatar:",JSON.stringify(u2.avatar||u2.image||"").slice(0,160));
  // 2) 无 Referer 下载原图
  const first=n.imageList[0];
  const orig=`https://sns-img-bd.xhscdn.com/${first.fileId}`;
  const img=await fetch(orig,{headers:{"User-Agent":UA_M}});
  const b=Buffer.from(await img.arrayBuffer());
  console.log("[no-Referer] orig:",img.status,(b.length/1024).toFixed(0)+"KB",JSON.stringify(jpegSize(b)),orig.slice(0,70));
  // 3) 全部 8 张都能下吗
  let ok=0,tot=0;
  for(const it of n.imageList){
    const u=`https://sns-img-bd.xhscdn.com/${it.fileId}`;
    const rr=await fetch(u,{headers:{"User-Agent":UA_M}});
    const bb=Buffer.from(await rr.arrayBuffer());
    tot+=bb.length;
    const d=jpegSize(bb);
    if(rr.status===200 && d.w) ok++;
    console.log("   ",it.fileId.slice(-12),rr.status,(bb.length/1024).toFixed(0)+"KB",d.w+"x"+d.h);
  }
  console.log("[batch]",ok+"/"+n.imageList.length,"ok, total",(tot/1024/1024).toFixed(2)+"MB");
  // 4) 不带 xsec_token 的 /explore/ 会怎样
  const noTok=await fetch(`https://www.xiaohongshu.com/explore/${n.noteId}`,{redirect:"follow",headers:{"User-Agent":UA_M}});
  const html2=await noTok.text(); const st2=extractState(html2);
  const n2=st2&&st2.noteData&&st2.noteData.data&&st2.noteData.data.noteData;
  console.log("[no-token /explore]",noTok.url.slice(0,80),noTok.status,"note:",n2?"YES":"NULL","| len",html2.length);
})();
