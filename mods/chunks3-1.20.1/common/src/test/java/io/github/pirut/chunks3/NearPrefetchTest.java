package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.chunks3.gen.PlayerMotion;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

/** {@link CubeGenerator#prepareAround}: called for each player with where they are and are heading, or not at all. */
class NearPrefetchTest {
    private static final UUID ALEX = new UUID(1, 2), SAM = new UUID(3, 4);

    /** The least a generator implements. */
    private static class Plain implements CubeGenerator {
        @Override public String id() { return "plain"; }
        @Override public LevelChunkSection generate(int cubeX, int cubeY, int cubeZ) { throw new UnsupportedOperationException(); }
        @Override public int surfaceY(int x, int z) { return 64; }
        @Override public void farColumn(int level, int columnX, int columnZ, FarColumn out) {}
        @Override public int seaLevel() { return 63; }
    }

    private static class Watching extends Plain {
        final List<PlayerMotion> calls = new ArrayList<>();
        final int every;
        Watching(int every) { this.every = every; }
        @Override public void prepareAround(PlayerMotion motion) { calls.add(motion); }
        @Override public int prepareAroundTicks() { return every; }
    }

    @Test void aGeneratorWithoutItIsNeverCalled() {
        Plain plain = new Plain();
        assertDoesNotThrow(() -> plain.prepareAround(new PlayerMotion(ALEX, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 8, 4)), "the default is a no-op");
        NearPrefetch prefetch = new NearPrefetch(plain);
        assertFalse(prefetch.enabled());
        for (int tick = 0; tick < 20; tick++) assertFalse(prefetch.due(tick));
        assertFalse(NearPrefetch.overrides(new Plain() {}), "a subclass that leaves it out is the same");
    }

    @Test void calledWithPositionVelocityLookAndReach() {
        Watching gen = new Watching(5);
        NearPrefetch prefetch = new NearPrefetch(gen);
        assertTrue(prefetch.enabled());
        assertTrue(prefetch.due(0) && prefetch.due(5) && prefetch.due(10));
        assertFalse(prefetch.due(1) || prefetch.due(4) || prefetch.due(6));

        prefetch.around(10, ALEX, 100.5, 70.0, -40.25, 0, 0, 1, 12, 8);
        PlayerMotion first = gen.calls.get(0);
        assertEquals(ALEX, first.player());
        assertArrayEquals(new int[]{6, 4, -3}, new int[]{first.cubeX(), first.cubeY(), first.cubeZ()});
        assertEquals(0, first.speed(), "at rest on the first call");
        assertEquals(1, first.lookZ());
        assertEquals(12, first.horizontalRadius());
        assertEquals(8, first.verticalRadius());

        // Five ticks later, falling and flying east: velocity is blocks per tick since the last call.
        prefetch.around(15, ALEX, 110.5, 60.0, -40.25, 1, -0.5, 0, 12, 8);
        PlayerMotion second = gen.calls.get(1);
        assertEquals(2.0, second.velocityX(), 1e-9);
        assertEquals(-2.0, second.velocityY(), 1e-9);
        assertEquals(0.0, second.velocityZ(), 1e-9);
        assertEquals(1, second.lookX());
        assertEquals(-0.5, second.lookY());
        assertArrayEquals(new int[]{6, 3, -3}, new int[]{second.cubeX(), second.cubeY(), second.cubeZ()});
        // 20 ticks on at that speed: 40 blocks east and down.
        assertArrayEquals(new int[]{(110 + 40) >> 4, (60 - 40) >> 4, -3}, second.cubeAhead(20));

        // Each player keeps their own history; one who left starts from rest when back.
        prefetch.around(15, SAM, 0, 0, 0, 0, 0, 1, 12, 8);
        assertEquals(SAM, gen.calls.get(2).player());
        prefetch.retain(Set.of(SAM));
        prefetch.around(20, ALEX, 200, 60, 0, 0, 0, 1, 12, 8);
        assertEquals(0, gen.calls.get(3).speed());
        prefetch.forget(SAM);
        prefetch.around(20, SAM, 50, 0, 0, 0, 0, 1, 12, 8);
        assertEquals(0, gen.calls.get(4).speed());
    }

    @Test void everyTickAtLeastAndFailuresSkipped() {
        NearPrefetch every = new NearPrefetch(new Watching(0));
        for (int tick = 0; tick < 5; tick++) assertTrue(every.due(tick), "an interval under 1 means every tick");
        Watching broken = new Watching(1) {
            @Override public void prepareAround(PlayerMotion motion) { throw new IllegalStateException("bug"); }
        };
        NearPrefetch prefetch = new NearPrefetch(broken);
        assertDoesNotThrow(() -> prefetch.around(0, ALEX, 0, 0, 0, 0, 0, 1, 2, 2));
        assertDoesNotThrow(() -> prefetch.around(1, ALEX, 0, 0, 0, 0, 0, 1, 2, 2));
    }
}
