// 逐行等价复刻 Kotlin 的 PageJson.extractInitialState / sanitizeUndefined + XhsNote.toPost 关键映射
const fs=require("fs");
const MARKER="window.__INITIAL_STATE__=";
function extractInitialState(html){
  const i=html.indexOf(MARKER); if(i<0) return null;
  const start=i+MARKER.length;
  let depth=0,inStr=false,esc=false,end=-1,p=start;
  while(p<html.length){
    const c=html[p];
    if(inStr){ if(esc) esc=false; else if(c==="\\") esc=true; else if(c==='"') inStr=false; }
    else { if(c==='"') inStr=true; else if(c==="{") depth++; else if(c==="}"){ depth--; if(depth===0){end=p+1;break;} } }
    p++;
  }
  if(end<0) return null;
  return sanitizeUndefined(html.slice(start,end));
}
function sanitizeUndefined(raw){
  let out="",inStr=false,esc=false,i=0;
  while(i<raw.length){
    const c=raw[i];
    if(inStr){ out+=c; if(esc) esc=false; else if(c==="\\") esc=true; else if(c==='"') inStr=false; i++; continue; }
    if(c==='"'){ inStr=true; out+=c; i++; continue; }
    if(c===":" && raw.startsWith("undefined",i+1)){ out+=":null"; i+=1+"undefined".length; continue; }
    out+=c; i++;
  }
  return out;
}
const HOST_ORIGIN="https://sns-img-bd.xhscdn.com";
for(const f of ["research/xhs_0.html","research/xhs_1.html"]){
  const html=fs.readFileSync(f,"utf8");
  const state=extractInitialState(html);
  console.log("=====",f,"state len:",state?state.length:"NULL");
  if(!state) continue;
  let root;
  try{ root=JSON.parse(state); }catch(e){ console.log("  JSON.parse FAIL:",e.message); continue; }
  const note=root.noteData && root.noteData.data && root.noteData.data.noteData;
  console.log("  note:",note?note.noteId:"NULL");
  if(!note) continue;
  const user=note.user||{};
  const author=["nickName","nickname","name"].map(k=>user[k]).find(s=>s&&String(s).trim())||"";
  console.log("  author:",author,"| title:",JSON.stringify(note.title));
  const imgs=note.imageList||[];
  console.log("  images:",imgs.length,"| video:",!!note.video);
  imgs.forEach((img,i)=>{
    const fileId=img.fileId||"";
    const h5=img.url||"";
    const info=(img.infoList||[]).slice().sort((a,b)=>score(b)-score(a)).map(e=>e.url).filter(Boolean);
    const primary=fileId?HOST_ORIGIN+"/"+fileId:(h5||info[0]||"");
    if(i<2||i===imgs.length-1) console.log("   ["+i+"]",primary,"| w*h="+(img.width+"x"+img.height),"| cands="+[("https://sns-img-qc.xhscdn.com/"+fileId)].concat(info).filter(u=>u&&u!==primary).length);
  });
}
function score(e){
  const s=e.imageScene||"";
  return s==="H5_DTL"?2:s==="H5_PRV"?1:0;
}
