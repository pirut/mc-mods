package io.github.pirut.microcosmsmoke;

import static io.github.pirut.microcosmsmoke.Smoke.call;
import static io.github.pirut.microcosmsmoke.Smoke.mc;
import static io.github.pirut.microcosmsmoke.Smoke.onServer;
import static io.github.pirut.microcosmsmoke.Smoke.run;
import static io.github.pirut.microcosmsmoke.Smoke.serverPlayer;

import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.client.ClientCubeWorld;
import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.InPlace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.client.Ambience;
import io.github.pirut.microcosm.client.GiantsClient;
import io.github.pirut.microcosm.client.Handoff;
import io.github.pirut.microcosm.client.LensMath;
import io.github.pirut.microcosm.client.TinyLens;
import io.github.pirut.microcosm.client.Weather;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Screenshot;
import net.minecraft.commands.arguments.EntityAnchorArgument.Anchor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** MICROCOSM_SURVIVAL=1. Run again with giant_steps=false (or vanilla_friendly=true) to test opt-out. */
final class Survival {
    private static final Logger LOG = LoggerFactory.getLogger("microcosmsmoke");
    // With MICROCOSM_SURVIVAL=1, put the grass and sand in different sectors of the fresh smoke world.
    private static final boolean BOUNDARY = "1".equals(System.getenv("MICROCOSM_SURVIVAL_BOUNDARY"));
    private static final boolean FIELDWORK = BOUNDARY && "1".equals(System.getenv("MICROCOSM_FIELDWORK"));
    private static final boolean EXPEDITION = FIELDWORK && "1".equals(System.getenv("MICROCOSM_EXPEDITION"));
    private static final boolean ADVENTURE_RESCUE = "1".equals(System.getenv("MICROCOSM_ADVENTURE_RESCUE"));
    static final Item RAY = BuiltInRegistries.ITEM.get(Microcosm.id("shrink_ray"));
    private final Path out;

    Survival(Path out) { this.out = out; }

    void play() throws Exception {
        await("Cubic terrain", () -> call(() -> mc().player.onGround() && InPlace.terrain(mc().level) != null));
        verifySettings();
        BlockPos start = onServer(this::prepare);
        BlockPos table = start.north(2);
        await("workbench", () -> call(() -> mc().player.blockPosition().equals(start) && mc().player.onGround()
                && mc().level.getBlockState(table).is(Blocks.CRAFTING_TABLE)));
        craft(table, true);
        if ("1".equals(System.getenv("MICROCOSM_SURVEY"))) {
            new SurveyCircuit(this).play(start);
            return;
        }
        checkDanger();
        var field = FIELDWORK ? new Fieldwork(this) : null;
        if (FIELDWORK) field.firstTrip(start);
        else shrink();
        earned("root");
        checkGround(shot("02-meadow"));
        if (FIELDWORK) field.meadow();
        footsteps(start);
        rain();
        check(!onServer(() -> done("landscapes") || done("build")), "earned exploration or building too soon");
        BlockPos built = desertBuild(start);
        earned("build");
        shot("05-built");
        check(!onServer(() -> done("return") || done("revisit")), "earned return or revisit too soon");
        if (FIELDWORK) field.desert(built);
        checkDanger();
        ItemStack lost = ADVENTURE_RESCUE ? adventureRecovery() : recover();
        earned("return");
        check(onServer(() -> serverPlayer().blockPosition().equals(start.south()) && !done("revisit")),
                "did not return to the sand, or already earned revisit");
        checkGround(shot("06-return"));
        craft(table, false);
        if (FIELDWORK) field.restore(lost);
        shrink();
        earned("revisit");
        await("the original build after returning", () -> onServer(() -> serverPlayer().serverLevel().getBlockState(built).is(Blocks.OAK_PLANKS))
                && call(() -> mc().level.getBlockState(built).is(Blocks.OAK_PLANKS)));
        checkGround(shot("07-revisit"));
        if (FIELDWORK) field.revisit(start, built);
        if (EXPEDITION) new Expedition(this).play(start, built);
        LOG.info("[smoke] Survival complete, revisited planks at {}", built);
    }

