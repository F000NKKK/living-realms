// Original masks use the existing skin head and inflated hat-shell UVs.
const SIZE = 64, BYTES = SIZE * SIZE * 4;

function fill(mask, x, y, w, h, tone) {
    for (let py = y; py < y+h; py++) for (let px = x; px < x+w; px++) {
        if (px < 0 || px >= SIZE || py < 0 || py >= SIZE) throw Error("Hair UV outside atlas");
        mask.set([tone,tone,tone,255], (py*SIZE+px)*4);
    }
}

export function hairMasks(style) {
    const cap = [2,3,4][style], nape = [4,5,7][style];
    const silhouette = new Uint8Array(BYTES);
    const fringe = new Uint8Array(BYTES);
    const locks = new Uint8Array(BYTES);
    const s = (...args) => fill(silhouette, ...args);
    const f = (...args) => fill(fringe, ...args);
    const l = (...args) => fill(locks, ...args);
    s(8,0,8,8,235);
    s(0,8,8,cap,221); s(16,8,8,cap,225); s(24,8,8,nape,218);
    s(8,8,8,1,234);
    s(0,8+cap,2,1,224); s(22,8+cap,2,1,223);
    if (style !== 0) { s(8,9,1,2,227); s(15,9,1,2,227); }

    if (style === 0) {
        // A low side part with a staggered opening at the forehead and
        // stepped comb marks across the base crown. Keep both temples short.
        f(8,8,2,1,244); f(8,9,1,1,232); f(9,8,1,2,239);
        f(10,8,1,1,225); f(11,8,1,1,216);
        f(12,8,3,1,247); f(12,9,2,1,244);
        f(14,9,2,1,238); f(15,10,1,1,230);
        f(9,0,1,3,246); f(10,2,1,2,240); f(11,3,1,3,224);
        f(12,1,3,1,249); f(13,2,3,2,246); f(14,4,2,1,241);
        f(13,5,2,1,229); f(24,9,8,1,226);
        f(5,9,2,1,228); f(17,9,2,1,233);
        // A very small outer crown ridge, terminating high on the front.
        // Never carry this short cut into the same low swept fringe as style 1.
        l(44,0,2,2,242); l(43,2,2,1,239);
        l(43,8,3,1,242);
    } else if (style === 1) {
        // A stepped asymmetric fringe plus one small raised side sweep.
        f(8,9,6,1,244); f(8,10,4,1,239); f(8,11,1,1,226);
        f(9,1,4,1,249); f(9,2,6,2,244); f(10,4,4,1,230);
        f(1,9,5,1,231); f(18,9,4,1,235);
        l(41,1,4,3,243); l(41,4,3,1,231);
        l(41,8,4,1,245); l(41,9,2,1,239);
    } else {
        // A longer stepped fringe and narrow side/nape locks, not another full cube.
        f(8,9,3,1,240); f(12,9,4,1,244); f(9,10,1,1,232); f(13,10,3,1,239);
        f(8,11,1,1,225); f(15,11,1,1,224);
        f(9,1,3,2,248); f(13,2,2,3,232); f(9,5,3,1,244);
        f(24,12,8,1,225); f(16,12,2,2,232); f(5,12,3,1,227);
        l(41,2,4,3,242);
        l(32,9,5,2,228); l(35,11,2,2,225);
        l(49,10,5,2,227); l(51,12,2,2,221);
        l(57,10,6,2,233); l(59,12,4,2,224);
        l(40,8,2,2,240); l(45,8,2,2,245);
    }
    return { silhouette, fringe, locks };
}

export function composeHair(masks) {
    const merged = new Uint8Array(BYTES);
    for (const mask of [masks.silhouette, masks.fringe, masks.locks]) {
        for (let i=0; i<BYTES; i+=4) if (mask[i+3] !== 0) merged.set(mask.subarray(i,i+4), i);
    }
    return merged;
}

// These auxiliary UV strips map the volume on FemaleCitizenHair's three head boxes
// and four optional tapered tips. Keep crown/face pixels on the existing shells.
function femaleLongHead() {
    const masks = hairMasks(2);
    // Keep the side and rear volumes, but do not inherit the shared cut's
    // detached raised front/crown patches. The long fringe rests on the head.
    for (let y=0; y<12; y++) {
        const start = (y*SIZE+40)*4;
        masks.locks.fill(0,start,start+8*4);
    }
    for (let y=8; y<=11; y++) {
        const start = (y*SIZE+8)*4;
        masks.fringe.fill(0,start,start+8*4);
    }
    const front = (...args) => fill(masks.fringe, ...args);
    front(8,8,8,1,242);
    front(8,9,3,1,240);
    front(12,9,4,1,244);
    front(8,10,2,1,235);
    front(13,10,3,1,239);
    front(15,11,1,1,229);
    // Off-centre one-texel shift in the hairline, not a dark vertical mark.
    front(11,8,1,1,237);
    return composeHair(masks);
}

export function femaleHair(long) {
    const atlas = long ? femaleLongHead() : composeHair(hairMasks(1));
    const cube = (u,v,w,h,d,shade) => {
        fill(atlas,u+d,v,w,d,shade+7);
        fill(atlas,u+d+w,v,w,d,shade-19);
        fill(atlas,u,v+d,2*w+2*d,h,shade);
        fill(atlas,u,v+d,d,h,shade-9);
        fill(atlas,u+d+w,v+d,d,h,shade-3);
        // Longitudinal neighboring shades distinguish locks without dark outlines.
        for (const x of [u+d,u+2*d+w]) {
            if (w>2) fill(atlas,x+1,v+d+1,1,h-2,shade+11);
            if (w>4) fill(atlas,x+w-2,v+d+2,1,h-3,shade-12);
            fill(atlas,x,v+d+h-1,w,1,shade-9);
        }
    };
    cube(0,24,8,long?10:8,2,225);
    cube(24,24,2,6,long?5:6,232);
    cube(44,24,2,6,long?5:6,229);
    if (long) {
        // A sweep attached to the front planes, not the inflated full hat.
        cube(0,40,4,2,1,237); cube(14,40,3,1,1,231);
        cube(0,48,3,5,2,226); cube(16,48,3,4,2,224);
        cube(32,48,2,4,2,227); cube(44,48,2,3,2,229);
    }
    return atlas;
}
