package io.github.f000nkkk.livingrealms.foundation.identity;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

/** Stable identity error catalog. Published identifiers require migration before renaming. */
public final class IdentityErrors {

    private static final String DOMAIN = "identity";
    private static final String CODE_ROOT = LivingRealmsCore.MOD_ID + ":" + DOMAIN + "/";
    private static final String MESSAGE_ROOT = "error." + LivingRealmsCore.MOD_ID + "." + DOMAIN + ".";

    public static final ErrorDescriptor INVALID_NAMESPACED_ID = descriptor("invalid_id", ErrorCategory.VALIDATION);
    public static final ErrorDescriptor INVALID_REVISION = descriptor("invalid_revision", ErrorCategory.VALIDATION);
    public static final ErrorDescriptor REVISION_EXHAUSTED = descriptor("revision_exhausted", ErrorCategory.CAPACITY);

    private IdentityErrors() {
    }

    private static ErrorDescriptor descriptor(String key, ErrorCategory category) {
        return new ErrorDescriptor(new ErrorCode(CODE_ROOT + key), category, MESSAGE_ROOT + key);
    }
}
