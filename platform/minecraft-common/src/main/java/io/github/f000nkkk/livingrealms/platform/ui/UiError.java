package io.github.f000nkkk.livingrealms.platform.ui;

import io.github.f000nkkk.livingrealms.core.LivingRealmsCore;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

/** Expected UI failures are data, not Throwable instances. */
public enum UiError implements StructuredError {
    INVALID_SLIDER("invalid_slider", ErrorCategory.VALIDATION),
    INVALID_HUD_PREFERENCES("invalid_hud_preferences", ErrorCategory.VALIDATION),
    CONFIG_MISSING("config_missing", ErrorCategory.NOT_FOUND),
    CONFIG_INVALID("config_invalid", ErrorCategory.VALIDATION),
    CONFIG_TOO_LARGE("config_too_large", ErrorCategory.CAPACITY),
    CONFIG_READ_BUSY("config_read_busy", ErrorCategory.CAPACITY),
    CONFIG_READ_FAILED("config_read_failed", ErrorCategory.PERSISTENCE),
    CONFIG_WRITE_FAILED("config_write_failed", ErrorCategory.PERSISTENCE),
    CONFIG_ATOMIC_UNSUPPORTED("config_atomic_unsupported", ErrorCategory.UNSUPPORTED),
    PACKET_LENGTH("packet_length", ErrorCategory.VALIDATION),
    PACKET_VERSION("packet_version", ErrorCategory.UNSUPPORTED),
    PACKET_TAG("packet_tag", ErrorCategory.VALIDATION),
    PACKET_ID("packet_id", ErrorCategory.VALIDATION),
    PACKET_REVISION("packet_revision", ErrorCategory.VALIDATION),
    PACKET_BOUNDS("packet_bounds", ErrorCategory.VALIDATION),
    PACKET_FLAGS("packet_flags", ErrorCategory.VALIDATION),
    REQUEST_UNAVAILABLE("request_unavailable", ErrorCategory.VALIDATION),
    REQUEST_TRANSPORT("request_transport", ErrorCategory.UNAVAILABLE),
    REQUEST_TICKET("request_ticket", ErrorCategory.PERMISSION),
    REQUEST_STALE_CONTEXT("request_stale_context", ErrorCategory.CONFLICT),
    PACKET_CATALOG("packet_catalog", ErrorCategory.CAPACITY),
    INGRESS_CAPACITY("ingress_capacity", ErrorCategory.VALIDATION),
    INGRESS_MEMORY("ingress_memory", ErrorCategory.CAPACITY);

    private final ErrorDescriptor descriptor;

    UiError(String key, ErrorCategory category) {
        descriptor = new ErrorDescriptor(new ErrorCode(LivingRealmsCore.MOD_ID + ":ui/" + key),
                category, "error." + LivingRealmsCore.MOD_ID + ".ui." + key);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return descriptor;
    }
}
