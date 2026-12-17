package io.github.pirut.microcosmsmoke;

import static io.github.pirut.microcosmsmoke.Smoke.call;
import static io.github.pirut.microcosmsmoke.Smoke.mc;
import static io.github.pirut.microcosmsmoke.Smoke.onServer;
import static io.github.pirut.microcosmsmoke.Smoke.run;
import static io.github.pirut.microcosmsmoke.Smoke.serverPlayer;
import static io.github.pirut.microcosmsmoke.Survival.await;
import static io.github.pirut.microcosmsmoke.Survival.check;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.SailProgress;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.client.Handoff;
import io.github.pirut.microcosm.client.JournalScreen;
import io.github.pirut.microcosm.gen.Seas;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** MICROCOSM_SURVIVAL=1 MICROCOSM_SURVEY=1. One fresh journal, 32 stops and a Treetops round trip. */
final class SurveyCircuit {
    private static final Logger LOG = LoggerFactory.getLogger("microcosmsmoke");
    private static final int CANOPY = 7;
    private final Survival survival;

    // Keep the clue answers and expected journal_v1 bit order independent of the game's classifier and icons.
    private record Stamp(String key, Block block) {}
    private static final Stamp[] STAMPS = {
            new Stamp("meadow", Blocks.GRASS_BLOCK), new Stamp("field", Blocks.DIRT),
            new Stamp("desert", Blocks.SAND), new Stamp("plain", Blocks.OAK_PLANKS),
            new Stamp("taiga", Blocks.PODZOL), new Stamp("jungle", Blocks.MOSS_BLOCK),
            new Stamp("woody", Blocks.OAK_LOG), new Stamp("canopy", Blocks.OAK_LEAVES),
            new Stamp("badlands", Blocks.RED_SAND), new Stamp("canyon", Blocks.SANDSTONE),
            new Stamp("red_canyon", Blocks.RED_SANDSTONE), new Stamp("mesa", Blocks.TERRACOTTA),
            new Stamp("mountains", Blocks.STONE), new Stamp("rocky", Blocks.COBBLESTONE),
            new Stamp("tundra", Blocks.SNOW_BLOCK), new Stamp("glacier", Blocks.ICE),
            new Stamp("water", Blocks.WATER), new Stamp("swamp", Blocks.PACKED_MUD),
            new Stamp("clay", Blocks.CLAY), new Stamp("gravel", Blocks.GRAVEL),
            new Stamp("savanna", Blocks.COARSE_DIRT), new Stamp("roots", Blocks.ROOTED_DIRT),
            new Stamp("mushrooms", Blocks.MYCELIUM), new Stamp("terraces", Blocks.OAK_SLAB),
            new Stamp("nether", Blocks.NETHERRACK), new Stamp("souls", Blocks.SOUL_SOIL),
            new Stamp("crimson", Blocks.CRIMSON_NYLIUM), new Stamp("warped", Blocks.WARPED_NYLIUM),
            new Stamp("deep", Blocks.COBBLED_DEEPSLATE), new Stamp("sculk", Blocks.SCULK),
            new Stamp("end", Blocks.END_STONE), new Stamp("lava", Blocks.LAVA)
    };

    SurveyCircuit(Survival survival) { this.survival = survival; }

    void play(BlockPos start) throws Exception {
        BlockPos[] sources = onServer(() -> prepare(start));
        new Fieldwork(survival).firstTrip(start);
        Survival.earned("root");
        for (int i = 0; i < STAMPS.length; i++) visit(i, sources[i]);
        Survival.earned("landscapes");
        treetops(sources[CANOPY]);
        LOG.info("[smoke] Survey complete, 32 stamps, 8 chapters, ranks 0/1/2/3");
    }

