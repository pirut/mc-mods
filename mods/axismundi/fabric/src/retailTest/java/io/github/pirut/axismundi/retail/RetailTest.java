package io.github.pirut.axismundi.retail;

import io.github.pirut.axismundi.AxisReadiness;
import io.github.pirut.axismundi.AxisWorlds;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;

/** Run on an isolated Fabric instance with -Daxismundi.retailTest=true. Creates a fresh disposable save. */
public final class RetailTest implements ClientModInitializer {
    private final boolean immersive = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("immersive_portals");
    private int stage;
    private int menuTicks;
    private boolean crossed;
    private boolean rendered;
    private int netherTicks;
    private int viewingTicks;
    private int visibleTicks;
    private volatile BlockPos entry;

    @Override public void onInitializeClient() {
        if (Boolean.getBoolean("axismundi.retailTest")) ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft mc) {
        if (stage == 3 && immersive && entry != null && mc.player != null && ++viewingTicks % 200 == 0) {
            System.out.println("AXIS TEST waiting at " + mc.player.position() + " entrance " + mc.level.getBlockState(entry)
                    + " remote " + mc.level.getBlockState(entry.offset(-1, -400, 0))
                    + " rendered " + ImmersiveProbe.rendered() + " faces " + ImmersiveProbe.count(mc));
        }
        if (stage == 0 && mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            stage++;
            String name = "Axis regression " + System.currentTimeMillis();
            var settings = new LevelSettings(name, GameType.CREATIVE, false, Difficulty.PEACEFUL, true,
                    new GameRules(), WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(1729, true, false),
                    regs -> regs.registryOrThrow(Registries.WORLD_PRESET).getOrThrow(AxisWorlds.PRESET).createWorldDimensions(), mc.screen);
        } else if (stage == 1 && mc.player != null && mc.screen == null) {
            System.out.println("AXIS TEST first visible " + mc.player.position());
            check(mc.player.getY() < 320 && mc.level.noCollision(mc.player, mc.player.getBoundingBox()), "first visible spawn");
            check(!mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), "first visible support");
            stage++;
            mc.setScreen(new PauseScreen(true));
        } else if (stage == 2 && mc.screen instanceof PauseScreen menu && ++menuTicks >= 5) {
            checkControls(mc, menu);
            capture(mc, "axis-pause");
            menu.init(mc, 640, 360);
            checkControls(mc, menu);
            mc.setScreen(null);
            stage++;
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                var level = player.serverLevel();
                BlockPos pos = player.blockPosition().offset(2, 1, 0);
                entry = pos;
                AxisReadiness.pinBox(level, this, (pos.getX()-20)>>4, (pos.getX()+20)>>4, -26, -17,
                        (pos.getZ()-20)>>4, (pos.getZ()+20)>>4).thenRunAsync(() -> {
                    var cubes = (io.github.pirut.chunks3.ServerCubeWorld) io.github.pirut.chunks3.CubicLevel.of(level);
                    for (int dx = -20; dx <= 20; dx++) for (int dz = -20; dz <= 20; dz++)
                        for (int y = -400; y <= -273; y++) {
                            int x = pos.getX()+dx, z = pos.getZ()+dz;
                            var cube = cubes.cubeAtBlock(x,y,z);
                            cube.set(x&15, y&15, z&15, Blocks.NETHERRACK.defaultBlockState(), false);
                            cube.markModified();
                        }
                    // A distinctive lit wall visible through the aperture only from its far side.
                    for (int dx = -1; dx <= 0; dx++) for (int dy = 0; dy <= 2; dy++) {
                        level.setBlock(pos.offset(dx, dy - 400, 2), (dy == 1 ? Blocks.DIAMOND_BLOCK : Blocks.SEA_LANTERN).defaultBlockState(), 3);
                    }
                    for (int dz = -4; dz <= 2; dz++) {
                        level.setBlock(pos.offset(0,-1,dz), Blocks.STONE.defaultBlockState(), 3);
                        for (int dy = 0; dy <= 2; dy++) level.setBlock(pos.offset(0,dy,dz), Blocks.AIR.defaultBlockState(), 3);
                    }
                    for (int dx = -1; dx <= 2; dx++) for (int dy = -1; dy <= 3; dy++) {
                        boolean edge = dx == -1 || dx == 2 || dy == -1 || dy == 3;
                        level.setBlock(pos.offset(dx, dy, 0), (edge ? Blocks.OBSIDIAN : Blocks.AIR).defaultBlockState(), 3);
                    }
                    level.setBlockAndUpdate(pos, Blocks.FIRE.defaultBlockState());
                    AxisReadiness.unpin(level, this);
                    player.teleportTo(level, pos.getX()+0.75, pos.getY(), pos.getZ()+(immersive ? -2.0 : 0.5), 0, 0);
                }, server).exceptionally(error -> { mc.execute(() -> { throw new AssertionError(error); }); return null; });
            });
        } else if (stage == 3 && immersive && !crossed && mc.player != null && entry != null
                && ImmersiveProbe.rendered()) {
            rendered = true;
            var remote = mc.level.getBlockState(new BlockPos(entry.getX()-1, entry.getY()-400, entry.getZ()));
            if (ImmersiveProbe.placeholder(remote)
                    && mc.level.getBlockState(entry.offset(-1, -399, 2)).is(Blocks.DIAMOND_BLOCK) && ++visibleTicks >= 40) {
                capture(mc, "axis-immersive-window");
                System.out.println("AXIS TEST rendered same-world aperture with remote terrain " + remote);
                crossed = true;
                mc.options.keyUp.setDown(true);
            }
        } else if (stage == 3 && mc.player != null && mc.player.getY() < -272) {
            mc.options.keyUp.setDown(false);
            checkPortal(mc);
            check(mc.level.getBlockState(new BlockPos(entry.getX()-1, mc.player.getBlockY(), entry.getZ()-1)).isAir(), "carved side");
            stage++;
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.getPlayerList().getPlayers().getFirst().setPortalCooldown(0));
        } else if (stage == 4 && immersive && mc.player.getY() < -272 && ++netherTicks >= 12) {
            mc.options.keyDown.setDown(true);
        } else if (stage == 4 && mc.player.getY() > -64) {
            mc.options.keyDown.setDown(false);
            check(!immersive || rendered, "see-through portal");
            checkPortal(mc);
            check(mc.player.getBlockY() == entry.getY(), "return height");
            System.out.println("AXIS TEST PASS");
            stage++;
            mc.stop();
        }
    }

    private static void capture(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), message -> System.out.println(message.getString()));
    }

    private static void checkControls(Minecraft mc, PauseScreen menu) {
        int compact = 0;
        for (var child : menu.children()) {
            if (!(child instanceof AbstractWidget widget) || widget.getHeight() != 16) continue;
            check(widget.getX() >= 0 && widget.getRight() <= menu.width && widget.getY() >= 0
                    && widget.getBottom() <= menu.height, "control outside screen");
            String label = widget.getMessage().getString();
            check(mc.font.width(label) + 8 <= widget.getWidth(), "clipped " + label);
            System.out.println("AXIS TEST " + menu.width + "x" + menu.height + " " + label + " " + widget.getWidth() + "x16");
            compact++;
        }
        check(compact == 2, "compact controls");
    }

    private void checkPortal(Minecraft mc) {
        System.out.println("AXIS TEST portal " + mc.player.position() + " " + mc.level.getBlockState(mc.player.blockPosition()));
        check(AxisWorlds.isAxisWorld(mc.level), "travel left the stacked world");
        int expectedX = entry.getX() + (stage == 3 ? -1 : 0);
        check(Math.abs(mc.player.getX() - (expectedX+0.75)) < 0.01, "portal X");
        if (!immersive) {
            check(mc.player.getZ() == entry.getZ()+0.5, "portal Z");
            check(mc.level.getBlockState(mc.player.blockPosition()).is(Blocks.NETHER_PORTAL), "portal at client feet");
        }
        check(mc.level.noCollision(mc.player, mc.player.getBoundingBox()), "client collision");
    }

    private static class ImmersiveProbe {
        static int count(Minecraft mc) {
            return mc.level.getEntitiesOfClass(qouteall.imm_ptl.core.portal.Portal.class,
                    mc.player.getBoundingBox().inflate(16)).size();
        }
        static boolean rendered() { return !qouteall.imm_ptl.core.render.context_management.RenderStates.lastPortalRenderInfos.isEmpty(); }
        static boolean placeholder(net.minecraft.world.level.block.state.BlockState state) {
            return state.getBlock() instanceof qouteall.imm_ptl.core.portal.PortalPlaceholderBlock;
        }
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
