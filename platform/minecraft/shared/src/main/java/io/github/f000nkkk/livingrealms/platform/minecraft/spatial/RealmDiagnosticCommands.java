package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.function.Consumer;
import java.util.function.Predicate;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;

/** A single opt-in command tree, shared by every diagnostic subsystem. */
final class RealmDiagnosticCommands {
    static final String ROOT = "diagnostics";

    private RealmDiagnosticCommands() {}

    static <S> void attach(LiteralArgumentBuilder<S> root, boolean enabled, Predicate<S> permitted,
            Consumer<LiteralArgumentBuilder<S>> define) {
        if (!enabled) return;
        var diagnostics = LiteralArgumentBuilder.<S>literal(ROOT).requires(permitted);
        define.accept(diagnostics);
        root.then(diagnostics);
    }
}