    // Extend the workbench's grass floor toward the interior of its sector. Stone between samples
    // isolates dirt from grass and mycelium, contains both pools and supports the loose blocks.
    private static BlockPos[] prepare(BlockPos start) {
        var level = serverPlayer().serverLevel();
        progress(0);
        var first = start.below();
        int dx = Math.floorMod(first.getX(), Slots.CORE) < Slots.CORE / 2 ? 1 : -1;
        int dz = Math.floorMod(first.getZ(), Slots.CORE) < Slots.CORE / 2 ? 1 : -1;
        ((ServerCubeWorld) CubicLevel.of(level)).loadAround(first);
        level.setBlock(start.north(2), Blocks.AIR.defaultBlockState(), 3);
        for (int x = -1; x <= 11; x++) for (int z = -1; z <= 11; z++) {
            var pos = first.offset(dx * x, 0, dz * z);
            level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), 3);
            if (!pos.equals(first)) level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        }
        var sources = new BlockPos[STAMPS.length];
        for (int i = 0; i < sources.length; i++) {
            var stamp = STAMPS[i];
            check(FieldJournal.key(i).equals(stamp.key), "journal bit " + i + " must be " + stamp.key);
            int row = i / 6, column = row % 2 == 0 ? i % 6 : 5 - i % 6;
            var pos = first.offset(dx * 2 * column, 0, dz * 2 * row);
            var state = stamp.block.defaultBlockState();
            if (state.is(Blocks.OAK_LEAVES)) state = state.setValue(LeavesBlock.PERSISTENT, true);
            level.setBlock(pos, state, 3);
            check(level.getBlockState(pos).is(stamp.block) && level.isEmptyBlock(pos.above()), "bad source at " + pos);
            sources[i] = pos;
        }
        return sources;
    }

    private static Vec3 arrive(int index, BlockPos source, int stamps) throws Exception {
        Stamp stamp = STAMPS[index];
        Vec3 landing = onServer(() -> {
            var p = serverPlayer();
            check(Shrinking.inside(p) && !Shrinking.onTrip(p), "cannot move between survey sites during travel");
            var level = p.serverLevel();
            var generator = Microcosm.generator(level);
            int x = source.getX(), y = source.getY(), z = source.getZ();
            var slot = generator.slots().of(x, y, z);
            check(slot != null && slot.equals(generator.slots().atReal(p.getBlockX(), p.getBlockZ())), "unmapped " + source);
            var cell = generator.terrain().cells().at(x, y, z);
            check(cell.original() == stamp.block, "expected " + stamp.block + " at " + source + ", found " + cell);
            if (index == 0) {
                check(slot.normalX(p.getBlockX()) == x && slot.normalZ(p.getBlockZ()) == z, "missed meadow on entry");
                return p.position();
            }
            progress(stamps);
            var center = BlockPos.containing(slot.toRealX(x + 0.5), slot.toRealY(y), slot.toRealZ(z + 0.5));
            boolean fluid = stamp.block == Blocks.WATER || stamp.block == Blocks.LAVA;
            var site = fluid ? Vec3.atBottomCenterOf(bridge(level, center, stamp.block))
                    : ground(level, center.above(stamp.block == Blocks.OAK_SLAB ? MicroSpace.SCALE / 2 : MicroSpace.SCALE));
            p.teleportTo(level, site.x, site.y, site.z, fluid ? -26 : 0, fluid ? 25 : 12);
            p.connection.resetPosition();
            return site;
        });
        await(stamp.key + " footing at " + landing, () -> call(() -> standing(mc().player, landing))
                && onServer(() -> standing(serverPlayer(), landing)));
        return landing;
    }

    private void visit(int index, BlockPos source) throws Exception {
        Stamp stamp = STAMPS[index];
        LOG.info("[smoke] Survey visiting {} over {} at {}", stamp.key, stamp.block, source);
        Vec3 landing = arrive(index, source, index);
        BlockPos feet = BlockPos.containing(landing);
        boolean lava = stamp.block == Blocks.LAVA;
        if (lava) withoutResistance(feet);
        int since = onServer(() -> serverPlayer().tickCount);
        await(stamp.key + " stamp", () -> onServer(() -> {
            var p = serverPlayer();
            check(standing(p, landing) && p.isAlive() && Shrinking.inside(p)
                    && !Shrinking.onTrip(p) && !p.isOnFire() && !p.isInLava(), "unsafe survey at " + p.blockPosition());
            long seen = FieldJournal.seen(p);
            if (seen == mask(index)) {
                check(p.tickCount - since < 80, "no stamp for " + stamp.key + " at " + feet);
                return false;
            }
            progress(index + 1);
            LOG.info("[smoke] Survey {} {} at {}, mask {}, chapters {}, rank {}", index + 1, stamp.key, feet,
                    Long.toHexString(seen), SailProgress.completed(seen), SailProgress.rank(seen));
            return true;
        }));
        if (stamp.block == Blocks.WATER) survival.shot("survey-pier");
        if (lava) {
            // Let the chapter toast leave the final spread.
            await("last chapter toast", () -> onServer(() -> serverPlayer().tickCount - since >= 120));
            journal(true);
        }
    }

    private void treetops(BlockPos source) throws Exception {
        // Leave the lava bridge for the surveyed crown. From here only the ray moves the player.
        Vec3 crown = arrive(CANOPY, source, STAMPS.length);
        Vec3 top = Vec3.atBottomCenterOf(source.above());
        int damage = onServer(() -> {
            var p = serverPlayer();
            var slot = Microcosm.generator(p.serverLevel()).slots().atReal(p.getBlockX(), p.getBlockZ());
            check(slot != null && onLeaf(p, crown), "expected oak leaves at " + crown);
            var base = BlockPos.containing(crown.x, slot.toRealY(top.y), crown.z);
            check(crown.y > base.getY() + 1 && p.serverLevel().isEmptyBlock(base),
                    "expected a hollow below the crown at " + base);
            return p.getStats().getValue(Stats.CUSTOM, Stats.DAMAGE_TAKEN);
        });
        rayTrip(false, crown, top, damage);
        Survival.earned("return");
        rayTrip(true, top, crown, damage);
        Survival.earned("revisit");
        // Let the terrain fill in and the advancement toast clear before looking across the crown.
        Survival.rayReady();
        run(() -> {
            mc().player.setYRot(35);
            mc().player.setXRot(16);
        });
        survival.shot("survey-treetops");
        rayTrip(false, crown, top, damage);
        LOG.info("[smoke] Survey Treetops round trip from {} to {} and back without damage", source, crown);
    }

    private static void rayTrip(boolean small, Vec3 from, Vec3 destination, int damage) throws Exception {
        Survival.rayReady();
        check(onServer(() -> onLeaf(serverPlayer(), from) && !Shrinking.onTrip(serverPlayer())),
                "left the leaf before ray use at " + from);
        int before = Handoff.count;
        run(() -> {
            var p = mc().player;
            check(!p.isShiftKeyDown() && p.getMainHandItem().is(Survival.RAY), "expected uncrouched ray use");
            mc().gameMode.useItem(p, InteractionHand.MAIN_HAND);
        });
        Survival.landed(small, before);
        onServer(() -> {
            var p = serverPlayer();
            check(onLeaf(p, destination) && !p.isOnFire() && !p.isInLava()
                    && p.getStats().getValue(Stats.CUSTOM, Stats.DAMAGE_TAKEN) == damage,
                    "unsafe Treetops landing at " + p.position() + ", expected oak leaves under " + destination);
            progress(STAMPS.length);
            return null;
        });
        check(call(() -> onLeaf(mc().player, destination)), "client missed oak leaves at " + destination);
    }

    private static boolean onLeaf(Player player, Vec3 feet) {
        var floor = player.level().getBlockState(player.blockPosition().below());
        return standing(player, feet) && floor.is(Blocks.OAK_LEAVES) && floor.getValue(LeavesBlock.PERSISTENT);
    }

    private static final double EPSILON = 1.0e-5;

    private static boolean standing(Player player, Vec3 landing) {
        // On mud and soul sand the player's feet are in the support block itself.
        var floor = BlockPos.containing(landing.x, landing.y - EPSILON, landing.z);
        return player.onGround() && player.blockPosition().equals(BlockPos.containing(landing))
                && Math.abs(player.getY() - landing.y) < EPSILON
                && Math.abs(supportY(player.level(), floor) - landing.y) < EPSILON;
    }

    private static double supportY(BlockGetter level, BlockPos floor) {
        var state = level.getBlockState(floor);
        if (state.is(Blocks.MAGMA_BLOCK) || !state.getFluidState().isEmpty()) return Double.NaN;
        if (state.is(Blocks.MUD) || state.is(Blocks.SOUL_SAND))
            return floor.getY() + state.getCollisionShape(level, floor).max(Direction.Axis.Y);
        return state.isCollisionShapeFullBlock(level, floor) ? floor.getY() + 1 : Double.NaN;
    }

    private static Vec3 ground(ServerLevel level, BlockPos base) {
        var cubes = (ServerCubeWorld) CubicLevel.of(level);
        cubes.loadAround(base.above(InPlace.RELIEF / 2));
        return ground(level, base, cubes::isLoaded);
    }

    private static Vec3 ground(BlockGetter level, BlockPos base, Predicate<BlockPos> loaded) {
        int unloaded = 0, blocked = 0, air = 0, rejected = 0;
        Block example = null;
        for (var column : BlockPos.spiralAround(base, 7, Direction.EAST, Direction.SOUTH)) {
            for (int h = InPlace.RELIEF; h >= 0; h--) {
                var feet = column.above(h);
                var floor = feet.below();
                if (!loaded.test(floor) || !loaded.test(feet.above())) {
                    unloaded++;
                } else if (!level.getBlockState(feet).isAir() || !level.getBlockState(feet.above()).isAir()) {
                    blocked++;
                } else if (level.getBlockState(floor).isAir()) {
                    air++;
                } else {
                    double y = supportY(level, floor);
                    if (Double.isFinite(y)) return new Vec3(floor.getX() + 0.5, y, floor.getZ() + 0.5);
                    if (example == null) example = level.getBlockState(floor).getBlock();
                    rejected++;
                }
            }
        }
        throw new IllegalStateException("no safe ground near " + base + ", candidates unloaded=" + unloaded
                + ", blocked=" + blocked + ", air=" + air + ", rejected=" + rejected + ", first=" + example);
    }

    private static BlockPos bridge(ServerLevel level, BlockPos center, Block fluid) {
        var surface = center.above(Seas.TOP);
        var cubes = (ServerCubeWorld) CubicLevel.of(level);
        cubes.loadAround(surface);
        check(cubes.isLoaded(surface), "unloaded surface at " + surface);
        check(level.getBlockState(surface).is(fluid), "missing " + fluid + " at " + surface);
        var deck = surface.above(3);
        for (var pos : BlockPos.betweenClosed(deck.offset(-1, 0, -4), deck.offset(1, 0, 7))) {
            check(cubes.isLoaded(pos) && level.isEmptyBlock(pos), "unavailable bridge space at " + pos);
            check(level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3), "failed to build bridge at " + pos);
        }
        check(level.getBlockState(deck).is(Blocks.STONE) && level.isEmptyBlock(deck.above())
                && level.isEmptyBlock(deck.above(2)), "unsafe bridge at " + deck);
        return deck.above();
    }

    private static long mask(int stamps) { return (1L << stamps) - 1; }

    private static void progress(int stamps) {
        var p = serverPlayer();
        check(p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "left Survival");
        long seen = FieldJournal.seen(p);
        int chapters = stamps / 4, rank = stamps < 8 ? 0 : stamps < 16 ? 1 : stamps < 32 ? 2 : 3;
        check(seen == mask(stamps) && SailProgress.completed(seen) == chapters && SailProgress.rank(seen) == rank,
                "expected " + stamps + " stamps, " + chapters + " chapters, rank " + rank + ", got "
                        + Long.toHexString(seen) + ", " + SailProgress.completed(seen) + ", " + SailProgress.rank(seen));
        for (int i = 0; i < 8; i++)
            check(Survival.done("journal/" + i) == (i < chapters), "wrong advancement for chapter " + i);
    }

    private void withoutResistance(BlockPos feet) throws Exception {
        int start = onServer(() -> serverPlayer().tickCount);
        // Twice the full settling period. The Journal must actually select lava while the stamp is locked.
        await("unprotected lava survey", () -> onServer(() -> {
            var p = serverPlayer();
            check(p.blockPosition().equals(feet) && p.onGround() && !p.isInLava() && !p.isOnFire()
                    && !p.hasEffect(MobEffects.FIRE_RESISTANCE), "unsafe or protected lava visit");
            progress(31);
            return p.tickCount - start >= 40;
        }));
        survival.shot("survey-lava-bridge");
        journal(false);
        onServer(() -> {
            var p = serverPlayer();
            progress(31);
            check(p.blockPosition().equals(feet) && !p.hasEffect(MobEffects.FIRE_RESISTANCE), "left unprotected bridge");
            check(p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 1200)), "missing Fire Resistance");
            return null;
        });
        LOG.info("[smoke] Survey lava selected but locked at 31 stamps, supplied Fire Resistance");
    }

    private void journal(boolean complete) throws Exception {
        Survival.rayReady();
        try {
            run(() -> {
                mc().player.setXRot(-90);
                mc().options.keyShift.setDown(true);
            });
            await("crouch with ray", () -> onServer(() -> {
                var p = serverPlayer();
                return p.getMainHandItem().is(Survival.RAY) && p.isShiftKeyDown() && p.getXRot() < -89
                        && p.pick(p.blockInteractionRange(), 1, false).getType() == HitResult.Type.MISS;
            }));
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            await("survey journal", () -> call(() -> mc().screen instanceof JournalScreen));
        } finally {
            run(() -> mc().options.keyShift.setDown(false));
        }
        var screen = call(() -> (JournalScreen) mc().screen);
        check(call(() -> screen.selected() == 31 && screen.seen() == mask(complete ? 32 : 31) && !screen.gearOpen()),
                "expected lava selected, complete=" + complete);
        survival.shot(complete ? "survey-journal-full" : "survey-lava-locked");
        if (complete) {
            run(() -> {
                check(screen.keyPressed(GLFW.GLFW_KEY_G, 0, 0) && screen.gearOpen(), "G failed to open Gear");
                check(screen.keyPressed(GLFW.GLFW_KEY_2, 0, 0) && screen.gearOpen(), "missing Sun Sail page");
                check(SailProgress.rank(screen.seen()) == 3 && SailProgress.completed(screen.seen()) == 8, "wrong Gear rank");
            });
            survival.shot("survey-gear-prism");
        }
        run(() -> screen.keyPressed(GLFW.GLFW_KEY_ESCAPE, 0, 0));
        await("close survey journal", () -> call(() -> mc().screen == null) && onServer(() -> !serverPlayer().isShiftKeyDown()));
    }
}
