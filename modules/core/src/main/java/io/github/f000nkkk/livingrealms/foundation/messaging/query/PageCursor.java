package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Internal cursor reference. External tokens require a trusted server-side resolution mechanism. */
public record PageCursor(UUID token, CursorBinding binding) {

    public PageCursor {
        requireNonNull(token);
        requireNonNull(binding);
    }

    public Result<Unit, CursorMismatch> validate(CursorBinding expected) {
        requireNonNull(expected);
        return binding.equals(expected) ? ok() : err(new CursorMismatch());
    }
}
