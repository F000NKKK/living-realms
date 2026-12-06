package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

public interface RegistryView<T> {

    Revision revision();

    Option<T> find(NamespacedId id);

    List<RegistryEntry<T>> entries();
}
