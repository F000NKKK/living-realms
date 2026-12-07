package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class RealmUiRequestCodecTest {

    private static final UUID TICKET = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
    private static final UiRequest<RealmUiAction> OPEN = new UiRequest<RealmUiAction>(TICKET, RealmUiAction.Simple.OPEN);

    @Test
    void preservesTicketAndActionWithStablePrefix() {
        assertArrayEquals(ByteBuffer.allocate(18).putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE)
                .put((byte) 1).put((byte) 0).array(), RealmUiRequestCodec.encode(OPEN));
        for (var action : List.<RealmUiAction>of(RealmUiAction.Simple.OPEN, new RealmUiAction.Mode(RealmWandMode.EDIT),
                new RealmUiAction.Type(new NamespacedId("test", "road"), true),
                new RealmUiAction.Target(RealmUiAction.Operation.CONFIRM_EDIT, new UUID(7, 9), new Revision(42)))) {
            var request = new UiRequest<RealmUiAction>(TICKET, action);
            assertEquals(request, RealmUiRequestCodec.decode(RealmUiRequestCodec.encode(request)));
        }
        var max = new UiRequest<RealmUiAction>(TICKET,
                new RealmUiAction.Type(new NamespacedId("x", "a".repeat(253)), false));
        assertEquals(273, RealmUiRequestCodec.MAX_BYTES);
        assertEquals(273, RealmUiRequestCodec.encode(max).length);
        assertEquals(max, RealmUiRequestCodec.decode(RealmUiRequestCodec.encode(max)));
    }

    @Test
    void rejectsMalformedEnvelopeAndNestedAction() {
        var bytes = RealmUiRequestCodec.encode(OPEN);
        assertThrows(IllegalArgumentException.class, () -> RealmUiRequestCodec.decode(Arrays.copyOf(bytes, 17)));
        assertThrows(IllegalArgumentException.class, () -> RealmUiRequestCodec.decode(new byte[274]));
        assertThrows(IllegalArgumentException.class, () -> RealmUiRequestCodec.decode(Arrays.copyOf(bytes, 19)));
        bytes[16] = 2;
        assertThrows(IllegalArgumentException.class, () -> RealmUiRequestCodec.decode(bytes));
        bytes[16] = 1;
        bytes[17] = (byte) 255;
        assertThrows(IllegalArgumentException.class, () -> RealmUiRequestCodec.decode(bytes));
        assertThrows(IllegalArgumentException.class, () -> RealmUiRequestCodec.encode(new UiRequest<RealmUiAction>(TICKET,
                new RealmUiAction.Type(new NamespacedId("x", "a".repeat(254)), false))));
        assertThrows(NullPointerException.class, () -> RealmUiRequestCodec.decode(null));
        assertThrows(NullPointerException.class, () -> RealmUiRequestCodec.encode(null));
        assertThrows(NullPointerException.class, () -> new UiRequest<RealmUiAction>(null, RealmUiAction.Simple.OPEN));
        assertThrows(NullPointerException.class, () -> new UiRequest<RealmUiAction>(TICKET, null));
    }
}
