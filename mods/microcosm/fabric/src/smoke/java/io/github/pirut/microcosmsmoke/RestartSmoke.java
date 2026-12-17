package io.github.pirut.microcosmsmoke;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.ServerCubeWorld;
import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.SailProgress;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.Waymark;
import io.github.pirut.microcosm.client.Handoff;
import io.github.pirut.microcosm.gen.MicroGenerator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Opt in with MICROCOSM_SMOKE_RESTART=save, then verify, sharing a fresh MICROCOSM_SMOKE_OUT.
 * The runner terminates only its own client when "ready" contains its PID. Append -shrink or -grow
 * to both phases to interrupt that trip. "baseline" copies the archived 618f7e4f smoke save first.
 * MICROCOSM_FIELDWORK=1 on both plain save and verify also checks a pinned ray and the player's survey.
 * Add MICROCOSM_EXPEDITION=1 to both phases for the lantern, gear and sail rank.
 */
final class RestartSmoke {
    private static final Logger LOG = LoggerFactory.getLogger("microcosmsmoke");
    private static final BlockPos START = new BlockPos(3, 94, 7);
    private static final boolean FIELDWORK = "1".equals(System.getenv("MICROCOSM_FIELDWORK"));
    private static final boolean EXPEDITION = FIELDWORK && "1".equals(System.getenv("MICROCOSM_EXPEDITION"));
    private static final int EXPEDITION_STAMPS = 9;
    private static final long EXPEDITION_MASK = (1L << EXPEDITION_STAMPS) - 1;
    private final Minecraft mc = Minecraft.getInstance();
    private final CompletableFuture<Long> surveyAtLogin = new CompletableFuture<>();
    private MinecraftServer server;
    private ServerCubeWorld cubes;
    private MicroGenerator generator;
    private ServerPlayer player;
    private BlockPos chest;
    private boolean watching;
    private volatile Throwable unsafe;

    static void run(Path out, String mode, BiPredicate<Screen, String> press) {
        String result = "ok";
        try {
            Files.createDirectories(out);
            new RestartSmoke().test(out, mode, press);
        } catch (Throwable t) {
            LOG.error("[restart] {} failed", mode, t);
            result = "failed: " + t;
        }
        try {
            Files.writeString(out.resolve("done"), result);
        } catch (Exception e) {
            LOG.error("[restart] could not write result", e);
        }
        Minecraft.getInstance().execute(Minecraft.getInstance()::stop);
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalStateException(reason);
    }

