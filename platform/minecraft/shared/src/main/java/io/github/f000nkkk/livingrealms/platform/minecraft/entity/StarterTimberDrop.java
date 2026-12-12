package io.github.f000nkkk.livingrealms.platform.minecraft.entity;

/** Transient server-side custody; never stored as item data. */
public interface StarterTimberDrop {
    void livingRealms$hold(boolean held);

    boolean livingRealms$isHeld();

    boolean livingRealms$isOrdinaryLooseItem();
}
