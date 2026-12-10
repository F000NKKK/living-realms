// Original Living Realms procedural pixel art. Run with Node.js from repository root.
import { mkdirSync, writeFileSync } from "node:fs";
import { dirname } from "node:path";
import { deflateSync } from "node:zlib";
function generate(){
const layers=["skin","eyes","face","nose","eyebrows","lips","hair","shirt","trousers","boots","coat","apron","age_marks","beard"],result=[];
const palette={skin:[[230,181,140],[177,122,85],[107,72,53]],eyes:[[63,104,155],[76,115,72],[104,66,42]],shirt:[[77,111,99],[76,99,137],[145,91,65]],trousers:[[77,69,55],[61,67,79],[95,79,64]],boots:[[65,47,35],[46,46,51],[76,53,39]]};
const head=[0,0,8,8,8],outerHead=[32,0,8,8,8],body=[16,16,8,12,4],arms=[[40,16,4,12,4],[32,48,4,12,4]],legs=[[0,16,4,12,4],[16,48,4,12,4]];
// Keep the same normalized UV apertures at double resolution. Move the
// iris and pupil by one integer texel without blending neighboring positions.
const openEyeSize=256;
function openEyes(variant, shift=0, dim=false){
 const pixels=new Uint8Array(openEyeSize*openEyeSize*4), iris=palette.eyes[variant];
 for(const x of [36,52]) for(let dy=0;dy<4;dy++) for(let dx=0;dx<8;dx++){
   const sclera=dy<2?[158,149,137]:[186,174,156];
   const shade=dy<2?-19:-5;
   const irisX=dx-2-shift;
   const onIris=irisX>=0 && irisX<4;
   const centerColumn=irisX===1 || irisX===2;
   const centerRow=dy===1 || dy===2;
   const onPupil=onIris && (dim ? centerColumn || centerRow : centerColumn && centerRow);
   const offset=((44+dy)*openEyeSize+x+dx)*4;
   for(let channel=0;channel<3;channel++)
     pixels[offset+channel]=onPupil?Math.max(14,iris[channel]-45):onIris?iris[channel]+shade:sclera[channel];
   pixels[offset+3]=255;
 }
 return pixels;
}
for(const layer of layers) for(let variant=0;variant<3;variant++){
 const size=layer==="eyes" ? openEyeSize : layer==="lips" ? 128 : 64;
 const pixels=new Uint8Array(size*size*4);
 const rect=(x,y,w,h,color,shade=0)=>{for(let j=y;j<y+h;j++)for(let i=x;i<x+w;i++){if(i<0||i>=size||j<0||j>=size)throw Error("UV out of range");const k=(j*size+i)*4,noise=((i*7+j*11+variant*3)%5)-2;for(let z=0;z<3;z++)pixels[k+z]=Math.max(0,Math.min(255,color[z]+shade+noise));pixels[k+3]=255;}};
 const sides=(part,start,len,color,shade=0)=>{const [u,v,w,h,d]=part;rect(u,v+d+start,d,len,color,shade-9);rect(u+d,v+d+start,w,len,color,shade+2);rect(u+d+w,v+d+start,d,len,color,shade-5);rect(u+2*d+w,v+d+start,w,len,color,shade-12);};
 const caps=(part,color,top,bottom)=>{const [u,v,w,h,d]=part;if(top)rect(u+d,v,w,d,color,5);if(bottom)rect(u+d+w,v,w,d,color,-12);};
 const box=(part,color)=>{sides(part,0,part[3],color);caps(part,color,true,true);};
 // Garment values are separate from lighting: define the shoulder, outer
 // sleeve, underarm and wraparound cuffs in the same baked player UVs.
 const sleeve=(part,cloth,cuff,hem)=>{
   const [u,v,w,h,d]=part, y=v+d;
   sides(part,0,hem,cloth,-10);caps(part,cloth,true,false);
   sides(part,0,1,cloth,2);
   for(const x of [u,u+d+w]){
     rect(x+1,y+1,2,2,cloth,0);
     rect(x+1,y+3,1,hem-5,cloth,-17);
     rect(x+2,y+3,1,hem-5,cloth,-6);
   }
   sides(part,hem-2,1,cloth,-25);
   sides(part,hem-1,1,cuff,-5);
 };
 const workCloth=(cloth)=>{
   box(body,cloth);
   // Yoke across the back and a shallow seam at each side, without adding UV coverage.
   rect(32,20,8,2,cloth,0);
   rect(32,22,8,1,cloth,-22);
   rect(33,24,1,5,cloth,-15);
   rect(38,24,1,5,cloth,-15);
   for(const x of [16,28]){
     rect(x,22,4,1,cloth,-17);
     rect(x+1,24,1,6,cloth,-23);
     rect(x+2,24,1,6,cloth,-13);
   }
 };
 const earProfile=(skin)=>{
   // The two lateral head rectangles are mirrored around the face. Keep
   // every ear texel inside them, leaving both front eye apertures untouched.
   rect(3,12,2,3,skin,-20);rect(19,12,2,3,skin,-16);
   rect(3,12,2,1,skin,3);rect(19,12,2,1,skin,6);
   rect(3,13,1,1,skin,-35);rect(20,13,1,1,skin,-31);
   rect(4,14,1,1,skin,-3);rect(19,14,1,1,skin,1);
 };
 switch(layer){
 case "skin": {
 const skin=palette.skin[variant], cloth=[115,105,90];box(head,skin);earProfile(skin);workCloth(cloth);
 for(const a of arms){box(a,skin);sleeve(a,cloth,[156,141,117],7);}
 for(const l of legs)box(l,[81,75,68]);break;}
 case "eyes": {pixels.set(openEyes(variant));break;}
 case "face": {const shadow=[238,238,238];rect(8,12,1,2,shadow);rect(15,12,1,2,shadow);if(variant===1){rect(9,13,1,1,[247,247,247]);rect(14,13,1,1,[247,247,247]);}if(variant===2){rect(9,15,2,1,shadow);rect(13,15,2,1,shadow);}break;}
 case "nose": {rect(11,12,1,1,[252,252,252]);rect(12,12,1,1,[239,239,239]);if(variant===1)rect(12,13,1,1,[242,242,242]);if(variant===2)rect(11,13,2,1,[247,247,247]);break;}
 case "eyebrows": {const c=[245,245,245];
 rect(9,10,1,1,c);rect(14,10,1,1,c);
 if(variant===1){rect(10,10,1,1,c);rect(13,10,1,1,c);}
 if(variant===2){rect(9,9,1,1,c);rect(14,9,1,1,c);}break;}
 case "lips": {
   // Half-texel mouth lines avoid the oversized solid mouth on the 8px head.
   const width=variant===1?6:4, left=24-width/2;
   rect(left,28,width,1,[247,247,247]);
   if(variant===2)rect(23,29,2,1,[255,255,255]);
   break;}
 case "hair": {
 const c=[246,246,246];caps(head,c,true,false);
 const side=variant===0?3:variant===1?4:7;
 rect(0,8,8,side,c,-15);rect(16,8,8,side,c,-8);rect(24,8,8,variant===2?8:5,c,-12);
 rect(8,8,8,1,c);if(variant!==0){rect(8,9,1,1,c);rect(15,9,1,1,c);}
 if(variant===2){rect(8,10,1,3,c);rect(15,10,1,3,c);}
 // Short hair stays flush. Longer locks wrap below the crown instead
 // of leaving isolated inflated corners that read as horns from the front.
 if(variant===1){
   rect(32,9,8,2,c,-12);rect(48,9,8,2,c,-8);rect(56,9,8,2,c,-17);
   rect(40,9,1,2,c);rect(47,9,1,2,c);
 }
 if(variant===2){
   rect(32,9,8,5,c,-12);rect(48,9,8,5,c,-8);rect(56,9,8,6,c,-17);
   rect(40,10,1,3,c);rect(47,10,1,3,c);
 }
 for(const x of [10,13])rect(x,2,1,5,c,-22);
 break;}
 case "shirt": {const c=palette.shirt[variant];const linen=[181,174,150];const belt=[77,57,42];
 workCloth(c);const cuff=[[147,154,127],[144,151,154],[166,133,102]][variant];
 for(const a of arms)sleeve(a,c,cuff,8);
 sides(body,10,2,belt);rect(23,30,2,2,[170,139,83]);rect(23,30,1,1,[203,176,112]);
 rect(22,20,4,1,linen);rect(23,21,2,1,linen);rect(23,22,1,7,c,-24);
 rect(24,23,1,1,[166,145,100]);rect(24,26,1,1,[166,145,100]);
 rect(26,24,2,2,c,-18);rect(26,24,2,1,c,12);
 rect(20,21,1,8,c,-12);rect(27,21,1,8,c,-12);break;}
 case "trousers": {const c=palette.trousers[variant];for(const l of legs){sides(l,0,10,c);caps(l,c,true,false);const [u,v,w,h,d]=l;rect(u+d,v+d+2,1,7,c,-17);rect(u+d+3,v+d+2,1,7,c,8);rect(u+d+1,v+d+7,2,1,c,-10);}break;}
 case "age_marks": {if(variant!==0){const c=[194,194,194];rect(9,12,1,1,c);rect(14,12,1,1,c);rect(10,9,4,1,[225,225,225]);if(variant===2){rect(8,14,1,1,c);rect(15,14,1,1,c);}}break;}
 case "beard": {if(variant!==0){const c=[222,222,222];rect(9,15,6,1,c);if(variant===2){rect(8,13,1,3,c);rect(15,13,1,3,c);rect(9,14,2,1,c);rect(13,14,2,1,c);rect(8,16-1,8,1,c);rect(16,0,8,8,c,-12);} }break;}
 case "coat": {if(variant!==0){const c=variant===1?[100,82,62]:[58,79,103];box(body,c);for(const a of arms){sides(a,0,10,c);caps(a,c,true,false);sides(a,9,1,[178,161,130]);}rect(22,20,4,2,[190,179,146]);rect(23,22,2,9,[70,53,40]);}break;}
 case "apron": {if(variant!==0){const c=variant===1?[119,96,60]:[87,57,38];rect(22,20,4,2,c);rect(21,22,6,9,c);rect(20,25,8,2,[66,51,40]);rect(22,27,4,3,[139,113,80]);}break;}
 case "boots": {const c=palette.boots[variant];for(const l of legs){sides(l,8,4,c);caps(l,c,false,true);sides(l,8,1,c);sides(l,11,1,[43,39,34]);const [u,v,w,h,d]=l;rect(u+d+1,v+d+9,2,1,[137,111,77]);}break;}
 }
 result.push({name:`${layer}/${variant}.png`,pixels,size});
}
for (const [direction, offset] of [["left",-1],["right",1]]) {
 for(let variant=0;variant<3;variant++) {
   result.push({name:`eyes/${direction}-${variant}.png`,pixels:openEyes(variant, offset),size:openEyeSize});
 }
}
for (const [direction, offset] of [["",0],["left-",-1],["right-",1]]) {
 for(let variant=0;variant<3;variant++){
   result.push({name:`eyes/dim-${direction}${variant}.png`,pixels:openEyes(variant, offset, true),size:openEyeSize});
 }
}
// Both blink frames replace the existing eye decal rather than adding a draw call.
for (const frame of ["half", "closed"]) {
 const size=128, pixels=new Uint8Array(size*size*4);
 for (const x of [18,26]) {
   for (let dx=0;dx<4;dx++) {
     const lash=(23*size+x+dx)*4;
     const shade=dx===0 || dx===3 ? 158 : 131;
     pixels.set([shade,shade,shade,255],lash);
     if (frame==="half") {
       const lid=(22*size+x+dx)*4;
       pixels.set([226,226,226,255],lid);
     }
   }
 }
 result.push({name:`eyes/${frame}.png`,pixels,size});
}
return result;
}
function png(pixels, compress=false){
const size=Math.sqrt(pixels.length/4);
const bytes=(n)=>[(n>>>24)&255,(n>>>16)&255,(n>>>8)&255,n&255];
function crc(data){let c=0xffffffff;for(const b of data){c^=b;for(let i=0;i<8;i++)c=(c>>>1)^((c&1)?0xedb88320:0);}return (c^0xffffffff)>>>0;}
function chunk(name,data){const d=[...Array.from(name,x=>x.charCodeAt(0)),...data];return [...bytes(data.length),...d,...bytes(crc(d))];}
const raw=[];for(let y=0;y<size;y++){raw.push(0);for(let x=0;x<size*4;x++)raw.push(pixels[y*size*4+x]);}
let aa=1,bb=0;for(const b of raw){aa=(aa+b)%65521;bb=(bb+aa)%65521;}
const z=[0x78,0x01];
for(let offset=0;offset<raw.length;offset+=65535){const n=Math.min(65535,raw.length-offset);z.push(offset+n===raw.length?1:0,n&255,n>>>8,(~n)&255,((~n)>>>8)&255,...raw.slice(offset,offset+n));}
z.push(...bytes((bb<<16)|aa));
return new Uint8Array([137,80,78,71,13,10,26,10,...chunk("IHDR",[...bytes(size),...bytes(size),8,6,0,0,0]),...chunk("IDAT",compress?deflateSync(Uint8Array.from(raw)):z),...chunk("IEND",[])]);
}
// CLI
for (const asset of generate()) {
    const path = "modules/core/src/main/resources/assets/livingrealms/textures/entity/citizen/layers/" + asset.name;
    mkdirSync(dirname(path), {recursive: true});
    const openEye = /^eyes\/(?:dim-)?(?:[0-2]|(?:left|right)-[0-2])\.png$/.test(asset.name);
    writeFileSync(path, png(asset.pixels, openEye));
}
