package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.gen.CubeGenerator;
import java.lang.reflect.Proxy;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/** Bats spawn on the server's thread, which may not read map data. */
class CubicSpawnsTest {
    private static CubeGenerator ground(int known) {
        return (CubeGenerator) Proxy.newProxyInstance(CubicSpawnsTest.class.getClassLoader(), new Class<?>[] {CubeGenerator.class}, (self, method, args) -> {
            if (method.getName().equals("surfaceYIfKnown")) return known;
            throw new AssertionError(method.getName() + " may read map data");
        });
    }

    @Test void batsSpawnUnderGroundThatIsKnown() {
        assertTrue(CubicSpawns.underKnownGround(ground(70), new BlockPos(3, 69, 5)));
        assertFalse(CubicSpawns.underKnownGround(ground(70), new BlockPos(3, 70, 5)));
        assertFalse(CubicSpawns.underKnownGround(ground(CubeGenerator.UNKNOWN_Y), new BlockPos(3, -500, 5)));
    }
}
