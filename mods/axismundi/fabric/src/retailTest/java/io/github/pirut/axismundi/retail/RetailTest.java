package io.github.pirut.axismundi.retail;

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
    private String lastScreen;
    private int loadingTicks;
    private boolean crossed;
    private boolean returning;
    private boolean rendered;
    private int netherTicks;
    private int viewingTicks;
    private int visibleTicks;
    private volatile BlockPos entry;
    private int settled, poseTicks;
    private java.util.concurrent.CompletableFuture<Void> waterSetup;

    @Override public void onInitializeClient() {
        if (PackTest.enabled()) {
            var test = new PackTest();
            ClientTickEvents.END_CLIENT_TICK.register(test::tick);
            ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
                if (screen instanceof PauseScreen) {
                    ScreenEvents.afterRender(screen).register((s, graphics, x, y, delta) -> test.afterFrame());
                }
            });
            return;
        }
        if (!Boolean.getBoolean("axismundi.retailTest")) {
            io.github.pirut.axismundi.playtest.FabricPlaytest.register();
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        if (immersive) ImmersiveProbe.observeRenderPasses();
    }

    private void tick(Minecraft mc) {
        if (stage == 3 && seamless() && entry != null && mc.player != null && ++viewingTicks % 200 == 0) {
            System.out.println("AXIS TEST waiting at " + mc.player.position() + " entrance " + mc.level.getBlockState(entry)
                    + " remote " + mc.level.getBlockState(entry.offset(-1, -400, 0))
                    + " rendered " + ImmersiveProbe.rendered() + " faces " + ImmersiveProbe.count(mc));
            if (viewingTicks >= 2400) {
                capture(mc, "axis-window-timeout");
                throw new AssertionError("saved entrance did not display its destination within 120 seconds");
            }
        }
        if (revisit && stage < 2 && mc.screen != null && mc.getOverlay() == null) {
            String title = mc.screen.getClass().getName() + " " + mc.screen.getTitle().getString() + " "
                    + mc.screen.children().stream().filter(AbstractWidget.class::isInstance)
                    .map(w -> ((AbstractWidget) w).getMessage().getString()).toList();
            if (!title.equals(lastScreen)) {
                System.out.println("AXIS TEST loading screen " + title);
                lastScreen = title;
            }
            if (mc.screen instanceof net.minecraft.client.gui.screens.BackupConfirmScreen
                    || mc.screen instanceof net.minecraft.client.gui.screens.ConfirmScreen) {
                for (var child : mc.screen.children()) {
                    if (child instanceof net.minecraft.client.gui.components.Button button
                            && button.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents label
                            && java.util.Set.of("selectWorld.backupJoinSkipButton", "gui.proceed", "gui.yes").contains(label.getKey())) {
                        button.onPress();
                        return;
                    }
                }
            }
        }
        if (revisit && stage <= 1 && (++loadingTicks == 1 || loadingTicks % 600 == 0)) {
            System.out.println("AXIS TEST reopen stage " + stage + ", save " + System.getenv("AXIS_PORTAL_SAVE")
                    + ", screen " + lastScreen + ", overlay " + mc.getOverlay() + ", player " + mc.player);
        }
        if (stage == 0 && revisit) {
            String world = System.getenv("AXIS_PORTAL_SAVE");
            if (world == null || mc.player != null) stage = 1;
            else if (mc.screen != null && mc.getOverlay() == null && mc.getSingleplayerServer() == null) {
                stage = 1;
                System.out.println("AXIS TEST reopening " + world);
                mc.createWorldOpenFlows().openWorld(world, () -> mc.setScreen(new TitleScreen()));
            }
            return;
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
            PackFixture.checkControls(mc, menu);
            capture(mc, "axis-pause");
            menu.init(mc, 640, 360);
            PackFixture.checkControls(mc, menu);
            mc.setScreen(null);
            if ("reference".equals(System.getenv("AXIS_PORTAL_WATER"))) {
                entry = BlockPos.of(readEntry(mc));
                startWater(mc);
                return;
            }
            stage++;
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                var level = player.serverLevel();
                if (revisit) {
                    entry = BlockPos.of(readEntry(mc));
                    var index = io.github.pirut.chunks3.portal.CubicPortals.index(level);
                    var partner = entry.offset(-1, -400, 0);
                    check(partner.equals(index.linked(entry)) && entry.equals(index.linked(partner)), "saved reciprocal link");
                    System.out.println("AXIS TEST saved reciprocal link " + entry + " to " + partner);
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
                    player.teleportTo(level, entry.getX() + (wide ? .5 : .75), entry.getY(), entry.getZ() + (seamless() ? -2 : .5), 0, 0);
                    return;
                }
                PackFixture.buildPortal(player, immersive, pos -> {
                    entry = pos;
                    try { java.nio.file.Files.writeString(entryFile(mc), Long.toString(pos.asLong())); }
                    catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
                })
                        .exceptionally(error -> { mc.execute(() -> { throw new AssertionError(error); }); return null; });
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
                    System.out.println("AXIS TEST original pair after round trip " + entry + " to " + partner);
                }).join();
            }
            if (System.getenv("AXIS_PORTAL_WATER") == null) {
                finish(mc);
                return;
            }
            startWater(mc);
        } else if (stage == 7 || stage == 8) {
            captureWater(mc);
        }
    }

    private void startWater(Minecraft mc) {
        mc.options.hideGui = true;
        var server = mc.getSingleplayerServer();
        waterSetup = server.submit(() -> WaterFixture.forward(server.getPlayerList().getPlayers().getFirst(), entry));
        stage = 7;
    }

    private void captureWater(Minecraft mc) {
        if (!waterSetup.isDone()) return;
        waterSetup.join();
        boolean reverse = stage == 8;
        var anchor = reverse && immersive ? entry.offset(-1, -400, 0) : entry;
        var feet = WaterFixture.feet(anchor, reverse);
        var server = mc.getSingleplayerServer();
        check(++poseTicks < 900, "camera failed to settle at " + feet + ", actual " + mc.player.position());
        if (mc.player.position().distanceToSqr(feet) > 0.001) {
            settled = 0;
            if (poseTicks % 40 == 0) {
                waterSetup = server.submit(() -> WaterFixture.pose(server.getPlayerList().getPlayers().getFirst(), feet, reverse));
            }
            return;
        }
        if (++settled < 140) return;
        String name = "water-" + (reverse ? "reverse" : "forward") + ".png";
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            image.writeToFile(new java.io.File(mc.gameDirectory, "screenshots/" + name));
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        if (reverse) {
            finish(mc);
        } else {
            waterSetup = server.submit(() -> WaterFixture.reverse(server.getPlayerList().getPlayers().getFirst(), entry, immersive));
            settled = poseTicks = 0;
            stage = 8;
        }
    }

    private void finish(Minecraft mc) {
        System.out.println("AXIS TEST PASS");
        stage = 9;
        mc.stop();
    }

    private static java.nio.file.Path entryFile(Minecraft mc) {
        return mc.getSingleplayerServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("retail-entry.txt");
    }

    private static long readEntry(Minecraft mc) {
        try {
            var file = entryFile(mc);
            // Original retail regression save predates the recorded anchor.
            return java.nio.file.Files.exists(file) ? Long.parseLong(java.nio.file.Files.readString(file)) : new BlockPos(98, 72, 30).asLong();
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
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
