package io.github.pirut.axismundi.gen;

import static org.junit.jupiter.api.Assertions.*;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link SourceColumnSnapshot.SectionCopy#deepCopyFresh} avoids the Minecraft 1.21.1
 * {@code PalettedContainer.copy()} resize-handler bug so copied cubes own their palettes and
 * never crash in {@code ZeroBitStorage} or mutate the source snapshot.
 */
class SectionCopyTest {
    private static PalettedContainer<BlockState> uniform(BlockState state) {
        return new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, state, PalettedContainer.Strategy.SECTION_STATES);
    }

    @Test
    void uniformAirSectionCopyAcceptsNewBlocksWithoutCrashing() {
        PalettedContainer<BlockState> source = uniform(Blocks.AIR.defaultBlockState());
        PalettedContainer<BlockState> copy = SourceColumnSnapshot.SectionCopy.deepCopyFresh(source, 16);
        assertDoesNotThrow(() -> copy.set(1, 2, 3, Blocks.WATER.defaultBlockState()));
        assertDoesNotThrow(() -> copy.set(4, 5, 6, Blocks.STONE.defaultBlockState()));
        assertEquals(Blocks.WATER.defaultBlockState(), copy.get(1, 2, 3));
        assertEquals(Blocks.STONE.defaultBlockState(), copy.get(4, 5, 6));
        assertEquals(Blocks.AIR.defaultBlockState(), source.get(1, 2, 3), "source snapshot must remain untouched");
        assertFalse(source.maybeHas(s -> !s.isAir()), "source snapshot palette must remain untouched");
    }

    @Test
    void uniformSolidSectionCopyAcceptsSeamSubstitution() {
        PalettedContainer<BlockState> source = uniform(Blocks.BEDROCK.defaultBlockState());
        PalettedContainer<BlockState> copy = SourceColumnSnapshot.SectionCopy.deepCopyFresh(source, 16);
        assertDoesNotThrow(() -> copy.set(0, 0, 0, Blocks.DEEPSLATE.defaultBlockState()));
        assertEquals(Blocks.DEEPSLATE.defaultBlockState(), copy.get(0, 0, 0));
        assertEquals(Blocks.BEDROCK.defaultBlockState(), copy.get(1, 0, 0));
        assertEquals(Blocks.BEDROCK.defaultBlockState(), source.get(0, 0, 0), "source snapshot must remain untouched");
    }

    @Test
    void mixedSectionCopyMatchesAndGrowsPaletteIndependently() {
        PalettedContainer<BlockState> source = uniform(Blocks.STONE.defaultBlockState());
        BlockState[] palette = {
                Blocks.DIRT.defaultBlockState(),
                Blocks.GRANITE.defaultBlockState(),
                Blocks.AIR.defaultBlockState()
        };
        for (int i = 0; i < 4096; i += 7) {
            source.set(i & 15, (i >> 8) & 15, (i >> 4) & 15, palette[i % 3]);
        }
        PalettedContainer<BlockState> copy = SourceColumnSnapshot.SectionCopy.deepCopyFresh(source, 16);
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    assertEquals(source.get(x, y, z), copy.get(x, y, z));
                }
            }
        }
        // Grow copy's palette well past 16 states to force Linear -> HashMap palette resize.
        Block[] more = {
                Blocks.OAK_LOG, Blocks.GLASS, Blocks.GOLD_BLOCK, Blocks.IRON_BLOCK, Blocks.SAND, Blocks.GRAVEL,
                Blocks.COBBLESTONE, Blocks.NETHERRACK, Blocks.END_STONE, Blocks.OBSIDIAN, Blocks.ICE, Blocks.SNOW_BLOCK,
                Blocks.CLAY, Blocks.TUFF, Blocks.CALCITE, Blocks.DEEPSLATE, Blocks.BASALT, Blocks.BLACKSTONE
        };
        for (int i = 0; i < more.length; i++) {
            int k = i;
            assertDoesNotThrow(() -> copy.set(k, 0, 0, more[k].defaultBlockState()));
        }
        for (int i = 0; i < more.length; i++) {
            assertEquals(more[i].defaultBlockState(), copy.get(i, 0, 0));
        }
        assertNotEquals(Blocks.OAK_LOG.defaultBlockState(), source.get(0, 0, 0), "source snapshot must remain untouched");
    }
}
