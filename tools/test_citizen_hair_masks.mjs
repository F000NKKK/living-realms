import test from "node:test";
import assert from "node:assert/strict";
import { composeHair, hairMasks } from "./citizen_hair_masks.mjs";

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
        assert.equal(opaque(masks.locks)>0, style!==0);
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
        assert.equal(opaque(withAll)>opaque(noLocks), style!==0);
        for (let y=0;y<16;y++) for (let x=0;x<32;x++) {
            assert.equal(alpha(noLocks,x,y),alpha(withAll,x,y));
        }
    }
    const parted=composeHair(hairMasks(0)), swept=composeHair(hairMasks(1));
    assert.notEqual(alpha(parted,8,11),alpha(swept,8,11));
    assert.notEqual(alpha(parted,41,1),alpha(swept,41,1));
});
