const fs=require("fs");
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
for(const f of ["research/xhs_0.html","research/xhs_1.html"]){
  const st=extractState(fs.readFileSync(f,"utf8"));
  const d=st.noteData.data;
  console.log("===",f);
  console.log("  data keys:",Object.keys(d).join(","));
  const nd=d.noteData||{};
  console.log("  noteData keys:",Object.keys(nd).join(","));
  const map=nd.noteDetailMap||{};
  const ids=Object.keys(map);
  console.log("  ids:",ids.join(","),"| currentNoteId:",nd.currentNoteId,"| firstNoteId:",nd.firstNoteId);
  const entry=map[ids[0]];
  if(entry){
    console.log("  entry keys:",Object.keys(entry).join(","));
    const n=entry.note||{};
    fs.writeFileSync(f.replace(".html","_note.json"),JSON.stringify(n,null,2),"utf8");
    console.log("  type:",n.type,"| title:",JSON.stringify(n.title));
    console.log("  user:",JSON.stringify(n.user&&n.user.nickname),"| avatar:",!!(n.user&&n.user.avatar));
    console.log("  imageList:",(n.imageList||[]).length);
    console.log("  img0 keys:",Object.keys((n.imageList||[])[0]||{}).join(","));
    if(n.video) console.log("  video keys:",Object.keys(n.video).join(","));
  }
  console.log("  preload:",JSON.stringify(st.noteData.normalNotePreloadData).slice(0,200));
}
