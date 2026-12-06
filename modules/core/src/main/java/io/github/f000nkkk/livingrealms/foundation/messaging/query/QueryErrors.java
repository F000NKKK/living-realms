package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

public final class QueryErrors {

    private static final String DOMAIN = "query";
    private static final String CODE_ROOT = LivingRealmsCore.MOD_ID + ":" + DOMAIN + "/";
    private static final String MESSAGE_ROOT = "error." + LivingRealmsCore.MOD_ID + "." + DOMAIN + ".";

    public static final ErrorDescriptor INVALID_LIMIT = descriptor("invalid_limit", ErrorCategory.VALIDATION);
    public static final ErrorDescriptor CURSOR_MISMATCH = descriptor("cursor_mismatch", ErrorCategory.CONFLICT);
    public static final ErrorDescriptor SNAPSHOT_TOO_OLD = descriptor("snapshot_too_old", ErrorCategory.CONFLICT);

    private QueryErrors() {
    }

    private static ErrorDescriptor descriptor(String key, ErrorCategory category) {
        return new ErrorDescriptor(new ErrorCode(CODE_ROOT + key), category, MESSAGE_ROOT + key);
    }
}
