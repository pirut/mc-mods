package io.github.pirut.chunks3;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.serialization.Lifecycle;
import io.github.pirut.chunks3.net.LocalPipe;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.RegistrationInfo;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Regression tests for singleplayer {@link LocalPipe} section deep-copying and token draining. */
class LocalPipeSectionCopyTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void deepCopyContainerSurvives4BitTo5BitPaletteGrowthWithoutMutatingSource() {
        Block[] paletteBlocks = {
            Blocks.AIR, Blocks.STONE, Blocks.DIRT, Blocks.GRASS_BLOCK,
            Blocks.COBBLESTONE, Blocks.OAK_PLANKS, Blocks.SAND, Blocks.GRAVEL,
            Blocks.GOLD_ORE, Blocks.IRON_ORE, Blocks.COAL_ORE, Blocks.OAK_LOG,
            Blocks.OAK_LEAVES, Blocks.SPONGE, Blocks.GLASS, Blocks.LAPIS_ORE,
            Blocks.OBSIDIAN, Blocks.NETHERRACK, Blocks.BEDROCK
        };
        PalettedContainer<BlockState> source = new PalettedContainer<>(
                Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        // Fill 16 distinct states so the 4-bit palette (0..15) is completely full.
        for (int i = 0; i < 16; i++) {
            source.getAndSetUnchecked(i, 0, 0, paletteBlocks[i].defaultBlockState());
        }

        PalettedContainer<BlockState> copy = ServerCubeWorld.deepCopyContainer(source);
        // Verify the fast mixin path executes directly without falling back to FriendlyByteBuf.
        @SuppressWarnings("unchecked")
        PalettedContainer<BlockState> directFast = ((PalettedContainerDeepCopy.ContainerHook<BlockState>) (Object) source).chunks3$deepCopy();
        directFast.getAndSet(0, 2, 0, paletteBlocks[16].defaultBlockState());
        assertEquals(paletteBlocks[16].defaultBlockState(), directFast.get(0, 2, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), source.get(0, 2, 0));
        // Mutating the copy past 16 states forces a 4-bit -> 5-bit resize on the copy's own resize handler.
        copy.getAndSet(0, 1, 0, paletteBlocks[16].defaultBlockState());
        copy.getAndSet(1, 1, 0, paletteBlocks[17].defaultBlockState());
        copy.getAndSet(2, 1, 0, paletteBlocks[18].defaultBlockState());

        assertEquals(paletteBlocks[16].defaultBlockState(), copy.get(0, 1, 0));
        assertEquals(paletteBlocks[17].defaultBlockState(), copy.get(1, 1, 0));
        assertEquals(paletteBlocks[18].defaultBlockState(), copy.get(2, 1, 0));
        // Source must stay untouched at its pre-mutation states.
        assertEquals(Blocks.AIR.defaultBlockState(), source.get(0, 1, 0));
        assertEquals(Blocks.AIR.defaultBlockState(), source.get(1, 1, 0));
        for (int i = 0; i < 16; i++) {
            assertEquals(paletteBlocks[i].defaultBlockState(), source.get(i, 0, 0));
            assertEquals(paletteBlocks[i].defaultBlockState(), copy.get(i, 0, 0));
        }
    }