    private void test(Path out, String mode, BiPredicate<Screen, String> press) throws Exception {
        check(List.of("save", "verify", "save-grow", "verify-grow", "save-shrink", "verify-shrink", "baseline").contains(mode),
                "unknown MICROCOSM_SMOKE_RESTART " + mode);
        boolean create = mode.startsWith("save"), baseline = mode.equals("baseline");
        Path saves = mc.getLevelSource().getBaseDir().toRealPath();
        check(saves.endsWith("run-smoke/saves"), "restart tests require the isolated run-smoke directory");
        Path checkpoint = out.resolve("checkpoint");
        Path levelData = out.resolve("saved-level.dat");
        List<String> previous = create || baseline ? List.of() : Files.readAllLines(checkpoint);
        UUID id = create || baseline ? UUID.randomUUID() : UUID.fromString(previous.getFirst());
        String name = "Microcosm-restart-" + id;
        Path world = saves.resolve(name);
        List<String> originalRows = List.of();
        LOG.info("[restart] {} in {}", mode, world);
        if (create) {
            check(Files.notExists(world) && Files.notExists(checkpoint) && Files.notExists(out.resolve("ready"))
                    && Files.notExists(out.resolve("done")), "use a fresh output directory");
            mc.submit(() -> CreateWorldScreen.openFresh(mc, mc.screen)).get(120, TimeUnit.SECONDS);
            await("create screen", () -> mc.submit(() -> mc.screen instanceof CreateWorldScreen).get(120, TimeUnit.SECONDS));
            mc.submit(() -> {
                var ui = ((CreateWorldScreen) mc.screen).getUiState();
                ui.setName(name);
                ui.setSeed("microcosm");
                check(name.equals(ui.getTargetFolder()), "unexpected save directory");
                check(press.test(mc.screen, "selectWorld.create"), "no Create button");
            }).get(120, TimeUnit.SECONDS);
        } else {
            if (baseline) {
                Path archive = Path.of(System.getenv("MICROCOSM_SMOKE_BASELINE")).toRealPath();
                originalRows = Files.readAllLines(archive.resolve("microcosm-slots.txt"));
                check(!world.startsWith(archive), "archive must be outside the new world");
                try (var paths = Files.walk(archive)) {
                    for (Path path : paths.toList()) {
                        check(!Files.isSymbolicLink(path), "link in baseline save");
                        Files.copy(path, world.resolve(archive.relativize(path)));
                    }
                }
            } else {
                check(Files.notExists(out.resolve("done")) && previous.get(1).equals(mode)
                        && Files.readString(world.resolve(".restart-smoke")).equals(id.toString()),
                        "phase or disposable world marker mismatch");
                try (var paths = Files.walk(world)) {
                    check(paths.noneMatch(Files::isSymbolicLink), "link in restart world");
                }
                check(Files.mismatch(levelData, world.resolve("level.dat")) == -1, "world was saved again after the signal");
            }
            String savedName = NbtIo.readCompressed(world.resolve("level.dat"), NbtAccounter.create(16 << 20))
                    .getCompound("Data").getString("LevelName");
            check(savedName.equals(baseline ? "Microcosm smoke" : name), "wrong smoke save");
            if (FIELDWORK && mode.equals("verify")) prepareSurveyLogin(world, previous);
            mc.submit(() -> mc.createWorldOpenFlows().openWorld(name, () -> {})).get(120, TimeUnit.SECONDS);
        }
        await("integrated server", () -> mc.submit(() -> {
            if (mc.screen instanceof BackupConfirmScreen) press.test(mc.screen, "selectWorld.backupJoinSkipButton");
            else if (mc.screen != null && mc.level == null) press.test(mc.screen, "gui.proceed");
            return mc.level != null && mc.player != null && mc.screen == null;
        }).get(120, TimeUnit.SECONDS));
        server = mc.getSingleplayerServer();
        check(server != null && server.getWorldPath(LevelResource.ROOT).toRealPath().equals(world), "wrong server or save");
        onServer(() -> {
            generator = Microcosm.generator(server.overworld());
            cubes = (ServerCubeWorld) CubicLevel.of(server.overworld());
            player = server.getPlayerList().getPlayers().getFirst();
            check(generator != null && cubes != null && player.serverLevel() == server.overworld(), "not Cubic");
        });
        if (baseline) {
            baseline(originalRows);
        } else if (create) {
            Files.writeString(world.resolve(".restart-smoke"), id.toString(), StandardOpenOption.CREATE_NEW);
            prepare(mode);
            boolean fieldwork = FIELDWORK && mode.equals("save");
            if (fieldwork) {
                waitServer("settled survey", () -> settled(true) && FieldJournal.seen(player) != 0);
                onServer(() -> {
                    if (EXPEDITION) prepareExpedition();
                    pinBanner();
                });
            }
            List<String> data = onServer(() -> {
                check(mode.equals("save") ? settled(true) : Shrinking.onTrip(player) && !Shrinking.inside(player)
                        && player.getScale() > 0 && player.getScale() < 1, "missed save point");
                long mask = fieldwork ? checkFieldwork() : 0;
                if (fieldwork && EXPEDITION) checkCamp();
                cubes.release(this);
                check(server.saveEverything(false, true, true), "save with flush failed");
                var rows = new ArrayList<>(List.of(id.toString(), mode.replace("save", "verify"), position(player.blockPosition()),
                        chest == null ? "-" : position(chest), slots()));
                if (fieldwork) {
                    rows.add(player.getUUID().toString());
                    rows.add(Long.toString(mask));
                }
                return rows;
            });
            // A clean shutdown or another autosave would mask a broken flush, particularly mid-trip.
            Files.copy(world.resolve("level.dat"), levelData);
            Files.write(checkpoint, data, StandardOpenOption.CREATE_NEW);
            Path signal = Files.writeString(out.resolve("ready.tmp"), Long.toString(ProcessHandle.current().pid()), StandardOpenOption.CREATE_NEW);
            Files.move(signal, out.resolve("ready"), StandardCopyOption.ATOMIC_MOVE);
            LOG.info("[restart] {} flushed, waiting for the runner", mode);
            Thread.sleep(60_000);
            throw new IllegalStateException("runner did not terminate the client");
        } else {
            verify(mode, previous);
        }
        LOG.info("[restart] {} passed", mode);
    }

    private void onServer(Runnable action) throws Exception {
        server.submit(action).get(120, TimeUnit.SECONDS);
    }

