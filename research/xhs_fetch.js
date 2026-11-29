const fs=require("fs"), path=require("path");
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
  const links=process.argv.slice(2);
  for(const l of links){
    const r=await fetch(l,{redirect:"follow",headers:{"User-Agent":UA_M,"Accept":"text/html,*/*"}});
    const html=await r.text();
    const st=extractState(html);
    const n=st&&st.noteData&&st.noteData.data&&st.noteData.data.noteData;
    if(!n){console.log("!! no note for",l);continue;}
    fs.writeFileSync(path.join("research",`xhs_${n.noteId}.json`),JSON.stringify(n,null,2),"utf8");
    console.log("======",n.noteId,"type:",n.type,"| title:",JSON.stringify(n.title));
    console.log("  user:",n.user&&n.user.nickname,"| avatar:",!!(n.user&&n.user.avatar));
    console.log("  images:",(n.imageList||[]).length,"| hasVideo:",!!n.video,"| cover:",!!n.cover);
    console.log("  img0:",JSON.stringify(n.imageList[0],null,1));
    if(n.video) console.log("  video:",JSON.stringify(n.video,null,1).slice(0,1500));
    if(n.cover) console.log("  cover:",JSON.stringify(n.cover).slice(0,400));
  }
})();
