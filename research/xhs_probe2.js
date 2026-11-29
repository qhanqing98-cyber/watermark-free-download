const fs=require("fs");
function extractState(html){
  const marker="window.__INITIAL_STATE__=";
  const i=html.indexOf(marker);
  if(i<0) return null;
  let start=i+marker.length, depth=0, inStr=false, esc=false, end=-1;
  for(let p=start;p<html.length;p++){
    const ch=html[p];
    if(inStr){ if(esc){esc=false;} else if(ch==="\\"){esc=true;} else if(ch==='"'){inStr=false;} continue; }
    if(ch==='"'){inStr=true;continue;}
    if(ch==="{"){depth++;}
    else if(ch==="}"){depth--; if(depth===0){end=p+1;break;}}
  }
  if(end<0) return null;
  const raw=html.slice(start,end);
  const cleaned=raw.replace(/:undefined/g,":null");
  return JSON.parse(cleaned);
}
for(const f of ["research/xhs_0.html","research/xhs_1.html"]){
  const st=extractState(fs.readFileSync(f,"utf8"));
  console.log("===",f);
  if(!st){console.log("  state parse fail");continue;}
  console.log("  top keys:",Object.keys(st).join(","));
  const note=st.note||{};
  console.log("  note keys:",Object.keys(note).join(","));
  const ndm=note.noteDetailMap||note.noteDetail||{};
  console.log("  noteDetailMap keys:",Object.keys(ndm).join(","));
  const first=Object.values(ndm)[0];
  if(first){
    console.log("  entry keys:",Object.keys(first).join(","));
    const n=first.note||first;
    fs.writeFileSync(f.replace(".html","_note.json"),JSON.stringify(n,null,2),"utf8");
    console.log("  note.type:",n.type,"| title:",JSON.stringify(n.title),"| desc:",JSON.stringify((n.desc||"").slice(0,60)));
    console.log("  user:",JSON.stringify(n.user&&n.user.nickname));
    console.log("  imageList len:",(n.imageList||[]).length);
    if((n.imageList||[])[0]) console.log("  image0 keys:",Object.keys(n.imageList[0]).join(","));
    if(n.video) console.log("  video keys:",Object.keys(n.video).join(","));
  }
}
