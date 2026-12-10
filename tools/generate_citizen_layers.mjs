// Original Living Realms procedural pixel art. Run with Node.js from repository root.
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
function generate(){
const layers=["skin","eyes","face","nose","eyebrows","lips","hair","shirt","trousers","boots","coat","apron"],result=[];
const palette={skin:[[230,181,140],[177,122,85],[107,72,53]],hair:[[57,39,28],[122,75,38],[185,146,78]],eyes:[[63,104,155],[76,115,72],[104,66,42]],shirt:[[78,121,94],[65,101,146],[171,112,54]],trousers:[[78,67,61],[65,75,88],[112,96,72]],boots:[[54,41,33],[78,60,44],[44,46,49]]};
const head=[0,0,8,8,8],body=[16,16,8,12,4],arms=[[40,16,4,12,4],[32,48,4,12,4]],legs=[[0,16,4,12,4],[16,48,4,12,4]];
for(const layer of layers) for(let variant=0;variant<3;variant++){
 const pixels=new Uint8Array(64*64*4);
 const rect=(x,y,w,h,color,shade=0)=>{for(let j=y;j<y+h;j++)for(let i=x;i<x+w;i++){if(i<0||i>=64||j<0||j>=64)throw Error("UV out of range");const k=(j*64+i)*4,noise=((i*7+j*11+variant*3)%5)-2;for(let z=0;z<3;z++)pixels[k+z]=Math.max(0,Math.min(255,color[z]+shade+noise));pixels[k+3]=255;}};
 const sides=(part,start,len,color)=>{const [u,v,w,h,d]=part;rect(u,v+d+start,d,len,color,-9);rect(u+d,v+d+start,w,len,color,2);rect(u+d+w,v+d+start,d,len,color,-5);rect(u+2*d+w,v+d+start,w,len,color,-12);};
 const caps=(part,color,top,bottom)=>{const [u,v,w,h,d]=part;if(top)rect(u+d,v,w,d,color,5);if(bottom)rect(u+d+w,v,w,d,color,-12);};
 const box=(part,color)=>{sides(part,0,part[3],color);caps(part,color,true,true);};
 switch(layer){
 case "skin": {const skin=palette.skin[variant];box(head,skin);box(body,[115,105,90]);for(const a of arms){box(a,skin);sides(a,0,7,[115,105,90]);caps(a,[115,105,90],true,false);}for(const l of legs)box(l,[81,75,68]);break;}
 case "eyes": {const c=palette.eyes[variant];rect(9,11,2,1,[239,232,218]);rect(13,11,2,1,[239,232,218]);rect(10,11,1,1,c);rect(13,11,1,1,c);break;}
 case "face": {const cheek=[[166,113,89],[149,91,73],[103,70,53]][variant];rect(8,13,1,1,cheek);rect(15,13,1,1,cheek);if(variant===2){rect(9,15,2,1,cheek);rect(13,15,2,1,cheek);}break;}
 case "nose": {const c=[[165,113,87],[142,100,77],[96,65,48]][variant];rect(11,12,variant===1?2:1,1,c);if(variant===2)rect(11,13,2,1,c);break;}
 case "eyebrows": {const c=[[84,60,43],[127,85,54],[174,139,92]][variant];rect(9,10,2,1,c);rect(13,10,2,1,c);if(variant===2){rect(8,9,1,1,c);rect(15,9,1,1,c);}break;}
 case "lips": {const c=[[131,78,67],[154,89,82],[104,62,54]][variant];rect(11,14,2,1,c);if(variant===1)rect(10,14,1,1,c);if(variant===2)rect(11,15,2,1,c);break;}
 case "hair": {const c=palette.hair[variant];caps(head,c,true,false);rect(0,8,8,variant===2?7:4,c);rect(16,8,8,variant===2?7:4,c);rect(24,8,8,variant===2?8:6,c);rect(8,8,8,variant===1?1:2,c);if(variant===1)rect(8,9,3,1,c);if(variant===2){rect(8,10,1,3,c);rect(15,10,1,3,c);}break;}
 case "shirt": {const c=palette.shirt[variant];box(body,c);for(const a of arms){sides(a,0,7,c);caps(a,c,true,false);sides(a,6,1,[170,155,121]);}rect(22,20,4,1,[190,179,146]);rect(23,21,2,1,[190,179,146]);rect(23,26,2,1,[119,105,82]);rect(20,30,8,2,[82,64,48]);break;}
 case "trousers": {const c=palette.trousers[variant];for(const l of legs){sides(l,0,10,c);caps(l,c,true,false);}break;}
 case "coat": {if(variant!==0){const c=variant===1?[100,82,62]:[58,79,103];box(body,c);for(const a of arms){sides(a,0,10,c);caps(a,c,true,false);sides(a,9,1,[178,161,130]);}rect(22,20,4,2,[190,179,146]);rect(23,22,2,9,[70,53,40]);}break;}
 case "apron": {if(variant!==0){const c=variant===1?[119,96,60]:[87,57,38];rect(22,20,4,2,c);rect(21,22,6,9,c);rect(20,25,8,2,[66,51,40]);rect(22,27,4,3,[139,113,80]);}break;}
 case "boots": {const c=palette.boots[variant];for(const l of legs){sides(l,9,3,c);caps(l,c,false,true);sides(l,9,1,[125,103,75]);}break;}
 }
 result.push({name:`${layer}/${variant}.png`,pixels});
}
return result;
}
function png(pixels){
const bytes=(n)=>[(n>>>24)&255,(n>>>16)&255,(n>>>8)&255,n&255];
function crc(data){let c=0xffffffff;for(const b of data){c^=b;for(let i=0;i<8;i++)c=(c>>>1)^((c&1)?0xedb88320:0);}return (c^0xffffffff)>>>0;}
function chunk(name,data){const d=[...Array.from(name,x=>x.charCodeAt(0)),...data];return [...bytes(data.length),...d,...bytes(crc(d))];}
const raw=[];for(let y=0;y<64;y++){raw.push(0);for(let x=0;x<256;x++)raw.push(pixels[y*256+x]);}
let aa=1,bb=0;for(const b of raw){aa=(aa+b)%65521;bb=(bb+aa)%65521;}
const n=raw.length,z=[0x78,0x01,1,n&255,n>>>8,(~n)&255,((~n)>>>8)&255,...raw,...bytes((bb<<16)|aa)];
return new Uint8Array([137,80,78,71,13,10,26,10,...chunk("IHDR",[...bytes(64),...bytes(64),8,6,0,0,0]),...chunk("IDAT",z),...chunk("IEND",[])]);
}
// CLI
for (const asset of generate()) {
    const path = "modules/core/src/main/resources/assets/livingrealms/textures/entity/citizen/layers/" + asset.name;
    mkdirSync(dirname(path), {recursive: true});
    writeFileSync(path, png(asset.pixels));
}
