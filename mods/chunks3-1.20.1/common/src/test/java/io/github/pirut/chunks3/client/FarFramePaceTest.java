package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class FarFramePaceTest {
    private static final long MS = 1_000_000L;

    @Test void oneSlowFrameHardlyMovesIt() {
        FarFramePace pace = new FarFramePace();
        for (int i = 0; i < 100; i++) pace.frame(16 * MS);
        pace.frame(1000 * MS);
        assertTrue(pace.smoothed() < 17 * MS, "after one hitch " + pace.smoothed());
        // The old deadline, an eighth of the last frame, would have been 125 ms.
        assertTrue(Math.max(3 * MS, pace.smoothed() / 8) <= 3 * MS);
    }

    @Test void twoSlowFramesAreCappedAndOnlyNudgeIt() {
        FarFramePace pace = new FarFramePace();
        for (int i = 0; i < 100; i++) pace.frame(16 * MS);
        pace.frame(900 * MS);
        pace.frame(900 * MS);
        assertTrue(pace.smoothed() < 16 * MS + (FarFramePace.MOST - 16 * MS) / FarFramePace.SMOOTHING + MS, "" + pace.smoothed());
    }

    @Test void aFrameRateThatStaysLowIsFollowed() {
        FarFramePace pace = new FarFramePace();
        for (int i = 0; i < 60; i++) pace.frame(100 * MS);
        assertTrue(Math.abs(pace.smoothed() - 100 * MS) < 2 * MS, "" + pace.smoothed());
        for (int i = 0; i < 120; i++) pace.frame(8 * MS);
        assertTrue(Math.abs(pace.smoothed() - 8 * MS) < MS, "" + pace.smoothed());
    }

    @Test void theMeshQueueGrowsAStepATickAndFallsAtOnce() {
        int cap = 128;
        cap = FarFramePace.meshCap(cap, 2048);
        assertEquals(128 + FarFramePace.MESH_GROWTH, cap);
        for (int i = 0; i < 100; i++) cap = FarFramePace.meshCap(cap, 2048);
        assertEquals(2048, cap);
        assertEquals(128, FarFramePace.meshCap(cap, 128));
    }

    @Test void uploadBytesScaleWithTheFrameTime() {
        long per60 = 2048 * 1024L;
        assertEquals(per60, FarFramePace.uploadBytes(per60, FarFramePace.FRAME_60));
        // At 20 frames a second, three times as much a frame: the same bytes a second as at 60.
        long at20 = FarFramePace.uploadBytes(per60, 50 * MS);
        assertEquals(3.0, at20 / (double) per60, 0.01);
        // At 240, a quarter; never under a sixteenth.
        assertEquals(0.25, FarFramePace.uploadBytes(per60, 4_166_667L) / (double) per60, 0.01);
        assertEquals(per60 / 16, FarFramePace.uploadBytes(per60, 100_000L));
    }

    @Test void aHitchDoesNotRaiseTheUploadBytes() {
        FarFramePace pace = new FarFramePace();
        for (int i = 0; i < 100; i++) pace.frame(FarFramePace.FRAME_60);
        pace.frame(1000 * MS);
        long per60 = 2048 * 1024L;
        assertTrue(FarFramePace.uploadBytes(per60, pace.smoothed()) < per60 * 11 / 10);
    }
}
