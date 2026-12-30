package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.feud.Family;
import io.github.pirut.bloodfeud.feud.Worksite;
import io.github.pirut.bloodfeud.game.camp.FamilyPalette;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.BannerBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.ArrayList;
import java.util.List;

/**
 * What a worksite is made of (WORKSITES.md, W2): its blocks in the order a crew puts them down, from its spot, the way
 * it faces, its pack's family and colour, and what it grows or keeps. Pure apart from block states: the same worksite
 * always gives the same steps, so only the count put down is saved.
 * <p>
 * Every kind is laid out on a local grid: {@code lx} to the right of the way it faces, {@code lz} forward (the gate,
 * or the water), {@code ly} up from the ground block at the spot.
 */
final class WorkBlueprint {
    /**
     * What a step does: clears the air above the ground, fills a hollow under it (only where there is nothing solid),
     * lays the ground, puts up a part, plants.
     */
    enum Role { CLEAR, FILL, GROUND, PART, CROP, BARREL, BANNER }

    /** How far the ground under a worksite may rise or fall from its spot: it is levelled, cut and filled. */
    static final int LEVEL = 2;

    record Step(BlockPos pos, BlockState state, Role role) {
        /** Whether the world's block here still counts as this step (a crop at any age, farmland trodden to dirt). */
        boolean matches(BlockState actual) {
            if (role == Role.CLEAR) return true;
            if (role == Role.FILL) return !actual.isAir() && !actual.canBeReplaced() && actual.getFluidState().isEmpty();
            if (actual.is(state.getBlock())) return true;
            if (state.is(Blocks.FARMLAND)) return actual.is(Blocks.DIRT); // trodden: still ours, mended later
            if (role == Role.BANNER) return actual.getBlock() instanceof BannerBlock;
            return false;
        }
    }

    /** How far each kind reaches from its spot, sideways (the fishery: along the shore). */
    static int radius(Worksite.Kind kind) {
        return switch (kind) {
            case FARM, PEN -> 4;
            case LUMBER, GRANARY, TANNERY, FORGE -> 3;
            case TOWER -> 2;
            case FISHERY -> 1;
        };
    }

    /** How far a fishery's jetty goes out over the water. */
    static final int JETTY = 6;

    static List<Step> steps(Worksite.Kind kind, BlockPos origin, Direction facing, Family family, int color, String variant, boolean nether) {
        List<Step> out = new ArrayList<>();
        FamilyPalette pal = FamilyPalette.of(family);
        Grid g = new Grid(origin, facing);
        switch (kind) {
            case FARM -> farm(out, g, pal, variant, nether);
            case PEN -> pen(out, g, pal, nether);
            case LUMBER -> lumber(out, g, pal, variant);
            case FISHERY -> fishery(out, g, pal);
            case GRANARY -> granary(out, g, pal);
            case TANNERY -> tannery(out, g, pal);
            case FORGE -> forge(out, g, pal);
            case TOWER -> tower(out, g, pal);
        }
        // the pack's banner on its pillar
        BlockPos post = switch (kind) {
            case FARM, PEN -> g.at(-4, 1, 4);
            case LUMBER, TANNERY, FORGE -> g.at(-3, 1, 3);
            case GRANARY -> g.at(-3, 4, 3); // on the barn's corner, above its roof
            case TOWER -> g.at(-2, 7, 2); // on the lookout's corner
            case FISHERY -> g.at(-1, 1, 0);
        };
        out.add(new Step(post, pal.pillar.defaultBlockState(), Role.PART));
        out.add(new Step(post.above(), banner(color, facing), Role.BANNER));
        return out;
    }

    static BlockState banner(int color, Direction facing) {
        int rotation = switch (facing) {
            case SOUTH -> 0;
            case WEST -> 4;
            case NORTH -> 8;
            default -> 12;
        };
        return BannerBlock.byColor(DyeColor.byId(Math.floorMod(color, 16))).defaultBlockState().setValue(BannerBlock.ROTATION, rotation);
    }

    /** The local grid of a worksite. */
    record Grid(BlockPos origin, Direction forward) {
        BlockPos at(int lx, int ly, int lz) {
            Direction right = forward.getClockWise();
            return origin.offset(right.getStepX() * lx + forward.getStepX() * lz, ly, right.getStepZ() * lx + forward.getStepZ() * lz);
        }
    }

