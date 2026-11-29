const UA_M="Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/119.0.0.0 Mobile Safari/537.36";
const UA_PC="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
const links=["https://xhslink.cn/o/4rAM5Iqp0vu","https://xhslink.cn/o/8ze4kOA2k0d"];
(async()=>{
 for(const l of links){
  try{
    const r=await fetch(l,{redirect:"follow",headers:{"User-Agent":UA_M,"Accept":"text/html,*/*"}});
    const html=await r.text();
    console.log("LINK",l);
    console.log("  final:",r.url);
    console.log("  status:",r.status,"len:",html.length);
    console.log("  __INITIAL_STATE__:",html.includes("__INITIAL_STATE__"));
    console.log("  noteDetailMap:",html.includes("noteDetailMap"));
    console.log("  imageList:",html.includes("imageList"));
    const t=html.match(/<title>([^<]*)<\/title>/);
    console.log("  title:",t?t[1]:"(none)");
  }catch(e){console.log("LINK",l,"ERR",e.message);}
 }
})();
