package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

class CubeDecoratorsTest {
    @Test
    void runsDecoratorsSkipsFailuresAndPassesPendingOn() {
        AtomicInteger calls = new AtomicInteger();
        int[] seen = new int[4];
        boolean[] pending = {false};
        CubeDecorators.register((level, x, y, z, section, blockEntities, ground) -> {
            calls.incrementAndGet();
            seen[0] = x; seen[1] = y; seen[2] = z; seen[3] = ground.surfaceY(x, z);
            blockEntities.add(new CompoundTag());
        });
        CubeDecorators.register((level, x, y, z, section, blockEntities, ground) -> {
            throw new IllegalStateException("a broken decorator");
        });
        CubeDecorators.register((level, x, y, z, section, blockEntities, ground) -> {
            if (pending[0]) throw CubePending.until(new CompletableFuture<>());
        });
        assertTrue(CubeDecorators.any());
        List<CompoundTag> blockEntities = new ArrayList<>();
        CubeDecorators.apply(null, 1, 2, 3, null, blockEntities, (x, z) -> 64);
        assertEquals(1, calls.get());
        assertArrayEquals(new int[]{1, 2, 3, 64}, seen);
        assertEquals(1, blockEntities.size());
        pending[0] = true;
        assertThrows(CubePending.class, () -> CubeDecorators.apply(null, 0, 0, 0, null, new ArrayList<>(), (x, z) -> 0));
    }
}
