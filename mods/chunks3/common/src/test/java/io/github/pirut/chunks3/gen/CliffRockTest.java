package io.github.pirut.chunks3.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.junit.jupiter.api.Test;

/** A generator says which rocks under a surface make the whole cliff face ({@link SurfaceGenerator#cliffRock}), near and far. */
class CliffRockTest {
    private static final int HIGH = 200, LOW = 100;

    /** Ground {@link #HIGH} from {@code edge} eastwards and {@link #LOW} west of it, {@code under} beneath its top. */
    private static class Cliff extends SurfaceGenerator {
        private final int edge;
        private final BlockState under;

        Cliff(int edge, BlockState under) {
            super(7, SurfacePacketFixtures.biomes(), RandomSource.create(7));
            this.edge = edge;
            this.under = under;
        }

        @Override protected void ground(int x, int z, int[] out) {
            out[0] = x >= edge ? HIGH : LOW;
            out[1] = DRY;
        }

        @Override protected Surface surface(int x, int z, int h, int w, int slope) {
            return new Surface(holder(SurfacePacketFixtures.biomes(), Biomes.PLAINS), GRASS, under, 0, 4, 3, 0, 0, false);
        }

        @Override public String id() { return "cliff_rock"; }
        @Override public int seaLevel() { return 0; }
        @Override protected int shoreLevel() { return 0; }
        @Override protected boolean emeralds(int maxGround) { return false; }
    }

    private static Cliff naming(int edge, BlockState rock) {
        return new Cliff(edge, rock) {
            @Override protected boolean cliffRock(BlockState under) {
                return under.is(Blocks.DIORITE) || under.is(Blocks.BASALT) || super.cliffRock(under);
            }
        };
    }

    private static final BlockState[] ROCKS = {Blocks.DIORITE.defaultBlockState(), Blocks.BASALT.defaultBlockState()};

    private static BlockState near(SurfaceGenerator gen, int x, int y, int z) {
        LevelChunkSection cube = gen.generate(x >> 4, y >> 4, z >> 4, new ArrayList<>(), new ArrayList<>());
        return cube.getBlockState(x & 15, y & 15, z & 15);
    }

    @Test void nearCubesShowTheNamedRockDownASheerFace() {
        for (BlockState rock : ROCKS) {
            SurfaceGenerator named = naming(0, rock), unnamed = new Cliff(0, rock);
            // Vanilla's blobs of other rock and dirt lie in diorite as they do in stone, never in basalt.
            int shown = 0;
            for (int y = LOW + 1; y < HIGH; y++) {
                BlockState state = near(named, 0, y, 5);
                if (state == rock) shown++;
                assertNotEquals(Blocks.STONE, state.getBlock(), "y " + y);
            }
            int face = HIGH - LOW - 1;
            assertTrue(rock.is(Blocks.BASALT) ? shown == face : shown > face * 2 / 3, rock + " " + shown + " of " + face);
            // Without the name the face is not this rock, and behind the face the name changes nothing.
            int faced = 0;
            for (int y = LOW + 1; y < HIGH - 4; y++) {
                if (near(unnamed, 0, y, 5) == rock) faced++;
                assertEquals(near(unnamed, 8, y, 5), near(named, 8, y, 5), "behind the face, y " + y);
            }
            assertTrue(faced < 20, "unnamed, " + rock + " " + faced + " blocks of the face");
        }
    }

    @Test void aLevelFieldIsNotSolidRockDeepDown() {
        for (BlockState rock : ROCKS) {
            SurfaceGenerator gen = naming(-1_000_000, rock), unnamed = new Cliff(-1_000_000, rock);
            assertEquals(rock, near(gen, 5, HIGH - 1, 5));
            // From four blocks down, block for block what it is without the name.
            for (int y = HIGH - 60; y <= HIGH - 4; y++) assertEquals(near(unnamed, 5, y, 5), near(gen, 5, y, 5), "y " + y);
            assertNotEquals(rock, near(gen, 5, HIGH - 30, 5));
        }
    }

    @Test void farColumnsShowTheNamedRockDownASheerFace() {
        for (BlockState rock : ROCKS) {
            // Voxels of 1, 2, 4 and 8 blocks, the cliff down the middle of the column.
            for (int level = 0; level <= 3; level++) {
                int v = 1 << level;
                SurfaceGenerator gen = naming(8 * v, rock);
                for (int kind = 0; kind < 3; kind++) {
                    FarColumn column = new FarColumn();
                    if (kind == 0) gen.farColumn(level, 0, 0, column);
                    else if (kind == 1) gen.farColumnCompact(level, 0, 0, column);
                    else gen.farPreview(level, 0, 0, column);
                    var sections = column.packet != null
                            ? column.packet.materialize(SurfacePacketFixtures.biomes().asHolderIdMap()) : column.sections;
                    for (int y = (LOW / v + 2) * v; y + 2 * v < HIGH; y += v) {
                        int row = Math.floorDiv(y, v) - column.bottom * 16;
                        assertEquals(rock, sections.get(row >> 4).getBlockState(8, row & 15, 5),
                                "voxel " + v + ", kind " + kind + ", y " + y);
                    }
                }
            }
        }
    }
}
