package io.github.f000nkkk.livingrealms.foundation.registry;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

public final class RegistryErrors {

    private static final String DOMAIN = "registry";
    private static final String CODE_ROOT = LivingRealmsCore.MOD_ID + ":" + DOMAIN + "/";
    private static final String MESSAGE_ROOT = "error." + LivingRealmsCore.MOD_ID + "." + DOMAIN + ".";

    public static final ErrorDescriptor DUPLICATE_ENTRY = descriptor("duplicate_entry", ErrorCategory.CONFLICT);
    public static final ErrorDescriptor REVISION_CONFLICT = descriptor("revision_conflict", ErrorCategory.CONFLICT);
    public static final ErrorDescriptor REVISION_EXHAUSTED = descriptor("revision_exhausted", ErrorCategory.CAPACITY);

    private RegistryErrors() {
    }

    private static ErrorDescriptor descriptor(String key, ErrorCategory category) {
        return new ErrorDescriptor(new ErrorCode(CODE_ROOT + key), category, MESSAGE_ROOT + key);
    }
}
