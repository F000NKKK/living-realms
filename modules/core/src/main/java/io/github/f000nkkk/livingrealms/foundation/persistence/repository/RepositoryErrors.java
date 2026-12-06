package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

public final class RepositoryErrors {

    private static final String DOMAIN = "repository";
    private static final String CODE_ROOT = LivingRealmsCore.MOD_ID + ":" + DOMAIN + "/";
    private static final String MESSAGE_ROOT = "error." + LivingRealmsCore.MOD_ID + "." + DOMAIN + ".";

    public static final ErrorDescriptor DUPLICATE = descriptor("duplicate", ErrorCategory.CONFLICT);
    public static final ErrorDescriptor NOT_FOUND = descriptor("not_found", ErrorCategory.NOT_FOUND);
    public static final ErrorDescriptor REVISION_CONFLICT = descriptor("revision_conflict", ErrorCategory.CONFLICT);
    public static final ErrorDescriptor REVISION_EXHAUSTED = descriptor("revision_exhausted", ErrorCategory.CAPACITY);

    private RepositoryErrors() {
    }

    private static ErrorDescriptor descriptor(String key, ErrorCategory category) {
        return new ErrorDescriptor(new ErrorCode(CODE_ROOT + key), category, MESSAGE_ROOT + key);
    }
}