    @Test
    void singleValueStandInRecreateSurvives0BitTo4BitGrowth() {
        PalettedContainer<BlockState> standIn = new PalettedContainer<>(
                Block.BLOCK_STATE_REGISTRY, Blocks.STONE.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
        PalettedContainer<BlockState> copy = standIn.recreate();
        copy.getAndSet(3, 4, 5, Blocks.OAK_LOG.defaultBlockState());

        assertEquals(Blocks.OAK_LOG.defaultBlockState(), copy.get(3, 4, 5));
        assertEquals(Blocks.STONE.defaultBlockState(), copy.get(0, 0, 0));
        assertEquals(Blocks.STONE.defaultBlockState(), standIn.get(3, 4, 5));
    }

    @Test
    void fastCopySectionPreservesCountsAndZeroBitWithoutMutatingSource() {
        MappedRegistry<Biome> registry = new MappedRegistry<>(Registries.BIOME, Lifecycle.stable());
        VanillaRegistries.createLookup().lookupOrThrow(Registries.BIOME).listElements()
                .forEach(h -> registry.register(h.key(), h.value(), RegistrationInfo.BUILT_IN));
        Registry<Biome> biomes = registry.freeze();

        // Verify fast mixin hooks are active in the NeoForge test runtime.
        LevelChunkSection empty = new LevelChunkSection(biomes);
        assertTrue(empty instanceof io.github.pirut.chunks3.mixin.LevelChunkSectionAccess, "LevelChunkSectionAccess mixin must be active");
        assertTrue(empty.getStates() instanceof PalettedContainerDeepCopy.ContainerHook<?>, "PalettedContainerMixin must be active");

        // Zero-bit (uniform) section copy.
        LevelChunkSection emptyCopy = ServerCubeWorld.copySection(empty, biomes);
        assertTrue(emptyCopy.hasOnlyAir());
        emptyCopy.setBlockState(1, 2, 3, Blocks.STONE.defaultBlockState(), false);
        assertFalse(emptyCopy.hasOnlyAir());
        assertTrue(empty.hasOnlyAir(), "mutating zero-bit copy must not affect source");

        // Multi-state section with ticking block and fluid counts.
        LevelChunkSection rich = new LevelChunkSection(biomes);
        rich.setBlockState(0, 0, 0, Blocks.STONE.defaultBlockState(), false);
        rich.setBlockState(1, 0, 0, Blocks.GRASS_BLOCK.defaultBlockState(), false);
        rich.setBlockState(2, 0, 0, Blocks.WATER.defaultBlockState(), false);
        LevelChunkSection richCopy = ServerCubeWorld.copySection(rich, biomes);
        var srcAccess = (io.github.pirut.chunks3.mixin.LevelChunkSectionAccess) rich;
        var dstAccess = (io.github.pirut.chunks3.mixin.LevelChunkSectionAccess) richCopy;
        assertEquals(srcAccess.chunks3$nonEmptyBlockCount(), dstAccess.chunks3$nonEmptyBlockCount());
        assertEquals(srcAccess.chunks3$tickingBlockCount(), dstAccess.chunks3$tickingBlockCount());
        assertEquals(srcAccess.chunks3$tickingFluidCount(), dstAccess.chunks3$tickingFluidCount());
        assertEquals(Blocks.WATER.defaultBlockState(), richCopy.getBlockState(2, 0, 0));
        assertTrue(richCopy.isRandomlyTicking());
        assertTrue(richCopy.isRandomlyTickingFluids());
    }

    @Test
    void localPipeTokenHasAndPollsCubesInO1() {
        Object token = LocalPipe.attach(Level.OVERWORLD);
        try {
            assertFalse(LocalPipe.hasCubes(token));
            assertTrue(LocalPipe.sendCube(Level.OVERWORLD, 1, 2, 3, null, List.of()));
            assertTrue(LocalPipe.hasCubes(token));
            assertNotNull(LocalPipe.pollCube(token));
            assertFalse(LocalPipe.hasCubes(token));
        } finally {
            LocalPipe.detach(Level.OVERWORLD, token);
        }
    }

    @Test
    void localPipeDeduplicatesPendingFarRealAndTracksPendingKeys() {
        Object token = LocalPipe.attach(Level.OVERWORLD);
        try {
            long keyA = 101L, keyB = 202L;
            var firstA = new LocalPipe.FarColumn(keyA, 1, null, new short[0], null, false, 100);
            var updatedA = new LocalPipe.FarColumn(keyA, 2, null, new short[0], null, false, 200);
            var colB = new LocalPipe.FarColumn(keyB, 3, null, new short[0], null, false, 300);

            assertFalse(LocalPipe.hasPendingFarReal(Level.OVERWORLD, keyA));
            assertTrue(LocalPipe.sendFar(Level.OVERWORLD, firstA));
            assertTrue(LocalPipe.hasPendingFarReal(Level.OVERWORLD, keyA));
            assertEquals(1, LocalPipe.farCount(Level.OVERWORLD));

            // Re-offering the same real far key replaces in place without queuing duplicates.
            assertTrue(LocalPipe.sendFar(Level.OVERWORLD, updatedA));
            assertEquals(1, LocalPipe.farCount(Level.OVERWORLD));
            assertTrue(LocalPipe.sendFar(Level.OVERWORLD, colB));
            assertEquals(2, LocalPipe.farCount(Level.OVERWORLD));

            var polledA = LocalPipe.pollFarReal(Level.OVERWORLD);
            assertNotNull(polledA);
            assertEquals(keyA, polledA.key());
            assertEquals(2, polledA.bottom(), "latest payload replaces earlier pending entry in place");
            assertFalse(LocalPipe.hasPendingFarReal(Level.OVERWORLD, keyA));
            assertTrue(LocalPipe.hasPendingFarReal(Level.OVERWORLD, keyB));

            var polledB = LocalPipe.pollFarReal(Level.OVERWORLD);
            assertNotNull(polledB);
            assertEquals(keyB, polledB.key());
            assertFalse(LocalPipe.hasPendingFarReal(Level.OVERWORLD, keyB));
            assertEquals(0, LocalPipe.farCount(Level.OVERWORLD));
        } finally {
            LocalPipe.detach(Level.OVERWORLD, token);
        }
    }

    @Test
    void localPipeCubeEpochAdvancesOnClearAndRejectsStaleSends() {
        Object firstToken = LocalPipe.attach(Level.OVERWORLD);
        try {
            long firstEpoch = LocalPipe.cubeEpoch(Level.OVERWORLD);
            assertTrue(firstEpoch > 0L);
            assertEquals(LocalPipe.CubeSendResult.SENT,
                    LocalPipe.sendCube(Level.OVERWORLD, firstEpoch, 1, 2, 3, null, List.of()));
            assertTrue(LocalPipe.hasCubes(firstToken));

            // Simulate ClientCubeWorld.reset() during handleRespawn after the server already pushed cubes.
            LocalPipe.clearCubes(Level.OVERWORLD);
            long secondEpoch = LocalPipe.cubeEpoch(Level.OVERWORLD);
            assertTrue(secondEpoch > firstEpoch, "clearCubes must advance cubeEpoch so ServerCubeWorld resends");
            assertFalse(LocalPipe.hasCubes(firstToken));

            assertEquals(LocalPipe.CubeSendResult.EPOCH_MISMATCH,
                    LocalPipe.sendCube(Level.OVERWORLD, firstEpoch, 4, 5, 6, null, List.of()));
            assertFalse(LocalPipe.hasCubes(firstToken), "stale epoch send must not enqueue");

            assertEquals(LocalPipe.CubeSendResult.SENT,
                    LocalPipe.sendCube(Level.OVERWORLD, secondEpoch, 7, 8, 9, null, List.of()));
            assertTrue(LocalPipe.hasCubes(firstToken));
            assertNotNull(LocalPipe.pollCube(firstToken));

            Object secondToken = LocalPipe.attach(Level.OVERWORLD);
            try {
                long thirdEpoch = LocalPipe.cubeEpoch(Level.OVERWORLD);
                assertTrue(thirdEpoch > secondEpoch, "re-attaching a fresh channel must yield a new cubeEpoch");
                assertEquals(LocalPipe.CubeSendResult.EPOCH_MISMATCH,
                        LocalPipe.sendCube(Level.OVERWORLD, secondEpoch, 10, 11, 12, null, List.of()));
            } finally {
                LocalPipe.detach(Level.OVERWORLD, secondToken);
            }
        } finally {
            LocalPipe.detach(Level.OVERWORLD, firstToken);
        }
    }
}
