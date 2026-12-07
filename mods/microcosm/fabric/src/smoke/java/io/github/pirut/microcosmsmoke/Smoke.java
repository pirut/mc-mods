package io.github.pirut.microcosmsmoke;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * CI only (.github/workflows/microcosm-fabric.yml): the Fabric build in a real client. Makes a new world, checks it is
 * Cubic, shrinks with the ray, digs a small block, grows back, and takes screenshots on the way. Idle unless
 * MICROCOSM_SMOKE_OUT is set; never in the release jar.
 */
public final class Smoke implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("microcosmsmoke");
    private Path out;
    private int titleTicks;
    private boolean started;
    private int failures;

    @Override
    public void onInitializeClient() {
        String dir = System.getenv("MICROCOSM_SMOKE_OUT");
        if (dir == null || dir.isEmpty()) return;
        out = Path.of(dir);
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (started || !(mc.screen instanceof TitleScreen) || mc.getOverlay() != null || ++titleTicks < 40) return;
            started = true;
            Thread t = new Thread(this::run, "Microcosm smoke");
            t.setDaemon(true);
            t.start();
        });
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private static <T> T call(Callable<T> c) throws Exception {
        CompletableFuture<T> f = new CompletableFuture<>();
        mc().execute(() -> {
            try {
                f.complete(c.call());
            } catch (Throwable t) {
                f.completeExceptionally(t);
            }
        });
        return f.get(120, TimeUnit.SECONDS);
    }

    private static void run(Runnable r) throws Exception {
        call(() -> {
            r.run();
            return null;
        });
    }

    private static void waitFor(String what, long ms, BooleanSupplier ok) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!ok.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("timed out waiting for " + what);
            Thread.sleep(200);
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

    private static double scale() throws Exception {
        return call(() -> mc().player == null ? 1.0 : (double) mc().player.getScale());
    }

    private static String where() {
        try {
            return call(() -> {
                var p = mc().player;
                return p == null ? "(no player)" : String.format("at %.3f %.3f %.3f scale %.5f ground=%s fps=%d", p.getX(), p.getY(), p.getZ(), p.getScale(), p.onGround(), mc().getFps());
            });
        } catch (Exception e) {
            return "(unknown)";
        }
    }

    private void shot(String name) throws Exception {
        Thread.sleep(1500);
        run(() -> Screenshot.grab(out.toFile(), name + ".png", mc().getMainRenderTarget(), m -> {}));
        LOG.info("[smoke] saved {} {}", name, where());
    }

    private interface Step {
        void run() throws Exception;
    }

    private void step(String name, Step step) {
        try {
            LOG.info("[smoke] step {}", name);
            step.run();
        } catch (Throwable t) {
            failures++;
            LOG.error("[smoke] step {} failed {}", name, where(), t);
        }
    }

    private void run() {
        try {
            Files.createDirectories(out.resolve("screenshots"));
            script();
            Files.writeString(out.resolve("done"), failures == 0 ? "ok" : "failed: " + failures + " steps");
        } catch (Throwable t) {
            LOG.error("[smoke] failed", t);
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

    private void script() throws Exception {
        run(() -> CreateWorldScreen.openFresh(mc(), mc().screen));
        waitFor("create world screen", 60_000, () -> mc().screen instanceof CreateWorldScreen);
        run(() -> {
            var ui = ((CreateWorldScreen) mc().screen).getUiState();
            ui.setName("Microcosm smoke");
            ui.setSeed("microcosm");
            ui.setGameMode(net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(true);
            LOG.info("[smoke] world type {}", ui.getWorldType().preset() == null ? "(none)" : ui.getWorldType().preset().unwrapKey());
        });
        run(() -> {
            if (!press(mc().screen, "selectWorld.create")) throw new IllegalStateException("no Create button");
        });
        waitFor("world", 900_000, () -> {
            try {
                return call(() -> {
                    if (mc().screen != null && mc().level == null) press(mc().screen, "gui.proceed");
                    return mc().level != null && mc().player != null && mc().screen == null;
                });
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(10_000);
        LOG.info("[smoke] in the world {}", where());
        LOG.info("[smoke] small terrain known on the client: {}", call(() -> io.github.pirut.microcosm.InPlace.terrain(mc().level) != null));

        var server = mc().getSingleplayerServer();
        server.submit(() -> {
            var level = server.overworld();
            level.setDayTime(6000);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, server);
            var p = server.getPlayerList().getPlayers().get(0);
            var ray = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("microcosm", "shrink_ray"));
            p.getInventory().setItem(0, new ItemStack(ray));
            p.getInventory().setItem(1, new ItemStack(net.minecraft.world.item.Items.OAK_PLANKS, 16));
            p.getInventory().selected = 0;
            p.teleportTo(level, p.getX(), p.getY(), p.getZ(), -45, 30);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(4000);
        run(() -> mc().player.getInventory().selected = 0);
        step("before", () -> shot("fabric-01-before"));
        step("shrink", () -> {
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            Thread.sleep(4000);
            shot("fabric-02-shrinking");
            waitFor("small", 120_000, () -> {
                try {
                    return scale() <= 0.0079;
                } catch (Exception e) {
                    return false;
                }
            });
            Thread.sleep(3000);
            LOG.info("[smoke] small {}", where());
            shot("fabric-03-small");
        });
        step("walk", () -> {
            run(() -> mc().options.keyUp.setDown(true));
            Thread.sleep(2000);
            run(() -> mc().options.keyUp.setDown(false));
            Thread.sleep(500);
            LOG.info("[smoke] walked {}", where());
            shot("fabric-04-walked");
        });
        step("dig and build", () -> {
            run(() -> mc().player.setXRot(50));
            Thread.sleep(800);
            io.github.pirut.microcosm.client.TinyReach.held = true;
            Thread.sleep(1500);
            io.github.pirut.microcosm.client.TinyReach.held = false;
            run(() -> mc().player.getInventory().selected = 1);
            Thread.sleep(500);
            LOG.info("[smoke] place: {}", call(() -> io.github.pirut.microcosm.client.TinyReach.use()));
            shot("fabric-05-dug-and-built");
        });
        step("pillar", () -> {
            // Straight down, jump, and put a block under the feet at the top of the jump, as players build a pillar.
            run(() -> mc().player.setXRot(90));
            Thread.sleep(500);
            boolean early = call(() -> io.github.pirut.microcosm.client.TinyReach.use());
            LOG.info("[smoke] place while standing (should be refused): {}", early);
            LOG.info("[smoke] before the pillar: jump strength {}, gravity {}, speed {}, abilities flying {} mayfly {} creative {}", call(() -> mc().player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.JUMP_STRENGTH)),
                    call(() -> mc().player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.GRAVITY)), call(() -> mc().player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)),
                    call(() -> mc().player.getAbilities().flying), call(() -> mc().player.getAbilities().mayfly), call(() -> mc().player.isCreative()));
            run(() -> mc().options.keyJump.setDown(true));
            for (int t = 0; t < 12; t++) {
                LOG.info("[smoke] jump tick {}: y {} motion {} ground {} jumping {}", t, call(() -> mc().player.getY() * 128), call(() -> mc().player.getDeltaMovement()),
                        call(() -> mc().player.onGround()), call(() -> mc().player.input.jumping));
                Thread.sleep(50);
            }
            run(() -> mc().options.keyJump.setDown(false));
            Thread.sleep(800);
            double from = call(() -> mc().player.getY());
            int placed = 0;
            // Jump held; a block goes under the feet each time they are a block up, as a player pillaring does.
            run(() -> mc().options.keyJump.setDown(true));
            double floor = from;
            for (int t = 0; t < 300 && placed < 3; t++) {
                double y = call(() -> mc().player.getY());
                if ((y - floor) * 128 > 1.05) {
                    if (call(() -> io.github.pirut.microcosm.client.TinyReach.use())) {
                        placed++;
                        floor += 1.0 / 128;
                    }
                }
                Thread.sleep(10);
            }
            run(() -> mc().options.keyJump.setDown(false));
            Thread.sleep(1000);
            double rose = call(() -> mc().player.getY()) - from;
            LOG.info("[smoke] pillar: {} placed, rose {} small blocks {}", placed, rose * 128, where());
            if (placed == 0 || rose * 128 < 0.9) throw new IllegalStateException("no pillar: " + placed + " placed, rose " + rose * 128);
            run(() -> mc().player.setXRot(70));
            Thread.sleep(300);
            shot("fabric-052-pillar");
        });
        step("fly", () -> {
            // Creative flight while small: up and away by small blocks, not by full-size ones.
            // As a player starts flying: off the ground first (the game stops flight on the ground), then fly.
            double from = call(() -> mc().player.getY());
            run(() -> mc().options.keyJump.setDown(true));
            for (int t = 0; t < 100 && call(() -> mc().player.onGround()); t++) Thread.sleep(10);
            run(() -> {
                var abilities = mc().player.getAbilities();
                abilities.mayfly = true;
                abilities.flying = true;
                mc().player.onUpdateAbilities();
            });
            Thread.sleep(1000);
            run(() -> mc().options.keyJump.setDown(false));
            Thread.sleep(500);
            double rose = call(() -> mc().player.getY()) - from;
            LOG.info("[smoke] flew up {} blocks ({} small blocks) in a second {}", rose, rose * 128, where());
            shot("fabric-055-flown");
            run(() -> {
                mc().player.getAbilities().flying = false;
                mc().player.onUpdateAbilities();
            });
            if (rose > 0.3 || rose < 0.002) throw new IllegalStateException("small flight rose " + rose + " blocks in a second");
            Thread.sleep(2000);
        });
        step("grow", () -> {
            run(() -> mc().player.getInventory().selected = 0);
            Thread.sleep(500);
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            waitFor("full size", 120_000, () -> {
                try {
                    return scale() >= 0.999;
                } catch (Exception e) {
                    return false;
                }
            });
            Thread.sleep(2000);
            LOG.info("[smoke] grown {}", where());
            shot("fabric-06-grown");
        });
    }
}