    private <T> T onServer(Supplier<T> action) throws Exception {
        return server.submit(action).get(120, TimeUnit.SECONDS);
    }

    private void await(String what, Callable<Boolean> condition) throws Exception {
        LOG.info("[restart] waiting for {}", what);
        long until = System.nanoTime() + TimeUnit.MINUTES.toNanos(3);
        while (!condition.call()) {
            check(System.nanoTime() < until, "timed out waiting for " + what);
            Thread.sleep(100);
        }
    }

    private void waitServer(String what, BooleanSupplier condition) throws Exception {
        await(what, () -> onServer(condition::getAsBoolean));
    }

    private static String position(BlockPos p) {
        return p.getX() + " " + p.getY() + " " + p.getZ();
    }

    private String slots() {
        int[] table = generator.slots().all();
        check(table.length > 0, "no slots");
        var rows = new java.util.TreeSet<String>();
        for (int i = 0; i < table.length; i += 4) {
            rows.add(table[i] + " " + table[i + 1] + " " + table[i + 2] + " " + table[i + 3]);
        }
        return String.join(",", rows);
    }

    private void model(BlockPos pos, Block block) {
        var slot = generator.slots().atReal(pos.getX(), pos.getZ());
        var state = InPlace.changed(server.overworld(), slot.ix(pos.getX()), slot.iy(pos.getY()), slot.iz(pos.getZ()));
        check(state != null && state.is(block), "lost miniature at " + pos);
    }

    private void baseline(List<String> rows) throws Exception {
        check(rows.size() == 9 && rows.getFirst().equals("zone 16777216"), "expected the eight-slot 618f7e4f save");
        var plank = new BlockPos(459, 785, 18351039);
        waitServer("baseline build cube", () -> {
            cubes.keepAround(this, plank);
            return cubes.readyAround(plank);
        });
        onServer(() -> {
            check(slots().equals(String.join(",", rows.stream().skip(1).sorted().toList())), "legacy slots changed");
            check(new Slots.Slot(2850, 0, 0, 0).equals(generator.slots().of(3, 70, 7)), "legacy sector moved");
            check(server.overworld().getBlockState(plank).is(Blocks.OAK_PLANKS), "lost original oak plank");
            model(plank, Blocks.OAK_PLANKS);
            cubes.release(this);
        });
    }

    private boolean settled(boolean small) {
        return Shrinking.inside(player) == small && !Shrinking.onTrip(player) && player.getScale() == 1
                && player.onGround() && cubes.isLoaded(player.blockPosition().below());
    }

    private void safe() {
        var level = server.overworld();
        var box = player.getBoundingBox().deflate(1.0e-5);
        check(player.serverLevel() == level && player.isAlive() && player.getHealth() == player.getMaxHealth(),
                "lost health or changed dimension at " + player.position());
        check(BlockPos.betweenClosedStream(box.expandTowards(0, -0.05, 0)).allMatch(cubes::isLoaded)
                && level.noCollision(box) && !level.noCollision(box.move(0, -0.05, 0)) && !level.containsAnyLiquid(box),
                "unsupported, submerged, unloaded or obstructed at " + player.position());
        check(!player.getAttribute(Attributes.MOVEMENT_SPEED).hasModifier(Shrinking.HOLD)
                && !player.getAttribute(Attributes.JUMP_STRENGTH).hasModifier(Shrinking.HOLD), "trip still holds player");
    }

    private void prepare(String mode) throws Exception {
        waitServer("platform cubes", () -> {
            cubes.keepAround(this, START);
            return cubes.readyAround(START);
        });
        onServer(() -> {
            var level = server.overworld();
            for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
                level.setBlock(START.offset(x, -1, z), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            }
            // Three small blocks west of a cube boundary. The chest goes across it.
            player.teleportTo(level, START.getX() + 61.5 / 128, START.getY(), START.getZ() + 70.5 / 128, 0, 0);
            player.getInventory().setItem(8, new ItemStack(Items.AMETHYST_SHARD, 13));
        });
        waitServer("standing on platform", () -> player.blockPosition().equals(START) && settled(false));
        startTrip();
        if (!mode.equals("save-shrink")) {
            waitServer("small ground", () -> settled(true) && cubes.readyAround(player.blockPosition()));
            onServer(() -> {
                safe();
                build();
            });
            if (mode.equals("save-grow")) startTrip();
            else terrain();
        }
        if (!mode.equals("save")) {
            waitServer("mid-trip scale", () -> Shrinking.onTrip(player) && !Shrinking.inside(player)
                    && player.getScale() > 0.05 && player.getScale() < 0.65);
        }
    }

