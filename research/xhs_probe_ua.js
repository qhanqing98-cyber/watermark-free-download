const fs=require("fs");
const UAS={
 "android-chrome":"Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36",
 "ios-safari":"Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1",
 "pc-chrome":"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36",
 "no-ua":null,
};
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
  for(const [k,ua] of Object.entries(UAS)){
    const h=ua?{"User-Agent":ua,"Accept":"text/html,*/*"}:{"Accept":"text/html,*/*"};
    const r=await fetch("https://xhslink.cn/o/8ze4kOA2k0d",{redirect:"follow",headers:h});
    const html=await r.text();
    const st=extractState(html);
    const nd=st&&st.noteData;
    const n=nd&&nd.data&&nd.data.noteData;
    console.log(k.padEnd(14),"status",r.status,"len",html.length,
      "| statekeys:",st?Object.keys(st).join(","):"none",
      "| hasError:",nd?nd.hasError:"-",
      "| note:",n?("id="+n.noteId+" imgs="+n.imageList.length):"NULL",
      "| url:",r.url.slice(0,60));
    if(!n && nd) console.log("   noteData.data keys:",nd.data?Object.keys(nd.data).join(","):"-", "| widgets:",nd.data&&nd.data.widgets?Object.keys(nd.data.widgets).join(","):"-");
  }
})();
