package io.github.pirut.microcosm.gen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.microcosm.gen.Cells.Cell;
import io.github.pirut.microcosm.gen.Cells.Kind;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Every block in the game, in every state it has, is something sensible to the small world. */
class EveryBlockTest {
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Cell cell(BlockState state) { return Cells.classifyUnsafe(state, AIR); }

    private static Cell cell(Block block) { return cell(block.defaultBlockState()); }

    /** A block small worlds can be built of by the million: a plain whole cube with nothing kept in it. */
    private static boolean buildable(BlockState state) {
        return !state.hasBlockEntity() && state.getRenderShape() == RenderShape.MODEL
                && Cells.wholeCube(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
    }

    @Test void everyStateOfEveryBlockHasItsPlace() {
        Map<Kind, Integer> counts = new EnumMap<>(Kind.class);
        List<String> wrong = new ArrayList<>();
        int states = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                states++;
                Cell cell;
                try {
                    cell = cell(state);
                } catch (RuntimeException failure) {
                    wrong.add(state + " cannot be placed: " + failure);
                    continue;
                }
                counts.merge(cell.kind(), 1, Integer::sum);
                boolean solidToWalkers = !state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
                switch (cell.kind()) {
                    case AIR -> {
                        // Open air may hold a thin thing; anything with wide tops must not be lost in it.
                        if (cell.boxes().length > 0 && Ledges.ledge(cell.boxes())) wrong.add(state + " has tops to stand on but is open air");
                        if (cell.boxes().length > 0 && !buildable(cell.bulk())) wrong.add(state + " is a post of " + cell.bulk());
                        if (cell.boxes().length == 0 && solidToWalkers && !state.isAir()) wrong.add(state + " stops a player but is nothing when small");
                    }
                    case SOLID -> {
                        if (cell.profile() == null) wrong.add(state + " is a whole block with no ground");
                        if (!cell.hollow() && !buildable(cell.bulk())) wrong.add(state + " is made of " + cell.bulk());
                        if (cell.profile() != null && !buildable(cell.profile().top()) && !cell.hollow()) wrong.add(state + " has ground of " + cell.profile().top());
                    }
                    case SHAPED -> {
                        if (cell.boxes().length == 0) wrong.add(state + " is shaped with no shape");
                        if (!buildable(cell.bulk())) wrong.add(state + " is shaped of " + cell.bulk());
                        if (cell.shapeTop() <= 0 || cell.shapeTop() > 128) wrong.add(state + " has its top at " + cell.shapeTop());
                    }
                    case FLUID -> {
                        if (state.getFluidState().isEmpty()) wrong.add(state + " is a fluid with none in it");
                    }
                    case PLANT -> {
                        if (solidToWalkers) wrong.add(state + " is a plant that stops a player");
                    }
                }
            }
        }
        System.out.println("[every block] " + states + " states of " + BuiltInRegistries.BLOCK.size() + " blocks: " + counts);
        assertTrue(wrong.isEmpty(), wrong.size() + " states have no sensible place in the small world, the first of them:\n"
                + String.join("\n", wrong.subList(0, Math.min(60, wrong.size()))));
    }

    @Test void aSlabIsGroundHalfABlockUp() {
        Cell bottom = cell(Blocks.OAK_SLAB);
        assertEquals(Kind.SHAPED, bottom.kind());
        assertEquals(64, Ledges.top(bottom, 5, 120));
        assertEquals(Blocks.OAK_PLANKS, bottom.bulk().getBlock());
        assertTrue(Ledges.floors(bottom.boxes()));
        assertFalse(Ledges.reachesOver(bottom));
        Cell top = cell(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP));
        assertEquals(Kind.SHAPED, top.kind());
        assertEquals(128, Ledges.top(top, 64, 64));
        assertFalse(Ledges.floors(top.boxes()));
        assertTrue(Ledges.reachesOver(top));
        // Two slabs in one block are a whole block of planks.
        assertEquals(Kind.SOLID, cell(Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.DOUBLE)).kind());
    }

    @Test void stairsAreTwoTerraces() {
        Cell stairs = cell(Blocks.STONE_STAIRS);
        assertEquals(Kind.SHAPED, stairs.kind());
        int low = 0, high = 0;
        for (int z = 0; z < 128; z++) for (int x = 0; x < 128; x++) {
            int top = Ledges.top(stairs, x, z);
            if (top == 64) low++;
            else if (top == 128) high++;
            else throw new AssertionError("a stair's top at " + top + ", column " + x + " " + z);
        }
        assertEquals(64 * 128, low);
        assertEquals(64 * 128, high);
        // Upside down, the whole top is one terrace and half the floor under it is open.
        Cell flipped = cell(Blocks.STONE_STAIRS.defaultBlockState().setValue(BlockStateProperties.HALF, Half.TOP));
        assertEquals(128, Ledges.top(flipped, 3, 3));
        assertEquals(128, Ledges.top(flipped, 124, 124));
    }

    @Test void thinThingsStandInOpenAir() {
        for (Block block : new Block[] {Blocks.OAK_FENCE, Blocks.COBBLESTONE_WALL, Blocks.GLASS_PANE, Blocks.IRON_BARS, Blocks.CHAIN, Blocks.OAK_DOOR,
                Blocks.LANTERN, Blocks.END_ROD, Blocks.TORCH, Blocks.FLOWER_POT}) {
            Cell cell = cell(block);
            assertEquals(Kind.AIR, cell.kind(), block.toString());
            assertTrue(cell.boxes().length > 0, block.toString());
        }
        // The ground of the block under a fence, a torch or a slab in the upper half stays open; under a carpet or a chest it does not.
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState();
        assertTrue(Cells.classifyUnsafe(grass, Blocks.OAK_FENCE.defaultBlockState()).openTop());
        assertTrue(Cells.classifyUnsafe(grass, Blocks.TORCH.defaultBlockState()).openTop());
        assertTrue(Cells.classifyUnsafe(grass, Blocks.OAK_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP)).openTop());
        assertFalse(Cells.classifyUnsafe(grass, Blocks.OAK_SLAB.defaultBlockState()).openTop());
        assertFalse(Cells.classifyUnsafe(grass, Blocks.RED_CARPET.defaultBlockState()).openTop());
        assertFalse(Cells.classifyUnsafe(grass, Blocks.CHEST.defaultBlockState()).openTop());
        assertFalse(Cells.classifyUnsafe(grass, Blocks.STONE.defaultBlockState()).openTop());
    }

    @Test void thingsWithTopsAreGroundOfWhatTheyAreMadeOf() {
        for (Block block : new Block[] {Blocks.RED_CARPET, Blocks.CHEST, Blocks.RED_BED, Blocks.OAK_TRAPDOOR, Blocks.CAKE, Blocks.ENCHANTING_TABLE,
                Blocks.DAYLIGHT_DETECTOR, Blocks.STONECUTTER, Blocks.CAMPFIRE, Blocks.HOPPER, Blocks.CACTUS, Blocks.REPEATER, Blocks.ENDER_CHEST}) {
            Cell cell = cell(block);
            assertEquals(Kind.SHAPED, cell.kind(), block.toString());
            assertTrue(Ledges.top(cell, 64, 64) > 0 || Ledges.top(cell, 16, 16) > 0, block.toString());
            assertTrue(buildable(cell.bulk()), block + " of " + cell.bulk());
        }
        assertEquals(Blocks.RED_WOOL, cell(Blocks.RED_CARPET).bulk().getBlock());
        assertEquals(8, Ledges.top(cell(Blocks.RED_CARPET), 64, 64));
    }

    @Test void wholeBlocksOfEveryKindHaveGround() {
        for (Block block : new Block[] {Blocks.OAK_LEAVES, Blocks.GLASS, Blocks.OAK_PLANKS, Blocks.DIAMOND_ORE, Blocks.FURNACE, Blocks.CRAFTING_TABLE,
                Blocks.BOOKSHELF, Blocks.FARMLAND, Blocks.SOUL_SAND, Blocks.POWDER_SNOW, Blocks.SHULKER_BOX, Blocks.BEACON, Blocks.SPAWNER,
                Blocks.REDSTONE_LAMP, Blocks.PISTON, Blocks.OBSERVER, Blocks.TNT, Blocks.MELON, Blocks.HAY_BLOCK, Blocks.BARRIER}) {
            Cell cell = cell(block);
            assertEquals(Kind.SOLID, cell.kind(), block.toString());
            assertNotNull(cell.profile(), block.toString());
            assertTrue(cell.openTop(), block.toString());
        }
        assertTrue(cell(Blocks.OAK_LEAVES).hollow());
        assertEquals(Blocks.OAK_LEAVES, cell(Blocks.OAK_LEAVES).bulk().getBlock());
        assertEquals(Blocks.GLASS, cell(Blocks.GLASS).bulk().getBlock());
        // Nothing is ever built of the real thing where that would be a million chests or a million diamonds.
        assertTrue(buildable(cell(Blocks.SHULKER_BOX).bulk()));
        assertFalse(cell(Blocks.DIAMOND_BLOCK).bulk().is(Blocks.DIAMOND_BLOCK));
    }

    @Test void fluidsAndWhatGrowsInThemAreSeas() {
        for (Block block : new Block[] {Blocks.WATER, Blocks.LAVA, Blocks.KELP, Blocks.SEAGRASS, Blocks.BUBBLE_COLUMN}) {
            assertEquals(Kind.FLUID, cell(block).kind(), block.toString());
        }
        assertEquals(Kind.PLANT, cell(Blocks.POPPY).kind());
        assertEquals(Kind.PLANT, cell(Blocks.SUGAR_CANE).kind());
    }

    @Test void aBlockNothingIsKnownOfIsBuiltOfItsOwnColour() {
        assertTrue(buildable(Cells.Bulk.coloured(Blocks.RED_BED.defaultBlockState())));
        assertTrue(buildable(Cells.Bulk.coloured(Blocks.ENDER_CHEST.defaultBlockState())));
        assertEquals(Blocks.SMOOTH_STONE, Cells.Bulk.coloured(Blocks.GLASS.defaultBlockState()).getBlock());
    }
}
