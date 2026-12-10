package io.github.f000nkkk.livingrealms.platform.spatial;

import java.io.IOException;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class AnvilSectionPaletteTest {
    @Test
    void singletonAndInvalidPaletteSizesAreDistinguished() throws IOException {
        var point = new BlockPoint(-1, -64, 15);
        assertEquals(0, AnvilSectionPalette.indexAt(1, new long[0], point));
        assertThrows(IOException.class, () -> AnvilSectionPalette.indexAt(1, new long[1], point));
        assertThrows(IOException.class, () -> AnvilSectionPalette.indexAt(0, new long[0], point));
        assertThrows(IOException.class, () -> AnvilSectionPalette.indexAt(4097, new long[0], point));
        assertThrows(NullPointerException.class, () -> AnvilSectionPalette.indexAt(1, null, point));
        assertThrows(NullPointerException.class, () -> AnvilSectionPalette.indexAt(1, new long[0], null));
    }

    @Test
    void decodesEveryCellAcrossWordBoundariesAndNegativeSectionCoordinates() throws IOException {
        for (int size : new int[]{2, 16, 17, 32, 33, 256, 257, 4096}) {
            int bits = Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(size - 1));
            int entries = Long.SIZE / bits;
            var data = new long[(4096 + entries - 1) / entries];
            for (int i = 0; i < 4096; i++) {
                int value = (i * 13 + 7) % size;
                data[i / entries] |= (long) value << ((i % entries) * bits);
            }
            for (int i = 0; i < 4096; i++) {
                var point = new BlockPoint(-32 + (i & 15), -64 + (i >>> 8), 16 + ((i >>> 4) & 15));
                assertEquals((i * 13 + 7) % size, AnvilSectionPalette.indexAt(size, data, point));
            }
        }
    }

    @Test
    void malformedWordCountsAndOutOfRangeIndicesAreRejected() {
        var point = new BlockPoint(0, 0, 0);
        assertThrows(IOException.class, () -> AnvilSectionPalette.indexAt(2, new long[255], point));
        assertThrows(IOException.class, () -> AnvilSectionPalette.indexAt(2, new long[257], point));
        var data = new long[256];
        data[0] = 2;
        assertThrows(IOException.class, () -> AnvilSectionPalette.indexAt(2, data, point));
    }
}
