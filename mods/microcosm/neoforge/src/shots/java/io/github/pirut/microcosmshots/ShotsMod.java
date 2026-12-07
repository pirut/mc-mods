package io.github.pirut.microcosmshots;

import io.github.pirut.microcosm.neoforge.MicrocosmNeoForge;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Plays a real client through Microcosm and saves screenshots along the way, then quits: makes a world, lays out a
 * patch of each block that has a biome, shrinks with the Shrink Ray, looks around the small world, and grows back.
 * Runs only when MICROCOSM_SHOTS_OUT is set (the CI workflow sets it); it is never in a release jar.
 */
@Mod("microcosmshots")
public final class ShotsMod {
    static final Logger LOG = LoggerFactory.getLogger("microcosmshots");
    private final Path out;
    private int titleTicks;
    private boolean started;
    private volatile String pendingName;
    private volatile CompletableFuture<Void> pendingDone;
    private int frames;
    private int failures;
    /** Set while the HUD is left out of the picture (the hand stays). */
    private static volatile boolean noHud;
    /** For the teaser's close look: the field of view in degrees, and the hand left out; NaN when the game's own. */
    private static volatile double fov = Double.NaN;
    private static volatile boolean noHand;

    /** Set when this run films a video of play instead of taking the screenshots. */
    private Film film;

