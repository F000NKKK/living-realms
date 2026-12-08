package io.github.f000nkkk.livingrealms.platform.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ClientPacketScopeTest {
    @Test
    void acceptsOnlyLiveIdentityNeverEqualButDistinctOrAbsentConnections() {
        var old = new String("same-server");
        var current = new String("same-server");
        assertEquals(old, current);
        assertNotSame(old, current);
        assertFalse(ClientPacketScope.matches(null, null));
        assertFalse(ClientPacketScope.matches(null, old));
        assertFalse(ClientPacketScope.matches(current, null));
        assertFalse(ClientPacketScope.matches(current, old));
        assertFalse(ClientPacketScope.matches(old, current));
        assertTrue(ClientPacketScope.matches(current, current));
        assertTrue(ClientPacketScope.matches(old, old));
    }
}
