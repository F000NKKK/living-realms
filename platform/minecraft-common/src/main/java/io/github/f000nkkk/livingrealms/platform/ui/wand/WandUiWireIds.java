package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.nio.ByteBuffer;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

/** Shared wire ID sizing and writing; Foundation identities contain only canonical ASCII. */
final class WandUiWireIds {

    static final int MAX_BYTES = 255;
    private static final byte SEPARATOR = ':';

    private WandUiWireIds() {}

    /** Saturate at one past the wire limit to avoid overflow while sizing invalid IDs. */
    static int length(NamespacedId id) {
        return (int) Math.min((long) id.namespace().length() + 1 + id.path().length(), MAX_BYTES + 1L);
    }

    /** Caller validates size before allocating the final packet. */
    static void write(ByteBuffer buffer, NamespacedId id) {
        writeAscii(buffer, id.namespace());
        buffer.put(SEPARATOR);
        writeAscii(buffer, id.path());
    }

    private static void writeAscii(ByteBuffer buffer, String text) {
        for (int index = 0; index < text.length(); index++) {
            buffer.put((byte) text.charAt(index));
        }
    }
}
