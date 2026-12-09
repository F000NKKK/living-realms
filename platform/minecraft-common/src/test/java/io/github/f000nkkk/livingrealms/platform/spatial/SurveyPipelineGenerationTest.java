package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class SurveyPipelineGenerationTest {

    @Test
    void generationIdentityAndRetirementGatePreventOverlap() {
        var events = new ArrayList<String>();
        var owner = new SurveyPipelineGeneration<String>(events::add);
        var first = new String("generation");
        var second = new String("generation");
        var live = new AtomicReference<Object>(first);
        assertTrue(owner.poll(() -> fail("empty poll")));
        assertTrue(owner.prepare(null, () -> null, () -> fail("no generation"), () -> true).isNone());
        assertEquals(some("first"), owner.prepare(first, live::get, () -> some("first"), () -> true));
        assertEquals(some("first"), owner.prepare(first, live::get, () -> fail("duplicate compile"), () -> true));
        assertEquals(SurveyPipelineGeneration.State.READY, owner.state());
        assertFalse(owner.poll(() -> fail("ready poll")));
        live.set(second);
        assertTrue(owner.prepare(second, live::get, () -> fail("overlap"), () -> false).isNone());
        assertEquals(SurveyPipelineGeneration.State.RETIRING, owner.state());
        assertTrue(events.isEmpty());
        owner.retire();
        assertEquals(some("second"), owner.prepare(second, live::get, () -> some("second"), () -> true));
        assertEquals(List.of("first"), events);
        owner.retire();
        assertTrue(owner.poll(() -> true));
        assertEquals(List.of("first","second"), events);
        assertEquals(SurveyPipelineGeneration.State.EMPTY, owner.state());
    }

    @Test
    void rejectedAndStaleCompilationNeverPublish() {
        var events = new ArrayList<String>();
        var owner = new SurveyPipelineGeneration<String>(events::add);
        var a = new Object();
        var b = new Object();
        var live = new AtomicReference<>(a);
        assertTrue(owner.prepare(b, live::get, () -> fail("stale request"), () -> true).isNone());
        assertTrue(owner.prepare(a, live::get, () -> none(), () -> true).isNone());
        assertEquals(SurveyPipelineGeneration.State.REJECTED, owner.state());
        assertTrue(owner.prepare(a, live::get, () -> fail("repeat rejection"), () -> true).isNone());
        assertFalse(owner.poll(() -> fail("rejected poll")));
        owner.retire();
        assertEquals(SurveyPipelineGeneration.State.EMPTY, owner.state());
        assertTrue(owner.prepare(a, live::get, () -> {
            live.set(b);
            return some("stale");
        }, () -> true).isNone());
        assertEquals(SurveyPipelineGeneration.State.RETIRING, owner.state());
        assertTrue(owner.prepare(b, live::get, () -> fail("still owned"), () -> false).isNone());
        assertEquals(some("fresh"), owner.prepare(b, live::get, () -> some("fresh"), () -> true));
        live.set(null);
        assertTrue(owner.prepare(null, live::get, () -> fail("reload"), () -> true).isNone());
        assertEquals(List.of("stale","fresh"), events);
        owner.retire();
    }

    @Test
    void sameRequestedGenerationBecomesStaleBeforeAdmission() {
        var released = new ArrayList<String>();
        var owner = new SurveyPipelineGeneration<String>(released::add);
        var token = new Object();
        var replacement = new Object();
        var live = new AtomicReference<>(token);
        assertEquals(some("old"), owner.prepare(token, live::get, () -> some("old"), () -> true));
        live.set(replacement);
        assertTrue(owner.prepare(token, live::get, () -> fail("stale compile"),
                () -> false).isNone());
        assertEquals(SurveyPipelineGeneration.State.RETIRING, owner.state());
        assertTrue(released.isEmpty());
        assertTrue(owner.prepare(token, live::get, () -> fail("stale compile"),
                () -> true).isNone());
        assertEquals(List.of("old"), released);
        assertEquals(SurveyPipelineGeneration.State.EMPTY, owner.state());
    }

    @Test
    void foreignFailuresQuarantineAndDoNotRetry() {
        for (String phase : List.of("compile","poll","release")) {
            var owner = new SurveyPipelineGeneration<String>(value -> {
                if (phase.equals("release")) throw new IllegalStateException(phase);
                fail("unexpected release");
            });
            var generation = new Object();
            assertEquals(phase, assertThrows(IllegalStateException.class, () -> {
                owner.prepare(generation, () -> generation, () -> {
                    if (phase.equals("compile")) throw new IllegalStateException(phase);
                    return some("pipeline");
                }, () -> true);
                owner.retire();
                owner.poll(() -> {
                    if (phase.equals("poll")) throw new IllegalStateException(phase);
                    return true;
                });
            }).getMessage());
            assertEquals(SurveyPipelineGeneration.State.QUARANTINED, owner.state());
            assertTrue(owner.prepare(new Object(), Object::new, () -> fail("retry"), () -> true).isNone());
            owner.retire();
            assertFalse(owner.poll(() -> fail("uncertain poll")));
        }
    }

    @Test
    void nullAndWrongThreadContracts() throws InterruptedException {
        assertThrows(NullPointerException.class, () -> new SurveyPipelineGeneration<String>(null));
        var owner = new SurveyPipelineGeneration<String>(value -> {});
        var token = new Object();
        assertThrows(NullPointerException.class, () -> owner.prepare(token,null,()->none(),()->true));
        assertThrows(NullPointerException.class, () -> owner.prepare(token,()->token,null,()->true));
        assertThrows(NullPointerException.class, () -> owner.prepare(token,()->token,()->none(),null));
        assertThrows(NullPointerException.class, () -> owner.poll(null));
        var failure = new AtomicReference<Throwable>();
        var thread = new Thread(() -> {
            try {
                assertThrows(IllegalStateException.class, owner::state);
                assertThrows(IllegalStateException.class, owner::retire);
                assertThrows(IllegalStateException.class, () -> owner.poll(() -> true));
                assertThrows(IllegalStateException.class, () -> owner.prepare(token,()->token,()->none(),()->true));
            } catch (Throwable problem) {
                failure.set(problem);
            }
        });
        thread.start();
        thread.join();
        assertNull(failure.get());
        assertThrows(NullPointerException.class, () -> owner.prepare(token,()->token,()->null,()->true));
        assertEquals(SurveyPipelineGeneration.State.QUARANTINED, owner.state());
    }
}
