package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.gen.CubeGenerator;
import io.github.pirut.chunks3.gen.FarColumn;
import io.github.pirut.microcosm.gen.Edits;
import io.github.pirut.microcosm.gen.MicroGenerator;
import io.github.pirut.microcosm.gen.Noise;
import java.nio.file.Path;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CanopyTest {
    private static MappedRegistry<Biome> biomes;
    private static BlockState leaves;
    private MicroGenerator generator;
    private Slots.Slot slot;

    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        leaves = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
        biomes = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> biomes.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        biomes.freeze();
    }

    @BeforeEach void survey(@TempDir Path folder) {
        var empty = new LevelChunkSection(biomes);
        var main = new CubeGenerator() {
            public String id() { return "empty"; }
            public LevelChunkSection generate(int x, int y, int z) { return empty; }
            public int surfaceY(int x, int z) { return 83; }
            public int seaLevel() { return 0; }
            public void farColumn(int level, int x, int z, FarColumn out) {}
        };
        // The eighth survey stop and every neighbour read by its ground and revision.
        Edits edits = Edits.load(folder);
        for (int x = 7; x <= 9; x++) for (int z = -7; z <= -5; z++) {
            edits.put(x, 83, z, Blocks.STONE.defaultBlockState());
            edits.put(x, 84, z, Blocks.STONE.defaultBlockState());
        }
        edits.put(8, 84, -6, leaves);
        generator = new MicroGenerator(-94704502L, biomes, main, edits);
        slot = generator.slots().give(0, 85, -4);
        assertEquals(2850, slot.index());
    }

    @Test void surveyFloorMatchesBothMiniaturesAndTheGeneratedSections() {
        var terrain = generator.terrain();
        assertTrue(terrain.cells().at(8, 84, -6).hollow());
        int[] depths = new int[InPlace.RELIEF + 1];
        assertTrue(terrain.surface(8, 84, -6, 1, (x, z, sunk, profile, plant) -> {
            if (x < 57 || x > 71 || z < 57 || z > 71) return;
            depths[sunk]++;
            int ix = 8 * 128 + x, iz = -6 * 128 + z, iy = 85 * 128 + InPlace.RELIEF - 1 - sunk;
            assertSame(leaves, profile.top());
            for (int dy = -3; dy <= 2; dy++) {
                BlockState state = dy >= -2 && dy <= 0 ? leaves : Blocks.AIR.defaultBlockState();
                assertSame(state, InPlace.made(terrain, ix, iy + dy, iz));
                assertSame(state, generator.real(slot, slot.realX(ix), slot.realY(iy + dy), slot.realZ(iz), true));
            }
        }));
        assertEquals(156, depths[6]);
        assertEquals(69, depths[7]);
        FarColumn far = new FarColumn();
        generator.farColumn(0, 68, 1163220, far);
        for (int cy = 168; cy <= 169; cy++) {
            var section = generator.generate(68, cy, 1163220);
            var distant = far.sections.get(cy - far.bottom);
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 16; y++) {
                BlockState expected = generator.real(slot, 1088 + x, cy * 16 + y, 18611520 + z, true);
                assertSame(expected, section.getBlockState(x, y, z));
                assertSame(expected, distant == null ? Blocks.AIR.defaultBlockState() : distant.getBlockState(x, y, z));
            }
        }
    }

    @Test void shrinkingOntoTheCrownFindsSupport() {
        var site = TravelSite.inSlot(generator.slots(), slot, 8.5, 85, -5.5, TravelSite.Search.ENTRY);
        var level = new BlockGetter() {
            boolean dug, roof;
            public BlockState getBlockState(BlockPos p) {
                if (roof && p.getY() == 2711) return Blocks.STONE.defaultBlockState();
                return dug ? Blocks.AIR.defaultBlockState() : generator.real(slot, p.getX(), p.getY(), p.getZ(), true);
            }
            public FluidState getFluidState(BlockPos p) { return getBlockState(p).getFluidState(); }
            public BlockEntity getBlockEntity(BlockPos p) { return null; }
            public int getMinBuildHeight() { return CubeWorld.MIN_Y; }
            public int getHeight() { return CubeWorld.MAX_Y - CubeWorld.MIN_Y + 1; }
            boolean free(AABB body) {
                for (var p : BlockPos.betweenClosed(BlockPos.containing(body.minX, body.minY, body.minZ),
                        BlockPos.containing(body.maxX, body.maxY, body.maxZ)))
                    if (!getBlockState(p).getCollisionShape(this, p).isEmpty()) return false;
                return true;
            }
        };
        var feet = site.find(level, level::free, false, generator);
        assertNotNull(feet);
        assertSame(leaves, level.getBlockState(BlockPos.containing(feet).below()));
        assertEquals(2710, feet.y);
        assertEquals(slot.toNormalY(feet.y), InPlace.floor(null, generator.terrain(), 8.5, 85, -5.5));
        level.roof = true;
        assertNull(site.find(level, level::free, false, generator));
        level.dug = true;
        assertNull(site.find(level, level::free, false, generator), "never climb to an unrelated roof");
        level.roof = false;
        assertNull(site.find(level, level::free, false, generator));

        level.dug = false;
        generator.normalBlockChanged(new BlockPos(9, 84, -6), leaves);
        var seam = TravelSite.inSlot(generator.slots(), slot, 9, 85, -5.5, TravelSite.Search.ENTRY);
        assertNotNull(seam.find(level, level::free, false, generator));
        generator.normalBlockChanged(new BlockPos(8, 85, -6), leaves);
        var upper = TravelSite.inSlot(generator.slots(), slot, 8.5, 86, -5.5, TravelSite.Search.ENTRY);
        var above = upper.find(level, level::free, false, generator);
        assertNotNull(above);
        assertTrue(above.y > upper.at.y);
        assertSame(leaves, level.getBlockState(BlockPos.containing(above).below()));
    }

    @Test void adjacentLeavesMeetAndCoveredLeavesKeepTheirFlatShell() {
        generator.normalBlockChanged(new BlockPos(9, 84, -6), Blocks.BIRCH_LEAVES.defaultBlockState());
        var terrain = generator.terrain();
        int z = MicroSpace.microZ(-6) + 64, base = MicroSpace.microY(85);
        int previous = 0;
        for (int dx = -64; dx <= 64; dx++) {
            int x = MicroSpace.microX(9) + dx;
            int y = terrain.groundY(x, z, base + 1);
            if (dx != -64) assertTrue(Math.abs(y - previous) <= 1);
            previous = y;
            for (int depth = 0; depth < 3; depth++)
                assertTrue(terrain.at(x, y - depth, z, false).getValue(LeavesBlock.PERSISTENT));
            if (dx < -3 || dx >= 3) assertTrue(terrain.at(x, y - 3, z, true).isAir());
            else assertFalse(terrain.at(x, y - 3, z, true).isAir(), "side wall");
        }

        generator.normalBlockChanged(new BlockPos(8, 85, -6), leaves);
        assertFalse(terrain.cells().at(8, 84, -6).openTop());
        int x = MicroSpace.microX(8) + 64;
        for (int depth = 1; depth <= 3; depth++) assertSame(leaves, terrain.at(x, base - depth, z, true));
        assertTrue(terrain.at(x, base - 4, z, true).isAir());
        assertEquals(2688, generator.crownFloor(1088, 2688, 18611520));
        assertEquals(oldRevision(85), generator.revision(68, 169, 1163220));
    }

    @Test void shaftsAndBottomSurviveEvenWhereTheCrownDipsIntoTheCubeBelow() {
        generator.normalBlockChanged(new BlockPos(7, 84, -6), Blocks.AIR.defaultBlockState());
        var terrain = generator.terrain();
        int base = MicroSpace.microY(84), z = MicroSpace.microZ(-6) + 64;
        for (int dx = 0; dx < 128; dx++) {
            int x = MicroSpace.microX(8) + dx;
            boolean shaft = Noise.hash(terrain.seed() ^ 0x53484654L, x >> 1, z >> 1) % 3 == 0;
            for (int y = 0; y < 3; y++) assertEquals(shaft, terrain.at(x, base + y, z, true).isAir());
            assertEquals(shaft || dx >= 3 && dx < 125, terrain.at(x, base + 64, z, true).isAir());
        }
        int x = slot.realX(8 * 128 + 3), rz = slot.realZ(z);
        int y = generator.crownFloor(x, 2688, rz);
        assertTrue(y < 2690);
        var section = generator.generate(x >> 4, 167, rz >> 4);
        assertSame(leaves, section.getBlockState(x & 15, 15, rz & 15));
        assertNotEquals(oldRevision(84), generator.revision(x >> 4, 167, rz >> 4));
    }

    @Test void onlyTheCubeWithTheMissingCrownGetsANewRevisionInTheCentre() {
        for (int cy = 160; cy < 176; cy++) {
            int old = oldRevision(slot.normalY(cy * 16));
            assertEquals(cy == 169, old != generator.revision(68, cy, 1163220), "cube " + cy);
        }
        generator.normalBlockChanged(new BlockPos(8, 84, -6), Blocks.STONE.defaultBlockState());
        assertEquals(oldRevision(85), generator.revision(68, 169, 1163220));
    }

    private int oldRevision(int ny) {
        int hash = 1;
        for (int y = ny - 2; y <= ny + 3; y++) for (int z = -7; z <= -5; z++) for (int x = 7; x <= 9; x++) {
            var state = generator.edits().get(x, y, z);
            hash = hash * 31 + Block.getId(state == null ? Blocks.AIR.defaultBlockState() : state);
        }
        return hash == 0 ? 1 : hash;
    }
}
