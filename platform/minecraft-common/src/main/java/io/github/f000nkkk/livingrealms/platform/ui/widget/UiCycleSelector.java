package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Pure cyclic selection over an ordered authoritative catalog. */
public final class UiCycleSelector {

    private UiCycleSelector() {}

    public static <T> Option<T> step(List<T> choices, T selected, boolean forward) {
        requireNonNull(choices);
        requireNonNull(selected);
        int index = choices.indexOf(selected);
        if (index < 0 || choices.size() < 2) {
            return none();
        }
        int next = Math.floorMod(index + (forward ? 1 : -1), choices.size());
        return some(requireNonNull(choices.get(next)));
    }
}