    public ShotsMod(IEventBus modBus) {
        String dir = System.getenv("MICROCOSM_SHOTS_OUT");
        out = dir == null ? null : Path.of(dir);
        if (out == null) return;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> frame());
        // The teaser has no HUD but keeps the hand, which the game's own hide-the-HUD key would hide too.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderGuiEvent.Pre.class, e -> { if (noHud) e.setCanceled(true); });
        // In a window this narrow the hand would sit off the right edge: it is brought in where it can be seen.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderHandEvent.class, e -> {
            if (noHand) e.setCanceled(true);
            else if (noHud && e.getHand() == InteractionHand.MAIN_HAND) e.getPoseStack().translate(-0.34, 0.06, 0);
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ViewportEvent.ComputeFov.class, e -> {
            double to = fov;
            if (!Double.isNaN(to) && e.usedConfiguredFov()) e.setFOV(to);
        });
        String filming = System.getenv("MICROCOSM_FILM");
        if (filming != null && !filming.isEmpty()) film = new Film(out);
    }

    private void tick() {
        if (started) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            if (++titleTicks < 40) return;
            started = true;
            Thread t = new Thread(this::run, "Microcosm screenshots");
            t.setDaemon(true);
            t.start();
        }
    }

    private void frame() {
        if (pendingName == null) return;
        if (++frames < 4) return;
        String name = pendingName;
        CompletableFuture<Void> done = pendingDone;
        pendingName = null;
        Minecraft mc = Minecraft.getInstance();
        try {
            Screenshot.grab(out.toFile(), name + ".png", mc.getMainRenderTarget(), m -> {});
            done.complete(null);
        } catch (Throwable t) {
            done.completeExceptionally(t);
        }
    }

    private void shot(String name) throws Exception {
        Thread.sleep(300);
        CompletableFuture<Void> done = new CompletableFuture<>();
        frames = 0;
        pendingDone = done;
        pendingName = name;
        done.get(120, TimeUnit.SECONDS);
        LOG.info("[shots] saved {} {}", name, where());
    }

    /** Where the player is and how big, for the log next to each screenshot. */
    private static String where() {
        try {
            return call(() -> {
                var p = mc().player;
                if (p == null) return "(no player)";
                BlockPos below = BlockPos.containing(p.getX(), p.getY() - 0.2, p.getZ());
                return String.format("at %.1f %.1f %.1f scale %.4f on %s ground=%s fps=%d", p.getX(), p.getY(), p.getZ(), p.getScale(),
                        p.level().getBlockState(below).getBlock(), p.onGround(), mc().getFps());
            });
        } catch (Exception e) {
            return "(unknown: " + e + ")";
        }
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static <T> T call(Callable<T> c) throws Exception {
        try {
            return mc().submit(() -> {
                try {
                    return c.call();
                } catch (Exception e) {
                    throw new CompletionException(e);
                }
            }).get(120, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new RuntimeException(e.getCause());
        }
    }

    private static void run(Runnable r) throws Exception {
        call(() -> {
            r.run();
            return null;
        });
    }

    private interface OnServer {
        void run(ServerLevel level, ServerPlayer player) throws Exception;
    }

    private static void server(OnServer work) throws Exception {
        var server = mc().getSingleplayerServer();
        server.submit(() -> {
            try {
                work.run(server.overworld(), server.getPlayerList().getPlayers().get(0));
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }).get(120, TimeUnit.SECONDS);
    }

    private static void waitFor(String what, long ms, BooleanSupplier ok) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!ok.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("timed out waiting for " + what);
            Thread.sleep(100);
        }
    }

    private static boolean press(Screen screen, String key) {
        for (var child : screen.children()) {
            if (child instanceof Button b && b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key)) {
                b.onPress();
                return true;
            }
        }
        return false;
    }

    /** The way, of eight, in which the small ground ahead of a small player stays level longest: a yaw. */
    private static float openWay() {
        var p = mc().player;
        var terrain = io.github.pirut.microcosm.InPlace.terrain(p.level());
        int scale = io.github.pirut.microcosm.MicroSpace.SCALE;
        int fx = (int) Math.floor(p.getX() * scale), fy = (int) Math.floor(p.getY() * scale + 0.01), fz = (int) Math.floor(p.getZ() * scale);
        float best = -45;
        int bestRun = -1;
        for (int i = 0; i < 8; i++) {
            float yaw = -180 + 45 * i;
            double dx = -Math.sin(Math.toRadians(yaw)), dz = Math.cos(Math.toRadians(yaw));
            int run = 0;
            for (int d = 1; d <= 8; d++) {
                int x = fx + (int) Math.round(dx * d), z = fz + (int) Math.round(dz * d);
                boolean floor = io.github.pirut.microcosm.InPlace.solid(p.level(), terrain, x, fy - 1, z);
                boolean clear = !io.github.pirut.microcosm.InPlace.solid(p.level(), terrain, x, fy, z) && !io.github.pirut.microcosm.InPlace.solid(p.level(), terrain, x, fy + 1, z);
                if (!floor || !clear) break;
                run++;
            }
            if (run > bestRun) {
                bestRun = run;
                best = yaw;
            }
        }
        return best;
    }

    private static double scale() {
        var p = mc().player;
        return p == null ? 1 : p.getScale();
    }

    private static void look(float yaw, float pitch) throws Exception {
        server((level, p) -> p.teleportTo(level, p.getX(), p.getY(), p.getZ(), yaw, pitch));
        Thread.sleep(700);
    }

    private static void camera(CameraType type) throws Exception {
        run(() -> mc().options.setCameraType(type));
    }

    private interface Stage {
        void run() throws Exception;
    }

    /** One part of the tour. A part that fails is logged and the tour goes on, so one fault does not hide the rest. */
    private void stage(String name, Stage stage) {
        try {
            LOG.info("[shots] stage {}", name);
            stage.run();
        } catch (Throwable t) {
            failures++;
            LOG.error("[shots] stage {} failed {}", name, where(), t);
        }
    }

    private void run() {
        try {
            Files.createDirectories(out.resolve("screenshots"));
            String duo = System.getenv("MICROCOSM_DUO");
            if (duo != null && !duo.isEmpty()) duo(duo);
            else script();
            Files.writeString(out.resolve("done"), failures == 0 ? "ok" : "failed: " + failures + " stages");
        } catch (Throwable t) {
            LOG.error("[shots] failed", t);
            try {
                Files.writeString(out.resolve("done"), "failed: " + t);
            } catch (Exception ignored) {
            }
        } finally {
            try {
                run(() -> mc().stop());
            } catch (Exception e) {
                Runtime.getRuntime().halt(0);
            }
        }
    }

    private static void lookNow(float yaw, float pitch) {
        var p = mc().player;
        if (p == null) return;
        p.setYRot(yaw);
        p.yRotO = yaw;
        p.setXRot(pitch);
        p.xRotO = pitch;
        p.yHeadRot = yaw;
        p.yHeadRotO = yaw;
        p.yBodyRot = yaw;
        p.yBodyRotO = yaw;
        p.yBob = p.yBobO = yaw;
        p.xBob = p.xBobO = pitch;
    }

    private static double ease(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** A short film of play: shrink beside some animals, look round, see them as giants, build, grow back. */
    /** What the player has on them, as the client knows it. */
    private static String carrying() {
        StringBuilder all = new StringBuilder();
        var inventory = mc().player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) all.append(stack.getCount()).append(' ').append(stack.getItem()).append(", ");
        }
        return all.toString();
    }

    /**
     * The shots of a teaser for a phone screen: no HUD, a tall window, a smooth clock. Each shot is its own clip, cut
     * and set to music afterwards.
     */
    private void teaser() throws Exception {
        BlockPos start = this.start;
        camera(CameraType.FIRST_PERSON);
        Thread.sleep(4000);
        run(() -> {
            mc().getToasts().clear();
            noHud = true;
            film.stepClock();
        });
        // A. The close look: at full size, the eye closes in on one block's top until the trees on it are seen.
        // A meadow of its own away from where the animals go, so nothing stands between the eye and the block.
        server((level, p) -> {
            for (BlockPos at : BlockPos.betweenClosed(start.offset(-15, -1, -4), start.offset(-6, -1, 4))) {
                level.setBlock(at, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                level.setBlock(at.below(), net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState(), 3);
                for (int up = 1; up <= 4; up++) level.setBlock(at.above(up), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            p.teleportTo(level, start.getX() - 13.5, start.getY(), start.getZ() + 0.5, -90, 30);
            level.setDayTime(1500);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        });
        film.sleep(4000);
        // One block of podzol in the meadow: its small world is a spruce forest, whose tops stand out of the block.
        BlockPos[] target = {start.offset(-10, -1, 0)};
        server((level, p) -> level.setBlock(target[0], net.minecraft.world.level.block.Blocks.PODZOL.defaultBlockState(), 3));
        film.sleep(3000);
        double[] most = call(() -> io.github.pirut.microcosm.client.MiniWorlds.treesOn(target[0]));
        if (most == null) most = new double[] {0, target[0].getX() + 0.5, target[0].getY() + 1, target[0].getZ() + 0.5};
        LOG.info("[shots] teaser: close look at {} trees {}", target[0], java.util.Arrays.toString(most));
        if (target[0] != null) {
            BlockPos on = target[0];
            // Stood three blocks off, with the plants on the block and in the way cleared.
            server((level, p) -> {
                level.setBlock(on.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                BlockPos stand = on.offset(-3, 0, 0);
                for (int up = 1; up <= 3; up++) {
                    for (int dx = 1; dx <= 3; dx++) level.setBlock(on.offset(-dx, up, 0), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                }
                if (level.getBlockState(stand).isAir()) level.setBlock(stand, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                p.teleportTo(level, stand.getX() + 0.5, stand.getY() + 1, stand.getZ() + 0.5, -90, 30);
            });
            film.sleep(8000);
            double[] now = call(() -> io.github.pirut.microcosm.client.MiniWorlds.treesOn(on));
            if (now != null && now[0] > 0) most = now;
            LOG.info("[shots] teaser: close look, stood by it: trees {}", java.util.Arrays.toString(most));
            double tx = most[1], ty = most[2], tz = most[3];
            run(() -> noHand = true);
            film.start("a-look", t -> {
                var eye = mc().player.getEyePosition();
                double dx = tx - eye.x, dy = ty - eye.y, dz = tz - eye.z;
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)), pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
                // Closing in slowly at first, then all the way: a field of view a few degrees across at the end.
                double k = ease(Math.clamp((t - 0.8) / 7.5, 0, 1));
                fov = 70 * Math.pow(1.1 / 70, k);
                lookNow(yaw + (float) (0.25 * Math.sin(t * 0.7) * (1 - k * 0.8)), pitch + (float) (0.2 * Math.sin(t * 0.5)));
            });
            film.sleep(10_000);
            film.stop();
            run(() -> {
                fov = Double.NaN;
                noHand = false;
            });
            server((level, p) -> p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 90, 0));
            film.sleep(3000);
        }


        server((level, p) -> {
            var cow = net.minecraft.world.entity.EntityType.COW.create(level);
            cow.moveTo(start.getX() + 2.5, start.getY(), start.getZ() + 1.5, 120, 0);
            cow.setNoAi(true);
            level.addFreshEntity(cow);
            var villager = net.minecraft.world.entity.EntityType.VILLAGER.create(level);
            villager.moveTo(start.getX() + 3.5, start.getY(), start.getZ() - 0.5, 90, 0);
            villager.setNoAi(true);
            level.addFreshEntity(villager);
            var sheep = net.minecraft.world.entity.EntityType.SHEEP.create(level);
            sheep.moveTo(start.getX() + 2.5, start.getY(), start.getZ() - 2.0, 60, 0);
            sheep.setNoAi(true);
            level.addFreshEntity(sheep);
            // Plain meadow between the player and the camera in front of them, so the shrink is seen across grass.
            for (BlockPos at : BlockPos.betweenClosed(start.offset(-5, -1, -3), start.offset(-1, -1, 3))) {
                level.setBlock(at, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                level.setBlock(at.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                level.setBlock(at.above(2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 90, 0);
            p.getInventory().setItem(2, new ItemStack(net.minecraft.world.item.Items.OAK_PLANKS, 64));
            p.getInventory().setItem(3, new ItemStack(net.minecraft.world.item.Items.IRON_SHOVEL));
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            level.setDayTime(1500);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        });
        camera(CameraType.FIRST_PERSON);
        film.sleep(4000);
        run(() -> mc().getToasts().clear());
        film.sleep(1000);

        // B. Shrink, seen from the front: the animals behind tower up as the player gets small.
        camera(CameraType.THIRD_PERSON_FRONT);
        film.start("b-shrink", t -> lookNow((float) (90 - 15 * Math.sin(t * 0.35)), (float) (8 - 4 * ease(t / 9))));
        film.sleep(1200);
        run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
        for (int i = 0; i < 40 && call(() -> scale()) > 0.0079; i++) {
            film.sleep(250);
            LOG.info("[shots] teaser: shrinking, scale {} feet y {} camera {} eye {}", call(() -> scale()), call(() -> mc().player.getY()),
                    call(() -> mc().gameRenderer.getMainCamera().getPosition()), call(() -> mc().player.getEyePosition()));
        }
        waitFor("small", 600_000, () -> scale() <= 0.0079);
        film.sleep(1500);
        film.stop();
        LOG.info("[shots] teaser: small {} cubes {}", where(), java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.SmallCubes.counts())));

        // C. From the ground: the animals as giants, the cow walking right over the player.
        camera(CameraType.FIRST_PERSON);
        server((level, p) -> {
            for (var cow : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, p.getBoundingBox().inflate(6))) {
                cow.setNoAi(false);
                cow.getNavigation().moveTo(p.getX() - 4, p.getY(), p.getZ() - 1.5, 0.7);
            }
        });
        film.start("c-giants", t -> lookNow((float) (-140 + 70 * ease(t / 6)), (float) (-28 + 8 * Math.sin(t * 0.6))));
        film.sleep(6000);
        film.stop();

        // H. Looking up at the villager from its feet: the eye rises slowly up the giant to its face.
        server((level, p) -> {
            for (var villager : level.getEntitiesOfClass(net.minecraft.world.entity.npc.Villager.class, p.getBoundingBox().inflate(8))) {
                villager.setYRot(90);
                villager.yHeadRot = 90;
                villager.yBodyRot = 90;
            }
        });
        double[] giant = call(() -> {
            var near = mc().level.getEntitiesOfClass(net.minecraft.world.entity.npc.Villager.class, mc().player.getBoundingBox().inflate(8));
            if (near.isEmpty()) return null;
            var v = near.get(0);
            return new double[] {v.getX(), v.getY(), v.getZ(), v.getEyeY()};
        });
        LOG.info("[shots] teaser: villager {}", giant == null ? null : java.util.Arrays.toString(giant));
        if (giant != null) {
            film.start("h-villager", t -> {
                var eye = mc().player.getEyePosition();
                double dx = giant[0] - eye.x, dz = giant[2] - eye.z, flat = Math.hypot(dx, dz);
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                // From its feet up to its face, slowly, ending on the face.
                double y = giant[1] + 0.1 + (giant[3] - giant[1] - 0.1) * ease(t / 6.5);
                float pitch = (float) -Math.toDegrees(Math.atan2(y - eye.y, flat));
                lookNow(yaw + (float) (1.5 * Math.sin(t * 0.4)), pitch);
            });
            film.sleep(8000);
            film.stop();
        }

        // D. Run off across the small world, from behind.
        camera(CameraType.THIRD_PERSON_BACK);
        film.start("d-run", t -> lookNow((float) (-45 + 10 * Math.sin(t * 0.5)), 12));
        run(() -> {
            mc().options.keyUp.setDown(true);
            mc().options.keySprint.setDown(true);
            mc().options.keyJump.setDown(true);
        });
        film.sleep(5000);
        run(() -> {
            mc().options.keyUp.setDown(false);
            mc().options.keySprint.setDown(false);
            mc().options.keyJump.setDown(false);
        });
        film.sleep(700);
        film.stop();

        // E. Dig into the ground and build: the grass on a dug block goes with it.
        camera(CameraType.FIRST_PERSON);
        server((level, p) -> p.getInventory().selected = 3);
        run(() -> mc().player.getInventory().selected = 3);
        // Faces the way the small ground runs on level, so the digging is not done against a step of the ground.
        float facing = call(() -> openWay());
        LOG.info("[shots] teaser: digging facing {}", facing);
        film.start("e-build", t -> lookNow((float) (facing + 12 * Math.sin(t * 0.9)), (float) (40 + 6 * Math.sin(t * 0.7))));
        film.sleep(500);
        io.github.pirut.microcosm.client.TinyReach.held = true;
        film.sleep(2500);
        LOG.info("[shots] teaser: particles while digging {}", call(() -> mc().particleEngine.countParticles()));
        film.sleep(2500);
        io.github.pirut.microcosm.client.TinyReach.held = false;
        server((level, p) -> p.getInventory().selected = 2);
        run(() -> mc().player.getInventory().selected = 2);
        for (int i = 0; i < 8; i++) {
            call(() -> io.github.pirut.microcosm.client.TinyReach.use());
            film.sleep(300);
        }
        film.sleep(1000);
        film.stop();
        LOG.info("[shots] teaser: carrying after digging and building: {}", call(() -> carrying()));

        // G. Grow back, from the front, with no full-size grass blades in the camera's way.
        server((level, p) -> {
            p.getInventory().selected = 0;
            BlockPos feet = p.blockPosition();
            for (BlockPos at : BlockPos.betweenClosed(feet.offset(-2, 0, -2), feet.offset(2, 1, 2))) {
                if (level.getBlockState(at).canBeReplaced() && !level.getBlockState(at).isAir() && level.getFluidState(at).isEmpty()) level.removeBlock(at, false);
            }
        });
        run(() -> mc().player.getInventory().selected = 0);
        camera(CameraType.THIRD_PERSON_FRONT);
        film.start("g-grow", t -> lookNow((float) (135 + 10 * Math.sin(t * 0.4)), 6));
        film.sleep(800);
        run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
        waitFor("full size", 600_000, () -> scale() >= 0.999);
        film.sleep(2000);
        film.stop();
        LOG.info("[shots] teaser done {}", where());
    }

    private void film() throws Exception {
        BlockPos start = this.start;
        long patient = 1_200_000;
        server((level, p) -> {
            var cow = net.minecraft.world.entity.EntityType.COW.create(level);
            cow.moveTo(start.getX() + 2.5, start.getY(), start.getZ() + 2.5, 135, 0);
            level.addFreshEntity(cow);
            var villager = net.minecraft.world.entity.EntityType.VILLAGER.create(level);
            villager.moveTo(start.getX() + 3.5, start.getY(), start.getZ() + 0.5, 90, 0);
            villager.setNoAi(true);
            level.addFreshEntity(villager);
            var sheep = net.minecraft.world.entity.EntityType.SHEEP.create(level);
            sheep.moveTo(start.getX() + 2.5, start.getY(), start.getZ() - 1.5, 45, 0);
            level.addFreshEntity(sheep);
            level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, start.getX() + 3.5, start.getY(), start.getZ() + 1.5,
                    new ItemStack(net.minecraft.world.item.Items.DIAMOND), 0, 0, 0));
            p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, -90, 12);
        });
        camera(CameraType.FIRST_PERSON);
        Thread.sleep(4000);
        run(() -> {
            mc().getToasts().clear();
            film.stepClock();
        });
        film.sleep(1000);

        // 0. The tiny worlds on the blocks, seen at full size.
        LOG.info("[shots] film: blocks with a tiny world in sight: {}", io.github.pirut.microcosm.client.MiniWorlds.count());
        run(() -> mc().options.fov().set(30));
        film.start("0-tiny", t -> lookNow((float) (-135 + 50 * ease(t / 4.5)), (float) (62 - 22 * ease(t / 4.5))));
        film.sleep(4500);
        film.stop();
        run(() -> mc().options.fov().set(70));
        film.sleep(300);

        // 1. Shrink where you stand, looking at the animals: they and the grass tower up, and the small world comes up underfoot.
        film.start("1-shrink", t -> lookNow((float) (-110 + 40 * ease(t / 3)), 12));
        film.sleep(1500);
        long began = System.nanoTime();
        run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
        try {
            waitFor("small", 300_000, () -> scale() <= 0.0079);
        } catch (IllegalStateException slow) {
            // Too slow to be right: say what the game is busy with.
            for (int sample = 0; sample < 6; sample++) {
                for (var entry : Thread.getAllStackTraces().entrySet()) {
                    String name = entry.getKey().getName();
                    if (!name.equals("Render thread") && !name.equals("Server thread")) continue;
                    StringBuilder at = new StringBuilder();
                    StackTraceElement[] stack = entry.getValue();
                    for (int i = 0; i < Math.min(18, stack.length); i++) at.append(" < ").append(stack[i].getClassName().replaceAll(".*\\.", "")).append('.').append(stack[i].getMethodName()).append(':').append(stack[i].getLineNumber());
                    LOG.info("[shots] busy {} {}:{}", sample, name, at);
                }
                Thread.sleep(700);
            }
            throw slow;
        } finally {
            LOG.info("[shots] film: shrinking took {} s of real time for {} s of film; size now {}", (System.nanoTime() - began) / 1_000_000_000L, film.elapsed(), scale());
        }
        double arrived = film.elapsed();
        film.each = t -> lookNow((float) (-70 + 25 * ease((t - arrived) / 4)), (float) (12 - 22 * ease((t - arrived) / 4)));
        film.sleep(3000);
        film.stop();
        LOG.info("[shots] film: small {} on ground {}", where(), call(() -> mc().player.onGround()));

        LOG.info("[shots] film: small cubes on arrival (spaces shown, meshes, spaces coming, cubes waiting): {}",
                java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.SmallCubes.counts())));
        // 2. Look all the way round from the ground.
        film.start("2-around", t -> lookNow((float) (-45 + 36 * t), (float) (-6 - 10 * Math.sin(t * 0.7))));
        film.sleep(6000);
        film.stop();

        // 3. Walk off across the small world, jumping what is in the way.
        film.start("3-walk", t -> lookNow((float) (-45 + 8 * Math.sin(t * 0.5)), 6));
        run(() -> {
            mc().options.keyUp.setDown(true);
            mc().options.keyJump.setDown(true);
        });
        for (int second = 1; second <= 6; second++) {
            film.sleep(1000);
            LOG.info("[shots] film: walking, second {}: {} {} {} on ground {}", second,
                    call(() -> mc().player.getX() * 128), call(() -> mc().player.getY() * 128), call(() -> mc().player.getZ() * 128),
                    call(() -> mc().player.onGround()));
        }
        run(() -> {
            mc().options.keyUp.setDown(false);
            mc().options.keyJump.setDown(false);
        });
        film.sleep(600);
        film.stop();
        LOG.info("[shots] film: walked to {} on ground {}", where(), call(() -> mc().player.onGround()));

        // 3b. Dig into the small ground, then build on it with planks.
        server((level, p) -> p.getInventory().setItem(2, new ItemStack(net.minecraft.world.item.Items.OAK_PLANKS, 64)));
        film.start("4-build", t -> lookNow((float) (-45 + 14 * Math.sin(t * 1.3)), (float) (36 + 9 * Math.sin(t * 0.9))));
        film.sleep(900);
        // In survival: the ground takes time to break by hand, and what it drops is kept.
        server((level, p) -> p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL));
        film.sleep(300);
        io.github.pirut.microcosm.client.TinyReach.held = true;
        for (int i = 0; i < 16; i++) {
            int[] at = call(() -> io.github.pirut.microcosm.client.TinyReach.target());
            LOG.info("[shots] film: digging at {}, {} of the way", at == null ? "nothing" : at[0] + " " + at[1] + " " + at[2],
                    call(() -> io.github.pirut.microcosm.client.TinyReach.progress()));
            film.sleep(500);
        }
        io.github.pirut.microcosm.client.TinyReach.held = false;
        film.sleep(300);
        LOG.info("[shots] film: carrying after digging: {}", call(() -> carrying()));
        server((level, p) -> p.getInventory().selected = 2);
        run(() -> mc().player.getInventory().selected = 2);
        film.sleep(500);
        for (int i = 0; i < 10; i++) {
            int[] at = call(() -> io.github.pirut.microcosm.client.TinyReach.target());
            boolean did = call(() -> io.github.pirut.microcosm.client.TinyReach.use());
            LOG.info("[shots] film: build {} against {}: {}", i, at == null ? "nothing" : at[0] + " " + at[1] + " " + at[2], did);
            film.sleep(350);
        }
        film.sleep(1500);
        film.stop();
        LOG.info("[shots] film: carrying after building: {}", call(() -> carrying()));
        server((level, p) -> p.setGameMode(net.minecraft.world.level.GameType.CREATIVE));
        LOG.info("[shots] film: block spaces with something placed or dug: {}", io.github.pirut.microcosm.client.TinyBuilds.count());
        LOG.info("[shots] film: small cubes after building: {}", java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.SmallCubes.counts())));
        server((level, p) -> p.getInventory().selected = 0);
        run(() -> mc().player.getInventory().selected = 0);
        film.sleep(300);

        // 4b. Across the edge of a block into the next block's small world, then all the way round: where JR saw
        // the small world change and load in jerks.
        server((level, p) -> p.teleportTo(level, Math.floor(p.getX()) + 0.95, p.getY() + 3.0 / 128, Math.floor(p.getZ()) + 0.5, -90, 6));
        film.sleep(1500);
        film.start("6-edge", t -> lookNow((float) (-90 + 6 * Math.sin(t * 0.6)), 4));
        run(() -> {
            mc().options.keyUp.setDown(true);
            mc().options.keyJump.setDown(true);
        });
        for (int half = 1; half <= 10; half++) {
            film.sleep(500);
            LOG.info("[shots] film: edge, {} s: at {} small cubes {}", half / 2.0, where(), java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.SmallCubes.counts())));
        }
        run(() -> {
            mc().options.keyUp.setDown(false);
            mc().options.keyJump.setDown(false);
        });
        film.sleep(1500);
        film.stop();
        film.start("7-turn", t -> lookNow((float) (-90 + 120 * t), (float) (10 * Math.sin(t * 1.1))));
        film.sleep(3000);
        film.stop();

        // 4. Grow back, on the same spot.
        film.start("5-grow", t -> lookNow(-45, (float) (6 + 14 * ease(t / 2))));
        film.sleep(2200);
        run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
        waitFor("full size", 480_000, () -> scale() >= 0.999);
        film.sleep(2500);
        film.stop();
        LOG.info("[shots] film done {}", where());
    }

    /** A stone tower with a red roof and a gold-tipped spire, a dozen blocks from these feet, built as a small player would. */
    private static void tower(ServerLevel level, BlockPos feet) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = -6; y <= 52; y++) for (int dx = 0; dx < 22; dx++) for (int dz = 0; dz < 22; dz++) {
            boolean wall = dx == 0 || dz == 0 || dx == 21 || dz == 21;
            boolean roof = y == 52 || y == 40 && dx > 0 && dz > 0;
            boolean window = y % 12 > 6 && (dx % 6 == 3 || dz % 6 == 3);
            if (!(wall || roof) || window && !roof) continue;
            Block block = y == 52 ? Blocks.RED_WOOL : y > 44 && (dx + dz) % 2 == 0 ? Blocks.AIR : y % 12 == 0 ? Blocks.POLISHED_ANDESITE : Blocks.STONE_BRICKS;
            if (block == Blocks.AIR) continue;
            pos.set(feet.getX() + 12 + dx, feet.getY() + y, feet.getZ() + 12 + dz);
            level.setBlock(pos, block.defaultBlockState(), 2);
            io.github.pirut.microcosm.TinyWorld.built(level, pos);
        }
        for (int y = 53; y < 70; y++) {
            pos.set(feet.getX() + 23, feet.getY() + y, feet.getZ() + 23);
            level.setBlock(pos, (y == 69 ? Blocks.GOLD_BLOCK : Blocks.OAK_FENCE).defaultBlockState(), 2);
            io.github.pirut.microcosm.TinyWorld.built(level, pos);
        }
    }

    /** The patch of blocks the tour shrinks onto: a grass block in the middle, and round it one of each kind of ground. */
    private static final Block[][] PATCH = {
            {Blocks.STONE, Blocks.GRAVEL, Blocks.DEEPSLATE, Blocks.SNOW_BLOCK, Blocks.PACKED_ICE, Blocks.SNOW_BLOCK, Blocks.PODZOL},
            {Blocks.GRANITE, Blocks.STONE, Blocks.MOSS_BLOCK, Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.PODZOL, Blocks.OAK_LOG},
            {Blocks.NETHERRACK, Blocks.CRIMSON_NYLIUM, Blocks.MOSS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.MYCELIUM, Blocks.MYCELIUM},
            {Blocks.SOUL_SAND, Blocks.WARPED_NYLIUM, Blocks.WATER, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT},
            {Blocks.BASALT, Blocks.WATER, Blocks.WATER, Blocks.SAND, Blocks.GRASS_BLOCK, Blocks.MUD, Blocks.CLAY},
            {Blocks.END_STONE, Blocks.SCULK, Blocks.SAND, Blocks.SAND, Blocks.RED_SAND, Blocks.ORANGE_TERRACOTTA, Blocks.OAK_PLANKS},
            {Blocks.OBSIDIAN, Blocks.END_STONE, Blocks.SANDSTONE, Blocks.SAND, Blocks.RED_SANDSTONE, Blocks.RED_SAND, Blocks.WHITE_WOOL},
    };
    private static final int REACH = PATCH.length / 2;

    /** Flies to the air over a block of the patch (counted from the middle one) and takes a screenshot looking across it. */
    private void visit(String name, int dx, int dz, float yaw) throws Exception {
        double[] home = this.home;
        server((level, p) -> p.teleportTo(level, home[0] + dx * 128.0, home[1] + 34, home[2] + dz * 128.0, yaw, 22));
        Thread.sleep(9000);
        shot(name);
    }

    /** Where the player stood in the normal world when the patch was laid. */
    private volatile BlockPos start;

    /** Where the player first stood in the small world: the middle of the patch's middle block. */
    private double[] home;

    // ---------------------------------------------------------------------------------------------------------------
    // Two players on a dedicated server (.github/workflows/microcosm-duo.yml): "small" shrinks and digs while "big"
    // watches from full size, then big shrinks beside small. Each client runs this with its own role; they keep step
    // through marker files in a shared folder.
    // ---------------------------------------------------------------------------------------------------------------

    private static Path sync() {
        return Path.of(System.getenv("MICROCOSM_DUO_SYNC"));
    }

    private static void mark(String what) throws Exception {
        Files.writeString(sync().resolve(what), "1");
        LOG.info("[shots] duo: marked {}", what);
    }

    private static void await(String what, long ms) throws Exception {
        waitFor("mark " + what, ms, () -> Files.exists(sync().resolve(what)));
        LOG.info("[shots] duo: saw {}", what);
    }

    private static void command(String command) throws Exception {
        run(() -> mc().player.connection.sendCommand(command));
        Thread.sleep(400);
    }

    /** Picks a hotbar slot as the player would: the server is told at once. */
    private static void select(int slot) throws Exception {
        run(() -> {
            mc().player.getInventory().selected = slot;
            mc().player.connection.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(slot));
        });
        Thread.sleep(300);
    }

    /** Whether the small blocks at a player's feet and head are solid, as this client works them out. */
    private static String stuck() throws Exception {
        return call(() -> {
            var p = mc().player;
            var terrain = io.github.pirut.microcosm.InPlace.terrain(p.level());
            if (terrain == null) return "(no terrain)";
            int scale = io.github.pirut.microcosm.MicroSpace.SCALE;
            int x = (int) Math.floor(p.getX() * scale), y = (int) Math.floor(p.getY() * scale + 0.01), z = (int) Math.floor(p.getZ() * scale);
            return "feet solid " + io.github.pirut.microcosm.InPlace.solid(p.level(), terrain, x, y, z)
                    + ", head solid " + io.github.pirut.microcosm.InPlace.solid(p.level(), terrain, x, y + 1, z)
                    + ", under solid " + io.github.pirut.microcosm.InPlace.solid(p.level(), terrain, x, y - 1, z);
        });
    }

    /** The other player, as this client sees them. */
    private static net.minecraft.world.entity.player.Player other(String name) {
        for (var p : mc().level.players()) if (p.getGameProfile().getName().equals(name)) return p;
        return null;
    }

    private static String seen(String name) {
        try {
            return call(() -> {
                var o = other(name);
                if (o == null) return name + " not seen";
                return String.format("%s seen at %.3f %.3f %.3f scale %.5f", name, o.getX(), o.getY(), o.getZ(), o.getScale());
            });
        } catch (Exception e) {
            return "(unknown: " + e + ")";
        }
    }

    /** Turns to look at the other player's eyes. */
    private static void lookAt(String name) throws Exception {
        run(() -> {
            var o = other(name);
            if (o == null) return;
            var eye = mc().player.getEyePosition();
            var at = o.getEyePosition();
            double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
            lookNow((float) Math.toDegrees(Math.atan2(-dx, dz)), (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        });
    }

    private void duo(String role) throws Exception {
        boolean small = role.equals("small");
        String me = small ? "Small" : "Big", them = small ? "Big" : "Small";
        run(() -> net.minecraft.client.gui.screens.ConnectScreen.startConnecting(mc().screen, mc(),
                net.minecraft.client.multiplayer.resolver.ServerAddress.parseString("localhost"),
                new net.minecraft.client.multiplayer.ServerData("duo", "localhost", net.minecraft.client.multiplayer.ServerData.Type.OTHER), false, null));
        waitFor("joined", 900_000, () -> {
            try {
                return call(() -> mc().level != null && mc().player != null && mc().screen == null);
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(8000);
        LOG.info("[shots] duo: {} in the world {}", me, where());
        run(() -> mc().getToasts().clear());
        mark(me + "-in");
        await(them + "-in", 900_000);
        Thread.sleep(3000);
        long patient = 600_000;

        if (small) {
            command("time set 6000");
            command("gamerule doDaylightCycle false");
            command("weather clear");
            command("gamerule doMobSpawning false");
            command("gamemode survival");
            command("fill ~-5 ~ ~-5 ~5 ~2 ~5 air replace minecraft:short_grass");
            command("fill ~-5 ~ ~-5 ~5 ~2 ~5 air replace minecraft:tall_grass");
            command("clear");
            command("give @s microcosm:shrink_ray");
            command("give @s minecraft:oak_planks 16");
            command("give @s minecraft:iron_shovel");
            command("execute at @s run tp Big ~3 ~ ~ 90 25");
            command("gamemode survival Big");
            Thread.sleep(3000);
            select(0);
            LOG.info("[shots] duo: small carrying {}", call(() -> carrying()));
            mark("ready");
        } else {
            await("ready", patient);
            Thread.sleep(2000);
            lookAt(them);
            stage("big sees small before", () -> shot("duo-01-big-sees-small-before"));
        }

        // Small shrinks; big watches.
        if (small) {
            Thread.sleep(2000);
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            mark("shrinking");
            waitFor("small", patient, () -> scale() <= 0.0079);
            Thread.sleep(3000);
            LOG.info("[shots] duo: small is small {}", where());
            LOG.info("[shots] duo: small sees {}", seen(them));
            lookAt(them);
            stage("small sees big", () -> shot("duo-03-small-sees-big"));
            camera(CameraType.THIRD_PERSON_FRONT);
            Thread.sleep(800);
            stage("small third person", () -> shot("duo-04-small-third-person"));
            camera(CameraType.FIRST_PERSON);
            mark("small");
        } else {
            await("shrinking", patient);
            for (int i = 0; i < 4; i++) {
                Thread.sleep(2500);
                LOG.info("[shots] duo: big sees {}", seen(them));
            }
            lookAt(them);
            stage("big sees small shrinking", () -> shot("duo-02-big-sees-small-shrinking"));
            await("small", patient);
            LOG.info("[shots] duo: big sees {}", seen(them));
            lookAt(them);
            fov = 12;
            stage("big sees small, close", () -> shot("duo-05-big-sees-small-zoomed"));
            fov = Double.NaN;
        }

        // Small digs and builds; big should see it all.
        if (small) {
            float facing = call(() -> openWay());
            // By hand, so each small block takes a while and its bits are seen flying.
            select(5);
            run(() -> lookNow(facing, 45));
            Thread.sleep(500);
            LOG.info("[shots] duo: digging at {}", java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.TinyReach.target())));
            io.github.pirut.microcosm.client.TinyReach.held = true;
            // A shovel takes sand in a few ticks, so the bits are shot while the first ones still fly.
            Thread.sleep(350);
            LOG.info("[shots] duo: particles while digging {}, bits made {}, target {}, progress {}", call(() -> mc().particleEngine.countParticles()),
                    io.github.pirut.microcosm.client.SmallBits.made, java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.TinyReach.target())),
                    io.github.pirut.microcosm.client.TinyReach.progress());
            stage("small digging", () -> shot("duo-06a-small-digging"));
            // Bits thrown off by hand right in front, to see whether bits are drawn at all.
            run(() -> {
                int[] t = io.github.pirut.microcosm.client.TinyReach.target();
                if (t != null) for (int n = 0; n < 4; n++) io.github.pirut.microcosm.client.SmallBits.broke(net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK.defaultBlockState(), t[0], t[1] + 1, t[2]);
            });
            LOG.info("[shots] duo: bits thrown, made {}", io.github.pirut.microcosm.client.SmallBits.made);
            stage("small bits", () -> shot("duo-06b-small-bits"));
            // And the game's own full-size bits at the same spot: if these show and the small ones do not, the small ones are at fault.
            run(() -> {
                int[] t = io.github.pirut.microcosm.client.TinyReach.target();
                if (t != null) {
                    double s = 1.0 / io.github.pirut.microcosm.MicroSpace.SCALE;
                    for (int n = 0; n < 6; n++) mc().particleEngine.add(new net.minecraft.client.particle.TerrainParticle(mc().level, (t[0] + 0.5) * s,
                            (t[1] + 2) * s, (t[2] + 0.5) * s, 0, 0, 0, net.minecraft.world.level.block.Blocks.LAPIS_BLOCK.defaultBlockState()) {});
                }
            });
            stage("big bits", () -> shot("duo-06c-big-bits"));
            Thread.sleep(2500);
            io.github.pirut.microcosm.client.TinyReach.held = false;
            select(1);
            // At the ground a little ahead: right below, the block would go where the player stands, which the game refuses.
            run(() -> lookNow(facing, 58));
            Thread.sleep(500);
            LOG.info("[shots] duo: placing at {}", java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.TinyReach.target())));
            for (int i = 0; i < 4; i++) {
                boolean used = call(() -> io.github.pirut.microcosm.client.TinyReach.use());
                LOG.info("[shots] duo: place {} -> {}", i, used);
                Thread.sleep(400);
            }
            Thread.sleep(1500);
            LOG.info("[shots] duo: small after digging and building, carrying {}", call(() -> carrying()));
            stage("small dug", () -> shot("duo-06-small-dug-and-built"));
            mark("dug");
        } else {
            await("dug", patient);
            Thread.sleep(2000);
            // Big comes down beside small: a few small blocks off, then shrinks there.
            command("execute at Small run tp @s ~0.03 ~ ~0.02");
            command("give @s microcosm:shrink_ray");
            Thread.sleep(2000);
            int ray = call(() -> {
                var inv = mc().player.getInventory();
                for (int i = 0; i < 9; i++) if (inv.getItem(i).getItem() instanceof io.github.pirut.microcosm.ShrinkRayItem) return i;
                return 0;
            });
            select(ray);
            Thread.sleep(500);
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            waitFor("big small too", patient, () -> scale() <= 0.0079);
            Thread.sleep(4000);
            LOG.info("[shots] duo: big is small too {}; {}", where(), stuck());
            LOG.info("[shots] duo: big sees {}", seen(them));
            lookAt(them);
            stage("both small", () -> shot("duo-07-both-small"));
            camera(CameraType.THIRD_PERSON_BACK);
            Thread.sleep(800);
            stage("both small, from behind", () -> shot("duo-08-both-small-behind"));
            camera(CameraType.FIRST_PERSON);
            // Walk towards small for a moment: two small players on one small ground.
            run(() -> {
                mc().options.keyUp.setDown(true);
                mc().options.keyJump.setDown(true);
            });
            Thread.sleep(2000);
            run(() -> {
                mc().options.keyUp.setDown(false);
                mc().options.keyJump.setDown(false);
            });
            Thread.sleep(1000);
            LOG.info("[shots] duo: big walked {}; {}", where(), stuck());
            LOG.info("[shots] duo: big sees {}", seen(them));
            mark("both");
        }
        if (small) {
            await("both", patient);
            LOG.info("[shots] duo: small sees {}", seen(them));
            lookAt(them);
            stage("small sees big small", () -> shot("duo-09-small-sees-big-small"));
            mark("small-done");
        } else {
            await("small-done", patient);
        }
        command("say duo done");
        Thread.sleep(2000);
    }

    private void script() throws Exception {
        // 1. A new world. The mod should have made it a Cubic one without being asked.
        run(() -> CreateWorldScreen.openFresh(mc(), mc().screen));
        waitFor("create world screen", 60_000, () -> mc().screen instanceof CreateWorldScreen);
        run(() -> {
            CreateWorldScreen s = (CreateWorldScreen) mc().screen;
            WorldCreationUiState ui = s.getUiState();
            ui.setName("Microcosm");
            ui.setSeed("microcosm");
            ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(true);
            LOG.info("[shots] world type {}", ui.getWorldType().preset() == null ? "(none)" : ui.getWorldType().preset().unwrapKey());
        });
        stage("create world screen", () -> {
            Thread.sleep(500);
            shot("01-create-world");
        });
        run(() -> {
            if (!press(mc().screen, "selectWorld.create")) throw new IllegalStateException("no Create button");
        });
        waitFor("world", 900_000, () -> {
            try {
                return call(() -> {
                    if (mc().screen != null && !(mc().screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen)
                            && mc().level == null) press(mc().screen, "gui.proceed");
                    return mc().level != null && mc().player != null && mc().screen == null;
                });
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(10_000);
        LOG.info("[shots] in the world {}", where());

        // 2. Noon, clear sky, and the patch of blocks under the player.
        server((level, p) -> {
            level.setDayTime(6000);
            level.setWeatherParameters(100000, 0, false, false);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
            BlockPos feet = p.blockPosition();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -REACH; dx <= REACH; dx++) {
                for (int dz = -REACH; dz <= REACH; dz++) {
                    for (int dy = 0; dy <= 12; dy++) level.setBlock(pos.set(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz), Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(pos.set(feet.getX() + dx, feet.getY() - 2, feet.getZ() + dz), Blocks.STONE.defaultBlockState(), 3);
                    level.setBlock(pos.set(feet.getX() + dx, feet.getY() - 1, feet.getZ() + dz), PATCH[dz + REACH][dx + REACH].defaultBlockState(), 3);
                }
            }
            // Plants on the grass round the middle block: they are giants from below.
            Block[] plants = {Blocks.SHORT_GRASS, Blocks.POPPY, Blocks.DANDELION, Blocks.FERN, Blocks.OXEYE_DAISY, Blocks.RED_MUSHROOM, Blocks.OAK_SAPLING, Blocks.CORNFLOWER};
            int[][] spots = {{1, 0}, {0, -1}, {1, -1}, {1, 1}, {0, -2}, {2, -1}, {1, -2}, {2, 0}};
            for (int i = 0; i < spots.length; i++) {
                BlockPos spot = feet.offset(spots[i][0], 0, spots[i][1]);
                if (level.getBlockState(spot.below()).isSolidRender(level, spot.below())) level.setBlock(spot, plants[i].defaultBlockState(), 3);
                LOG.info("[shots] planted {} on {}: {}", plants[i], level.getBlockState(spot.below()).getBlock(), level.getBlockState(spot).getBlock());
            }
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(MicrocosmNeoForge.SHRINK_RAY.get()));
            p.getInventory().selected = 0;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, -45, 20);
            start = feet;
            LOG.info("[shots] patch laid round {}", feet);
        });
        Thread.sleep(3000);
        run(() -> {
            mc().player.getInventory().selected = 0;
            mc().getToasts().clear();
        });
        if (film != null) {
            if ("teaser".equals(System.getenv("MICROCOSM_FILM"))) teaser();
            else film();
            return;
        }
        stage("before", () -> {
            LOG.info("[shots] blocks with a tiny world in sight: {}", io.github.pirut.microcosm.client.MiniWorlds.count());
            look(-45, 55);
            shot("02a-tiny-worlds-on-the-blocks");
            look(-45, 20);
            shot("02-holding-the-ray");
            camera(CameraType.THIRD_PERSON_BACK);
            Thread.sleep(500);
            shot("03-before-shrinking");
        });

        // 3. Shrink. The first stage is in the normal world, the second in the small one.
        stage("shrink", () -> {
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            waitFor("shrinking to start", 20_000, () -> scale() < 0.9);
            waitFor("half size", 20_000, () -> scale() < 0.5 || mc().player.getX() > 1_000_000);
            shot("04-shrinking");
            waitFor("a fifth", 20_000, () -> scale() < 0.2 || mc().player.getX() > 1_000_000);
            shot("05-shrinking-smaller");
            waitFor("the glow", 20_000, () -> scale() < 0.085 || mc().player.getX() > 1_000_000);
            shot("05b-the-glow");
            waitFor("the hand-off", 60_000, () -> scale() > 1.5 || mc().player.getX() > 1_000_000);
            LOG.info("[shots] handed off {}", where());
            Thread.sleep(600);
            shot("06-arriving");
            waitFor("full size in the small world", 60_000, () -> scale() <= 1.001 && mc().player.getX() > 1_000_000);
            Thread.sleep(1500);
            shot("07-arrived");
        });

        // 4. Look around the small world: from the ground, then from above.
        stage("on the ground", () -> {
            camera(CameraType.FIRST_PERSON);
            Thread.sleep(8000);
            float[] yaws = {-45, 45, 135, -135};
            for (int i = 0; i < yaws.length; i++) {
                look(yaws[i], 0);
                shot("08-ground-" + (i + 1));
            }
            look(-45, -50);
            shot("09-looking-up");
        });
        stage("from above", () -> {
            home = call(() -> new double[]{mc().player.getX(), mc().player.getY(), mc().player.getZ()});
            server((level, p) -> {
                p.getAbilities().mayfly = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(level, p.getX(), p.getY() + 50, p.getZ(), -45, 25);
            });
            Thread.sleep(12_000);
            float[] yaws = {-45, 45, 135, -135};
            for (int i = 0; i < yaws.length; i++) {
                look(yaws[i], 25);
                shot("10-above-" + (i + 1));
            }
            server((level, p) -> p.teleportTo(level, p.getX(), p.getY() + 250, p.getZ(), -45, 40));
            Thread.sleep(25_000);
            for (int i = 0; i < yaws.length; i++) {
                look(yaws[i], 40);
                shot("11-high-" + (i + 1));
            }
            look(-45, 89);
            shot("12-straight-down");
        });

        // 5. The other blocks of the patch, each its own country.
        stage("other blocks", () -> {
            visit("20-taiga", 2, -2, -90);
            visit("21-mushrooms", 3, -1, -90);
            visit("22-ice", 1, -3, 0);
            visit("23-crimson", -2, -1, 90);
            visit("24-warped", -2, 0, 90);
            visit("25-nether", -3, -1, 90);
            visit("26-souls", -3, 0, 90);
            visit("27-end", -2, 3, 135);
            visit("28-desert", 0, 2, 0);
            visit("29-badlands", 1, 2, -45);
            visit("30-log", 3, -2, -90);
            visit("31-mud", 2, 1, -90);
            visit("32-sculk", -2, 2, 90);
            visit("33-wool-and-planks", 3, 3, -45);
        });

        // 7. Grow back.
        stage("grow", () -> {
            server((level, p) -> p.getInventory().selected = 0);
            run(() -> mc().player.getInventory().selected = 0);
            Thread.sleep(11_000);
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            waitFor("growing to start", 20_000, () -> scale() > 1.2);
            waitFor("growing", 20_000, () -> scale() > 3);
            shot("15-growing");
            waitFor("the hand-off back", 60_000, () -> mc().player.getX() < 1_000_000);
            LOG.info("[shots] handed back {}", where());
            waitFor("full size in the normal world", 60_000, () -> scale() >= 0.999);
            Thread.sleep(2000);
            shot("16-back-to-normal");
        });
        // 8. Change the normal world next to where the small world was already seen, and go back down: it has followed.
        stage("the small world follows", () -> {
            BlockPos start = this.start;
            server((level, p) -> {
                p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                p.getInventory().selected = 0;
                level.setBlock(start.offset(-1, 0, 0), Blocks.BROWN_MUSHROOM.defaultBlockState(), 18);
                level.setBlock(start.offset(-1, 0, 1), Blocks.PUMPKIN.defaultBlockState(), 18);
                level.setBlock(start.offset(-1, -1, -1), Blocks.AIR.defaultBlockState(), 18);
                level.setBlock(start.offset(0, 0, 1), Blocks.OAK_STAIRS.defaultBlockState(), 18);
                // Company in the normal world: they are giants from below.
                var cow = net.minecraft.world.entity.EntityType.COW.create(level);
                cow.moveTo(start.getX() + 2.5, start.getY(), start.getZ() + 2.5, 135, 0);
                cow.setNoAi(true);
                level.addFreshEntity(cow);
                var villager = net.minecraft.world.entity.EntityType.VILLAGER.create(level);
                villager.moveTo(start.getX() + 3.5, start.getY(), start.getZ() + 0.5, 90, 0);
                villager.setNoAi(true);
                level.addFreshEntity(villager);
                var sheep = net.minecraft.world.entity.EntityType.SHEEP.create(level);
                sheep.moveTo(start.getX() + 2.5, start.getY(), start.getZ() - 1.5, 45, 0);
                level.addFreshEntity(sheep);
                var diamond = new net.minecraft.world.entity.item.ItemEntity(level, start.getX() + 3.5, start.getY(), start.getZ() + 1.5,
                        new ItemStack(net.minecraft.world.item.Items.DIAMOND), 0, 0, 0);
                level.addFreshEntity(diamond);
                p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 70, 30);
            });
            run(() -> mc().player.getInventory().selected = 0);
            camera(CameraType.FIRST_PERSON);
            Thread.sleep(3000);
            shot("40-changed-the-normal-world");
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            waitFor("the hand-off", 60_000, () -> mc().player.getX() > 1_000_000);
            waitFor("full size in the small world", 60_000, () -> scale() <= 1.001);
            Thread.sleep(8000);
            look(90, -10);
            shot("41-new-giant-mushroom");
            look(45, -15);
            shot("42-new-pumpkin");
            look(135, 10);
            shot("43-new-pit");
            look(0, -10);
            shot("44-new-stairs");
            LOG.info("[shots] giants in sight: {}", io.github.pirut.microcosm.client.GiantsClient.count());
            look(-45, -20);
            shot("46-giant-cow");
            look(-90, -10);
            shot("47-giant-villager-and-diamond");
            look(-135, -20);
            shot("48-giant-sheep");
            // The cow walks over the spot the player stands on: they are flung clear of its foot.
            double[] before = new double[3];
            // A cow that has stood still without a mind is not on the ground yet, and cannot find a way until it is.
            server((level, p) -> {
                for (var cow : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, new net.minecraft.world.phys.AABB(start).inflate(8))) cow.setNoAi(false);
            });
            Thread.sleep(1500);
            server((level, p) -> {
                before[0] = p.getX();
                before[1] = p.getY();
                before[2] = p.getZ();
                double nx = io.github.pirut.microcosm.MicroSpace.toNormalX(p.getX()), nz = io.github.pirut.microcosm.MicroSpace.toNormalZ(p.getZ());
                for (var cow : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, new net.minecraft.world.phys.AABB(start).inflate(8))) {
                    cow.setNoAi(false);
                    // Straight to the very spot: a found way stops at the middle of a block, which may be short of it.
                    cow.goalSelector.removeAllGoals(goal -> true);
                    cow.getMoveControl().setWantedPosition(nx, start.getY(), nz, 1.3);
                    boolean going = true;
                    LOG.info("[shots] cow at {} sent to {} {} {}: {}", cow.position(), nx, start.getY(), nz, going);
                }
            });
            look(-45, -35);
            boolean flung = false;
            for (int i = 0; i < 60 && !flung; i++) {
                Thread.sleep(250);
                if (i == 6) shot("54-the-cow-comes");
                flung = mc().player.distanceToSqr(before[0], before[1], before[2]) > 36;
            }
            LOG.info("[shots] flung clear of the cow's foot: {}", flung);
            server((level, p) -> {
                for (var cow : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, new net.minecraft.world.phys.AABB(start).inflate(12)))
                    LOG.info("[shots] cow ended at {}, player's normal spot {} {} {}", cow.position(), io.github.pirut.microcosm.MicroSpace.toNormalX(before[0]),
                            io.github.pirut.microcosm.MicroSpace.toNormalY(before[1]), io.github.pirut.microcosm.MicroSpace.toNormalZ(before[2]));
            });
            Thread.sleep(1500);
            look(-45, -35);
            shot("55-after-the-cow");
            server((level, p) -> {
                for (var cow : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, new net.minecraft.world.phys.AABB(start).inflate(12))) cow.setNoAi(true);
                p.teleportTo(level, before[0], before[1], before[2], p.getYRot(), p.getXRot());
            });
            Thread.sleep(1500);
            server((level, p) -> {
                p.getAbilities().mayfly = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(level, p.getX() + 40, p.getY() + 150, p.getZ(), 90, 45);
            });
            Thread.sleep(15_000);
            shot("45-changes-from-above");
            look(-90, 10);
            shot("49-giants-from-above");
        });
        // 9. Build a tower while small, grow back, and look down at it from full size.
        stage("builds show at full size", () -> {
            server((level, p) -> {
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                p.teleportTo(level, p.getX() - 40, p.getY() - 150, p.getZ(), -45, 0);
            });
            Thread.sleep(6000);
            server((level, p) -> {
                BlockPos feet = p.blockPosition();
                BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
                int placed = 0;
                for (int y = -6; y <= 52; y++) for (int dx = 0; dx < 22; dx++) for (int dz = 0; dz < 22; dz++) {
                    boolean wall = dx == 0 || dz == 0 || dx == 21 || dz == 21;
                    boolean roof = y == 52 || y == 40 && dx > 0 && dz > 0;
                    boolean window = y % 12 > 6 && (dx % 6 == 3 || dz % 6 == 3);
                    if (!(wall || roof) || window && !roof) continue;
                    Block block = y == 52 ? Blocks.RED_WOOL : y > 44 && (dx + dz) % 2 == 0 ? Blocks.AIR : y % 12 == 0 ? Blocks.POLISHED_ANDESITE : Blocks.STONE_BRICKS;
                    if (block == Blocks.AIR) continue;
                    pos.set(feet.getX() + 12 + dx, feet.getY() + y, feet.getZ() + 12 + dz);
                    level.setBlock(pos, block.defaultBlockState(), 2);
                    io.github.pirut.microcosm.TinyWorld.built(level, pos);
                    placed++;
                }
                for (int y = 53; y < 70; y++) {
                    pos.set(feet.getX() + 23, feet.getY() + y, feet.getZ() + 23);
                    level.setBlock(pos, (y == 69 ? Blocks.GOLD_BLOCK : Blocks.OAK_FENCE).defaultBlockState(), 2);
                    io.github.pirut.microcosm.TinyWorld.built(level, pos);
                }
                LOG.info("[shots] built a tower of {} blocks by {}", placed, feet);
            });
            Thread.sleep(4000);
            look(-45, -25);
            shot("50-tower-built-while-small");
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            waitFor("the hand-off back", 60_000, () -> mc().player.getX() < 1_000_000);
            waitFor("full size in the normal world", 60_000, () -> scale() >= 0.999);
            BlockPos start = this.start;
            server((level, p) -> p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, -45, 78));
            Thread.sleep(4000);
            LOG.info("[shots] tiny builds in sight: {}", io.github.pirut.microcosm.client.TinyBuilds.count());
            shot("51-the-tower-at-full-size");
            run(() -> mc().options.fov().set(30));
            Thread.sleep(1000);
            shot("52-the-tower-up-close");
            server((level, p) -> {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(level, start.getX() - 0.9, start.getY() - 0.9, start.getZ() - 0.9, -45, 18);
            });
            Thread.sleep(1500);
            shot("53-the-tower-from-beside");
            run(() -> mc().options.fov().set(70));
        });
        LOG.info("[shots] finished with {} failed stages", failures);
    }
}