    private static void clearAbove(List<Step> out, Grid g, int r, int height) {
        for (int ly = 1; ly <= height; ly++)
            for (int lx = -r; lx <= r; lx++) for (int lz = -r; lz <= r; lz++) out.add(new Step(g.at(lx, ly, lz), Blocks.AIR.defaultBlockState(), Role.CLEAR));
        // hollows under the levelled ground are filled with earth, deepest first
        for (int ly = -LEVEL; ly <= -1; ly++)
            for (int lx = -r; lx <= r; lx++) for (int lz = -r; lz <= r; lz++) out.add(new Step(g.at(lx, ly, lz), Blocks.DIRT.defaultBlockState(), Role.FILL));
    }

    /** The fence round a farm or pen: pillars at the corners, a gate in front. */
    private static void ring(List<Step> out, Grid g, FamilyPalette pal) {
        for (int lx = -4; lx <= 4; lx++) {
            for (int lz = -4; lz <= 4; lz++) {
                if (Math.abs(lx) != 4 && Math.abs(lz) != 4) continue;
                boolean corner = Math.abs(lx) == 4 && Math.abs(lz) == 4;
                if (corner && lx == -4 && lz == 4) continue; // the banner's pillar, put up last
                BlockState s = corner ? pal.pillar.defaultBlockState()
                        : lx == 0 && lz == 4 ? gate(pal, g.forward()) : pal.fence.defaultBlockState();
                out.add(new Step(g.at(lx, 1, lz), s, Role.PART));
            }
        }
    }

    private static BlockState gate(FamilyPalette pal, Direction forward) {
        Block gate = gateFor(pal.fence);
        return gate.defaultBlockState().setValue(FenceGateBlock.FACING, forward);
    }

