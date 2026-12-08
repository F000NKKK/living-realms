package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Bounded, versioned survey page body. No Minecraft or loader dependencies.
 * The surrounding delivery must bind the survey identity to authenticated
 * source/destination revisions, dimension and geometry before client use.
 */
public final class SurveyPageCodec {

    public enum Error { LENGTH, VERSION, RANGE, CATEGORY }

    public record Page(UUID surveyId, int total, int start, List<Observation> observations) {
        public Page {
            requireNonNull(surveyId);
            observations = List.copyOf(observations);
        }

        public static Page from(SampleCaptureService.CompletedPage completed) {
            return new Page(completed.surveyId(), completed.survey().survey().total(),
                    completed.start(), completed.observations());
        }
    }

    private static final int VERSION = 1;
    private static final int MATCHING = 0;
    private static final int PLACEMENT = 1;
    private static final int CLEARANCE_CONFLICT = 2;
    private static final int OTHER_MISMATCH = 3;
    private static final int UNAVAILABLE = 4;
    private static final Observation[] CATEGORIES = {
        Observation.MATCHING, Observation.PLACEMENT, Observation.CLEARANCE_CONFLICT,
        Observation.OTHER_MISMATCH, Observation.UNAVAILABLE
    };
    public static final int HEADER_BYTES = Byte.BYTES + 2 * Long.BYTES + 2 * Integer.BYTES + Short.BYTES;
    public static final int MAX_BYTES = HEADER_BYTES + SampleCaptureService.SURVEY_PAGE_LIMIT;

    private SurveyPageCodec() {}

    public static Result<byte[], Error> encode(Page page) {
        requireNonNull(page);
        int count = page.observations().size();
        if (!validRange(page.total(), page.start(), count)) {
            return err(Error.RANGE);
        }
        var buffer = ByteBuffer.allocate(HEADER_BYTES + count);
        buffer.put((byte) VERSION).putLong(page.surveyId().getMostSignificantBits())
                .putLong(page.surveyId().getLeastSignificantBits()).putInt(page.total())
                .putInt(page.start()).putShort((short) count);
        for (var observation : page.observations()) {
            buffer.put((byte) switch (observation) {
                case MATCHING -> MATCHING;
                case PLACEMENT -> PLACEMENT;
                case CLEARANCE_CONFLICT -> CLEARANCE_CONFLICT;
                case OTHER_MISMATCH -> OTHER_MISMATCH;
                case UNAVAILABLE -> UNAVAILABLE;
            });
        }
        return ok(buffer.array());
    }

    public static Result<Page, Error> decode(byte[] bytes) {
        if (bytes == null || bytes.length <= HEADER_BYTES || bytes.length > MAX_BYTES) {
            return err(Error.LENGTH);
        }
        var buffer = ByteBuffer.wrap(bytes);
        if (Byte.toUnsignedInt(buffer.get()) != VERSION) {
            return err(Error.VERSION);
        }
        var surveyId = new UUID(buffer.getLong(), buffer.getLong());
        int total = buffer.getInt();
        int start = buffer.getInt();
        int count = Short.toUnsignedInt(buffer.getShort());
        if (buffer.remaining() != count) {
            return err(Error.LENGTH);
        }
        if (!validRange(total, start, count)) {
            return err(Error.RANGE);
        }
        var observations = new ArrayList<Observation>(count);
        for (int i = 0; i < count; i++) {
            int tag = Byte.toUnsignedInt(buffer.get());
            if (tag >= CATEGORIES.length) {
                return err(Error.CATEGORY);
            }
            observations.add(CATEGORIES[tag]);
        }
        return ok(new Page(surveyId, total, start, observations));
    }

    private static boolean validRange(int total, int start, int count) {
        return total > 0 && total <= SampleArchiveCodec.MAX_BLOCKS
                && start >= 0 && start < total
                && count > 0 && count <= SampleCaptureService.SURVEY_PAGE_LIMIT
                && count <= total - start;
    }
}
