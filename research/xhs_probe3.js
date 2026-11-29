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
function brief(o,d){ if(o===null||typeof o!=="object") return typeof o+":"+String(o).slice(0,40); if(Array.isArray(o)) return "array["+o.length+"]"; return "obj{"+Object.keys(o).slice(0,d).join(",")+"}"; }
for(const f of ["research/xhs_0.html","research/xhs_1.html"]){
  const st=extractState(fs.readFileSync(f,"utf8"));
  console.log("===",f);
  console.log("  noteData:",brief(st.noteData,20));
  const nd=st.noteData||{};
  for(const k of Object.keys(nd)) console.log("    nd."+k+":",brief(nd[k],12));
  const map=nd.noteDetailMap||{};
  const keys=Object.keys(map);
  console.log("  noteDetailMap ids:",keys.join(","));
  if(keys.length){
    const entry=map[keys[0]];
    console.log("  entry keys:",Object.keys(entry).join(","));
    fs.writeFileSync(f.replace(".html","_entry.json"),JSON.stringify(entry,null,2),"utf8");
    const n=entry.note||{};
    console.log("  note keys:",Object.keys(n).join(","));
    console.log("  type:",n.type,"title:",JSON.stringify(n.title),"imgs:",(n.imageList||[]).length,"hasVideo:",!!n.video);
  }
}
