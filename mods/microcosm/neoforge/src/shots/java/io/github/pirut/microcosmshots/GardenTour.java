package io.github.pirut.microcosmshots;

import static io.github.pirut.microcosmshots.ShotsMod.*;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.client.Handoff;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Last stop on the solo tour. Use the grass and sand in the original patch and look for real generated heads. */
final class GardenTour {
    static void play(ShotsMod shots, BlockPos start) throws Exception {
        if (!call(ShotsMod::back)) throw new IllegalStateException("expected to be back at full size");
        server((level, p) -> {
            p.setGameMode(GameType.SURVIVAL);
            p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 180, 25);
        });
        waitAt(start);
        lamp(start.north(2));
        shots.landscape("60-lantern-at-full-size", start.north(2));
        select(0);
        waitClient("ready to shrink again", () -> !mc().player.getCooldowns().isOnCooldown(mc().player.getMainHandItem().getItem()));
        int handoffs = Handoff.count;
        shrink(120_000);
        // The arrival packet can land before the first frame starts the crossfade.
        waitClient("settled in meadow", () -> arrived() && mc().player.onGround()
                && Handoff.count != handoffs && !Handoff.holding());
        BlockPos meadow = call(() -> {
            var slot = Slots.CLIENT.atReal(feet().getX(), feet().getZ());
            return BlockPos.containing(slot.toRealX(start.getX() + 0.5), slot.toRealY(start.getY()), slot.toRealZ(start.getZ() + 0.5));
        });
        BlockPos dew = visit(shots, meadow, "dewbell", "61-dewbells");
        BlockPos camp = call(() -> feet().south(2));
        lamp(camp);
        pin(camp, DyeColor.ORANGE);
        night(true);
        shots.landscape("62-camp-by-moonlight", camp.east());
        shots.landscape("63-dewbells-at-night", dew);
        shots.shot("64-camp-compass");
        night(false);
        // Load the sand patch from above, then return to Survival before taking the picture.
        BlockPos desert = meadow.south(256);
        server((level, p) -> {
            p.setGameMode(GameType.CREATIVE);
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(level, desert.getX() + 0.5, desert.getY() + 36, desert.getZ() + 0.5, 0, 30);
        });
        BlockPos sun = visit(shots, desert, "sunbell", "65-sunbells");
        night(true);
        shots.landscape("66-sunbells-at-night", sun);
        night(false);
        FlightCourse.solo();
    }

    private static void night(boolean night) throws Exception {
        server((level, p) -> level.setDayTime(night ? 15500 : 6000));
        waitClient("sky change", () -> (mc().level.getDayTime() % 24000 >= 13000) == night);
    }

    private static void waitAt(BlockPos pos) throws Exception {
        waitClient("standing at " + pos, () -> mc().gameMode.getPlayerMode() == GameType.SURVIVAL
                && mc().player.onGround() && feet().equals(pos));
    }

    private static void lamp(BlockPos pos) throws Exception {
        Block lamp = block("field_lantern");
        FlightCourse.equip(5, "field_lantern");
        if (!clearTo(pos.below(), true) || !pos.equals(place(lamp))) throw new IllegalStateException("missed lamp site " + pos);
        server((level, p) -> {
            if (!level.getBlockState(pos).is(lamp) || !p.getMainHandItem().isEmpty())
                throw new IllegalStateException("server did not consume and place a lantern at " + pos);
        });
    }

    private static Block block(String name) {
        Block block = BuiltInRegistries.BLOCK.get(Microcosm.id(name));
        if (block == null || block == Blocks.AIR) throw new IllegalStateException("missing microcosm:" + name);
        return block;
    }

    private static BlockPos visit(ShotsMod shots, BlockPos center, String name, String shot) throws Exception {
        Block head = block(name);
        waitClient("generated " + name, () -> find(center, head) != null);
        BlockPos flower = call(() -> find(center, head));
        BlockPos view = flower.north(5).west();
        // The flower can arrive before the neighboring cubes that hold the porch.
        waitClient("loaded " + name + " porch at " + view, () -> porchLoaded(mc().level, view));
        // Set a three-plank porch beside the cluster. Never create the flower used as the witness.
        server((level, p) -> {
            if (!level.getBlockState(flower).is(head)) throw new IllegalStateException("missing server " + name);
            if (!porchLoaded(level, view)) throw new IllegalStateException("unloaded server porch at " + view);
            for (int step = 0; step <= 2; step++) {
                BlockPos pos = view.south(step);
                level.setBlock(pos.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
                for (int i = 0; i <= 2; i++) level.setBlock(pos.above(i), Blocks.AIR.defaultBlockState(), 3);
            }
            if (!porchReady(level, view)) throw new IllegalStateException("incomplete server porch at " + view);
        });
        waitClient("synced " + name + " porch at " + view, () -> porchReady(mc().level, view));
        server((level, p) -> {
            p.setGameMode(GameType.SURVIVAL);
            p.teleportTo(level, view.getX() + 0.5, view.getY(), view.getZ() + 0.5, 0, 10);
        });
        waitAt(view);
        shots.landscape(shot, flower);
        return flower;
    }

    private static boolean porchLoaded(Level level, BlockPos view) {
        var cubes = CubicLevel.of(level);
        for (var pos : BlockPos.betweenClosed(view.below(), view.south(2).above(2)))
            if (!cubes.isLoaded(pos)) return false;
        return true;
    }

    private static boolean porchReady(Level level, BlockPos view) {
        if (!porchLoaded(level, view)) return false;
        for (var pos : BlockPos.betweenClosed(view.below(), view.south(2).above(2))) {
            var state = level.getBlockState(pos);
            if (pos.getY() < view.getY() ? !state.is(Blocks.OAK_PLANKS) : !state.isAir()) return false;
        }
        return true;
    }

    private static BlockPos find(BlockPos center, Block head) {
        var cubes = CubicLevel.of(mc().level);
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        for (var cube : cubes.cubes()) {
            var origin = cube.origin();
            if (Math.abs(origin.getX() - center.getX()) > 64 || Math.abs(origin.getZ() - center.getZ()) > 64
                    || origin.getY() < center.getY() || origin.getY() > center.getY() + 43
                    || !cube.section.maybeHas(state -> state.is(head))) continue;
            for (var pos : BlockPos.betweenClosed(origin, origin.offset(15, 15, 15))) {
                if (cube.get(pos.getX(), pos.getY(), pos.getZ()).is(head) && pos.distSqr(center) < distance) {
                    best = pos.immutable();
                    distance = best.distSqr(center);
                }
            }
        }
        return best;
    }
}
