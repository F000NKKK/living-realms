package io.github.f000nkkk.livingrealms.platform.logging;


import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.logging.Logger;
import io.github.f000nkkk.livingrealms.foundation.logging.LoggerFactory;

import static java.util.Objects.requireNonNull;

public final class Slf4jLoggerFactory implements LoggerFactory {

    @Override
    public Logger get(NamespacedId category) {
        requireNonNull(category);
        return new Slf4jLogger(org.slf4j.LoggerFactory.getLogger(category.toString()));
    }
}
