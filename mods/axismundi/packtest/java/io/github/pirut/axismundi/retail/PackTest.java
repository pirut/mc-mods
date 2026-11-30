package io.github.pirut.axismundi.retail;

import com.mojang.blaze3d.platform.GlUtil;
import io.github.pirut.axismundi.AxisWorlds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Windows production-install checks. Both loader entry points call these on the render thread. */
public final class PackTest {
    public static boolean enabled() {
        return Boolean.getBoolean("axis.packTest") && "true".equals(System.getenv("GITHUB_ACTIONS"));
    }

    private enum Stage { TITLE, SPAWN, MENU, BUILD, ENTER, EXIT, DONE }
    private Stage stage = Stage.TITLE;
    private int menuFrames;
    private int ticks;
    private volatile BlockPos entry;
    private CompletableFuture<Void> built;
    private double exitZ;

    public void afterFrame() {
        if (stage == Stage.MENU) menuFrames++;
    }

    public void tick(Minecraft mc) {
        var player = mc.player;
        if (++ticks % 200 == 0 && player != null) {
            System.out.println("AXIS " + stage + " at " + player.position() + ", entry " + entry);
        }
        switch (stage) {
            case TITLE -> {
                if (!(mc.screen instanceof TitleScreen) || mc.getOverlay() != null) return;
                String renderer = GlUtil.getRenderer();
                require(renderer.toLowerCase(Locale.ROOT).contains("llvmpipe"), renderer);
                System.out.println("AXIS title screen, renderer " + renderer);
                var settings = new LevelSettings("Axis pack test", GameType.CREATIVE, false, Difficulty.PEACEFUL,
                        true, new GameRules(), WorldDataConfiguration.DEFAULT);
                stage = Stage.SPAWN;
                mc.createWorldOpenFlows().createFreshLevel(settings.levelName(), settings, new WorldOptions(1729, true, false),
                        regs -> regs.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(AxisWorlds.PRESET).createWorldDimensions(), mc.screen);
            }
            case SPAWN -> {
                if (player == null || mc.screen != null || mc.getOverlay() != null) return;
                System.out.println("AXIS first visible " + player.position());
                require(AxisWorlds.isAxisWorld(mc.level), "wrong preset");
                var box = player.getBoundingBox();
                require(player.getY() < 320 && mc.level.noCollision(player, box)
                        && !mc.level.noCollision(player, box.move(0, -0.1, 0)), "unsupported or obstructed spawn");
                mc.setScreen(new PauseScreen(true));
                stage = Stage.MENU;
            }
            case MENU -> {
                if (menuFrames < 3) return;
                var menu = (PauseScreen) mc.screen;
                require(menu.width == 427 && menu.height == 240 && mc.getWindow().getGuiScale() == 2, "unexpected GUI size");
                PackFixture.checkControls(mc, menu);
                Screenshot.grab(mc.gameDirectory, "axis-pause.png", mc.getMainRenderTarget(), msg -> System.out.println(msg.getString()));
                mc.setScreen(null);
                var server = mc.getSingleplayerServer();
                built = server.submit(() -> PackFixture.buildPortal(server.getPlayerList().getPlayers().getFirst(),
                        true, pos -> entry = pos)).thenCompose(future -> future);
                stage = Stage.BUILD;
            }
            case BUILD -> {
                if (!built.isDone()) return;
                built.join();
                if (player.position().distanceToSqr(entry.getX()+0.75, entry.getY(), entry.getZ()-2.0) > 0.5) return;
                player.setYRot(0);
                mc.options.keyUp.setDown(true);
                stage = Stage.ENTER;
            }
            case ENTER -> {
                if (player.getY() >= -272) {
                    // The vanilla shaft can take several ticks to prepare its remote cubes.
                    // Walk into the field and wait there. Walking out cancels travel.
                    if (mc.level.getBlockState(player.blockPosition()).is(net.minecraft.world.level.block.Blocks.NETHER_PORTAL)) {
                        mc.options.keyUp.setDown(false);
                    }
                    return;
                }
                require(AxisWorlds.isAxisWorld(mc.level) && mc.level.noCollision(player, player.getBoundingBox()), "blocked exit");
                System.out.println("AXIS clear portal arrival " + player.position());
                exitZ = player.getZ();
                player.setYRot(0);
                mc.options.keyUp.setDown(true);
                stage = Stage.EXIT;
            }
            case EXIT -> {
                if (player.getZ() <= exitZ || player.getBoundingBox().minZ < entry.getZ() + 1) return;
                require(player.getY() < -272 && mc.level.noCollision(player, player.getBoundingBox()), "could not step out");
                mc.options.keyUp.setDown(false);
                stage = Stage.DONE;
                System.out.println("AXIS PACK PASS stepped out at " + player.position());
                mc.stop();
            }
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