    // Check the file independently. An opt-out ignored by Extras.on() must fail the run.
    private static void verifySettings() throws Exception {
        Properties config = new Properties();
        try (var reader = Files.newBufferedReader(Path.of("config", "microcosm.properties"))) {
            config.load(reader);
        }
        boolean plain = Boolean.parseBoolean(config.getProperty("vanilla_friendly", "false").trim());
        Extras[] tested = FIELDWORK ? new Extras[]{Extras.GIANT_STEPS, Extras.SMALL_RAIN, Extras.BEES, Extras.FISH,
                Extras.DUST_MOTES, Extras.MACRO_FOCUS}
                : new Extras[]{Extras.GIANT_STEPS, Extras.SMALL_RAIN};
        for (var extra : tested) {
            String key = extra.name().toLowerCase(java.util.Locale.ROOT);
            boolean expected = !plain && Boolean.parseBoolean(config.getProperty(key, "true").trim());
            check(call(extra::on) == expected, "expected " + key + "=" + expected);
        }
    }

    // A dry, raised strip above spawn isolates the walking cow from other giants.
    private BlockPos prepare() {
        var p = serverPlayer();
        var level = p.serverLevel();
        check(p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && Microcosm.generator(level) != null, "expected Cubic Survival");
        check(RAY != Items.AIR && !p.getRecipeBook().contains(Microcosm.id("shrink_ray")), "missing ray or already unlocked");
        var ids = level.getServer().getAdvancements().getAllAdvancements().stream().map(a -> a.id())
                .filter(id -> id.getNamespace().equals(Microcosm.MOD_ID)).toList();
        LOG.info("[smoke] Survival advancements {}", ids);
        for (String path : new String[]{"recipes/shrink_ray", "root", "landscapes", "build", "return", "revisit"})
            check(ids.contains(Microcosm.id(path)) && !done(path), "missing or already earned " + path);
        level.setDayTime(6000);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
        var start = BOUNDARY ? new BlockPos(-4, 86, -1) : p.blockPosition().above(16);
        for (int x = -4; x <= 4; x++) for (int z = -3; z <= 4; z++) {
            BlockPos floor = start.offset(x, -1, z);
            level.setBlock(floor.below(), Blocks.STONE.defaultBlockState(), 3);
            level.setBlock(floor, (z > 0 ? Blocks.SAND : Blocks.GRASS_BLOCK).defaultBlockState(), 3);
        }
        if (FIELDWORK) level.setBlock(Fieldwork.pond(start), Blocks.WATER.defaultBlockState(), 3);
        level.setBlock(start.north(2), Blocks.CRAFTING_TABLE.defaultBlockState(), 3);
        p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.80, 180, 20);
        return start;
    }

    static boolean done(String path) {
        var p = serverPlayer();
        var advancement = p.serverLevel().getServer().getAdvancements().get(Microcosm.id(path));
        return p.getAdvancements().getOrStartProgress(advancement).isDone();
    }

    static void earned(String path) throws Exception {
        await("advancement " + path, () -> onServer(() -> done(path)));
        LOG.info("[smoke] Survival earned {}", Microcosm.id(path));
    }

    private void craft(BlockPos table, boolean first) throws Exception {
        var id = Microcosm.id("shrink_ray");
        onServer(() -> {
            var inv = serverPlayer().getInventory();
            check(inv.countItem(RAY) == 0, "already carrying a ray");
            inv.setItem(9, new ItemStack(Items.AMETHYST_SHARD));
            serverPlayer().inventoryMenu.broadcastChanges();
            return null;
        });
        // Check the unlock with the shard alone, before providing any other ingredients.
        if (first) earned("recipes/shrink_ray");
        await("recipe book unlock", () -> onServer(() -> serverPlayer().getRecipeBook().contains(id))
                && call(() -> mc().player.getRecipeBook().contains(id)));
        onServer(() -> {
            var inv = serverPlayer().getInventory();
            inv.setItem(10, new ItemStack(Items.COPPER_INGOT, 4));
            inv.setItem(11, new ItemStack(Items.REDSTONE_BLOCK));
            inv.setItem(12, new ItemStack(Items.IRON_INGOT));
            if (first) inv.setItem(1, new ItemStack(Items.OAK_PLANKS));
            serverPlayer().inventoryMenu.broadcastChanges();
            return null;
        });
        await("table and ingredients", () -> call(() -> mc().level.getBlockState(table).is(Blocks.CRAFTING_TABLE)
                && mc().player.getInventory().countItem(Items.COPPER_INGOT) == 4));
        run(() -> {
            mc().player.setYRot(180);
            mc().player.setXRot(15);
            var hit = new BlockHitResult(Vec3.atCenterOf(table).add(0, 0, 0.5), Direction.SOUTH, table, false);
            mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, hit);
        });
        await("crafting menu", () -> call(() -> mc().player.containerMenu instanceof CraftingMenu));
        run(() -> mc().gameMode.handlePlaceRecipe(mc().player.containerMenu.containerId, mc().level.getRecipeManager().byKey(id).orElseThrow(), false));
        await("ray in result slot", () -> call(() -> mc().player.containerMenu.getSlot(0).getItem().is(RAY)));
        if (first) shot("01-recipe");
        run(() -> mc().gameMode.handleInventoryMouseClick(mc().player.containerMenu.containerId, 0, 0, ClickType.QUICK_MOVE, mc().player));
        await("crafted ray", () -> onServer(() -> serverPlayer().getInventory().countItem(RAY) == 1)
                && call(() -> mc().player.getInventory().countItem(RAY) == 1));
        run(() -> mc().player.closeContainer());
        await("ingredients consumed", () -> onServer(() -> {
            var p = serverPlayer();
            var inv = p.getInventory();
            return p.containerMenu == p.inventoryMenu && inv.countItem(Items.AMETHYST_SHARD) + inv.countItem(Items.COPPER_INGOT)
                    + inv.countItem(Items.REDSTONE_BLOCK) + inv.countItem(Items.IRON_INGOT) == 0;
        }));
        LOG.info("[smoke] Survival crafted ray in the workbench");
    }

    // Exercise both directions before the normal trip and the lost-ray return.
    private static void checkDanger() throws Exception {
        onServer(() -> {
            var p = serverPlayer();
            var slots = Microcosm.generator(p.serverLevel()).slots();
            int version = slots.version();
            int fire = p.getRemainingFireTicks();
            var attacker = p.getLastHurtByMob();
            try {
                p.setRemainingFireTicks(20);
                check(!Shrinking.start(p) && !Shrinking.onTrip(p), "ray protected a burning player");
                p.setRemainingFireTicks(fire);
                p.setLastHurtByMob(new Cow(EntityType.COW, p.serverLevel()));
                check(!Shrinking.start(p) && !Shrinking.onTrip(p), "ray protected a player in combat");
                check(p.setGameMode(GameType.ADVENTURE), "could not test Adventure travel");
                try {
                    check(!Shrinking.start(p) && !Shrinking.onTrip(p), "ray protected an Adventure player in combat");
                } finally {
                    p.setGameMode(GameType.SURVIVAL);
                }
                check(slots.version() == version, "refused ray reserved a slot");
            } finally {
                p.setRemainingFireTicks(fire);
                p.setLastHurtByMob(attacker);
            }
            return null;
        });
    }

    static void rayReady() throws Exception {
        await("ray ready", () -> call(() -> !mc().player.getCooldowns().isOnCooldown(RAY))
                && onServer(() -> !serverPlayer().getCooldowns().isOnCooldown(RAY)));
    }

    private static void shrink() throws Exception {
        rayReady();
        int before = Handoff.count;
        run(() -> {
            var inv = mc().player.getInventory();
            int slot = inv.findSlotMatchingItem(new ItemStack(RAY));
            check(slot >= 0 && slot < 9, "ray outside hotbar");
            inv.selected = slot;
            mc().player.setYRot(0);
            mc().player.setXRot(8);
            mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND);
        });
        landed(true, before);
    }

    static void landed(boolean small, int before) throws Exception {
        // The teleport packet can arrive before afterWorld starts holding the old picture.
        await(small ? "small world" : "full size", () -> onServer(() -> {
            var p = serverPlayer();
            return Shrinking.inside(p) == small && !Shrinking.onTrip(p) && p.onGround() && p.isAlive() && p.getScale() >= 0.999;
        }) && call(() -> {
            var p = mc().player;
            if (Shrinking.inside(p) != small || p.getScale() < 0.999 || !p.onGround()
                    || Handoff.count == before || Handoff.holding()) return false;
            // Assert on the first uncovered view we see. Waiting for meshes here would hide an early release.
            var world = ClientCubeWorld.current();
            check(world != null, "lost Cubic terrain on landing");
            var renderer = world.renderer();
            int visible = renderer.visibleMeshCount(), calls = renderer.drawCallCount();
            check(visible > 0 && calls > 0, "landed with " + visible + " visible meshes and " + calls + " draw calls");
            return true;
        }));
    }

    private void footsteps(BlockPos start) throws Exception {
        boolean enabled = call(Extras.GIANT_STEPS::on);
        float before = call(() -> Ambience.felt()[0]);
        int giants = call(GiantsClient::count);
        // Move under normal collision rules every server tick, without depending on a random pathfinding goal.
        var cow = onServer(() -> {
            var level = serverPlayer().serverLevel();
            var walker = new Cow(EntityType.COW, level) {
                int strides;

                @Override public void tick() {
                    super.tick();
                    if (strides < 50) {
                        move(MoverType.SELF, new Vec3(0.1, -0.08, 0));
                        if (onGround()) strides++;
                    }
                }
            };
            walker.setNoAi(true);
            walker.moveTo(start.getX() - 2, start.getY(), start.getZ() + 3.5, -90, 0);
            walker.move(MoverType.SELF, new Vec3(0, -0.08, 0));
            check(walker.onGround() && level.addFreshEntity(walker), "could not spawn cow on the strip");
            return walker;
        });
        try {
            run(() -> mc().player.setXRot(-12));
            await("walking cow in the small world", () -> call(() -> GiantsClient.count() > giants)
                    && onServer(() -> cow.strides >= 16));
            shot("03-giant");
            await("cow crossing the strip", () -> onServer(() -> cow.strides == 50 && cow.getX() > start.getX() + 2.9));
            int tick = call(() -> mc().player.tickCount);
            // The server sends every other tick. Allow the last position to interpolate on the client.
            await("last giant step", () -> call(() -> mc().player.tickCount >= tick + 6 && GiantsClient.count() > giants));
            float after = call(() -> Ambience.felt()[0]);
            LOG.info("[smoke] Survival giants {} -> {}, giant_steps={}, thuds {} -> {}", giants, call(GiantsClient::count), enabled, before, after);
            check(enabled ? after > before : after == before, "unexpected footstep count for giant_steps=" + enabled);
            if (EXPEDITION) giantFocus(cow);
        } finally {
            onServer(() -> { cow.discard(); return null; });
        }
    }

    private void giantFocus(Cow cow) throws Exception {
        // The strip spans sectors. Project the cow through the viewer's slot, just as the renderer does.
        AABB bounds = onServer(() -> {
            var p = serverPlayer();
            var slot = Microcosm.generator(p.serverLevel()).slots().atReal(p.getBlockX(), p.getBlockZ());
            var box = cow.getBoundingBox();
            return new AABB(slot.toRealX(box.minX), slot.toRealY(box.minY), slot.toRealZ(box.minZ),
                    slot.toRealX(box.maxX), slot.toRealY(box.maxY), slot.toRealZ(box.maxZ));
        });
        Vec3 chest = bounds.getCenter().add(0, bounds.getYsize() * 0.18, 0);
        boolean enabled = call(Extras.MACRO_FOCUS::on);
        var rotation = call(() -> mc().player.getRotationVector());
        double before = call(() -> TinyLens.seen()[1]);
        try {
            double face = call(() -> {
                var p = mc().player;
                check(mc().getCameraEntity() == p, "camera is not following the tiny player");
                p.lookAt(Anchor.EYES, chest);
                Vec3 eye = p.getEyePosition();
                return eye.distanceTo(bounds.clip(eye, chest).orElseThrow());
            });
            double[] far = settledFocus("cow", enabled);
            LOG.info("[smoke] Survival macro_focus={}, chest={}, face={}, hit={}, sharp {} -> {}", enabled, chest, face, far[3], before, far[1]);
            if (enabled) {
                check(Double.isFinite(far[3]) && Math.abs(far[3] - face) < 2
                                && Double.isFinite(far[1]) && far[1] > before && far[1] >= far[3],
                        "expected cow face at " + face + ", hit=" + far[3] + ", sharp=" + before + " -> " + far[1]);
            }
            shot("giant-in-focus");
            run(() -> mc().player.setXRot(90));
            double[] near = settledFocus("ground", false);
            var ground = call(() -> mc().player.pick(mc().player.blockInteractionRange(), 1, false));
            LOG.info("[smoke] Survival ground={}, hit={}, sharp {} -> {}", ground, near[3], far[1], near[1]);
            check(ground.getType() == HitResult.Type.BLOCK && Math.abs(near[1] - LensMath.sharpTo(0)) < 2
                    && (!enabled || near[1] < far[1]), "failed to refocus on " + ground + ", sharp=" + far[1] + " -> " + near[1]);
        } finally {
            run(() -> { mc().player.setYRot(rotation.y); mc().player.setXRot(rotation.x); });
        }
    }

    private static double[] settledFocus(String target, boolean expectGiant) throws Exception {
        int start = call(() -> mc().player.tickCount);
        // Each tick closes a quarter of the remaining gap. After 24 ticks less than 0.11% remains.
        await("focus on " + target, () -> call(() -> mc().player.tickCount - start >= 24));
        double[] seen = call(TinyLens::seen);
        if (!expectGiant) check(Double.isNaN(seen[3]), "unexpected giant at " + seen[3] + " looking at " + target
                + ", sharp=" + seen[1] + ", macro_focus=" + call(Extras.MACRO_FOCUS::on));
        return seen;
    }

    private void rain() throws Exception {
        int[] before = call(Weather::counts);
        onServer(() -> { serverPlayer().serverLevel().setWeatherParameters(0, 1200, true, false); return null; });
        try {
            await("rain in the small world", () -> call(() -> mc().level.getRainLevel(1) > 0.8F));
            if (FIELDWORK) Fieldwork.rain();
            boolean enabled = call(Extras.SMALL_RAIN::on);
            if (enabled) await("drops landing on the meadow", () -> call(() -> Weather.counts()[1] > before[1]));
            int[] after = call(Weather::counts);
            LOG.info("[smoke] Survival small_rain={}, drops {} -> {}, landed {} -> {}", enabled, before[0], after[0], before[1], after[1]);
            check(enabled ? after[0] > before[0] && after[1] > before[1] : after[0] == before[0], "unexpected rain over the meadow");
            shot("04-rain");
        } finally {
            onServer(() -> { serverPlayer().serverLevel().setWeatherParameters(1200, 0, false, false); return null; });
        }
    }

    private static void checkBoundary(BlockPos edge) {
        var level = serverPlayer().serverLevel();
        var cubes = CubicLevel.of(level);
        var generator = Microcosm.generator(level);
        for (int dz : new int[]{16, 22, 28}) {
            var base = edge.south(dz);
            var slot = generator.slots().atReal(base.getX(), base.getZ());
            check(slot != null && slot.equals(generator.slots().of(-4, 86, 0)), "wrong sector at " + base);
            int expected = 0, observed = 0;
            for (int dy = 0; dy <= InPlace.RELIEF; dy++) {
                var pos = base.above(dy);
                check(cubes.isLoaded(pos), "unloaded sand probe at " + pos);
                if (generator.real(slot, pos.getX(), pos.getY(), pos.getZ(), true).is(Blocks.SAND)) expected++;
                if (level.getBlockState(pos).is(Blocks.SAND)) observed++;
            }
            LOG.info("[smoke] Survival sand at {} expected {} observed {}", base, expected, observed);
            check(expected == 5 && observed == expected, "missing sand at " + base);
        }
    }

    private static BlockPos desertBuild(BlockPos start) throws Exception {
        // Cross the source boundary within the loaded cubes. Find actual, dry sand with a clear spot in reach.
        var feet = onServer(() -> {
            var p = serverPlayer();
            var level = p.serverLevel();
            var slot = Microcosm.generator(level).slots().atReal(p.getBlockX(), p.getBlockZ());
            BlockPos edge = BlockPos.containing(slot.toRealX(start.getX() + 0.5), slot.toRealY(start.getY()), slot.toRealZ(start.getZ() + 1));
            if (BOUNDARY) checkBoundary(edge);
            for (int z = 16; z <= 28; z++) for (int x = -6; x <= 6; x++) for (int y = InPlace.RELIEF; y >= 0; y--) {
                BlockPos floor = edge.offset(x, y, z);
                if (!level.getBlockState(floor).is(Blocks.SAND) || !level.getBlockState(floor.south(2)).is(Blocks.SAND)) continue;
                if (!BlockPos.betweenClosedStream(floor.above(), floor.above(2).south(2)).allMatch(level::isEmptyBlock)) continue;
                p.teleportTo(level, floor.getX() + 0.5, floor.getY() + 1, floor.getZ() + 0.5, 0, 39);
                return floor.above();
            }
            throw new IllegalStateException("no open sand near " + edge);
        });
        await("standing on sand", () -> call(() -> mc().player.blockPosition().equals(feet) && mc().player.onGround()
                && mc().level.getBlockState(feet.below()).is(Blocks.SAND)));
        earned("landscapes");
        check(!onServer(() -> done("build")), "earned build without placing a block");
        run(() -> {
            var p = mc().player;
            p.getInventory().selected = 1;
            check(p.getMainHandItem().is(Items.OAK_PLANKS), "missing plank");
            var hit = (BlockHitResult) p.pick(p.blockInteractionRange(), 1, false);
            check(hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(feet.south(2).below())
                    && hit.getDirection() == Direction.UP, "missed sand at " + feet + ", hit " + hit);
            mc().gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
        });
        BlockPos built = feet.south(2);
        await("plank placed and consumed", () -> onServer(() -> serverPlayer().serverLevel().getBlockState(built).is(Blocks.OAK_PLANKS)
                && serverPlayer().getInventory().countItem(Items.OAK_PLANKS) == 0));
        LOG.info("[smoke] Survival reached sand at {}, built at {}", feet, built);
        return built;
    }

    private ItemStack adventureRecovery() throws Exception {
        try {
            check(onServer(() -> serverPlayer().setGameMode(GameType.ADVENTURE)), "could not enter Adventure for recovery");
            await("Adventure rescue mode", () -> call(() -> mc().gameMode.getPlayerMode() == GameType.ADVENTURE));
            return recover();
        } finally {
            onServer(() -> serverPlayer().setGameMode(GameType.SURVIVAL));
            await("Survival restored", () -> onServer(() -> serverPlayer().gameMode.getGameModeForPlayer() == GameType.SURVIVAL)
                    && call(() -> mc().gameMode.getPlayerMode() == GameType.SURVIVAL));
        }
    }

    private ItemStack recover() throws Exception {
        var hint = new CompletableFuture<String>();
        if (ADVENTURE_RESCUE) run(() -> ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay && message.getContents() instanceof TranslatableContents text && text.getKey().equals("microcosm.discovery.rescue"))
                hint.complete(message.getString());
        }));
        int before = Handoff.count;
        var lost = onServer(() -> {
            var p = serverPlayer();
            // A marked ray no longer matches a fresh stack's components.
            int slot = FIELDWORK ? p.getInventory().selected : p.getInventory().findSlotMatchingItem(new ItemStack(RAY));
            check(slot >= 0 && p.getInventory().getItem(slot).is(RAY), "no ray to lose");
            var removed = p.getInventory().removeItem(slot, 1);
            check(removed.is(RAY) && p.getInventory().countItem(RAY) == 0, "ray still in inventory");
            p.inventoryMenu.broadcastChanges();
            return removed;
        });
        await("empty hands and no ray", () -> call(() -> mc().player.getInventory().countItem(RAY) == 0
                && mc().player.getMainHandItem().isEmpty() && mc().player.getOffhandItem().isEmpty()));
        if (ADVENTURE_RESCUE) {
            // Give the discovery hint time to arrive before the crouch countdown takes over the action bar.
            await("Adventure lost-ray hint", hint::isDone);
            LOG.info("[smoke] Adventure rescue hint received: {}", hint.join());
            shot("adventure-rescue-hint");
        }
        try {
            run(() -> {
                mc().player.setXRot(-90);
                mc().options.keyShift.setDown(true);
            });
            await("crouching and looking up", () -> onServer(() -> {
                var p = serverPlayer();
                return p.isShiftKeyDown() && p.getXRot() < -89 && p.getInventory().countItem(RAY) == 0
                        && p.getMainHandItem().isEmpty() && p.getOffhandItem().isEmpty();
            }));
            int first = onServer(() -> serverPlayer().tickCount);
            await("partial recovery hold", () -> onServer(() -> serverPlayer().tickCount - first >= 20));
            run(() -> mc().options.keyShift.setDown(false));
            int release = onServer(() -> serverPlayer().tickCount);
            await("release of crouch", () -> onServer(() -> !serverPlayer().isShiftKeyDown() && serverPlayer().tickCount - release >= 3));
            check(onServer(() -> Shrinking.inside(serverPlayer()) && !Shrinking.onTrip(serverPlayer())), "a brief crouch triggered recovery");

            int start = onServer(() -> serverPlayer().tickCount);
            run(() -> mc().options.keyShift.setDown(true));
            await("lost-ray recovery", () -> onServer(() -> Shrinking.onTrip(serverPlayer()) || !Shrinking.inside(serverPlayer())));
            int held = onServer(() -> serverPlayer().tickCount) - start;
            check(held + 1 >= 60, "recovered too soon after resuming crouch for " + held + " ticks");
            LOG.info("[smoke] Survival empty-handed growth detected after {} ticks", held);
        } finally {
            run(() -> {
                mc().options.keyShift.setDown(false);
                mc().player.setXRot(20);
            });
        }
        landed(false, before);
        // A return teleport can restore the upward recovery pitch. Aim at the sand after landing.
        run(() -> mc().player.setXRot(20));
        return lost;
    }

    // At noon the meadow and sand both have more green than blue. Sample below the crosshair,
    // above the hotbar and left of the ray so even a block outline against empty sky fails.
    private static void checkGround(Path file) throws Exception {
        var image = ImageIO.read(file.toFile());
        int w = image.getWidth(), h = image.getHeight(), ground = 0, samples = 0;
        for (int y = h * 2 / 3; y < h * 4 / 5; y += 4) for (int x = w / 4; x < w * 3 / 5; x += 4) {
            int rgb = image.getRGB(x, y);
            if ((rgb >> 8 & 255) > (rgb & 255) + 12) ground++;
            samples++;
        }
        check(ground > samples / 2, file + " shows too little ground (" + ground + "/" + samples + " samples)");
    }

    Path shot(String name) throws Exception {
        String file = "survival-" + name + ".png";
        int tick = call(() -> mc().player.tickCount);
        await("frame for " + file, () -> call(() -> mc().player.tickCount >= tick + 2 && !Handoff.holding()));
        var saved = new CompletableFuture<String>();
        run(() -> Screenshot.grab(out.toFile(), file, mc().getMainRenderTarget(), message -> saved.complete(message.getString())));
        String result = saved.get(30, TimeUnit.SECONDS);
        Path path = out.resolve("screenshots").resolve(file);
        check(Files.size(path) > 0, result);
        LOG.info("[smoke] Survival saved {}", file);
        return path;
    }

    static void await(String what, Callable<Boolean> ready) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(90);
        while (!ready.call()) {
            check(System.nanoTime() < end, "timed out waiting for " + what);
            Thread.sleep(100);
        }
    }

    static void check(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }
}
