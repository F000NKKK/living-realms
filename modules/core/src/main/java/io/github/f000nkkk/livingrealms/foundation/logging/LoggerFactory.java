package io.github.f000nkkk.livingrealms.foundation.logging;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

/** Injectable category-scoped logger factory. */
@FunctionalInterface
public interface LoggerFactory {

    Logger get(NamespacedId category);
}
