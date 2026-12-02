package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Generation is admitted right before it starts, not only on the way in: a stop asked for while a cube's save is read
 * (or before a sync worker starts) means the generator is never entered (S2). This checks the ordering produce() and
 * pregenerate() use; the engine has no server harness to run them themselves.
 */
class AdmissionTest {
    @Test void aStopDuringTheSaveReadKeepsTheGeneratorOut() {
        AtomicBoolean running = new AtomicBoolean(true);
        List<String> log = new ArrayList<>();
        // As produce: admitted on the way in, the save read (the stop is asked for meanwhile), then generation.
        if (ServerCubeWorld.admitted(running::get)) log.add("requested");
        log.add("read save"); running.set(false);
        if (ServerCubeWorld.admitted(running::get)) log.add("generate");
        assertEquals(List.of("requested", "read save"), log);
    }
}
