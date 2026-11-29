const fs=require("fs");
for(const f of ["research/xhs_0_note.json","research/xhs_1_note.json"]){
  const n=JSON.parse(fs.readFileSync(f,"utf8"));
  console.log("======",f);
  console.log(" noteId:",n.noteId,"type:",n.type);
  console.log(" title:",JSON.stringify(n.title));
  console.log(" user:",JSON.stringify(n.user));
  console.log(" cover:",JSON.stringify(n.cover).slice(0,300));
  console.log(" imageList count:",n.imageList.length);
  console.log(" imageList[0]:",JSON.stringify(n.imageList[0],null,1));
}
