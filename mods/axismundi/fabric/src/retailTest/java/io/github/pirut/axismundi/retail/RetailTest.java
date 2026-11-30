package io.github.pirut.axismundi.retail;

import io.github.pirut.axismundi.AxisReadiness;
import io.github.pirut.axismundi.AxisWorlds;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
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
    private final boolean revisit = Boolean.getBoolean("axismundi.retailRevisit");
    private final boolean prepareWide = Boolean.getBoolean("axismundi.prepareWide");
    private final boolean wide = Boolean.getBoolean("axismundi.wide");
    private boolean seamless() { return immersive && !wide; }
    private int stage;
    private int menuFrames;
    private java.util.concurrent.CompletableFuture<Void> reload;
    private boolean crossed;
    private boolean returning;
    private boolean rendered;
    private int netherTicks;
    private int viewingTicks;
    private int visibleTicks;
    private volatile BlockPos entry;

    @Override public void onInitializeClient() {
        if (!Boolean.getBoolean("axismundi.retailTest")) return;
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        if (immersive) ImmersiveProbe.observeRenderPasses();
    }

    private void tick(Minecraft mc) {
        if (stage == 3 && seamless() && entry != null && mc.player != null && ++viewingTicks % 200 == 0) {
            System.out.println("AXIS TEST waiting at " + mc.player.position() + " entrance " + mc.level.getBlockState(entry)
                    + " remote " + mc.level.getBlockState(entry.offset(-1, -400, 0))
                    + " rendered " + ImmersiveProbe.rendered() + " faces " + ImmersiveProbe.count(mc));
        }
        if (stage == 0 && revisit) stage = 1;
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
            if (revisit && reload == null) {
                var server = mc.getSingleplayerServer();
                var data = server.submit(() -> server.reloadResources(server.getPackRepository().getSelectedIds()))
                        .thenCompose(future -> future);
                reload = java.util.concurrent.CompletableFuture.allOf(mc.reloadResourcePacks(), data);
                stage = 6;
                return;
            }
            showMenu(mc);
        } else if (stage == 6 && reload.isDone() && mc.getOverlay() == null) {
            reload.join();
            System.out.println("AXIS TEST completed client resources and server data reload");
            showMenu(mc);
        } else if (stage == 2 && mc.screen instanceof PauseScreen menu && menuFrames >= 2) {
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
                if (revisit) {
                    entry = new BlockPos(98, 72, 30);
                    var index = io.github.pirut.chunks3.portal.CubicPortals.index(level);
                    var partner = entry.offset(-1, -400, 0);
                    check(partner.equals(index.linked(entry)) && entry.equals(index.linked(partner)), "saved reciprocal link");
                    if (prepareWide) {
                        // Rotate and widen the source, keeping its saved anchor and partner.
                        for (int x = -1; x <= 2; x++) for (int z = -1; z <= 3; z++)
                            for (int y = -1; y <= 3; y++)
                                level.setBlock(entry.offset(x, y, z), Blocks.AIR.defaultBlockState(), 18);
                        for (int z = -1; z <= 3; z++) for (int y = -1; y <= 3; y++) {
                            boolean edge = z == -1 || z == 3 || y == -1 || y == 3;
                            var state = edge ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.NETHER_PORTAL.defaultBlockState()
                                    .setValue(net.minecraft.world.level.block.NetherPortalBlock.AXIS, Direction.Axis.Z);
                            level.setBlock(entry.offset(0, y, z), state, 18);
                        }
                        player.teleportTo(level, 96.5, 71, 30.5, 0, 0);
                        System.out.println("AXIS TEST saved widened rotated frame");
                        mc.execute(mc::stop);
                        return;
                    }
                    player.teleportTo(level, wide ? 98.5 : 98.75, 72, seamless() ? 28 : 30.5, 0, 0);
                    return;
                }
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
                    for (int dx = 0; dx <= 1; dx++) for (int dy = 0; dy <= 2; dy++) {
                        level.setBlock(pos.offset(dx, dy, -4), (dy == 1 ? Blocks.EMERALD_BLOCK : Blocks.SEA_LANTERN).defaultBlockState(), 3);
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
        } else if (stage == 3 && seamless() && !crossed && mc.player != null && entry != null
                && ImmersiveProbe.rendered()) {
            rendered = true;
            var remote = mc.level.getBlockState(new BlockPos(entry.getX()-1, entry.getY()-400, entry.getZ()));
            if (ImmersiveProbe.placeholder(remote)
                    && mc.level.getBlockState(entry.offset(-1, -399, 2)).is(Blocks.DIAMOND_BLOCK) && ++visibleTicks % 20 == 0 && seesMarker(mc, false)) {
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
        } else if (stage == 4 && seamless() && mc.player.getY() < -272 && !returning) {
            if (++netherTicks < 12) return;
            mc.player.setYRot(180);
            if (netherTicks % 20 == 0 && ImmersiveProbe.rendered() && (revisit || seesMarker(mc, true))) {
                capture(mc, "axis-return-window");
                returning = true;
                mc.options.keyUp.setDown(true);
            }
        } else if (stage == 4 && mc.player.getY() > -64) {
            mc.options.keyUp.setDown(false);
            check(!seamless() || rendered, "see-through portal");
            checkPortal(mc);
            check(mc.player.getBlockY() == entry.getY(), "return height");
            if (revisit) {
                var level = mc.getSingleplayerServer().getLevel(AxisWorlds.WORLD);
                var partner = entry.offset(-1, -400, 0);
                mc.getSingleplayerServer().submit(() -> {
                    var index = io.github.pirut.chunks3.portal.CubicPortals.index(level);
                    check(partner.equals(index.linked(entry)) && entry.equals(index.linked(partner)), "original pair after round trip");
                }).join();
            }
            System.out.println("AXIS TEST PASS");
            stage++;
            mc.stop();
        }
    }

    private void showMenu(Minecraft mc) {
        stage = 2;
        var menu = new PauseScreen(true);
        mc.setScreen(menu);
        ScreenEvents.afterRender(menu).register((screen, graphics, x, y, delta) -> menuFrames++);
    }

    /** The solid cyan stripe behind the destination must actually appear in the rendered aperture. */
    private static boolean seesMarker(Minecraft mc, boolean emerald) {
        int matched = 0;
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int cx = image.getWidth()/2, cy = image.getHeight()/2;
            for (int x = cx - 24; x < cx + 24; x += 2) for (int y = cy - 12; y < cy + 12; y += 2) {
                int abgr = image.getPixelRGBA(x, y);
                int red = abgr & 255, green = (abgr >>> 8) & 255, blue = (abgr >>> 16) & 255;
                boolean target = emerald ? green > blue + 35 && green > red + 35
                        : blue > red + 18 && green > red + 18 && Math.abs(green - blue) < 50;
                if (target) matched++;
            }
        }
        System.out.println("AXIS TEST " + (emerald ? "emerald" : "diamond") + " marker visible in " + matched + "/288 aperture samples");
        return matched > 100;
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
        if (!wide) check(Math.abs(mc.player.getX() - (expectedX+0.75)) < 0.01, "portal X");
        if (!seamless()) {
            if (!wide) check(mc.player.getZ() == entry.getZ()+0.5, "portal Z");
            check(mc.level.getBlockState(mc.player.blockPosition()).is(Blocks.NETHER_PORTAL), "portal at client feet");
        }
        check(mc.level.noCollision(mc.player, mc.player.getBoundingBox()), "client collision");
    }

    private static class ImmersiveProbe {
        private static long nextReport;
        static void observeRenderPasses() {
            net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.LAST.register(context -> {
                if (!qouteall.imm_ptl.core.render.context_management.PortalRendering.isRendering() || System.nanoTime() < nextReport) return;
                nextReport = System.nanoTime() + 5_000_000_000L;
                var renderer = io.github.pirut.chunks3.client.ClientCubeWorld.current().renderer();
                System.out.println("AXIS TEST portal camera " + context.camera().getPosition() + " meshes "
                        + renderer.visibleMeshCount() + " visible, " + renderer.pendingCount() + " pending");
            });
        }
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
