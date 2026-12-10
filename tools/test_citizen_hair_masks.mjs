import test from "node:test";
import assert from "node:assert/strict";
import { composeHair, femaleHair, hairMasks } from "./citizen_hair_masks.mjs";

const alpha = (data,x,y) => data[(y*64+x)*4+3];
const opaque = mask => [...mask].filter((v,i) => i%4===3 && v===255).length;

test("three original haircuts stay out of both eye apertures, even before compositing", () => {
    for (let style=0; style<3; style++) {
        const masks=hairMasks(style);
        for (const mask of [...Object.values(masks), composeHair(masks)]) {
            for (const x of [9,10,13,14,41,42,45,46]) assert.equal(alpha(mask,x,11),0);
            for (let y=0;y<64;y++) for (let x=0;x<64;x++) {
                const i=(y*64+x)*4;
                if (mask[i+3]) {
                    assert.equal(mask[i+3],255);
                    assert.equal(mask[i],mask[i+1]);
                    assert.equal(mask[i+1],mask[i+2]);
                    assert.ok(y<16, "hair mask must stay on the head");
                }
            }
        }
        assert.ok(opaque(masks.locks)>0);
    }
});

test("removing a mask changes its own silhouette without replacing the other masks", () => {
    const zero = new Uint8Array(64*64*4);
    for (let style=0; style<3; style++) {
        const masks=hairMasks(style);
        const withAll=composeHair(masks);
        const noFringe=composeHair({...masks, fringe:zero});
        assert.ok(opaque(withAll)>opaque(noFringe), "fringe adds real coverage");
        const noLocks=composeHair({...masks, locks:zero});
        assert.ok(opaque(withAll)>opaque(noLocks));
        for (let y=0;y<16;y++) for (let x=0;x<32;x++) {
            assert.equal(alpha(noLocks,x,y),alpha(withAll,x,y));
        }
    }
    const parted=composeHair(hairMasks(0)), swept=composeHair(hairMasks(1));
    assert.notEqual(alpha(parted,8,11),alpha(swept,8,11));
    assert.notEqual(alpha(parted,41,1),alpha(swept,41,1));
});

test("the reworked short part stays distinct from the fuller approved sweep", () => {
    const short=hairMasks(0), swept=hairMasks(1), joined=composeHair(short);
    assert.ok(opaque(short.locks)*2 < opaque(swept.locks));
    assert.equal(alpha(joined,10,9),0);
    assert.equal(alpha(joined,11,9),0);
    assert.equal(alpha(joined,9,9),255);
    assert.equal(alpha(joined,12,9),255);
    for (let x=40;x<48;x++) assert.equal(alpha(short.locks,x,9),0);
    assert.equal(alpha(joined,8,11),0);
});

test("female textures preserve the original eye gap and paint only their own extension UVs", () => {
    const bob = femaleHair(false), long = femaleHair(true);
    for (const texture of [bob,long]) {
        for (const x of [9,10,13,14,41,42,45,46]) assert.equal(alpha(texture,x,11),0);
        for (const x of [2,10,26,32,46,52]) assert.equal(alpha(texture,x,32),255);
    }
    for (const x of [2,18,34,46]) {
        assert.equal(alpha(bob,x,51),0);
        assert.equal(alpha(long,x,51),255);
    }
    assert.ok(opaque(long)>opaque(bob));
});

test("long female fringe stays connected without changing the existing rear and side UVs", () => {
    const original = composeHair(hairMasks(2));
    const long = femaleHair(true);
    for (let y=0;y<16;y++) for (let x=0;x<64;x++) {
        const inFront = x>=8 && x<16 && y>=8 && y<=11;
        const inOuterCrownFringe = x>=40 && x<48 && y<12;
        if (!(inFront || inOuterCrownFringe)) {
            const i=(y*64+x)*4;
            assert.deepEqual(long.subarray(i,i+4),original.subarray(i,i+4));
        }
        if (inOuterCrownFringe) assert.equal(alpha(long,x,y),0);
    }
    for (let x=8;x<16;x++) assert.equal(alpha(long,x,8),255);
    assert.equal(alpha(long,10,9),255);
    assert.equal(alpha(long,11,9),0);
    assert.equal(alpha(long,12,9),255);
    for (const x of [9,10,13,14,41,42,45,46]) assert.equal(alpha(long,x,11),0);
});


test("the long front sweep has its own UV islands without painting the bob", () => {
    const bob = femaleHair(false), long = femaleHair(true);
    for (const [x,y] of [[1,40],[1,41],[4,42],[15,40],[15,41],[20,41]]) {
        assert.equal(alpha(long,x,y),255);
        assert.equal(alpha(bob,x,y),0);
    }
    for (const [x,y] of [[10,41],[22,40],[15,42],[42,8]]) {
        assert.equal(alpha(long,x,y),0);
    }
});