    private void startTrip() throws Exception {
        check(onServer(() -> Shrinking.start(player)), "could not start trip");
    }

    private static ItemStack stack(String name, int count) {
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(Microcosm.id(name)).orElseThrow(), count);
    }

    private void prepareExpedition() {
        var level = server.overworld();
        BlockPos lamp = chest.south();
        level.setBlock(lamp, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(lamp.below(), Blocks.BRICKS.defaultBlockState(), 3);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(lamp), Direction.UP, lamp.below(), false);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack("field_lantern", 1));
        check(player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction(),
                "lantern placement failed at " + lamp);
        var box = (ChestBlockEntity) level.getBlockEntity(chest);
        box.setItem(1, stack("sun_sail", 1));
        box.setItem(2, stack("dew_silk", 3));
        box.setItem(3, stack("sun_resin", 5));
        box.setChanged();

        // Complete two chapters and start a third, keeping every stamp earned on the platform.
        long seen = FieldJournal.seen(player);
        for (int i = 0; i < EXPEDITION_STAMPS; i++) {
            if ((seen & (1L << i)) != 0) continue;
            var chapter = server.getAdvancements().get(Microcosm.id("journal/" + i / 4));
            check(chapter != null && player.getAdvancements().award(chapter, FieldJournal.key(i)), "missing criterion " + i);
        }
        check(FieldJournal.seen(player) == (seen | EXPEDITION_MASK), "unexpected journal grants");
    }

    private void checkCamp() {
        var level = server.overworld();
        BlockPos lamp = chest.south();
        var lantern = BuiltInRegistries.BLOCK.getOptional(Microcosm.id("field_lantern")).orElseThrow();
        check(level.getBlockState(lamp.below()).is(Blocks.BRICKS) && level.getBlockState(lamp).is(lantern),
                "lost lantern or support at " + lamp);
        model(lamp, lantern);
        check(level.getBlockEntity(chest) instanceof ChestBlockEntity box
                && ItemStack.matches(box.getItem(1), stack("sun_sail", 1))
                && ItemStack.matches(box.getItem(2), stack("dew_silk", 3))
                && ItemStack.matches(box.getItem(3), stack("sun_resin", 5)), "lost expedition supplies at " + chest);
    }

    private BlockPos banner() {
        return player.blockPosition().south(2).above();
    }

    private void pinBanner() {
        var level = server.overworld();
        BlockPos pos = banner();
        level.setBlock(pos.below(), Blocks.BRICKS.defaultBlockState(), 3);
        level.setBlock(pos, Blocks.BLUE_BANNER.defaultBlockState(), 3);
        check(level.getBlockState(pos).is(Blocks.BLUE_BANNER), "could not place banner at " + pos);
        var ray = new ItemStack(BuiltInRegistries.ITEM.get(Microcosm.id("shrink_ray")));
        player.setItemInHand(InteractionHand.MAIN_HAND, ray);
        int handoffs = Handoff.count;
        var hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false);
        player.setShiftKeyDown(true);
        try {
            check(ray.useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction(), "banner use passed through");
        } finally {
            player.setShiftKeyDown(false);
        }
        check(settled(true) && handoffs == Handoff.count && !player.getCooldowns().isOnCooldown(ray.getItem()),
                "pin started travel or cooldown");
    }

    private long checkFieldwork() {
        BlockPos pos = banner();
        var slot = generator.slots().atReal(pos.getX(), pos.getZ());
        var expected = new Waymark(Level.OVERWORLD, slot.toNormalX(pos.getX() + 0.5), slot.toNormalY(pos.getY() + 0.5),
                slot.toNormalZ(pos.getZ() + 0.5), DyeColor.BLUE);
        var ray = player.getMainHandItem();
        check(ray.is(BuiltInRegistries.ITEM.get(Microcosm.id("shrink_ray"))) && expected.equals(Waymark.read(ray)),
                "missing or changed ray pin at " + pos);
        var root = server.getAdvancements().get(Microcosm.id("root"));
        check(root != null && player.getAdvancements().getOrStartProgress(root).isDone(), "lost original root advancement");
        long seen = FieldJournal.seen(player);
        check(seen != 0, "empty survey");
        if (EXPEDITION) {
            check((seen & EXPEDITION_MASK) == EXPEDITION_MASK
                    && SailProgress.completed(seen) == 2 && SailProgress.rank(seen) == 1,
                    "expected two full chapters, a partial third and sail rank 1 for mask " + seen);
        }
        LOG.info("[restart] pin {}, survey mask {}, root complete", expected, seen);
        return seen;
    }

    private void prepareSurveyLogin(Path world, List<String> data) throws Exception {
        check(data.size() == 7, "missing fieldwork checkpoint");
        UUID saved = UUID.fromString(data.get(5)), current = mc.getGameProfile().getId();
        // Loom can pick a different offline player on each launch. Only touch the checked disposable save.
        if (!saved.equals(current)) {
            Path dir = world.resolve("advancements");
            Files.copy(dir.resolve(saved + ".json"), dir.resolve(current + ".json"));
            LOG.info("[restart] copied saved advancements for the new offline profile");
        }
        // Read before the first terrain sample. Standing in the same spot could earn a lost stamp again.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                surveyAtLogin.complete(FieldJournal.seen(handler.player)));
    }

    private void build() {
        var level = server.overworld();
        BlockPos feet = player.blockPosition();
        chest = feet.east(3).above();
        check((chest.getX() >> 4) != (feet.getX() >> 4), "chest would mask terrain change in occupied cube");
        level.setBlock(chest, Blocks.AIR.defaultBlockState(), 3);
        level.setBlock(chest.below(), Blocks.BRICKS.defaultBlockState(), 3);
        var hit = new BlockHitResult(Vec3.atBottomCenterOf(chest), Direction.UP, chest.below(), false);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.CHEST));
        check(player.getMainHandItem().useOn(new UseOnContext(player, InteractionHand.MAIN_HAND, hit)).consumesAction(),
                "chest placement failed");
        var box = (ChestBlockEntity) level.getBlockEntity(chest);
        box.setItem(0, new ItemStack(Items.DIAMOND, 17));
        box.setItem(26, new ItemStack(Items.COPPER_INGOT, 41));
        box.setChanged();
        checkChest();
    }

    private void checkChest() {
        var level = server.overworld();
        check(level.getBlockState(chest.below()).is(Blocks.BRICKS) && level.getBlockState(chest).is(Blocks.CHEST)
                && level.getBlockEntity(chest) instanceof ChestBlockEntity box
                && box.getItem(0).is(Items.DIAMOND) && box.getItem(0).getCount() == 17
                && box.getItem(26).is(Items.COPPER_INGOT) && box.getItem(26).getCount() == 41,
                "lost build or chest contents at " + chest);
        model(chest, Blocks.CHEST);
    }

    private void terrain() throws Exception {
        ServerTickEvents.END_SERVER_TICK.register(current -> {
            if (current != server || !watching || unsafe != null) return;
            try {
                check(settled(true), "small player fell or left the zone");
                safe();
                checkChest();
            } catch (Throwable failure) {
                unsafe = failure;
            }
        });
        // The generator must actually see the hazard. An occupied cube may deliberately defer its remake.
        change(START.below(), Blocks.AIR, -1, false);
        change(START.below(), Blocks.OAK_PLANKS, -1, true);
        change(START, Blocks.BRICKS, 1, true);
        change(START, Blocks.AIR, 1, false);
        onServer(() -> {
            watching = false;
            safe();
            checkChest();
        });
        if (unsafe != null) throw new IllegalStateException("unsafe terrain update", unsafe);
    }

    private void change(BlockPos source, Block block, int dy, boolean solid) throws Exception {
        // An untouched cube one over must change even while the occupied and edited cubes stay intact.
        BlockPos witness = onServer(() -> {
            BlockPos feet = player.blockPosition();
            var slot = generator.slots().atReal(feet.getX(), feet.getZ());
            return new BlockPos(feet.getX() - 16, (int) slot.toRealY(START.getY()) + (dy < 0 ? 2 : 34), feet.getZ());
        });
        waitServer("untouched cube", () -> cubes.readyAround(witness));
        int began = onServer(() -> {
            check(server.overworld().getBlockState(witness).blocksMotion() != solid, "bad initial terrain at " + witness);
            watching = true;
            BlockPos probe = player.blockPosition().offset(0, dy, 0);
            var slot = generator.slots().atReal(probe.getX(), probe.getZ());
            check(server.overworld().setBlock(source, block.defaultBlockState(), 3), "source change failed at " + source);
            check(generator.real(slot, probe.getX(), probe.getY(), probe.getZ(), true).blocksMotion() == solid,
                    "source did not change generated terrain at " + probe);
            return server.getTickCount();
        });
        waitServer("occupied terrain after " + block, () -> unsafe != null || (server.getTickCount() >= began + 40
                && cubes.isLoaded(witness) && server.overworld().getBlockState(witness).blocksMotion() == solid));
        if (unsafe != null) throw new IllegalStateException("unsafe after " + block, unsafe);
    }

    private void checkCancelledReturn(String savedPosition) {
        safe();
        check(Shrinking.inside(player) && player.getScale() == 1 && position(player.blockPosition()).equals(savedPosition),
                "moved or changed size during cancelled return at " + player.position());
    }

    private void returnAfterRelog(String savedPosition) throws Exception {
        var timedOut = new CompletableFuture<Boolean>();
        onServer(() -> {
            check(Shrinking.start(player), "could not start return trip");
            // Run just after Shrinking.tick. A missing cube can load before the next smoke poll.
            ServerTickEvents.END_SERVER_TICK.register(new ServerTickEvents.EndTick() {
                private int ticks;
                private boolean leftSmallWorld;

                @Override
                public void onEndTick(MinecraftServer current) {
                    if (current != server || timedOut.isDone()) return;
                    try {
                        ticks++;
                        boolean inside = Shrinking.inside(player);
                        if (!inside) leftSmallWorld = true;
                        if (Shrinking.onTrip(player)) return;
                        if (inside) {
                            // Only a cold wait for one of the two cubes above the platform may time out.
                            check(!leftSmallWorld && ticks == 200 && (!cubes.isLoaded(START.above(2))
                                    || !cubes.isLoaded(START.west(4).above(2))),
                                    "unexpected return cancellation after " + ticks + " ticks at " + player.position());
                            checkCancelledReturn(savedPosition);
                        }
                        timedOut.complete(inside);
                    } catch (Throwable failure) {
                        timedOut.completeExceptionally(failure);
                    }
                }
            });
        });
        if (!timedOut.get(3, TimeUnit.MINUTES)) return;
        LOG.info("[restart] return timed out safely, waiting for platform cubes before retry");
        try {
            onServer(() -> cubes.keepAround(this, START));
            waitServer("return platform cubes", () -> cubes.readyAround(START));
            onServer(() -> {
                checkCancelledReturn(savedPosition);
                check(Shrinking.start(player), "could not retry return trip");
            });
        } finally {
            onServer(() -> cubes.release(this));
        }
    }

    private void verify(String mode, List<String> data) throws Exception {
        boolean small = mode.equals("verify");
        waitServer("safe relog", () -> settled(small));
        if (FIELDWORK && small) {
            long expected = Long.parseLong(data.get(6));
            check(surveyAtLogin.get(10, TimeUnit.SECONDS) == expected, "survey changed before first tick");
            check(onServer(this::checkFieldwork) == expected, "survey changed after login");
        }
        onServer(() -> {
            safe();
            var item = player.getInventory().getItem(8);
            check(item.is(Items.AMETHYST_SHARD) && item.getCount() == 13, "lost player inventory");
            check(slots().equals(data.get(4)), "slot mapping changed on relog");
            var floor = generator.edits().get(START.getX(), START.getY() - 1, START.getZ());
            check(floor != null && floor.is(Blocks.OAK_PLANKS), "lost source platform edit");
            if (small) check(position(player.blockPosition()).equals(data.get(2)), "player moved on relog");
        });
        if (!small) {
            check(onServer(() -> START.equals(player.blockPosition())), "interrupted trip did not return to platform");
            startTrip();
            waitServer("shrink after interruption", () -> settled(true));
        }
        if (small && EXPEDITION) check(!data.get(3).equals("-"), "missing expedition chest checkpoint");
        if (!data.get(3).equals("-")) {
            String[] at = data.get(3).split(" ");
            chest = new BlockPos(Integer.parseInt(at[0]), Integer.parseInt(at[1]), Integer.parseInt(at[2]));
            waitServer("saved chest cube", () -> cubes.readyAround(chest));
            onServer(() -> {
                safe();
                checkChest();
                if (small && EXPEDITION) checkCamp();
            });
        }
        if (small) returnAfterRelog(data.get(2));
        else startTrip();
        waitServer("return from small world", () -> {
            check(Shrinking.onTrip(player) || !Shrinking.inside(player), "return cancelled at " + player.position());
            return settled(false);
        });
        onServer(() -> {
            safe();
            check(START.equals(player.blockPosition()), "returned to wrong place " + player.position());
        });
    }
}
