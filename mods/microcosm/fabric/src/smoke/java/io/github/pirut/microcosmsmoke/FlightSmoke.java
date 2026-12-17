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
import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.SailProgress;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.client.SailControls;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Real input on a controlled flight course in the fresh boundary Survival world. */
final class FlightSmoke {
    private static final Logger LOG = LoggerFactory.getLogger("microcosmsmoke");
    private static volatile Flight active;
    private static volatile Standing waiting;

    static {
        // A single render can batch ten ticks. Sample every movement and catch even a one-tick trip.
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            Standing stand = waiting;
            if (stand != null) stand.clientTick();
            Flight flight = active;
            if (flight != null) flight.clientTick();
        });
        WorldRenderEvents.END.register(context -> {
            Flight flight = active;
            if (flight != null) flight.frame();
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Standing stand = waiting;
            if (stand != null) stand.serverTick();
            Flight flight = active;
            if (flight != null) flight.serverTick();
        });
    }

    private final Survival survival;
    private final List<BlockPos> tickets = new ArrayList<>();

    private FlightSmoke(Survival survival) { this.survival = survival; }

    static void petal(Survival survival) throws Exception {
        new FlightSmoke(survival).test(false);
    }

    static void sun(Survival survival) throws Exception {
        new FlightSmoke(survival).test(true);
    }

    private void test(boolean sun) throws Exception {
        var item = BuiltInRegistries.ITEM.getOptional(Microcosm.id(sun ? "sun_sail" : "petal_sail")).orElseThrow();
        await("tiny Survival with sail", () -> onServer(() -> {
            var p = serverPlayer();
            return p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && Shrinking.inside(p)
                    && !Shrinking.onTrip(p) && p.onGround() && p.getInventory().countItem(item) == 1;
        }) && call(() -> mc().screen == null && mc().player.onGround() && mc().player.getInventory().countItem(item) == 1));
        var home = onServer(() -> serverPlayer().position());
        float yaw = call(() -> mc().player.getYRot()), pitch = call(() -> mc().player.getXRot());
        var camera = call(() -> mc().options.getCameraType());
        boolean hidden = call(() -> mc().options.hideGui);
        int selected = call(() -> mc().player.getInventory().selected);
        int slot = call(() -> mc().player.getInventory().findSlotMatchingItem(new ItemStack(item)));
        check(slot >= 0, "missing crafted " + item);
        swap(slot, selected);
        try {
            await("sail equipped", () -> onServer(() -> serverPlayer().getMainHandItem().is(item)));
            run(() -> {
                mc().options.hideGui = true;
                mc().options.setCameraType(CameraType.THIRD_PERSON_BACK);
            });
            keep(BlockPos.containing(home));
            var seam = plateau();
            if (sun) launches(seam.south(2));
            else {
                var approach = seam.north(13 + RUN_UP).above(15);
                stand(approach);
                await("client landing strip", () -> call(() -> mc().level.getBlockState(seam.south(18).below()).is(Blocks.MOSS_BLOCK)));
                refused(approach);
                Flight glide = fly(Trial.GAP, approach, seam);
                check(glide.openOnStep && glide.foldedOnStep && glide.crossed
                                && glide.distance > 13 + RUN_UP && glide.lift < 0.01,
                        "missed the step, fold or joined seam, or launched with Petal" + glide.trace());
                throughVines(approach, seam);
                wall();
            }
        } finally {
            active = null;
            run(() -> {
                mc().options.keyUp.setDown(false);
                mc().options.keyUse.setDown(false);
                mc().options.setCameraType(camera);
                mc().options.hideGui = hidden;
            });
            swap(slot, selected);
            onServer(() -> {
                var p = serverPlayer();
                p.teleportTo(p.serverLevel(), home.x, home.y, home.z, yaw, pitch);
                for (var ticket : tickets) cubes().release(ticket);
                return null;
            });
        }
        await("back at tiny camp with crafted sail", () -> onServer(() -> serverPlayer().position().distanceTo(home) < 0.2
                && serverPlayer().onGround() && serverPlayer().getInventory().getItem(slot).is(item))
                && call(() -> mc().player.position().distanceTo(home) < 0.2 && mc().player.onGround()
                && mc().player.getInventory().getItem(slot).is(item)));
    }

    private static void swap(int slot, int selected) throws Exception {
        if (slot != selected) run(() -> mc().gameMode.handleInventoryMouseClick(mc().player.inventoryMenu.containerId,
                slot < 9 ? slot + 36 : slot, selected, ClickType.SWAP, mc().player));
    }

    private static ServerCubeWorld cubes() { return (ServerCubeWorld) CubicLevel.of(serverPlayer().serverLevel()); }

    private void keep(BlockPos pos) throws Exception {
        tickets.add(pos);
        await("flight course cubes at " + pos, () -> onServer(() -> {
            cubes().keepAround(pos, pos);
            return cubes().readyAround(pos);
        }));
    }

    private static final int RUN_UP = 8;

    private void throughVines(BlockPos approach, BlockPos seam) throws Exception {
        // Keep the unobstructed crossing above. On the second pass, fly through a real vine
        // long enough to interrupt Use and at least one automatic retry before reaching clear air.
        BlockPos root = seam.north().above();
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            for (int i = 0; i < 12; i++) {
                BlockPos pos = root.above(i);
                check(level.isEmptyBlock(pos) && level.isEmptyBlock(pos.east()), "obstructed vine course");
                level.setBlock(pos.east(), Blocks.OAK_LOG.defaultBlockState(), 2);
                level.setBlock(pos, Blocks.VINE.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.VineBlock.EAST, true), 2);
            }
            return null;
        });
        try {
            stand(approach);
            await("vine beside seam", () -> call(() -> mc().level.getBlockState(root.above(6)).is(Blocks.VINE)));
            Flight trial = fly(Trial.VINES, approach, seam);
            check(trial.vineTicks >= 5 && trial.resumedTicks >= 6,
                    "expected a full retry interval in vines and a new glide in clear air, got "
                            + trial.vineTicks + " and " + trial.resumedTicks + " ticks" + trial.trace());
            LOG.info("[smoke] Survival Petal folded for {} vine ticks and glided {} ticks after clearing them",
                    trial.vineTicks, trial.resumedTicks);
        } finally {
            onServer(() -> {
                var level = serverPlayer().serverLevel();
                for (int i = 0; i < 12; i++) {
                    level.setBlock(root.above(i), Blocks.AIR.defaultBlockState(), 2);
                    level.setBlock(root.above(i).east(), Blocks.AIR.defaultBlockState(), 2);
                }
                return null;
            });
        }
    }

    private BlockPos plateau() throws Exception {
        var seam = onServer(() -> {
            var slots = Microcosm.generator(serverPlayer().serverLevel()).slots();
            var meadow = slots.of(-4, 86, -1);
            check(meadow != null && slots.joined(meadow, 0, 1), "missing joined meadow/desert seam");
            return BlockPos.containing(meadow.toRealX(-3.5), meadow.toRealY(86) + InPlace.RELIEF + 19, meadow.toRealZ(0));
        });
        // Above the tallest trees. The ledge ends at -13, followed by twelve empty rows.
        var ledge = seam.north(13).above(13);
        keep(ledge);
        keep(ledge.north(RUN_UP).above(2));
        keep(seam.south(12));
        keep(seam.south(36));
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            for (int z = 0; z <= 46; z++) for (int x = -1; x <= 1; x++)
                level.setBlock(seam.offset(x, -1, z), Blocks.MOSS_BLOCK.defaultBlockState(), 2);
            // A small drop comes before the real gap. Holding Use must catch both falls.
            level.setBlock(ledge.north(RUN_UP).above(), Blocks.OAK_PLANKS.defaultBlockState(), 2);
            for (int i = 0; i < RUN_UP; i++) level.setBlock(ledge.north(i).below(), Blocks.OAK_PLANKS.defaultBlockState(), 2);
            check(BlockPos.betweenClosedStream(seam.north().below(), ledge.south().above(2))
                    .allMatch(level::isEmptyBlock), "obstructed gap");
            return null;
        });
        return seam;
    }

    private static void stand(BlockPos feet) throws Exception {
        onServer(() -> {
            var p = serverPlayer();
            p.teleportTo(p.serverLevel(), feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, 0, 22);
            return null;
        });
        awaitStanding(feet);
    }

    // Vanilla answers a teleport with PosRot(onGround=false). Sample actual ticks, including
    // the ones batched into a single frame, before trusting the ground flags or pressing Use.
    private static void awaitStanding(BlockPos feet) throws Exception {
        var stand = new Standing(feet);
        waiting = stand;
        try {
            await("stable feet and released Use at " + feet, () -> stand.clientTicks >= 4 && stand.serverTicks >= 2);
        } finally {
            waiting = null;
        }
    }

    private static final class Standing {
        final BlockPos feet;
        volatile int clientTicks, serverTicks;

        Standing(BlockPos feet) { this.feet = feet; }

        boolean ready(Player p) {
            return p.onGround() && !p.isUsingItem() && p.blockPosition().equals(feet)
                    && p.position().distanceToSqr(Vec3.atBottomCenterOf(feet)) < 1.0E-8;
        }

        void clientTick() {
            clientTicks = !mc().options.keyUse.isDown() && ready(mc().player)
                    && Slots.CLIENT.atReal(feet.getX(), feet.getZ()) != null
                    && mc().level.getBlockState(feet.below()).isCollisionShapeFullBlock(mc().level, feet.below())
                    ? clientTicks + 1 : 0;
        }

        void serverTick() {
            serverTicks = clientTicks >= 2 && ready(serverPlayer()) ? serverTicks + 1 : 0;
        }
    }

    private static boolean launched() {
        var p = serverPlayer();
        var first = p.server.getAdvancements().get(Microcosm.id("first_flight"));
        check(first != null, "missing first_flight");
        return p.getAdvancements().getOrStartProgress(first).isDone();
    }

    private static void refused(BlockPos feet) throws Exception {
        int tick = call(() -> {
            mc().options.keyUse.setDown(true);
            return mc().player.tickCount;
        });
        await("ground use settled", () -> call(() -> mc().player.tickCount >= tick + 8));
        run(() -> mc().options.keyUse.setDown(false));
        check(onServer(() -> !launched() && serverPlayer().onGround() && !serverPlayer().isUsingItem()),
                "launch on ground with Petal or below low roof with Sun");
        awaitStanding(feet);
    }

    private void launches(BlockPos start) throws Exception {
        stand(start);
        var roof = start.above(2);
        onServer(() -> serverPlayer().serverLevel().setBlock(roof, Blocks.OAK_PLANKS.defaultBlockState(), 2));
        await("low ceiling", () -> call(() -> mc().level.getBlockState(roof).is(Blocks.OAK_PLANKS)));
        refused(start);
        onServer(() -> serverPlayer().serverLevel().removeBlock(roof, false));
        await("open sky", () -> call(() -> mc().level.isEmptyBlock(roof)));
        double previous = 0;
        for (Trial trial : List.of(Trial.BASE, Trial.TWO, Trial.FOUR, Trial.EIGHT)) {
            // BASE is already standing where the roof was removed.
            if (trial != Trial.BASE) stand(start);
            onServer(() -> {
                var p = serverPlayer();
                long seen = FieldJournal.seen(p);
                check((seen & 5) == 5, "expected real meadow and desert discoveries before chapter fixtures");
                for (int i = 0; i < trial.chapters * 4; i++) {
                    if ((seen & (1L << i)) != 0) continue;
                    var chapter = p.server.getAdvancements().get(Microcosm.id("journal/" + i / 4));
                    check(chapter != null && p.getAdvancements().award(chapter, FieldJournal.key(i)), "missing criterion " + i);
                }
                check(SailProgress.completed(FieldJournal.seen(p)) == trial.chapters, "wrong chapter count for " + trial);
                return null;
            });
            Flight flight = fly(trial, start, start);
            check(onServer(FlightSmoke::launched), "missing first_flight after " + trial + flight.trace());
            check(trial == Trial.EIGHT ? Math.abs(flight.lift - previous) < 0.1 : flight.lift > previous + 1,
                    "unexpected lift for " + trial + ": " + previous + " -> " + flight.lift);
            previous = flight.lift;
            await("80-tick launch cooldown", () -> onServer(() -> serverPlayer().serverLevel().getGameTime() >= flight.firstUse + 82));
        }
    }

    // Map the two ends first so the middle sector can only join one of them. Use an empty upper floor.
    private void wall() throws Exception {
        var ends = onServer(() -> {
            var slots = Microcosm.generator(serverPlayer().serverLevel()).slots();
            check(slots.giveSector(0, 1, 0) != null, "missing first wall fixture sector");
            var far = slots.giveSector(0, 1, 2);
            var near = slots.giveSector(0, 1, 1);
            check(near != null && far != null && !slots.joined(near, 0, 1), "expected a walled seam");
            return List.of(new BlockPos(near.originX() + Slots.SIZE / 2 + 8, 64, near.originZ() + Slots.SIZE - 14),
                    new BlockPos(far.originX() + Slots.SIZE / 2 + 8, 56, far.originZ() + 4));
        });
        var ledge = ends.getFirst();
        var landing = ends.getLast();
        keep(ledge);
        keep(landing);
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            check(level.getBlockState(ledge.south(13)).is(Blocks.BARRIER), "missing mapped wall");
            level.setBlock(ledge.below(), Blocks.OAK_PLANKS.defaultBlockState(), 2);
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 5; z++)
                level.setBlock(landing.offset(x, -1, z), Blocks.MOSS_BLOCK.defaultBlockState(), 2);
            return null;
        });
        stand(ledge);
        await("client barrier", () -> call(() -> mc().level.getBlockState(ledge.south(13)).is(Blocks.BARRIER)));
        fly(Trial.WALL, ledge, landing);

        // The course holds only tiny terrain. Giants must request the full-size cubes itself.
        var spot = onServer(() -> {
            var p = serverPlayer();
            var slot = Microcosm.generator(p.serverLevel()).slots().atReal(p.getBlockX(), p.getBlockZ());
            check(slot != null, "missing resident slot after WALL");
            return BlockPos.containing(slot.toNormalX(p.getX()), slot.toNormalY(p.getY()), slot.toNormalZ(p.getZ()));
        });
        await("WALL giant terrain at " + spot, () -> onServer(() ->
                cubes().isLoaded(spot) && cubes().isLoaded(spot.below()) && cubes().isLoaded(spot.east(16))));
        LOG.info("[smoke] WALL giant terrain loaded at {} including footing and east cube", spot);
    }

    private enum Trial {
        GAP(-1), VINES(-1), WALL(-1), BASE(0), TWO(2), FOUR(4), EIGHT(8);
        final int chapters;
        Trial(int chapters) { this.chapters = chapters; }
        boolean sun() { return chapters >= 0; }
        boolean acrossGap() { return this == GAP || this == VINES; }
    }

    private Flight fly(Trial trial, BlockPos start, BlockPos target) throws Exception {
        float health = onServer(() -> serverPlayer().getHealth());
        var flight = new Flight(trial, start, target, health);
        run(() -> {
            flight.begin();
            active = flight;
            if (trial.sun() || trial.acrossGap()) mc().options.keyUse.setDown(true);
            else mc().options.keyUp.setDown(true);
        });
        if (trial == Trial.GAP || trial == Trial.EIGHT) {
            await("open sail " + trial, () -> flight.gliding || flight.finished);
            check(flight.gliding, "no glide for " + trial + flight.trace());
            survival.shot(trial == Trial.GAP ? "petal-gap" : "sun-glide");
        }
        await("flight " + trial, () -> flight.finished);
        active = null;
        LOG.info("[smoke] Survival {} lift={} distance={} maxSpeed={} glideTicks={} launches={} trip={} heldTicks={} serverTicks={} retry={}",
                trial, flight.lift, flight.distance, flight.speed, flight.glideTicks, flight.launches, flight.trip,
                flight.held, flight.elapsed, flight.retry);
        check(flight.launches == (trial.sun() ? 1 : 0) && flight.lift < 12,
                "unexpected launch count or height for " + trial + flight.trace());
        if (trial.sun()) check(flight.openOnAscent, "Sun Sail never opened during ascent for " + trial + flight.trace());
        check(flight.firstUse >= 0 && flight.glideTicks >= 10 && flight.speed <= 0.421
                && !flight.unsafe && !flight.damaged, "unsafe or missing held glide for " + trial + flight.trace());
        check(flight.trip == (trial == Trial.WALL) && !flight.usingOnTrip, "unexpected travel or sail still open on " + trial);
        if (trial == Trial.WALL) check(flight.atWall, "lost glide before reaching barrier");
        if (trial == Trial.FOUR) check(flight.turned && Math.abs(flight.last.x - start.getX() - 0.5) < 0.5,
                "failed to steer out and back");
        if (trial == Trial.BASE) check(flight.held >= 100 && flight.elapsed >= 100 && flight.folded,
                "continuous Use ended early or sail stayed open after landing");
        if (trial == Trial.TWO) check(flight.retry >= 0 && flight.retry < 80 && flight.reopened, "missed cooldown checks");
        await("safe landing " + trial, () -> onServer(() -> {
            var p = serverPlayer();
            return p.onGround() && !p.isUsingItem() && !Shrinking.onTrip(p) && Shrinking.inside(p)
                    && p.getBlockY() == target.getY() && p.serverLevel().getBlockState(p.blockPosition().below()).is(Blocks.MOSS_BLOCK)
                    && (trial != Trial.WALL || p.position().distanceTo(Vec3.atBottomCenterOf(target)) < 4);
        }) && call(() -> mc().player.onGround() && !mc().player.isUsingItem() && mc().player.getBlockY() == target.getY()));
        check(onServer(() -> serverPlayer().isAlive() && serverPlayer().getHealth() >= health), "damaged on " + trial);
        flight.verifyWake();
        return flight;
    }

    private static final class Flight {
        final Trial trial;
        final BlockPos start, target;
        final float health;
        final ConcurrentLinkedQueue<String> startTicks = new ConcurrentLinkedQueue<>();
        int serverTicks;
        Vec3 last;
        double speed, distance, lift;
        int ticks, held, glideTicks, launches, grounded, release;
        long retry = -1;
        boolean rising, airborne, openOnAscent, folded, released, reopened, unsafe;
        boolean openOnStep, stepped, foldedOnStep, crossed, turned, atWall;
        int vineTicks, resumedTicks;
        double glideDistance;
        volatile boolean gliding, finished;
        volatile long firstUse = -1, elapsed;
        volatile boolean trip, usingOnTrip, damaged;
        int addedBefore, drawnBefore, lastFrame, riseTicks;
        boolean expectWake;
        CompletableFuture<String> shot;
        private static final String SHOT = "survival-sun-sail.png";
        private static final Path OUTPUT = Path.of(System.getenv("MICROCOSM_SMOKE_OUT"));

        Flight(Trial trial, BlockPos start, BlockPos target, float health) {
            this.health = health;
            this.trial = trial;
            this.start = start;
            this.target = target;
            last = Vec3.atBottomCenterOf(start);
        }

        void begin() {
            addedBefore = SailControls.ribbonsAdded();
            lastFrame = drawnBefore = SailControls.ribbonsDrawn();
            // Survival.verifySettings also checks the switch against vanilla_friendly in the file.
            expectWake = trial == Trial.EIGHT && Extras.DUST_MOTES.on()
                    && mc().options.particles().get() != ParticleStatus.MINIMAL;
        }

        void frame() {
            int drawn = SailControls.ribbonsDrawn() - lastFrame;
            lastFrame += drawn;
            // The high launch rises for 15 ticks. Ticks 6–15 cover a full ten-tick render batch.
            if (trial != Trial.EIGHT || shot != null || !rising || riseTicks < 6 || drawn != (expectWake ? 2 : 0)
                    || !mc().player.isUsingItem() || mc().options.getCameraType() != CameraType.THIRD_PERSON_BACK) return;
            shot = new CompletableFuture<>();
            Screenshot.grab(OUTPUT.toFile(), SHOT,
                    mc().getMainRenderTarget(), message -> shot.complete(message.getString()));
            LOG.info("[smoke] Survival sun-sail ascent tick={} ribbons={}", riseTicks, drawn);
        }

        void verifyWake() throws Exception {
            int added = call(SailControls::ribbonsAdded) - addedBefore;
            int drawn = call(SailControls::ribbonsDrawn) - drawnBefore;
            LOG.info("[smoke] Survival {} wake expected={} added={} drawn={}", trial, expectWake, added, drawn);
            check(added == (expectWake ? 2 : 0) && (expectWake ? drawn >= 2 : drawn == 0),
                    "unexpected prismatic wake for " + trial + ": added=" + added + " drawn=" + drawn);
            if (trial == Trial.EIGHT) {
                check(shot != null, "missed the third-person launch frame");
                String result = shot.get(30, TimeUnit.SECONDS);
                check(Files.size(OUTPUT.resolve("screenshots").resolve(SHOT)) > 0, result);
            }
        }

        private String sample(Player p) {
            return " offset=" + p.position().subtract(Vec3.atBottomCenterOf(start)) + " ground=" + p.onGround()
                    + " using=" + p.isUsingItem() + " motion=" + p.getDeltaMovement();
        }

        String trace() { return startTicks.isEmpty() ? "" : "\n" + String.join("\n", startTicks); }

        void serverTick() {
            var p = serverPlayer();
            if (trial.sun() && ++serverTicks <= 6)
                startTicks.add("server " + serverTicks + sample(p) + " first_flight=" + launched());
            damaged |= p.getHealth() < health;
            long now = p.serverLevel().getGameTime();
            if (p.isUsingItem() && firstUse < 0) firstUse = now;
            if (firstUse >= 0) elapsed = now - firstUse;
            if (Shrinking.onTrip(p)) {
                usingOnTrip |= p.isUsingItem();
                trip = true;
            }
        }

        void clientTick() {
            if (finished) return;
            var p = mc().player;
            var use = mc().options.keyUse;
            if (trial.sun() && ticks < 6)
                startTicks.add("client " + (ticks + 1) + sample(p) + " keyUse=" + use.isDown());
            if (++ticks > 220 || trip) {
                use.setDown(false);
                mc().options.keyUp.setDown(false);
                unsafe |= ticks > 220;
                finished = true;
                return;
            }
            var step = p.position().subtract(last);
            last = p.position();
            if (step.y > 0.001 && !rising) launches++;
            rising = step.y > 0.001;
            if (rising) riseTicks++;
            lift = Math.max(lift, last.y - start.getY());
            distance = last.z - start.getZ() - 0.5;
            speed = Math.max(speed, step.horizontalDistance());
            unsafe |= p.getAbilities().flying || p.getAbilities().mayfly || !p.isAlive();
            // Hold before stepping off the gap. The wall trial still opens the same sail in midair.
            if (trial.acrossGap()) {
                unsafe |= !use.isDown();
                if (ticks <= 8) unsafe |= !p.onGround() || p.isUsingItem();
                if (ticks == 8) mc().options.keyUp.setDown(true);
                if (ticks == 8 || ticks == 24 || stepped && !airborne && !p.onGround())
                    startTicks.add("gap " + ticks + sample(p) + " keyUse=" + use.isDown());
                if (!stepped) {
                    openOnStep |= !p.onGround() && p.isUsingItem();
                    if (!p.onGround() || p.getBlockY() == start.getY()) return;
                    stepped = true;
                    unsafe |= p.getBlockY() != start.getY() - 2;
                    LOG.info("[smoke] Survival {} first landing tick={} openOnStep={} held={}", trial, ticks, openOnStep, use.isDown());
                }
                if (!airborne && p.onGround() && !p.isUsingItem()) foldedOnStep = true;
            }
            if (!p.onGround()) {
                if (!airborne && !trial.sun()) {
                    mc().options.keyUp.setDown(false);
                    if (trial == Trial.WALL) use.setDown(true);
                }
                airborne = true;
                inAir(step);
            } else if (airborne && landingComplete()) {
                use.setDown(false);
                finished = true;
                return;
            }
            if (trial == Trial.BASE && airborne) {
                held++;
                unsafe |= !use.isDown();
            }
        }

        private void inAir(Vec3 step) {
            var p = mc().player;
            var use = mc().options.keyUse;
            boolean open = p.isUsingItem() && p.getUseItem() == p.getMainHandItem();
            if (trial == Trial.VINES && !open && gliding && p.onClimbable()) vineTicks++;
            openOnAscent |= open && rising;
            if (release > 0 && !open) released = true;
            if (release > 0 && ticks == release + 2) use.setDown(true);
            if (!open || step.y >= 0) return;

            if (step.y >= -0.181 && step.y <= -0.139) {
                glideTicks++;
                if (vineTicks > 0 && !p.onClimbable()) resumedTicks++;
            }
            if (glideTicks >= 6) gliding = true;
            glideDistance += step.z;
            if (trial == Trial.GAP && last.z >= target.getZ() && last.z - step.z < target.getZ())
                crossed = glideDistance >= 8;
            if (trial == Trial.WALL && distance >= 10) atWall = true;
            if (trial == Trial.FOUR) {
                if (glideTicks == 5) p.setYRot(35);
                if (glideTicks == 14) p.setYRot(-35);
                if (glideTicks == 23) p.setYRot(0);
                turned |= last.x < start.getX() + 0.5 - 0.8;
            }
            // Release and re-open while falling, before another launch is available.
            if (trial == Trial.TWO && glideTicks == 3 && release == 0) {
                use.setDown(false);
                release = ticks;
            } else if (released && ticks > release + 2 && elapsed < 80) reopened = true;
        }

        private boolean landingComplete() {
            var use = mc().options.keyUse;
            grounded++;
            folded |= !mc().player.isUsingItem() && use.isDown();
            // Keep vanilla's four-tick auto-retry running beyond the server cooldown.
            if (trial == Trial.BASE) return held >= 100 && elapsed >= 100;
            if (trial != Trial.TWO) return true;
            if (grounded == 1) use.setDown(false);
            if (grounded == 4) {
                retry = elapsed;
                use.setDown(true);
            }
            return grounded >= 14;
        }
    }
}
