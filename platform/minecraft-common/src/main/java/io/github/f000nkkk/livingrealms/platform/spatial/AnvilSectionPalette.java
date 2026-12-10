package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

import static java.util.Objects.requireNonNull;

/** Pure decoder of one modern Anvil section's non-spanning packed palette index. */
public final class AnvilSectionPalette {
    private static final int SIDE = 16;
    private static final int CELLS = SIDE * SIDE * SIDE;

    private AnvilSectionPalette() {}

    /**
     * Read a single coordinate from the section's 4096 entries.
     * The caller must independently verify section identity, NBT and palette entries.
     * A singleton palette has no packed data; all other palettes use at least four bits.
     */
    public static int indexAt(int paletteSize, long[] data, BlockPoint point) throws IOException {
        requireNonNull(data);
        requireNonNull(point);
        if (paletteSize <= 0 || paletteSize > CELLS) {
            throw new IOException("Invalid Anvil section palette size");
        }
        if (paletteSize == 1) {
            if (data.length != 0) {
                throw new IOException("Singleton Anvil palette has packed data");
            }
            return 0;
        }
        int bits = Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(paletteSize - 1));
        int perWord = Long.SIZE / bits;
        int words = (CELLS + perWord - 1) / perWord;
        if (data.length != words) {
            throw new IOException("Invalid Anvil packed palette length");
        }
        int cell = Math.floorMod(point.x(), SIDE) + SIDE * Math.floorMod(point.z(), SIDE)
                + SIDE * SIDE * Math.floorMod(point.y(), SIDE);
        int shift = (cell % perWord) * bits;
        int index = (int) ((data[cell / perWord] >>> shift) & ((1L << bits) - 1));
        if (index >= paletteSize) {
            throw new IOException("Anvil palette index out of bounds");
        }
        return index;
    }
}
