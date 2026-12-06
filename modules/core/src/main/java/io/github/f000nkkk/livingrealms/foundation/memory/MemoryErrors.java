package io.github.f000nkkk.livingrealms.foundation.memory;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

public final class MemoryErrors {

    private static final String DOMAIN = "memory";
    private static final String CODE_ROOT = LivingRealmsCore.MOD_ID + ":" + DOMAIN + "/";
    private static final String MESSAGE_ROOT = "error." + LivingRealmsCore.MOD_ID + "." + DOMAIN + ".";

    public static final ErrorDescriptor INVALID_SIZE = descriptor("invalid_size", ErrorCategory.VALIDATION);
    public static final ErrorDescriptor BUDGET_EXCEEDED = descriptor("budget_exceeded", ErrorCategory.CAPACITY);

    public static final ErrorDescriptor INVALID_SCRATCH_REQUEST =
            descriptor("invalid_scratch_request", ErrorCategory.VALIDATION);
    public static final ErrorDescriptor SCRATCH_CAPACITY_EXCEEDED =
            descriptor("scratch_capacity_exceeded", ErrorCategory.CAPACITY);

    private MemoryErrors() {
    }

    private static ErrorDescriptor descriptor(String key, ErrorCategory category) {
        return new ErrorDescriptor(new ErrorCode(CODE_ROOT + key), category, MESSAGE_ROOT + key);
    }
}
