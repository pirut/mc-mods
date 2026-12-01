package io.github.pirut.chunks3.abi.fixture;

import io.github.pirut.chunks3.Cube;
import io.github.pirut.chunks3.Cubic;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.chunks3.compat.PortalReturn;
import io.github.pirut.chunks3.gen.CubeGenerator;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.portal.DimensionTransition;

/**
 * Compiled by Gradle (task {@code compileAbiFixture}) against the jar each loader ships, and never run or packaged. Every
 * line is a call a companion mod makes by reflection today: Pirut Compat's {@code EarthCompat} and Blood Feud's
 * {@code Earth} look each one up by name and signature, so a compiler checking the same names and signatures against the
 * shipped jar stands in for them. A change that breaks one of these fails the build before any companion does.
 * Mirrors {@code Abi.CONSUMER}; change both together (mods/chunks3/ABI.md).
 */
public final class PublicConsumerFixture {
    private PublicConsumerFixture() {}

    static CubeWorld world(Level level) { return CubicLevel.of(level); }

    static CubeWorld worldAt(Level level, int x, int z) { return CubicLevel.at(level, x, z); }

    static int range() { return CubeWorld.MIN_Y + CubeWorld.MAX_Y; }

    static boolean loaded(CubeWorld world, BlockPos pos) { return world.isLoaded(pos); }

    static Cube cubeAt(CubeWorld world, int x, int y, int z) { return world.cubeAtBlock(x, y, z); }

    static Iterable<Cube> all(CubeWorld world) { return world.cubes(); }

    static int[] tops(CubeWorld world, int cubeX, int cubeZ) { return world.columnTops(cubeX, cubeZ); }

    static int origin(Cube cube) { return cube.x + cube.y + cube.z; }

    static LevelChunkSection section(Cube cube) { return cube.section; }

    static Map<BlockPos, BlockEntity> blockEntities(Cube cube) { return cube.blockEntities(); }

    static CubeGenerator generator(ServerCubeWorld cubes) { return cubes.generator(); }

    static void ask(ServerCubeWorld cubes, BlockPos pos, Object holder) {
        cubes.loadAround(pos);
        boolean ready = cubes.readyAround(pos);
        if (ready) cubes.keepAround(holder, pos);
        cubes.release(holder);
    }

    static int ground(CubeGenerator generator, int x, int z) {
        Holder<Biome> biome = generator.biome(x, 0, z);
        int[] arrival = generator.arrival();
        return generator.surfaceY(x, z) + generator.waterY(x, z) + generator.skyTopY(x, z) + arrival.length + (biome == null ? 0 : 1);
    }

    static int radii() { return Cubic.MAX_HORIZONTAL_RADIUS + Cubic.VERTICAL_RADIUS; }

    static boolean remember(String key, ServerLevel level, Entity entity, BlockPos portal) { return PortalReturn.rememberIfEarth(key, level, entity, portal); }

    static DimensionTransition back(String key, ServerLevel level, Entity entity) { return PortalReturn.back(key, level, entity); }
}
