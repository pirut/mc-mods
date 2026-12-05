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

    public ShotsMod(IEventBus modBus) {
        String dir = System.getenv("MICROCOSM_SHOTS_OUT");
        out = dir == null ? null : Path.of(dir);
        if (out == null) return;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> frame());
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
                return String.format("at %.1f %.1f %.1f scale %.4f on %s ground=%s", p.getX(), p.getY(), p.getZ(), p.getScale(),
                        p.level().getBlockState(below).getBlock(), p.onGround());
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
            script();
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

    /** The patch of blocks the tour shrinks onto: one of each block with a biome, round a grass block, with a pond. */
    private static final Block[][] PATCH = {
            {Blocks.STONE, Blocks.STONE, Blocks.SNOW_BLOCK, Blocks.SNOW_BLOCK, Blocks.SNOW_BLOCK},
            {Blocks.STONE, Blocks.MOSS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.SNOW_BLOCK},
            {Blocks.MOSS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.SAND},
            {Blocks.WATER, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.SAND, Blocks.SAND},
            {Blocks.WATER, Blocks.WATER, Blocks.RED_SAND, Blocks.RED_SAND, Blocks.SAND},
    };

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
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dy = 0; dy <= 12; dy++) level.setBlock(pos.set(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz), Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(pos.set(feet.getX() + dx, feet.getY() - 2, feet.getZ() + dz), Blocks.STONE.defaultBlockState(), 3);
                    level.setBlock(pos.set(feet.getX() + dx, feet.getY() - 1, feet.getZ() + dz), PATCH[dz + 2][dx + 2].defaultBlockState(), 3);
                }
            }
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(MicrocosmNeoForge.SHRINK_RAY.get()));
            p.getInventory().setItem(1, new ItemStack(MicrocosmNeoForge.GLIDER.get()));
            p.getInventory().selected = 0;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, -45, 20);
            LOG.info("[shots] patch laid round {}", feet);
        });
        Thread.sleep(3000);
        run(() -> {
            mc().player.getInventory().selected = 0;
            mc().getToasts().clear();
        });
        stage("before", () -> {
            shot("02-holding-the-ray");
            camera(CameraType.THIRD_PERSON_BACK);
            Thread.sleep(500);
            shot("03-before-shrinking");
        });

        // 3. Shrink. The first stage is in the normal world, the second in the small one.
        stage("shrink", () -> {
            server((level, p) -> LOG.info("[shots] before the ray: generator {} cubes {} covers {} held {} cooldown {} dimension {}",
                    io.github.pirut.microcosm.Microcosm.generator(level), io.github.pirut.chunks3.CubicLevel.of(level),
                    io.github.pirut.microcosm.MicroSpace.covers(p.getBlockX(), p.getBlockY(), p.getBlockZ()), p.getMainHandItem(),
                    p.getCooldowns().isOnCooldown(p.getMainHandItem().getItem()), level.dimension().location()));
            Object result = call(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            LOG.info("[shots] used the ray: {}", result);
            Thread.sleep(1000);
            server((level, p) -> LOG.info("[shots] after the ray: scale {} tags {} cooldown {}", p.getScale(), p.getTags(),
                    p.getCooldowns().isOnCooldown(p.getMainHandItem().getItem())));
            shot("03b-after-using-the-ray");
            waitFor("shrinking to start", 20_000, () -> scale() < 0.9);
            waitFor("half size", 20_000, () -> scale() < 0.5);
            shot("04-shrinking");
            waitFor("a fifth", 20_000, () -> scale() < 0.2);
            shot("05-shrinking-smaller");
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
            server((level, p) -> {
                p.getAbilities().mayfly = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(level, p.getX(), p.getY() + 50, p.getZ(), -45, 25);
            });
            Thread.sleep(15_000);
            float[] yaws = {-45, 45, 135, -135};
            for (int i = 0; i < yaws.length; i++) {
                look(yaws[i], 25);
                shot("10-above-" + (i + 1));
            }
            server((level, p) -> p.teleportTo(level, p.getX(), p.getY() + 150, p.getZ(), -45, 35));
            Thread.sleep(20_000);
            for (int i = 0; i < yaws.length; i++) {
                look(yaws[i], 35);
                shot("11-high-" + (i + 1));
            }
            look(-45, 89);
            shot("12-straight-down");
        });

        // 5. Glide down with the Dandelion Glider.
        stage("glider", () -> {
            server((level, p) -> {
                p.getInventory().selected = 1;
                p.getAbilities().flying = false;
                p.getAbilities().mayfly = false;
                p.onUpdateAbilities();
                p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                p.teleportTo(level, p.getX(), p.getY() - 120, p.getZ(), -45, 20);
            });
            run(() -> mc().player.getInventory().selected = 1);
            camera(CameraType.THIRD_PERSON_BACK);
            Thread.sleep(2500);
            shot("13-gliding");
            waitFor("landing", 120_000, () -> mc().player.onGround());
            LOG.info("[shots] landed {} health {}", where(), mc().player.getHealth());
            shot("14-landed");
        });

        // 6. Grow back.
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
        LOG.info("[shots] finished with {} failed stages", failures);
    }
}
