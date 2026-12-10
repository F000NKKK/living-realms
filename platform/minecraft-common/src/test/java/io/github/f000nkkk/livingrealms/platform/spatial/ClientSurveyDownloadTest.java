package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleRepeat.Axis;
import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan.Observation;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class ClientSurveyDownloadTest {

    private static final UUID SUB = new UUID(0, 1);
    private static final UUID SRC = new UUID(0, 2);
    private static final UUID DST = new UUID(0, 3);
    private static final UUID SURVEY = new UUID(0, 4);
    private static final Revision REV = new Revision(1);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final int PAGE = SampleCaptureService.SURVEY_PAGE_LIMIT;

    private static ClientSurveyDownload.Context context() {
        return new ClientSurveyDownload.Context(new Object(), new Object(), SUB,
                new RealmZoneTargets.Target(SRC, WORLD, REV));
    }

    private static Cuboid bounds(int total) {
        return new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(total - 1, 0, 0));
    }

    private static SurveyPageDelivery.Scope scope(int total) {
        return new SurveyPageDelivery.Scope(SUB, WORLD, SRC, REV, DST, REV, bounds(total), Axis.X);
    }

    private static SurveyPageDelivery delivery(SurveyPageDelivery.Scope scope, UUID survey,
            int total, int start, List<Observation> observations) {
        return new SurveyPageDelivery(scope, new SurveyPageCodec.Page(survey, total, start, observations));
    }

    private static SurveyPageDelivery first(int total) {
        return delivery(scope(total), SURVEY, total, 0,
                Collections.nCopies(Math.min(total, PAGE), Observation.PLACEMENT));
    }

    @Test
    void rejectsOffThreadReadAndTransportCallbacksWithoutLosingAnOutstandingPage() {
        var current = some(context());
        var budget = new MemoryBudget(64);
        try (var download = new ClientSurveyDownload(budget)) {
            assertTrue(download.synchronize(current));
            assertFalse(download.synchronize(current));
            assertTrue(download.nextRequest().isSome());
            CompletableFuture.runAsync(() -> {
                assertThrows(IllegalStateException.class, download::state);
                assertThrows(IllegalStateException.class, download::status);
                assertThrows(IllegalStateException.class, download::progress);
                assertThrows(IllegalStateException.class, download::nextRequest);
                assertThrows(IllegalStateException.class, () -> download.observationAt(0));
                assertThrows(IllegalStateException.class, download::transportFailed);
                assertThrows(IllegalStateException.class, () -> download.synchronize(current));
            }).join();
            assertEquals(ClientSurveyDownload.State.WAITING, download.state());
            assertTrue(download.accept(current, first(1)));
            assertEquals(some(Observation.PLACEMENT), download.observationAt(0));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void completeMapUsesOneSequentialRequestAndNeverRestartsAutomatically() {
        int total = PAGE + 3;
        var current = some(context());
        var budget = new MemoryBudget(14L * total);
        try (var download = new ClientSurveyDownload(budget)) {
            assertEquals(ClientSurveyDownload.State.IDLE, download.state());
            assertEquals(new ClientSurveyDownload.Status(ClientSurveyDownload.State.IDLE, none()), download.status());
            assertTrue(download.nextRequest().isNone());
            assertFalse(download.accept(current, first(total)));
            assertEquals(ClientSurveyDownload.State.READY, download.state());
            assertEquals(some(new SurveyPageRequest(SUB, none(), 0)), download.nextRequest());
            assertTrue(download.nextRequest().isNone());
            assertTrue(download.accept(current, first(total)));
            assertEquals(total, budget.reservedBytes());
            assertEquals(some(new ClientSurveySession.Progress(total, PAGE)), download.progress());
            assertEquals(new ClientSurveyDownload.Status(ClientSurveyDownload.State.READY, download.progress()), download.status());
            assertEquals(some(Observation.PLACEMENT), download.observationAt(PAGE - 1));
            assertTrue(download.observationAt(PAGE).isNone());
            assertEquals(some(new SurveyPageRequest(SUB, some(SURVEY), PAGE)), download.nextRequest());
            assertTrue(download.accept(current, delivery(scope(total), SURVEY, total, PAGE,
                    List.of(Observation.MATCHING, Observation.UNAVAILABLE, Observation.CLEARANCE_CONFLICT))));
            assertEquals(ClientSurveyDownload.State.COMPLETE, download.state());
            assertEquals(new ClientSurveyDownload.Status(ClientSurveyDownload.State.COMPLETE, download.progress()), download.status());
            assertEquals(some(new ClientSurveySession.Progress(total, total)), download.progress());
            assertEquals(some(Observation.UNAVAILABLE), download.observationAt(PAGE + 1));
            assertTrue(download.nextRequest().isNone());
            download.transportFailed();
            download.synchronize(current);
            assertEquals(ClientSurveyDownload.State.COMPLETE, download.state());
            assertFalse(download.accept(current, first(total)));
            var projection = new SurveyNativeProjection<Integer>((x, y, z, color) -> x);
            download.prepareRender(current, projection, bounds(total));
            assertEquals(SurveyProjection.MARKER_LIMIT, projection.size());
            download.prepareRender(none(), projection, bounds(total));
            assertEquals(0, projection.size());
            assertEquals(0, budget.reservedBytes());
            assertEquals(ClientSurveyDownload.State.IDLE, download.state());
        }
    }

    @Test
    void invalidFirstPageCannotReserveMemory() {
        var current = some(context());
        var s = scope(3);
        var wrongSession = new SurveyPageDelivery.Scope(DST, WORLD, SRC, REV, DST, REV, s.bounds(), Axis.X);
        var wrongDimension = new SurveyPageDelivery.Scope(SUB, new NamespacedId("test", "other"), SRC, REV,
                DST, REV, s.bounds(), Axis.X);
        var wrongSource = new SurveyPageDelivery.Scope(SUB, WORLD, DST, REV, DST, REV, s.bounds(), Axis.X);
        var wrongRevision = new SurveyPageDelivery.Scope(SUB, WORLD, SRC, new Revision(2), DST, REV, s.bounds(), Axis.X);
        var values = List.of(Observation.PLACEMENT);
        var budget = new MemoryBudget(100);
        try (var download = new ClientSurveyDownload(budget)) {
            for (var page : List.of(
                    delivery(wrongSession, SURVEY, 3, 0, values),
                    delivery(wrongDimension, SURVEY, 3, 0, values),
                    delivery(wrongSource, SURVEY, 3, 0, values),
                    delivery(wrongRevision, SURVEY, 3, 0, values),
                    delivery(s, SURVEY, 3, 1, values),
                    delivery(s, SURVEY, 3, 0, List.of()),
                    delivery(s, SURVEY, 2, 0, values),
                    delivery(s, SURVEY, 4, 0, values))) {
                download.restart(current.toOptional().orElseThrow());
                assertTrue(download.nextRequest().isSome());
                assertFalse(download.accept(current, page));
                assertEquals(ClientSurveyDownload.State.FAILED, download.state());
                assertTrue(download.progress().isNone());
                assertEquals(0, budget.reservedBytes());
                download.synchronize(current);
                assertTrue(download.nextRequest().isNone());
            }
        }
    }

    @Test
    void changedSurveyOrGeometryRetiresPartialDataAndTimeoutIsTerminal() {
        int total = PAGE + 1;
        var current = some(context());
        var budget = new MemoryBudget(total);
        try (var download = new ClientSurveyDownload(budget)) {
            for (var next : List.of(
                    delivery(scope(total), DST, total, PAGE, List.of(Observation.MATCHING)),
                    delivery(new SurveyPageDelivery.Scope(SUB, WORLD, SRC, REV, DST, new Revision(2),
                            bounds(total), Axis.X), SURVEY, total, PAGE, List.of(Observation.MATCHING)))) {
                download.restart(current.toOptional().orElseThrow());
                assertTrue(download.nextRequest().isSome());
                assertTrue(download.accept(current, first(total)));
                assertTrue(download.nextRequest().isSome());
                assertFalse(download.accept(current, next));
                assertEquals(ClientSurveyDownload.State.FAILED, download.state());
                assertEquals(0, budget.reservedBytes());
            }
            download.restart(current.toOptional().orElseThrow());
            assertTrue(download.nextRequest().isSome());
            assertTrue(download.accept(current, first(total)));
            assertTrue(download.nextRequest().isSome());
            download.transportFailed();
            assertEquals(ClientSurveyDownload.State.FAILED, download.state());
            assertEquals(0, budget.reservedBytes());
            assertFalse(download.accept(current, first(total)));
            assertTrue(download.nextRequest().isNone());
            download.restart(current.toOptional().orElseThrow());
            assertTrue(download.nextRequest().isSome());
            assertTrue(download.accept(current, first(total)));
            assertTrue(download.nextRequest().isSome());
            assertFalse(download.accept(some(context()), first(total)));
            assertEquals(ClientSurveyDownload.State.READY, download.state());
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void memoryRefusalAndContextIdentityAndOwnerContract() throws InterruptedException {
        var current = context();
        var budget = new MemoryBudget(1);
        assertThrows(NullPointerException.class, () -> new ClientSurveyDownload(null));
        assertThrows(NullPointerException.class, () -> new ClientSurveyDownload.Context(null, current.world(), SUB, current.source()));
        assertThrows(NullPointerException.class, () -> new ClientSurveyDownload.Context(current.connection(), null, SUB, current.source()));
        assertThrows(NullPointerException.class, () -> new ClientSurveyDownload.Context(current.connection(), current.world(), null, current.source()));
        assertThrows(NullPointerException.class, () -> new ClientSurveyDownload.Context(current.connection(), current.world(), SUB, null));
        try (var download = new ClientSurveyDownload(budget)) {
            assertThrows(NullPointerException.class, () -> download.synchronize(null));
            assertThrows(NullPointerException.class, () -> download.restart(null));
            assertThrows(NullPointerException.class, () -> download.accept(some(current), null));
            assertThrows(NullPointerException.class, () -> download.prepareRender(some(current), null, bounds(1)));
            assertThrows(NullPointerException.class, () -> download.prepareRender(some(current),
                    new SurveyNativeProjection<Integer>((x, y, z, color) -> x), null));
            download.synchronize(some(current));
            assertTrue(download.nextRequest().isSome());
            assertFalse(download.accept(some(current), first(2)));
            assertEquals(ClientSurveyDownload.State.FAILED, download.state());
            assertEquals(0, budget.reservedBytes());
            for (var changed : List.of(
                    new ClientSurveyDownload.Context(new Object(), current.world(), SUB, current.source()),
                    new ClientSurveyDownload.Context(current.connection(), new Object(), SUB, current.source()),
                    new ClientSurveyDownload.Context(current.connection(), current.world(), DST, current.source()),
                    new ClientSurveyDownload.Context(current.connection(), current.world(), SUB,
                            new RealmZoneTargets.Target(SRC, WORLD, new Revision(2))))) {
                download.restart(current);
                assertTrue(download.nextRequest().isSome());
                assertTrue(download.accept(some(current), first(1)));
                download.synchronize(some(changed));
                assertEquals(ClientSurveyDownload.State.READY, download.state());
                assertEquals(0, budget.reservedBytes());
            }
            download.restart(current);
            assertTrue(download.nextRequest().isSome());
            assertTrue(download.accept(some(current), first(1)));
            var failure = new AtomicReference<Throwable>();
            var thread = new Thread(() -> {
                try {
                    download.clear();
                } catch (Throwable error) {
                    failure.set(error);
                }
            });
            thread.start();
            thread.join();
            assertInstanceOf(IllegalStateException.class, failure.get());
            assertEquals(1, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
