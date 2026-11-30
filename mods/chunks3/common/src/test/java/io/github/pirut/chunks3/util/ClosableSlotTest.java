package io.github.pirut.chunks3.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/** One far-structures lifecycle a world: one made however many ask at once, closed once, and none made after. */
class ClosableSlotTest {
    private static final class Thing implements AutoCloseable {
        static final AtomicInteger OPEN = new AtomicInteger();
        Thing() { OPEN.incrementAndGet(); }
        @Override public void close() { OPEN.decrementAndGet(); }
    }

    @Test void manyAskingAtOnceGetOne() throws Exception {
        ClosableSlot<Thing> slot = new ClosableSlot<>();
        CountDownLatch start = new CountDownLatch(1);
        Thing[] got = new Thing[16];
        Thread[] askers = new Thread[got.length];
        for (int i = 0; i < askers.length; i++) {
            int at = i;
            askers[i] = new Thread(() -> {
                try { start.await(); } catch (InterruptedException e) { return; }
                got[at] = slot.get(Thing::new);
            });
            askers[i].start();
        }
        start.countDown();
        for (Thread asker : askers) asker.join();
        for (Thing thing : got) assertTrue(thing == got[0]);
        assertEquals(1, slot.made());
        slot.close();
    }

    @Test void nothingIsMadeAfterClose() throws Exception {
        int openBefore = Thing.OPEN.get();
        ClosableSlot<Thing> slot = new ClosableSlot<>();
        slot.get(Thing::new);
        CountDownLatch start = new CountDownLatch(1);
        Thread[] askers = new Thread[16];
        for (int i = 0; i < askers.length; i++) {
            askers[i] = new Thread(() -> {
                try { start.await(); } catch (InterruptedException e) { return; }
                for (int n = 0; n < 1000; n++) slot.get(Thing::new);
            });
            askers[i].start();
        }
        start.countDown();
        slot.close();
        for (Thread asker : askers) asker.join();
        assertEquals(1, slot.made(), "closing while others ask never lets a second one be made");
        assertNull(slot.get(Thing::new));
        assertNull(slot.peek());
        assertEquals(openBefore, Thing.OPEN.get(), "the one made was closed");
        slot.close(); // closing again does nothing
    }
}
