package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyFrameMailboxTest {
    private static final long BYTES = SurveyFrameMailbox.PAYLOAD_BYTES;
    private static final int[] ONE = {1,2,3,0xff123456};

    private static SurveyFrameMailbox create(MemoryBudget budget) {
        return SurveyFrameMailbox.create(budget).ok().toOptional().orElseThrow();
    }

    private static SurveyFrameMailbox.Key key() {
        return new SurveyFrameMailbox.Key(new Object(),new Object(),new Object(),new Object());
    }

    @Test
    void boundedAdmissionIdentityAndOneTimeConsumption() {
        assertEquals(131072, BYTES);
        assertThrows(NullPointerException.class, () -> SurveyFrameMailbox.create(null));
        assertTrue(SurveyFrameMailbox.create(new MemoryBudget(BYTES-1)).isErr());
        var parent = new MemoryBudget(BYTES);
        var child = parent.child(BYTES);
        var k = new SurveyFrameMailbox.Key(new String("connection"),new String("world"),
                new String("survey"),new String("frame"));
        try (var box = create(child)) {
            assertEquals(BYTES, parent.reservedBytes());
            assertTrue(SurveyFrameMailbox.create(parent.child(BYTES)).isErr());
            assertFalse(box.consume(k,(data,count)->fail("no publication")));
            int[] source = ONE.clone();
            assertTrue(box.publish(k, source, 1));
            source[0] = 99;
            assertFalse(box.publish(k, source, -1));
            assertFalse(box.publish(k, source, SampleArchiveCodec.MAX_BLOCKS+1));
            assertFalse(box.publish(k, null, 1));
            assertFalse(box.publish(k, new int[3], 1));
            var changed = new SurveyFrameMailbox.Key[] {
                new SurveyFrameMailbox.Key(new String("connection"),k.world(),k.survey(),k.frame()),
                new SurveyFrameMailbox.Key(k.connection(),new String("world"),k.survey(),k.frame()),
                new SurveyFrameMailbox.Key(k.connection(),k.world(),new String("survey"),k.frame()),
                new SurveyFrameMailbox.Key(k.connection(),k.world(),k.survey(),new String("frame"))
            };
            for (var other:changed) {
                assertEquals(k,other);
                assertFalse(box.consume(other,(data,count)->fail("stale frame")));
            }
            var same = new SurveyFrameMailbox.Key(k.connection(),k.world(),k.survey(),k.frame());
            assertTrue(box.consume(same,(data,count)->{
                assertEquals(1,count);
                assertEquals(1,data[0]);
                assertEquals(0xff123456,data[3]);
            }));
            assertFalse(box.consume(k,(data,count)->fail("duplicate frame")));
            assertTrue(box.publish(k, new int[0],0));
            assertTrue(box.consume(k,(data,count)->assertEquals(0,count)));
        }
        assertEquals(0, child.reservedBytes());
        assertEquals(0, parent.reservedBytes());
    }

    @Test
    void latestPublicationAndInvalidationDoNotExposeOldFrame() {
        var budget = new MemoryBudget(BYTES);
        var a = key();
        var b = key();
        var box = create(budget);
        assertTrue(box.publish(a,ONE,1));
        int max = SampleArchiveCodec.MAX_BLOCKS;
        int[] source = new int[max * SurveyRenderInstances.INTS_PER_INSTANCE];
        source[source.length-1]=0xffabcdef;
        assertTrue(box.publish(b,source,max));
        assertFalse(box.consume(a,(data,count)->fail("replaced")));
        assertTrue(box.consume(b,(data,count)->{
            assertEquals(max,count);
            assertEquals(0xffabcdef,data[source.length-1]);
        }));
        assertTrue(box.publish(a,ONE,1));
        box.invalidate();
        assertFalse(box.consume(a,(data,count)->fail("invalidated")));
        box.close();
        box.close();
        assertEquals(0,budget.reservedBytes());
        assertFalse(box.publish(a,ONE,1));
        assertFalse(box.consume(a,(data,count)->fail("closed")));
    }

    @Test
    void producerMayReplacePendingWhileReaderBorrowsAndCloseDefersCharge() throws InterruptedException {
        var budget = new MemoryBudget(BYTES);
        var box = create(budget);
        var a = key();
        var b = key();
        var c = key();
        var entered = new CountDownLatch(1);
        var exit = new CountDownLatch(1);
        var failure = new AtomicReference<Throwable>();
        assertTrue(box.publish(a,ONE,1));
        var thread = new Thread(()->{
            try {
                assertTrue(box.consume(a,(data,count)->{
                    entered.countDown();
                    try {
                        assertTrue(exit.await(5,TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(interrupted);
                    }
                    assertEquals(1,count);
                    assertEquals(1,data[0]);
                    assertEquals(0xff123456,data[3]);
                }));
            } catch (Throwable problem) {
                failure.set(problem);
            }
        });
        thread.start();
        try {
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            assertTrue(box.publish(b,new int[]{20,0,0,0},1));
            assertTrue(box.publish(c,new int[]{30,0,0,0},1));
            assertFalse(box.consume(c,(data,count)->fail("reader occupied")));
            box.close();
            assertEquals(BYTES,budget.reservedBytes());
            assertFalse(box.consume(c,(data,count)->fail("closed")));
        } finally {
            exit.countDown();
            thread.join(6000);
        }
        assertFalse(thread.isAlive());
        assertNull(failure.get());
        assertEquals(0,budget.reservedBytes());
        box.close();
    }

    @Test
    void readerFailureReleasesBorrowAndOtherSlotRemainsAvailable() {
        var budget = new MemoryBudget(BYTES);
        try (var box = create(budget)) {
            var a=key();
            var b=key();
            assertTrue(box.publish(a,ONE,1));
            var problem=new IllegalStateException("reader failure");
            assertSame(problem,assertThrows(IllegalStateException.class,()->box.consume(a,(data,count)->{
                assertTrue(box.publish(b,new int[]{10,20,30,40},1));
                assertEquals(1,data[0]);
                throw problem;
            })));
            assertTrue(box.consume(b,(data,count)->assertEquals(10,data[0])));
            assertTrue(box.publish(a,ONE,1));
            assertTrue(box.consume(a,(data,count)->assertEquals(1,data[0])));
        }
        assertEquals(0,budget.reservedBytes());
    }

    @Test
    void authorizationRevocationBeforeAndAfterClaimDoesNotRead() {
        var budget = new MemoryBudget(BYTES);
        try (var box = create(budget)) {
            var k = key();
            assertTrue(box.publish(k,ONE,1));
            assertThrows(NullPointerException.class, () -> box.consume(k,null,(data,count)->{}));
            assertFalse(box.consume(k,()->false,(data,count)->fail("revoked before claim")));
            var checks = new AtomicInteger();
            assertFalse(box.consume(k,()->checks.getAndIncrement()==0,
                    (data,count)->fail("revoked after claim")));
            assertEquals(2,checks.get());
            assertFalse(box.consume(k,(data,count)->fail("revoked frame consumed")));
            assertTrue(box.publish(k,ONE,1));
            checks.set(0);
            assertTrue(box.consume(k,()->{checks.incrementAndGet();return true;},(data,count)->{
                assertEquals(1,count);
                assertEquals(1,data[0]);
            }));
            assertEquals(2,checks.get());
        }
        assertEquals(0,budget.reservedBytes());
    }

    @Test
    void keyAndCallbackContractsBeforePublicationMutation() {
        var k=key();
        assertThrows(NullPointerException.class,()->new SurveyFrameMailbox.Key(null,k.world(),k.survey(),k.frame()));
        assertThrows(NullPointerException.class,()->new SurveyFrameMailbox.Key(k.connection(),null,k.survey(),k.frame()));
        assertThrows(NullPointerException.class,()->new SurveyFrameMailbox.Key(k.connection(),k.world(),null,k.frame()));
        assertThrows(NullPointerException.class,()->new SurveyFrameMailbox.Key(k.connection(),k.world(),k.survey(),null));
        try(var box=create(new MemoryBudget(BYTES))) {
            assertTrue(box.publish(k,ONE,1));
            assertThrows(NullPointerException.class,()->box.publish(null,ONE,1));
            assertThrows(NullPointerException.class,()->box.consume(null,(data,count)->{}));
            assertThrows(NullPointerException.class,()->box.consume(k,null));
            assertTrue(box.consume(k,(data,count)->assertEquals(1,data[0])));
        }
    }
}
