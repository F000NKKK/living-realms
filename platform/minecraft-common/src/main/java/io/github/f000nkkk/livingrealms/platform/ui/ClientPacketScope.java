package io.github.f000nkkk.livingrealms.platform.ui;

/** Main-thread ingress admission: equality is insufficient for connection/session identity. */
public final class ClientPacketScope {
    private ClientPacketScope() {}

    public static boolean matches(Object current, Object source) {
        return current != null && current == source;
    }
}