    /** The fence gate that goes with a fence: same wood, or a plain one. */
    static Block gateFor(Block fence) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(fence);
        if (id.getPath().endsWith("_fence")) {
            Block g = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(id.getNamespace(), id.getPath() + "_gate"));
            if (g instanceof FenceGateBlock) return g;
        }
        return Blocks.SPRUCE_FENCE_GATE;
    }

    private static void farm(List<Step> out, Grid g, FamilyPalette pal, String variant, boolean nether) {
        clearAbove(out, g, 4, 3);
        BlockState crop = crop(variant, nether);
        for (int lx = -4; lx <= 4; lx++) {
            for (int lz = -4; lz <= 4; lz++) {
                boolean inside = Math.abs(lx) <= 3 && Math.abs(lz) <= 3;
                BlockState ground;
                if (nether) ground = inside ? Blocks.SOUL_SAND.defaultBlockState() : Blocks.SOUL_SOIL.defaultBlockState();
                else if (!inside) ground = Blocks.GRASS_BLOCK.defaultBlockState();
                else ground = lz == 0 ? Blocks.WATER.defaultBlockState() : Blocks.FARMLAND.defaultBlockState();
                out.add(new Step(g.at(lx, 0, lz), ground, Role.GROUND));
            }
        }
        ring(out, g, pal);
        out.add(new Step(g.at(-3, 1, -3), Blocks.BARREL.defaultBlockState(), Role.BARREL));
        out.add(new Step(g.at(3, 1, -3), Blocks.COMPOSTER.defaultBlockState(), Role.PART));
        for (int lz = -3; lz <= 3; lz++) {
            for (int lx = -3; lx <= 3; lx++) {
                if ((lz == 0 && !nether) || (lz == -3 && Math.abs(lx) == 3)) continue;
                out.add(new Step(g.at(lx, 1, lz), crop, Role.CROP));
            }
        }
    }

    /** The crop a farm grows, at its first stage. */
    static BlockState crop(String variant, boolean nether) {
        if (nether) return Blocks.NETHER_WART.defaultBlockState();
        Block b = switch (variant) {
            case "carrots" -> Blocks.CARROTS;
            case "potatoes" -> Blocks.POTATOES;
            case "beetroots" -> Blocks.BEETROOTS;
            default -> Blocks.WHEAT;
        };
        return b.defaultBlockState();
    }

    /** Whether a crop block is ripe. */
    static boolean ripe(BlockState s) {
        if (s.getBlock() instanceof CropBlock c) return c.isMaxAge(s);
        if (s.is(Blocks.NETHER_WART)) return s.getValue(net.minecraft.world.level.block.NetherWartBlock.AGE) >= 3;
        return false;
    }

    private static void pen(List<Step> out, Grid g, FamilyPalette pal, boolean nether) {
        clearAbove(out, g, 4, 3);
        BlockState ground = nether ? Blocks.CRIMSON_NYLIUM.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
        for (int lx = -4; lx <= 4; lx++) for (int lz = -4; lz <= 4; lz++) out.add(new Step(g.at(lx, 0, lz), ground, Role.GROUND));
        ring(out, g, pal);
        // nothing against the fence: an animal that climbs onto it jumps the fence
        out.add(new Step(g.at(-2, 1, -2), Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3), Role.PART));
        out.add(new Step(g.at(1, 1, -2), Blocks.HAY_BLOCK.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(2, 1, -2), Blocks.HAY_BLOCK.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(2, 1, 2), Blocks.BARREL.defaultBlockState(), Role.BARREL));
    }

    private static void lumber(List<Step> out, Grid g, FamilyPalette pal, String variant) {
        clearAbove(out, g, 3, 3);
        for (int lx = -3; lx <= 3; lx++) for (int lz = -3; lz <= 3; lz++) out.add(new Step(g.at(lx, 0, lz), Blocks.COARSE_DIRT.defaultBlockState(), Role.GROUND));
        Block log = log(variant), stripped = stripped(variant);
        out.add(new Step(g.at(0, 1, 0), stripped.defaultBlockState(), Role.PART)); // the chopping block
        // a log pile, logs lying forward
        Direction.Axis along = g.forward().getAxis();
        for (int lx = -3; lx <= -2; lx++)
            for (int lz = -3; lz <= -1; lz++)
                for (int ly = 1; ly <= 2; ly++) {
                    BlockState s = log.defaultBlockState();
                    if (s.hasProperty(RotatedPillarBlock.AXIS)) s = s.setValue(RotatedPillarBlock.AXIS, along);
                    out.add(new Step(g.at(lx, ly, lz), s, Role.PART));
                }
        out.add(new Step(g.at(2, 1, -3), Blocks.STONECUTTER.defaultBlockState(), Role.PART)); // the saw
        out.add(new Step(g.at(3, 1, -3), Blocks.BARREL.defaultBlockState(), Role.BARREL));
        // a lean-to over the saw: two posts and a roof
        for (int ly = 1; ly <= 2; ly++) {
            out.add(new Step(g.at(1, ly, -1), pal.fence.defaultBlockState(), Role.PART));
            out.add(new Step(g.at(3, ly, -1), pal.fence.defaultBlockState(), Role.PART));
        }
        BlockState roof = pal.slab.defaultBlockState();
        if (roof.hasProperty(SlabBlock.TYPE)) roof = roof.setValue(SlabBlock.TYPE, SlabType.BOTTOM);
        for (int lx = 1; lx <= 3; lx++) for (int lz = -3; lz <= -1; lz++) out.add(new Step(g.at(lx, 3, lz), roof, Role.PART));
    }

    /** The wood a lumber camp works, by the trees round it ("oak", "spruce", "crimson"...). */
    static Block log(String variant) {
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace(variant + (stem(variant) ? "_stem" : "_log")));
        return b.defaultBlockState().is(BlockTags.LOGS) ? b : Blocks.OAK_LOG;
    }

    static Block stripped(String variant) {
        Block b = BuiltInRegistries.BLOCK.get(ResourceLocation.withDefaultNamespace("stripped_" + variant + (stem(variant) ? "_stem" : "_log")));
        return b.defaultBlockState().is(BlockTags.LOGS) ? b : Blocks.STRIPPED_OAK_LOG;
    }

    static boolean stem(String variant) {
        return variant.equals("crimson") || variant.equals("warped");
    }

    /** A jetty out over the water in front, a barrel and a post on the shore. */
    private static void fishery(List<Step> out, Grid g, FamilyPalette pal) {
        for (int lz = 1; lz <= JETTY; lz++) {
            for (int lx = 0; lx <= 1; lx++) {
                out.add(new Step(g.at(lx, 1, lz), Blocks.AIR.defaultBlockState(), Role.CLEAR));
                out.add(new Step(g.at(lx, 0, lz), pal.planks.defaultBlockState(), Role.GROUND));
            }
        }
        for (int lz = 2; lz <= JETTY; lz += 2) out.add(new Step(g.at(1, 1, lz), pal.fence.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(1, 2, JETTY), Blocks.LANTERN.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(0, 1, -1), Blocks.BARREL.defaultBlockState(), Role.BARREL));
    }

    // ---------------------------------------------------------------- craft halls (CRAFTS.md)

    private static BlockState slab(FamilyPalette pal) {
        BlockState s = pal.slab.defaultBlockState();
        return s.hasProperty(SlabBlock.TYPE) ? s.setValue(SlabBlock.TYPE, SlabType.BOTTOM) : s;
    }

    private static BlockState facing(Block b, Direction d) {
        BlockState s = b.defaultBlockState();
        if (s.hasProperty(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING)) {
            s = s.setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, d);
        }
        return s;
    }

    /** A timber barn on a stone footing: walls, a door gap in front, a flat roof, hay and barrels inside. */
    private static void granary(List<Step> out, Grid g, FamilyPalette pal) {
        clearAbove(out, g, 3, 5);
        for (int lx = -3; lx <= 3; lx++) for (int lz = -3; lz <= 3; lz++) out.add(new Step(g.at(lx, 0, lz), pal.foundation.defaultBlockState(), Role.GROUND));
        for (int ly = 1; ly <= 3; ly++) {
            for (int lx = -3; lx <= 3; lx++) {
                for (int lz = -3; lz <= 3; lz++) {
                    if (Math.abs(lx) != 3 && Math.abs(lz) != 3) continue;
                    boolean corner = Math.abs(lx) == 3 && Math.abs(lz) == 3;
                    if (lz == 3 && lx == 0 && ly <= 2) continue; // the door
                    out.add(new Step(g.at(lx, ly, lz), (corner ? pal.pillar : pal.planks).defaultBlockState(), Role.PART));
                }
            }
        }
        for (int lx = -3; lx <= 3; lx++) for (int lz = -3; lz <= 3; lz++) if (!(lx == -3 && lz == 3)) out.add(new Step(g.at(lx, 4, lz), slab(pal), Role.PART));
        out.add(new Step(g.at(-2, 1, -2), Blocks.HAY_BLOCK.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(-2, 2, -2), Blocks.HAY_BLOCK.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(-1, 1, -2), Blocks.HAY_BLOCK.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(2, 1, -2), Blocks.BARREL.defaultBlockState(), Role.BARREL));
        out.add(new Step(g.at(2, 2, -2), Blocks.BARREL.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(2, 1, 0), Blocks.COMPOSTER.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(0, 3, 2), Blocks.LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true), Role.PART)); // from the roof
    }

    /** An open shed: four posts, a roof, drying racks with hides on them, a loom and a soaking cauldron. */
    private static void tannery(List<Step> out, Grid g, FamilyPalette pal) {
        clearAbove(out, g, 3, 4);
        for (int lx = -3; lx <= 3; lx++) for (int lz = -3; lz <= 3; lz++) out.add(new Step(g.at(lx, 0, lz), Blocks.PACKED_MUD.defaultBlockState(), Role.GROUND));
        for (int[] c : new int[][]{{2, 2}, {2, -2}, {-2, -2}, {-2, 2}})
            for (int ly = 1; ly <= 2; ly++) out.add(new Step(g.at(c[0], ly, c[1]), pal.fence.defaultBlockState(), Role.PART));
        for (int lx = -2; lx <= 2; lx++) for (int lz = -2; lz <= 2; lz++) out.add(new Step(g.at(lx, 3, lz), slab(pal), Role.PART));
        // drying racks: a fence with a hide over it
        for (int lx = -1; lx <= 1; lx++) {
            out.add(new Step(g.at(lx, 1, -1), pal.fence.defaultBlockState(), Role.PART));
            out.add(new Step(g.at(lx, 2, -1), (lx == 0 ? Blocks.WHITE_CARPET : Blocks.BROWN_CARPET).defaultBlockState(), Role.PART));
        }
        out.add(new Step(g.at(-1, 1, 1), facing(Blocks.LOOM, g.forward()), Role.PART));
        out.add(new Step(g.at(1, 1, 1), Blocks.WATER_CAULDRON.defaultBlockState().setValue(LayeredCauldronBlock.LEVEL, 3), Role.PART));
        out.add(new Step(g.at(0, 1, 2), Blocks.BARREL.defaultBlockState(), Role.BARREL));
    }

    /** A stone hearth with a chimney, a blast furnace, an anvil, a grindstone, a smithing table, under a lean-to. */
    private static void forge(List<Step> out, Grid g, FamilyPalette pal) {
        clearAbove(out, g, 3, 5);
        for (int lx = -3; lx <= 3; lx++) for (int lz = -3; lz <= 3; lz++) out.add(new Step(g.at(lx, 0, lz), pal.floor.defaultBlockState(), Role.GROUND));
        for (int lx = -3; lx <= 3; lx++) for (int ly = 1; ly <= 3; ly++) out.add(new Step(g.at(lx, ly, -3), Blocks.COBBLESTONE.defaultBlockState(), Role.PART));
        for (int ly = 4; ly <= 5; ly++) out.add(new Step(g.at(0, ly, -3), Blocks.COBBLESTONE.defaultBlockState(), Role.PART)); // the chimney
        for (int ly = 1; ly <= 3; ly++) {
            out.add(new Step(g.at(3, ly, -1), pal.fence.defaultBlockState(), Role.PART));
            out.add(new Step(g.at(-3, ly, -1), pal.fence.defaultBlockState(), Role.PART));
        }
        for (int lx = -3; lx <= 3; lx++) for (int lz = -2; lz <= -1; lz++) out.add(new Step(g.at(lx, 4, lz), slab(pal), Role.PART));
        Direction back = g.forward();
        out.add(new Step(g.at(-1, 1, -2), facing(Blocks.BLAST_FURNACE, back), Role.PART));
        out.add(new Step(g.at(0, 1, -2), Blocks.CAMPFIRE.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(2, 1, -2), Blocks.SMITHING_TABLE.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(1, 1, 0), facing(Blocks.ANVIL, back.getClockWise()), Role.PART));
        out.add(new Step(g.at(-1, 1, 0), Blocks.GRINDSTONE.defaultBlockState(), Role.PART));
        out.add(new Step(g.at(2, 1, 1), Blocks.BARREL.defaultBlockState(), Role.BARREL));
    }

    /** A timber watchtower: four corner posts, a back wall with a ladder, a lookout platform with a railing. */
    private static void tower(List<Step> out, Grid g, FamilyPalette pal) {
        clearAbove(out, g, 2, 8);
        for (int lx = -2; lx <= 2; lx++) for (int lz = -2; lz <= 2; lz++) out.add(new Step(g.at(lx, 0, lz), pal.foundation.defaultBlockState(), Role.GROUND));
        for (int[] c : new int[][]{{1, 1}, {1, -1}, {-1, -1}, {-1, 1}})
            for (int ly = 1; ly <= 5; ly++) out.add(new Step(g.at(c[0], ly, c[1]), pal.pillar.defaultBlockState(), Role.PART));
        for (int ly = 1; ly <= 5; ly++) out.add(new Step(g.at(0, ly, -1), pal.planks.defaultBlockState(), Role.PART));
        for (int lx = -2; lx <= 2; lx++) for (int lz = -2; lz <= 2; lz++) if (!(lx == 0 && lz == 0)) out.add(new Step(g.at(lx, 6, lz), pal.planks.defaultBlockState(), Role.PART));
        BlockState ladder = Blocks.LADDER.defaultBlockState().setValue(net.minecraft.world.level.block.LadderBlock.FACING, g.forward());
        for (int ly = 1; ly <= 6; ly++) out.add(new Step(g.at(0, ly, 0), ladder, Role.PART));
        for (int lx = -2; lx <= 2; lx++) {
            for (int lz = -2; lz <= 2; lz++) {
                if (Math.abs(lx) != 2 && Math.abs(lz) != 2) continue;
                if (lx == -2 && lz == 2) continue; // the banner's post
                out.add(new Step(g.at(lx, 7, lz), pal.fence.defaultBlockState(), Role.PART));
            }
        }
    }

    /** Steps that count for what is left of a worksite: everything but clearing the air. */
    static int counted(List<Step> steps) {
        int n = 0;
        for (Step s : steps) if (s.role() != Role.CLEAR && s.role() != Role.FILL) n++;
        return n;
    }
}
