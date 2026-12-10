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
    /** The small block the attack button is being held on, until it is gone. */
    private static volatile int[] holdOn;

    @Override
    public void onInitializeClient() {
        String dir = System.getenv("MICROCOSM_SMOKE_OUT");
        if (dir == null || dir.isEmpty()) return;
        out = Path.of(dir);
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            // The attack button is let go in the very tick the small block it was held on is gone: a slow client
            // runs many ticks to a frame, and would be through the ground behind it before the script looked again.
            int[] on = holdOn;
            if (on != null) {
                int[] aimed = io.github.pirut.microcosm.client.TinyReach.target();
                if (aimed == null || aimed[0] != on[0] || aimed[1] != on[1] || aimed[2] != on[2]) {
                    io.github.pirut.microcosm.client.TinyReach.held = false;
                    holdOn = null;
                }
            }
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

    /** The small world is real blocks in the hidden zone now: the steps written for small blocks drawn in place are not run. */
    private static final boolean ZONE = !"1".equals(System.getenv("MICROCOSM_SMOKE_IN_PLACE"));

    private static boolean inZone() throws Exception {
        return call(() -> mc().player != null && io.github.pirut.microcosm.MicroSpace.inZone(mc().player.getX()));
    }

    /** Shrink, the hand-off into the small world, walking, digging and building among its real blocks, and growing back. */
    private void zone() throws Exception {
        double[] start = call(() -> new double[] {mc().player.getX(), mc().player.getY(), mc().player.getZ()});
        step("shrink", () -> {
            long began = System.currentTimeMillis();
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            Thread.sleep(4000);
            shot("fabric-02-shrinking");
            waitFor("nearly small", 120_000, () -> {
                try {
                    return scale() <= 0.02 || inZone();
                } catch (Exception e) {
                    return false;
                }
            });
            // The hand-off, frame after frame: the last of the shrink where it stands, and the first of the small world itself.
            boolean in = false;
            int after = 0;
            for (int i = 0; i < 300 && after < 40; i++) {
                boolean now = inZone();
                if (now && !in) LOG.info("[smoke] hand-off at shot {} after {} ms {}", i, System.currentTimeMillis() - began, where());
                in = now;
                if (in) after++;
                // Only the frames either side of the hand-off are kept: the slow part of the shrink before it is all alike.
                String name = String.format("fabric-10-handoff-%03d-%s", i, in ? "in" : "out");
                double[] eye = call(() -> {
                    var camera = mc().gameRenderer.getMainCamera().getPosition();
                    return new double[] {camera.x, camera.y, camera.z, mc().player.getY(), mc().player.getScale(), mc().options.fov().get()};
                });
                LOG.info("[smoke] {} camera {} {} {} feet {} scale {} fov {} held {} ({} frames)", name, eye[0], eye[1], eye[2], eye[3], eye[4], eye[5],
                        io.github.pirut.microcosm.client.Handoff.holding(), io.github.pirut.microcosm.client.Handoff.shown);
                run(() -> Screenshot.grab(out.toFile(), name + ".png", mc().getMainRenderTarget(), m -> {}));
                Thread.sleep(40);
            }
            waitFor("the small world", 60_000, () -> {
                try {
                    return inZone() && scale() >= 0.999;
                } catch (Exception e) {
                    return false;
                }
            });
            Thread.sleep(5000);
            LOG.info("[smoke] in the small world {} slots {}", where(), java.util.Arrays.toString(io.github.pirut.microcosm.Slots.CLIENT.all()));
            shot("fabric-11-small-world");
        });
        step("look", () -> {
            for (int turn = 0; turn < 4; turn++) {
                int yaw = turn * 90;
                run(() -> {
                    mc().player.setYRot(yaw);
                    mc().player.setXRot(10);
                });
                Thread.sleep(1500);
                shot("fabric-12-look-" + yaw);
            }
            run(() -> mc().player.setXRot(-40));
            Thread.sleep(1500);
            shot("fabric-13-look-up");
        });
        step("walk", () -> {
            double[] from = call(() -> new double[] {mc().player.getX(), mc().player.getY(), mc().player.getZ()});
            run(() -> {
                mc().player.setXRot(20);
                mc().options.keyUp.setDown(true);
            });
            Thread.sleep(3000);
            run(() -> mc().options.keyUp.setDown(false));
            Thread.sleep(1000);
            double[] to = call(() -> new double[] {mc().player.getX(), mc().player.getY(), mc().player.getZ()});
            double far = Math.hypot(to[0] - from[0], to[2] - from[2]);
            LOG.info("[smoke] walked {} blocks of the small world {}", String.format("%.2f", far), where());
            shot("fabric-14-walked");
            if (far < 2) throw new IllegalStateException("walked only " + far + " blocks in 3 s");
        });
        step("dig and build", () -> {
            run(() -> mc().player.setXRot(60));
            Thread.sleep(1500);
            var hit = call(() -> mc().hitResult instanceof net.minecraft.world.phys.BlockHitResult block && block.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? block : null);
            if (hit == null) throw new IllegalStateException("nothing to dig under the crosshair");
            var before = call(() -> mc().level.getBlockState(hit.getBlockPos()));
            run(() -> mc().gameMode.startDestroyBlock(hit.getBlockPos(), hit.getDirection()));
            Thread.sleep(1500);
            var left = onServer(() -> serverPlayer().serverLevel().getBlockState(hit.getBlockPos()));
            LOG.info("[smoke] dug {} at {}: now {} on the server", before, hit.getBlockPos(), left);
            shot("fabric-15-dug");
            if (!left.isAir()) throw new IllegalStateException("the block was not dug");
            run(() -> mc().player.getInventory().selected = 1);
            Thread.sleep(500);
            var floor = call(() -> mc().hitResult instanceof net.minecraft.world.phys.BlockHitResult block && block.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? block : null);
            if (floor == null) throw new IllegalStateException("nothing to build on under the crosshair");
            run(() -> mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, floor));
            Thread.sleep(1500);
            var put = floor.getBlockPos().relative(floor.getDirection());
            var built = onServer(() -> serverPlayer().serverLevel().getBlockState(put));
            LOG.info("[smoke] built at {}: {} on the server", put, built);
            shot("fabric-16-built");
            if (!built.is(net.minecraft.world.level.block.Blocks.OAK_PLANKS)) throw new IllegalStateException("the planks were not placed");
        });
        step("zone light", this::zoneLight);
        step("seams", () -> seams(start));
        step("underwater", () -> underwater(start));
        step("grow", () -> {
            run(() -> mc().player.getInventory().selected = 0);
            Thread.sleep(500);
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            for (int i = 0; i < 110; i++) {
                String name = String.format("fabric-20-leaving-%03d-%s", i, inZone() ? "in" : "out");
                LOG.info("[smoke] {} scale {} held {} ({} frames)", name, scale(), io.github.pirut.microcosm.client.Handoff.holding(), io.github.pirut.microcosm.client.Handoff.shown);
                run(() -> Screenshot.grab(out.toFile(), name + ".png", mc().getMainRenderTarget(), m -> {}));
                Thread.sleep(40);
            }
            waitFor("full size", 120_000, () -> {
                try {
                    return scale() >= 0.999 && !inZone();
                } catch (Exception e) {
                    return false;
                }
            });
            Thread.sleep(2000);
            double[] end = call(() -> new double[] {mc().player.getX(), mc().player.getY(), mc().player.getZ()});
            LOG.info("[smoke] grown {}, {} blocks from where the shrink began", where(), String.format("%.2f", Math.sqrt(Math.pow(end[0] - start[0], 2) + Math.pow(end[1] - start[1], 2) + Math.pow(end[2] - start[2], 2))));
            shot("fabric-21-grown");
            if (Math.abs(end[0] - start[0]) > 2 || Math.abs(end[2] - start[2]) > 2) throw new IllegalStateException("grew back somewhere else");
        });
    }

    /** The light the small world of real blocks has at the player's eye, on the client and on the server: sky, lamp, sky, lamp. */
    private static int[] zoneLightAt() throws Exception {
        int[] client = call(() -> {
            var pos = net.minecraft.core.BlockPos.containing(mc().player.getEyePosition());
            return new int[] {mc().level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos), mc().level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos)};
        });
        int[] server = onServer(() -> {
            var p = serverPlayer();
            var pos = net.minecraft.core.BlockPos.containing(p.getEyePosition());
            return new int[] {p.serverLevel().getBrightness(net.minecraft.world.level.LightLayer.SKY, pos), p.serverLevel().getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos)};
        });
        return new int[] {client[0], client[1], server[0], server[1]};
    }

    /**
     * The normal world's light in the small world of real blocks. A roof one block up is 128 small blocks up, and light
     * travels 15: left to itself the small world under the middle of a roof is black, and a torch of the normal world
     * lights nothing of it. So: a roof of three blocks by three is laid over the small player in the normal world, and
     * under its middle the small world must be in shade and not in the dark; then night, a torch in the block space
     * beside, and its light must reach the player. All is put back as it was after.
     */
    private void zoneLight() throws Exception {
        if (!inZone()) throw new IllegalStateException("not in the small world");
        double[] was = onServer(() -> {
            var p = serverPlayer();
            return new double[] {p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.gameMode.getGameModeForPlayer().getId(), p.serverLevel().getDayTime()};
        });
        // Where the player is in the normal world: the lowest block space at their column that is not a full block.
        int[] space = onServer(() -> {
            var p = serverPlayer();
            var level = p.serverLevel();
            var slot = io.github.pirut.microcosm.Microcosm.generator(level).slots().atReal(p.getBlockX(), p.getBlockZ());
            if (slot == null) throw new IllegalStateException("the player is in no slot of the small world");
            int nx = slot.normalX(p.getBlockX()), ny = slot.normalY(net.minecraft.util.Mth.floor(p.getEyeY())), nz = slot.normalZ(p.getBlockZ());
            var pos = new net.minecraft.core.BlockPos.MutableBlockPos(nx, ny, nz);
            for (int i = 0; i < 3 && level.getBlockState(pos).isSolidRender(level, pos); i++) pos.setY(++ny);
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            level.setDayTime(6000);
            // The middle of that space, a little over the highest the small ground lies in it.
            p.teleportTo(level, slot.toRealX(nx + 0.5), slot.toRealY(ny) + io.github.pirut.microcosm.InPlace.RELIEF + 4, slot.toRealZ(nz + 0.5), 0, 0);
            return new int[] {nx, ny, nz};
        });
        int nx = space[0], ny = space[1], nz = space[2];
        java.util.ArrayList<net.minecraft.core.BlockPos> laid = new java.util.ArrayList<>();
        try {
            Thread.sleep(6000);
            int[] open = zoneLightAt();
            LOG.info("[smoke] zone light: in the block space {} {} {} of the normal world, in the open: client sky {} lamp {}, server sky {} lamp {} {}", nx, ny, nz, open[0], open[1], open[2], open[3], where());
            shot("fabric-17-light-open");
            onServer(() -> {
                var level = serverPlayer().serverLevel();
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                    var pos = new net.minecraft.core.BlockPos(nx + dx, ny + 1, nz + dz);
                    if (!level.getBlockState(pos).isAir()) continue;
                    level.setBlock(pos, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                    laid.add(pos);
                }
                return null;
            });
            LOG.info("[smoke] zone light: laid a roof of {} blocks in the normal world", laid.size());
            // The roof comes into the small world as real stone, a few block spaces a tick, and the light after it.
            int[] shade = open;
            long until = System.currentTimeMillis() + 120_000;
            int steady = 0;
            while (System.currentTimeMillis() < until && steady < 5) {
                Thread.sleep(2000);
                int[] now = zoneLightAt();
                boolean roofed = call(() -> {
                    var pos = net.minecraft.core.BlockPos.containing(mc().player.getEyePosition()).mutable();
                    for (int i = 0; i < 2 * io.github.pirut.microcosm.MicroSpace.SCALE; i++) {
                        pos.move(0, 1, 0);
                        if (!mc().level.getBlockState(pos).isAir()) return true;
                    }
                    return false;
                });
                steady = roofed && java.util.Arrays.equals(now, shade) ? steady + 1 : 0;
                shade = now;
                LOG.info("[smoke] zone light: under the roof (there in the small world: {}): client sky {} lamp {}, server sky {} lamp {}", roofed, now[0], now[1], now[2], now[3]);
            }
            shot("fabric-17-light-under-roof");
            run(() -> mc().player.setXRot(-50));
            shot("fabric-17-light-under-roof-up");
            run(() -> {
                mc().player.setXRot(10);
                mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            });
            shot("fabric-17-light-under-roof-player");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            if (steady < 5) throw new IllegalStateException("the roof or its shade never settled in the small world");
            if (shade[2] < 8 || shade[2] > 14) throw new IllegalStateException("under the middle of a roof the small world has sky light " + shade[2] + " on the server: the normal world has 13 there");
            if (shade[0] < 8 || shade[0] > 14) throw new IllegalStateException("under the middle of a roof the small world has sky light " + shade[0] + " on the client: the normal world has 13 there");

            // Night, and a torch of the normal world in the block space to the east.
            onServer(() -> {
                var level = serverPlayer().serverLevel();
                level.setDayTime(18000);
                var pos = new net.minecraft.core.BlockPos(nx + 1, ny, nz);
                if (level.getBlockState(pos).isAir()) {
                    // No word to its neighbours: it stays whatever it stands on.
                    level.setBlock(pos, net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState(), 2 | 16);
                    laid.add(pos);
                }
                return null;
            });
            run(() -> mc().player.setYRot(-90));
            int[] lit = shade;
            until = System.currentTimeMillis() + 60_000;
            steady = 0;
            while (System.currentTimeMillis() < until && steady < 4) {
                Thread.sleep(2000);
                int[] now = zoneLightAt();
                steady = now[1] > 0 && java.util.Arrays.equals(now, lit) ? steady + 1 : 0;
                lit = now;
                LOG.info("[smoke] zone light: by night beside a torch: client sky {} lamp {}, server sky {} lamp {}", now[0], now[1], now[2], now[3]);
            }
            shot("fabric-18-light-torch-by-night");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            shot("fabric-18-light-torch-player");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            if (lit[3] < 6) throw new IllegalStateException("a torch in the next block space lights the small world " + lit[3] + " of 15 on the server");
            if (lit[1] < 6) throw new IllegalStateException("a torch in the next block space lights the small world " + lit[1] + " of 15 on the client");
        } finally {
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            onServer(() -> {
                var p = serverPlayer();
                var level = p.serverLevel();
                for (int i = laid.size() - 1; i >= 0; i--) level.setBlock(laid.get(i), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                level.setDayTime((long) was[6]);
                p.teleportTo(level, was[0], was[1], was[2], (float) was[3], (float) was[4]);
                p.setGameMode(net.minecraft.world.level.GameType.byId((int) was[5]));
                return null;
            });
            Thread.sleep(8000);
        }
    }

    /**
     * The edges between blocks, seen from the small world: a little piece of land is built in the normal world well
     * away from anything seen so far (grass beside sand at one height, a step down of one block, a block of water), and
     * the small player is stood at each line between two blocks, looking across it and along it. The ground either side
     * of the line between the grass and the sand, as the small world's real blocks have it, may not step more than three.
     */
    private void seams(double[] start) throws Exception {
        int x0 = (int) Math.floor(start[0]) + 14, y0 = (int) Math.floor(start[1]) + 24, z0 = (int) Math.floor(start[2]);
        double[] back = call(() -> new double[] {mc().player.getX(), mc().player.getY(), mc().player.getZ(), mc().player.getYRot(), mc().player.getXRot()});
        java.util.List<net.minecraft.core.BlockPos> laid = new java.util.ArrayList<>();
        io.github.pirut.microcosm.Slots.Slot slot = onServer(() -> {
            var level = serverPlayer().serverLevel();
            var grass = net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState();
            var dirt = net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState();
            var sand = net.minecraft.world.level.block.Blocks.SAND.defaultBlockState();
            var sandstone = net.minecraft.world.level.block.Blocks.SANDSTONE.defaultBlockState();
            var water = net.minecraft.world.level.block.Blocks.WATER.defaultBlockState();
            java.util.function.BiConsumer<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> lay = (pos, state) -> {
                level.setBlock(pos, state, 2);
                laid.add(pos);
            };
            // Sandstone under everything, so that no sand falls and no water runs out.
            for (int x = x0 - 1; x <= x0 + 6; x++) for (int z = z0 - 1; z <= z0 + 7; z++) lay.accept(new net.minecraft.core.BlockPos(x, y0 - 2, z), sandstone);
            // The high land, four blocks by four: grass, grass, sand, sand going east. Then a block of water with sand round it.
            for (int z = z0; z <= z0 + 3; z++) {
                for (int x = x0; x <= x0 + 3; x++) {
                    lay.accept(new net.minecraft.core.BlockPos(x, y0 - 1, z), x < x0 + 2 ? dirt : sandstone);
                    lay.accept(new net.minecraft.core.BlockPos(x, y0, z), x < x0 + 2 ? grass : sand);
                }
                for (int x = x0 + 4; x <= x0 + 5; x++) {
                    lay.accept(new net.minecraft.core.BlockPos(x, y0 - 1, z), sandstone);
                    lay.accept(new net.minecraft.core.BlockPos(x, y0, z), x == x0 + 4 && (z == z0 + 1 || z == z0 + 2) ? water : sand);
                }
            }
            // The low land south of it, a block lower: grass, grass, sand, sand.
            for (int z = z0 + 4; z <= z0 + 6; z++) for (int x = x0; x <= x0 + 3; x++) lay.accept(new net.minecraft.core.BlockPos(x, y0 - 1, z), x < x0 + 2 ? grass : sand);
            var generator = io.github.pirut.microcosm.Microcosm.generator(level);
            return generator == null ? null : generator.slots().give(x0, y0, z0);
        });
        if (slot == null) throw new IllegalStateException("no slot for the land built at " + x0 + " " + y0 + " " + z0);
        LOG.info("[smoke] seams: land built at {} {} {}, slot {}", x0, y0, z0, slot);
        try {
            // On the grass, looking east across the line to the sand; and standing on the line, looking south along it.
            seamShot(slot, x0 + 1.6, y0 + 1, z0 + 2.0, -90, 15, "fabric-17-seam-grass-to-sand");
            seamShot(slot, x0 + 2.0, y0 + 1, z0 + 0.6, 0, 20, "fabric-17-seam-along-the-line");
            // The step down: from its top looking south over the edge, from its foot looking back up, and along its foot.
            seamShot(slot, x0 + 1.5, y0 + 1, z0 + 3.6, 0, 30, "fabric-17-seam-step-from-above");
            seamShot(slot, x0 + 2.0, y0, z0 + 4.7, 180, -25, "fabric-17-seam-step-from-below");
            seamShot(slot, x0 + 0.5, y0, z0 + 4.2, -90, -5, "fabric-17-seam-step-along-its-foot");
            // The sand running down into the block of water.
            seamShot(slot, x0 + 3.6, y0 + 1, z0 + 1.5, -90, 15, "fabric-17-seam-shore");
            // The ground of the real blocks either side of the line between grass and sand, column by column along it.
            int line = (int) Math.floor(slot.toRealX(x0 + 2)), floor = (int) Math.floor(slot.toRealY(y0 + 1));
            int[] worst = onServer(() -> {
                var level = serverPlayer().serverLevel();
                int most = 0, seen = 0;
                for (int z = (int) Math.floor(slot.toRealZ(z0 + 1.6)); z < (int) Math.floor(slot.toRealZ(z0 + 2.4)); z++) {
                    int[] tops = new int[2];
                    for (int side = 0; side < 2; side++) {
                        tops[side] = Integer.MIN_VALUE;
                        for (int y = floor + 40; y >= floor - 2 && tops[side] == Integer.MIN_VALUE; y--) {
                            var state = level.getBlockState(new net.minecraft.core.BlockPos(line - 1 + side, y, z));
                            if (state.blocksMotion() && !state.is(net.minecraft.tags.BlockTags.LOGS) && !state.is(net.minecraft.tags.BlockTags.LEAVES)
                                    && !state.is(net.minecraft.world.level.block.Blocks.CACTUS)) tops[side] = y;
                        }
                    }
                    if (tops[0] == Integer.MIN_VALUE || tops[1] == Integer.MIN_VALUE) continue;
                    seen++;
                    most = Math.max(most, Math.abs(tops[0] - tops[1]));
                }
                return new int[] {most, seen};
            });
            LOG.info("[smoke] seams: the biggest step across the line between grass and sand is {} blocks, over {} columns", worst[0], worst[1]);
            if (worst[1] < 20) throw new IllegalStateException("the small world at the line between grass and sand was not there to measure: " + worst[1] + " columns");
            if (worst[0] > 3) throw new IllegalStateException("a step of " + worst[0] + " blocks at the line between two blocks at one height");
        } finally {
            // Back to where the small player was, and the land taken away again, for the steps that follow.
            onServer(() -> {
                var p = serverPlayer();
                p.teleportTo(p.serverLevel(), back[0], back[1] + 0.2, back[2], (float) back[3], (float) back[4]);
                var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                for (int i = laid.size() - 1; i >= 0; i--) p.serverLevel().setBlock(laid.get(i), air, 2);
                return null;
            });
            Thread.sleep(6000);
        }
    }

    /**
     * Water in the small world of real blocks: a pool three blocks square and two deep is laid in the normal world, walled
     * with sandstone, well away from anything seen so far. The small player is hung over the middle of it, let fall
     * into it in survival (the splash), sinks under it (the game's own water fog and overlay, breath running down),
     * meets fish, and swims back up. The water must be the game's own still water all through: none of it running.
     */
    private void underwater(double[] start) throws Exception {
        if (!inZone()) throw new IllegalStateException("not in the small world");
        // In the air beside the land the seams step builds and takes away again, and so in the piece of the small world the player is in.
        int x0 = (int) Math.floor(start[0]) + 14, y0 = (int) Math.floor(start[1]) + 24, z0 = (int) Math.floor(start[2]) + 14;
        double[] back = onServer(() -> {
            var p = serverPlayer();
            return new double[] {p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.gameMode.getGameModeForPlayer().getId()};
        });
        java.util.List<net.minecraft.core.BlockPos> laid = new java.util.ArrayList<>();
        java.util.List<net.minecraft.world.entity.Entity> fish = new java.util.ArrayList<>();
        io.github.pirut.microcosm.Slots.Slot slot = onServer(() -> {
            var level = serverPlayer().serverLevel();
            var sandstone = net.minecraft.world.level.block.Blocks.SANDSTONE.defaultBlockState();
            var water = net.minecraft.world.level.block.Blocks.WATER.defaultBlockState();
            // A basin of sandstone, five blocks by five and three high, and the water in the three by three inside it, two deep.
            for (int y = y0 - 2; y <= y0; y++) for (int x = x0 - 1; x <= x0 + 3; x++) for (int z = z0 - 1; z <= z0 + 3; z++) {
                boolean inside = y > y0 - 2 && x >= x0 && x <= x0 + 2 && z >= z0 && z <= z0 + 2;
                var pos = new net.minecraft.core.BlockPos(x, y, z);
                level.setBlock(pos, inside ? water : sandstone, 2);
                laid.add(pos);
            }
            var generator = io.github.pirut.microcosm.Microcosm.generator(level);
            return generator == null ? null : generator.slots().give(x0, y0, z0);
        });
        if (slot == null) throw new IllegalStateException("no slot for the pool built at " + x0 + " " + y0 + " " + z0);
        // The middle of the pool, and the height its water stands to in the small world.
        double x = slot.toRealX(x0 + 1.5), z = slot.toRealZ(z0 + 1.5), top = slot.toRealY(y0) + io.github.pirut.microcosm.gen.Seas.TOP + 1;
        LOG.info("[smoke] underwater: pool built at {} {} {}, slot {}, its middle {} {} {} in the small world", x0, y0, z0, slot, x, top, z);
        try {
            onServer(() -> {
                var p = serverPlayer();
                p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(p.serverLevel(), x, top + 7, z, 0, 60);
                return null;
            });
            var under = net.minecraft.core.BlockPos.containing(x, top - 3, z);
            long until = System.currentTimeMillis() + 180_000;
            while (!call(() -> mc().level.getFluidState(under).is(net.minecraft.tags.FluidTags.WATER))) {
                if (System.currentTimeMillis() > until) {
                    // What is there in its place, for whoever reads the log: on the client, and in the server's world if it has that place loaded.
                    String client = call(() -> {
                        var pos = under.mutable();
                        StringBuilder column = new StringBuilder();
                        for (int dy = 8; dy >= -136; dy -= 16) column.append(' ').append(dy).append('=').append(mc().level.getBlockState(pos.set(under.getX(), under.getY() + dy, under.getZ())).getBlock().getName().getString());
                        return column.toString();
                    });
                    String server = onServer(() -> {
                        var p = serverPlayer();
                        var held = io.github.pirut.microcosm.Microcosm.generator(p.serverLevel()).slots().atReal(p.getBlockX(), p.getBlockZ());
                        return "player at " + p.position() + " in " + held + ", normal world there " + p.serverLevel().getBlockState(new net.minecraft.core.BlockPos(x0 + 1, y0, z0 + 1));
                    });
                    throw new IllegalStateException("no water of the pool in the small world at " + under + " after 3 minutes: client column" + client + "; server " + server + " " + where());
                }
                Thread.sleep(500);
            }
            Thread.sleep(5000);
            LOG.info("[smoke] underwater: over the pool, the water there is {} {}", call(() -> mc().level.getBlockState(under)), where());
            shot("fabric-19-water-from-above");

            // Let fall into it, in survival: the frames as the player meets the water are the splash.
            onServer(() -> {
                serverPlayer().setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                return null;
            });
            run(() -> mc().player.setXRot(35));
            int kept = 0;
            boolean wet = false;
            for (int i = 0; i < 250 && kept < 14; i++) {
                double[] now = call(() -> new double[] {mc().player.getY(), mc().player.isInWater() ? 1 : 0});
                wet |= now[1] > 0;
                if (now[0] < top + 2.5) {
                    String name = String.format("fabric-19-water-splash-%02d", kept++);
                    LOG.info("[smoke] underwater: {} feet {} over the water, in water {}", name, String.format("%.2f", now[0] - top), now[1] > 0);
                    run(() -> Screenshot.grab(out.toFile(), name + ".png", mc().getMainRenderTarget(), m -> {}));
                }
                Thread.sleep(40);
            }
            waitFor("the player in the water", 20_000, () -> mc().player != null && mc().player.isInWater());

            // Down under it.
            run(() -> mc().options.keyShift.setDown(true));
            waitFor("the player's eyes under the water", 30_000, () -> mc().player != null && mc().player.isUnderWater());
            Thread.sleep(3000);
            run(() -> {
                mc().options.keyShift.setDown(false);
                mc().player.setYRot(0);
                mc().player.setXRot(0);
            });
            String seen = call(() -> mc().gameRenderer.getMainCamera().getFluidInCamera() + " fog " + com.mojang.blaze3d.systems.RenderSystem.getShaderFogStart() + ".." + com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd());
            boolean inWater = call(() -> mc().gameRenderer.getMainCamera().getFluidInCamera() == net.minecraft.world.level.material.FogType.WATER);
            LOG.info("[smoke] underwater: the camera is in {} {} under the top {}", seen, String.format("%.2f", top - call(() -> mc().player.getEyeY())), where());
            shot("fabric-19-underwater");
            run(() -> mc().player.setXRot(-60));
            shot("fabric-19-underwater-looking-up");
            run(() -> mc().player.setXRot(45));
            shot("fabric-19-underwater-looking-down");
            if (!inWater) throw new IllegalStateException("under the water the camera is in " + seen);

            // Fish of the game's own, put in the water ahead.
            run(() -> mc().player.setXRot(5));
            int alive = onServer(() -> {
                var p = serverPlayer();
                for (int i = 0; i < 4; i++) {
                    var at = net.minecraft.core.BlockPos.containing(p.getX() - 2 + i, p.getEyeY(), p.getZ() + 4);
                    var one = (i % 2 == 0 ? net.minecraft.world.entity.EntityType.TROPICAL_FISH : net.minecraft.world.entity.EntityType.COD).spawn(p.serverLevel(), at, net.minecraft.world.entity.MobSpawnType.COMMAND);
                    if (one != null) fish.add(one);
                }
                return fish.size();
            });
            Thread.sleep(2500);
            int still = onServer(() -> (int) fish.stream().filter(one -> one.isAlive() && one.isInWater()).count());
            LOG.info("[smoke] underwater: {} fish put in the water, {} alive and swimming after", alive, still);
            shot("fabric-19-underwater-fish");

            // Breath runs down, as anywhere.
            int[] air = onServer(() -> new int[] {serverPlayer().getAirSupply(), serverPlayer().getMaxAirSupply()});
            LOG.info("[smoke] underwater: breath {} of {}", air[0], air[1]);

            // All of the water round the player is still water: none of it has begun to run anywhere.
            int[] waters = call(() -> {
                var eye = net.minecraft.core.BlockPos.containing(mc().player.getEyePosition());
                var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
                int stillWater = 0, running = 0;
                for (int dx = -40; dx <= 40; dx += 2) for (int dy = -40; dy <= 40; dy += 2) for (int dz = -40; dz <= 40; dz += 2) {
                    var fluid = mc().level.getFluidState(pos.set(eye.getX() + dx, eye.getY() + dy, eye.getZ() + dz));
                    if (fluid.isEmpty()) continue;
                    if (fluid.isSource()) stillWater++;
                    else running++;
                }
                return new int[] {stillWater, running};
            });
            LOG.info("[smoke] underwater: of the water looked at round the player, {} blocks still and {} running", waters[0], waters[1]);

            // And up again.
            run(() -> {
                mc().player.setXRot(-30);
                mc().options.keyJump.setDown(true);
            });
            waitFor("the player's head out of the water", 90_000, () -> mc().player != null && !mc().player.isUnderWater());
            Thread.sleep(1500);
            run(() -> mc().player.setXRot(10));
            LOG.info("[smoke] underwater: up again, eyes {} over the top {}", String.format("%.2f", call(() -> mc().player.getEyeY()) - top), where());
            shot("fabric-19-water-swimming");
            run(() -> mc().options.keyJump.setDown(false));

            if (!wet) LOG.warn("[smoke] underwater: the player was not seen meeting the water in the frames kept for the splash");
            if (air[0] >= air[1]) throw new IllegalStateException("under the water in survival the player's breath stayed at " + air[0] + " of " + air[1]);
            if (waters[0] < 1000) throw new IllegalStateException("only " + waters[0] + " blocks of still water found round a player under a pool");
            if (waters[1] > 0) throw new IllegalStateException(waters[1] + " blocks of the pool's water are running: the small world's water must stay where it is made");
        } finally {
            run(() -> {
                mc().options.keyShift.setDown(false);
                mc().options.keyJump.setDown(false);
            });
            onServer(() -> {
                var p = serverPlayer();
                for (var one : fish) one.discard();
                p.setGameMode(net.minecraft.world.level.GameType.byId((int) back[5]));
                p.setAirSupply(p.getMaxAirSupply());
                p.teleportTo(p.serverLevel(), back[0], back[1] + 0.2, back[2], (float) back[3], (float) back[4]);
                var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                for (int i = laid.size() - 1; i >= 0; i--) p.serverLevel().setBlock(laid.get(i), air, 2);
                return null;
            });
            Thread.sleep(6000);
        }
    }

    /** Stands the small player on the small ground over a place of the normal world ({@code ny} is the height of the air over the block there), and takes a shot. */
    private void seamShot(io.github.pirut.microcosm.Slots.Slot slot, double nx, int ny, double nz, float yaw, float pitch, String name) throws Exception {
        double x = slot.toRealX(nx), y = slot.toRealY(ny), z = slot.toRealZ(nz);
        // Dropped from just over the highest the small ground stands; the world there is made while they fall.
        onServer(() -> {
            var abilities = serverPlayer().getAbilities();
            abilities.flying = false;
            serverPlayer().onUpdateAbilities();
            return null;
        });
        stand(x, y + io.github.pirut.microcosm.InPlace.RELIEF + 3, z, yaw, pitch);
        waitFor("standing on the small ground for " + name, 30_000, () -> mc().player != null && mc().player.onGround());
        Thread.sleep(4000);
        run(() -> {
            mc().player.setYRot(yaw);
            mc().player.setXRot(pitch);
        });
        LOG.info("[smoke] seams: {} from {} blocks over the block's top {}", name, String.format("%.1f", call(() -> mc().player.getY()) - y), where());
        shot(name);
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
        // The steps that follow want open small ground: not the inside of a tower, which is where a player who shrinks on a tower's block ends up.
        var plain = mc().getSingleplayerServer();
        plain.submit(() -> {
            var p = plain.getPlayerList().getPlayers().get(0);
            var level = p.serverLevel();
            long seed = io.github.pirut.microcosm.InPlace.terrain(level).seed();
            for (int far = 0; far <= 12; far++) for (int dx = -far; dx <= far; dx++) for (int dz = -far; dz <= far; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != far) continue;
                int x = p.getBlockX() + dx, z = p.getBlockZ() + dz;
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                var under = level.getBlockState(new net.minecraft.core.BlockPos(x, y - 1, z));
                if (!under.isSolidRender(level, new net.minecraft.core.BlockPos(x, y - 1, z)) || under.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
                boolean wonder = false;
                for (int ax = -1; ax <= 1; ax++) for (int az = -1; az <= 1; az++) for (int ay = -1; ay <= 1; ay++) {
                    wonder |= io.github.pirut.microcosm.gen.Wonders.chosen(seed, x + ax, y + ay, z + az);
                }
                if (wonder) continue;
                if (far > 0) LOG.info("[smoke] moved {} {} blocks off to ground with no wonder on or beside it, {} {} {}", dx, dz, x, y, z);
                p.teleportTo(level, x + 0.5, y, z + 0.5, p.getYRot(), p.getXRot());
                return;
            }
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(3000);
        step("before", () -> shot("fabric-01-before"));
        if (ZONE) {
            zone();
            return;
        }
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
        step("edges", () -> Edges.run(LOG));
        step("plants", this::plants);
        step("cliff", this::cliff);
        step("sea", this::sea);
        step("giant", this::giant);
        step("flora", this::flora);
        step("mobs", this::mobs);
        step("small things", this::smallThings);
        step("rain", this::rain);
        step("benches", this::benches);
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
        step("deep", this::deep);
        step("light", this::light);
        step("death", this::death);
    }

    /**
     * A full block beside the player's block space: its side is a rough cliff of small blocks of its kind, the same on
     * client and server, standing out from the face by differing amounts, and solid.
     */
    private void cliff() throws Exception {
        var server = mc().getSingleplayerServer();
        int[] at = call(() -> new int[] {mc().player.getBlockX(), mc().player.getBlockY(), mc().player.getBlockZ(),
                (int) Math.floor(mc().player.getY() * 128)});
        int bx = at[0], by = at[1], bz = at[2];
        server.submit(() -> {
            var level = server.overworld();
            level.setBlockAndUpdate(new net.minecraft.core.BlockPos(bx + 1, by, bz), net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            // Twenty small blocks back from the face, looking at it and a little up.
            p.teleportTo(level, bx + 1 - 20.0 / 128, at[3] / 128.0 + 4.0 / 128, bz + 0.5, -90, -12);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(6000);
        int face = (bx + 1) * 128 - 1, z0 = bz * 128 + 40, y = at[3] + 12;
        var touching = clientBlock(face, y, z0);
        LOG.info("[smoke] cliff: client {} server {} at the face {}", name(touching), name(serverBlock(face, y, z0)), where());
        LOG.info("[smoke] small cubes {}", java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.SmallCubes.counts())));
        // Depths over a patch of the face, worked out on the client in one go (one block a frame would take minutes).
        java.util.Set<Integer> depths = call(() -> {
            var level = mc().level;
            var terrain = io.github.pirut.microcosm.InPlace.terrain(level);
            java.util.Set<Integer> found = new java.util.TreeSet<>();
            for (int z = z0; z < z0 + 48; z++) for (int h = at[3] + 6; h < at[3] + 30; h += 3) {
                int out = 0;
                while (out < 12) {
                    var state = io.github.pirut.microcosm.InPlace.block(level, terrain, face - out, h, z);
                    if (state == null || state.isAir()) break;
                    out++;
                }
                found.add(out);
            }
            return found;
        });
        for (int z = z0; z < z0 + 48; z += 6) for (int out = 0; out < 10; out++) {
            if (clientBlock(face - out, y, z) != serverBlock(face - out, y, z)) throw new IllegalStateException("client and server cliffs differ at " + z + " " + out);
        }
        LOG.info("[smoke] cliff depths along the face: {}", depths);
        shot("fabric-060-cliff");
        run(() -> mc().player.setYRot(-60));
        Thread.sleep(1500);
        shot("fabric-061-cliff-along");
        if (touching == null || touching.isAir() || !touching.blocksMotion()) throw new IllegalStateException("no solid cliff against the block's side");
        if (depths.size() < 3) throw new IllegalStateException("the cliff is a flat wall: depths " + depths);
        server.submit(() -> server.overworld().removeBlock(new net.minecraft.core.BlockPos(bx + 1, by, bz), false)).get(60, TimeUnit.SECONDS);
        Thread.sleep(2000);
    }

    /**
     * Water beside the player's block: the land runs down to a sand beach, the beach goes on into the water block and
     * under its water line, the water is small blocks of water over a bed, the same on client and server, and a small
     * player in it is in water.
     */
    /** Plants of the normal world beside a small player are grown of small blocks, the same on both sides, and the flat giants hidden. */
    private void flora() throws Exception {
        var server = mc().getSingleplayerServer();
        int[] at = call(() -> new int[] {mc().player.getBlockX(), mc().player.getBlockY(), mc().player.getBlockZ()});
        int bx = at[0], by = at[1], bz = at[2];
        java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> before = new java.util.LinkedHashMap<>();
        server.submit(() -> {
            var level = server.overworld();
            var blocks = new java.util.LinkedHashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>();
            for (int dx = 1; dx <= 2; dx++) for (int dz = -1; dz <= 1; dz++) {
                blocks.put(new net.minecraft.core.BlockPos(bx + dx, by - 1, bz + dz), net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
                blocks.put(new net.minecraft.core.BlockPos(bx + dx, by, bz + dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                blocks.put(new net.minecraft.core.BlockPos(bx + dx, by + 1, bz + dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
            blocks.put(new net.minecraft.core.BlockPos(bx + 1, by, bz), net.minecraft.world.level.block.Blocks.POPPY.defaultBlockState());
            blocks.put(new net.minecraft.core.BlockPos(bx + 1, by, bz + 1), net.minecraft.world.level.block.Blocks.SHORT_GRASS.defaultBlockState());
            blocks.put(new net.minecraft.core.BlockPos(bx + 1, by, bz - 1), net.minecraft.world.level.block.Blocks.RED_MUSHROOM.defaultBlockState());
            blocks.put(new net.minecraft.core.BlockPos(bx + 2, by, bz + 1), net.minecraft.world.level.block.Blocks.OXEYE_DAISY.defaultBlockState());
            blocks.put(new net.minecraft.core.BlockPos(bx + 2, by, bz - 1), net.minecraft.world.level.block.Blocks.FERN.defaultBlockState());
            var sunflower = net.minecraft.world.level.block.Blocks.SUNFLOWER.defaultBlockState();
            blocks.put(new net.minecraft.core.BlockPos(bx + 2, by, bz), sunflower);
            blocks.put(new net.minecraft.core.BlockPos(bx + 2, by + 1, bz),
                    sunflower.setValue(net.minecraft.world.level.block.DoublePlantBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER));
            blocks.forEach((pos, state) -> {
                before.put(pos, level.getBlockState(pos));
                level.setBlock(pos, state, 2 | 16);
            });
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(level, bx + 0.25, by + 70.0 / 128, bz + 0.5, -90, 2);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(12_000);
        int[] probe = call(() -> {
            var grown = io.github.pirut.microcosm.gen.Flora.of(io.github.pirut.microcosm.InPlace.terrain(mc().level), bx + 1, by, bz);
            if (grown == null || grown.blocks.isEmpty()) return new int[] {0, 0};
            int high = 0;
            for (int key : grown.blocks.keySet()) if (key >> 14 > high >> 14) high = key;
            return new int[] {grown.blocks.size(), high};
        });
        if (probe[0] == 0) throw new IllegalStateException("no poppy grew of small blocks");
        int px = (bx + 1) * 128 + (probe[1] & 127), py = by * 128 + (probe[1] >> 14), pz = bz * 128 + (probe[1] >> 7 & 127);
        var head = clientBlock(px, py, pz);
        var stalk = clientBlock((bx + 1) * 128 + 64, by * 128 + 40, bz * 128 + 64);
        if (head == null || head != serverBlock(px, py, pz)) throw new IllegalStateException("the poppy's head differs: client " + name(head) + " server " + name(serverBlock(px, py, pz)));
        waitFor("the game's flat plants hidden", 30_000, () -> io.github.pirut.microcosm.client.SmallCubes.hidden() >= 5);
        Thread.sleep(3000);
        LOG.info("[smoke] flora: poppy of {} small blocks, head {} at row {}, block mid stalk {}, flat plants hidden {} {}", probe[0], name(head), probe[1] >> 14, name(stalk),
                call(() -> io.github.pirut.microcosm.client.SmallCubes.hidden()), where());
        shot("fabric-066-flora");
        // In among them, looking up.
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.teleportTo(server.overworld(), bx + 1 + 30.0 / 128, by + 34.0 / 128, bz + 0.5 + 40.0 / 128, -140, -35);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(4000);
        shot("fabric-067-under-the-flowers");
        server.submit(() -> {
            var level = server.overworld();
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, bx + 0.5, by + 30.0 / 128, bz + 0.5, -90, 30);
            before.forEach((pos, state) -> level.setBlock(pos, state, 2 | 16));
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(3000);
    }

    /** A small sheep and a small zombie stand on the small ground by a small player, and the sheep walks. */
    /** Finds one of each kind of wonder near the player, checks client and server agree on a block of it, and looks at it. */
    private void wonders() throws Exception {
        var server = mc().getSingleplayerServer();
        int[] at = call(() -> new int[] {mc().player.getBlockX(), mc().player.getBlockY(), mc().player.getBlockZ()});
        var kinds = io.github.pirut.microcosm.gen.Wonders.Kind.values();
        int[][] found = call(() -> {
            var terrain = io.github.pirut.microcosm.InPlace.terrain(mc().level);
            int[][] spots = new int[kinds.length][];
            for (int far = 0; far <= 56; far++) for (int dx = -far; dx <= far; dx++) for (int dz = -far; dz <= far; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != far) continue;
                for (int dy = 8; dy >= -8; dy--) {
                    var built = io.github.pirut.microcosm.gen.Wonders.of(terrain, at[0] + dx, at[1] + dy, at[2] + dz);
                    if (built == null || built.kind == null || spots[built.kind.ordinal()] != null || built.hard.isEmpty()) continue;
                    int key = built.hard.keySet().iterator().nextInt();
                    spots[built.kind.ordinal()] = new int[] {at[0] + dx, at[1] + dy, at[2] + dz, built.floor(), key, built.hard.size()};
                }
            }
            return spots;
        });
        int seen = 0;
        for (var kind : kinds) {
            int[] spot = found[kind.ordinal()];
            if (spot == null) {
                LOG.info("[smoke] wonders: no {} within 56 blocks", kind);
                continue;
            }
            seen++;
            int bx = spot[0], by = spot[1], bz = spot[2], floor = spot[3], key = spot[4];
            boolean tall = kind == io.github.pirut.microcosm.gen.Wonders.Kind.TOWER || kind == io.github.pirut.microcosm.gen.Wonders.Kind.SWORD;
            boolean wide = kind == io.github.pirut.microcosm.gen.Wonders.Kind.VILLAGE || kind.ordinal() >= 6;
            int back = tall ? 44 : wide ? 46 : 30, up = tall ? 12 : wide ? 26 : 14;
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                p.getAbilities().mayfly = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(server.overworld(), bx + (64 - back) / 128.0, by + (floor + up) / 128.0, bz + (64 - back) / 128.0, -45, tall ? -28 : wide ? 22 : 12);
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(14_000);
            int x = bx * 128 + (key & 127), y = by * 128 + (key >> 14), z = bz * 128 + (key >> 7 & 127);
            var client = clientBlock(x, y, z);
            var onServer = serverBlock(x, y, z);
            LOG.info("[smoke] wonders: {} on block {} {} {} of {} small blocks, floor {}; one of them {} (server {}); small cubes {} {}", kind, bx, by, bz, spot[5], floor,
                    name(client), name(onServer), java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.SmallCubes.counts())), where());
            shot("fabric-0" + (kind.ordinal() < 6 ? 70 + kind.ordinal() : 74 + kind.ordinal()) + "-wonder-" + kind.name().toLowerCase(java.util.Locale.ROOT));
            if (client == null || client != onServer) throw new IllegalStateException("a block of the " + kind + " differs: client " + name(client) + " server " + name(onServer));
        }
        if (seen == 0) throw new IllegalStateException("no wonder within 56 blocks");
        if (found[io.github.pirut.microcosm.gen.Wonders.Kind.TOWER.ordinal()] != null) {
            // From inside the tower's door, looking up the stair.
            int[] spot = found[io.github.pirut.microcosm.gen.Wonders.Kind.TOWER.ordinal()];
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                p.teleportTo(server.overworld(), spot[0] + 68.5 / 128, spot[1] + (spot[3] + 1.2) / 128.0, spot[2] + 64.5 / 128, 90, -50);
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(6000);
            shot("fabric-076-tower-stair");
        }
        if (found[io.github.pirut.microcosm.gen.Wonders.Kind.VILLAGE.ordinal()] != null) {
            // Standing in the village, by the well: the villagers come out.
            int[] spot = found[io.github.pirut.microcosm.gen.Wonders.Kind.VILLAGE.ordinal()];
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                p.teleportTo(server.overworld(), spot[0] + 58.5 / 128, spot[1] + (spot[3] + 0.5) / 128.0, spot[2] + 58.5 / 128, -45, 5);
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(12_000);
            String folk = server.submit(() -> {
                var box = new net.minecraft.world.phys.AABB(spot[0], spot[1], spot[2], spot[0] + 1, spot[1] + 1, spot[2] + 1);
                var all = server.overworld().getEntitiesOfClass(net.minecraft.world.entity.npc.Villager.class, box);
                StringBuilder out = new StringBuilder().append(all.size());
                for (var one : all) out.append(' ').append(one.getVillagerData().getProfession()).append('@').append(String.format("%.3f,%.3f,%.3f", one.getX(), one.getY(), one.getZ()))
                        .append(one.onGround() ? " standing" : " in the air");
                return out.toString();
            }).get(60, TimeUnit.SECONDS);
            LOG.info("[smoke] wonders: villagers in the village: {} {}", folk, where());
            shot("fabric-077-villagers");
            if (folk.startsWith("0")) throw new IllegalStateException("no small villagers came to the village");
            // Trading with one of them: stand in front of it and ask.
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                var box = new net.minecraft.world.phys.AABB(spot[0], spot[1], spot[2], spot[0] + 1, spot[1] + 1, spot[2] + 1);
                var one = server.overworld().getEntitiesOfClass(net.minecraft.world.entity.npc.Villager.class, box).get(0);
                p.teleportTo(server.overworld(), one.getX() - 1.6 / 128, one.getY() + 0.3 / 128, one.getZ(), -90, 0);
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(1500);
            boolean asked = call(() -> {
                net.minecraft.world.entity.npc.Villager nearest = null;
                for (var entity : mc().level.entitiesForRendering()) {
                    if (entity instanceof net.minecraft.world.entity.npc.Villager villager && (nearest == null || villager.distanceToSqr(mc().player) < nearest.distanceToSqr(mc().player))) nearest = villager;
                }
                if (nearest == null) return false;
                mc().gameMode.interact(mc().player, nearest, InteractionHand.MAIN_HAND);
                return true;
            });
            boolean[] trading = new boolean[1];
            try {
                waitFor("the villager's trades", 15_000, () -> mc().screen instanceof net.minecraft.client.gui.screens.inventory.MerchantScreen);
                trading[0] = true;
            } catch (IllegalStateException none) {
                // Said below.
            }
            int offers = trading[0] ? call(() -> ((net.minecraft.client.gui.screens.inventory.MerchantScreen) mc().screen).getMenu().getOffers().size()) : 0;
            LOG.info("[smoke] wonders: asked a small villager to trade {}, trading {}, offers {} {}", asked, trading[0], offers, where());
            Thread.sleep(1000);
            shot("fabric-078-trading");
            run(() -> {
                if (mc().player != null) mc().player.closeContainer();
            });
            Thread.sleep(1000);
            // The village by night, from over its edge: lit by its lamps in the dark.
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                server.overworld().setDayTime(18000);
                p.getAbilities().mayfly = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(server.overworld(), spot[0] + 18 / 128.0, spot[1] + (spot[3] + 26) / 128.0, spot[2] + 18 / 128.0, -45, 22);
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(9000);
            shot("fabric-079-village-by-night");
            server.submit(() -> server.overworld().setDayTime(6000)).get(60, TimeUnit.SECONDS);
            Thread.sleep(3000);
            if (!trading[0] || offers == 0) throw new IllegalStateException("a small villager would not trade");
        }
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(server.overworld(), at[0] + 0.5, at[1] + 30.0 / 128, at[2] + 0.5, -90, 30);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(4000);
    }

    /** Makes it rain: drops the size of a small head come down round the player and burst on the small ground. */
    private void rain() throws Exception {
        var server = mc().getSingleplayerServer();
        int[] at = call(() -> new int[] {mc().player.getBlockX(), mc().player.getBlockY(), mc().player.getBlockZ()});
        int[] before = call(() -> io.github.pirut.microcosm.client.Weather.counts());
        server.submit(() -> {
            server.overworld().setWeatherParameters(0, 6000, true, false);
            var p = server.getPlayerList().getPlayers().get(0);
            p.teleportTo(server.overworld(), at[0] + 0.5, at[1] + 30.0 / 128, at[2] + 0.5, -90, -8);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(9000);
        boolean wet = call(() -> mc().level.isRainingAt(mc().player.blockPosition().above()));
        int[] now = call(() -> io.github.pirut.microcosm.client.Weather.counts());
        LOG.info("[smoke] rain: raining on the player {}, drops fallen {} landed {} on the player {} {}", wet, now[0] - before[0], now[1] - before[1], now[2] - before[2], where());
        shot("fabric-0695-rain");
        server.submit(() -> server.overworld().setWeatherParameters(6000, 0, false, false)).get(60, TimeUnit.SECONDS);
        if (wet && now[1] <= before[1]) throw new IllegalStateException("it rains on the player and no drop has landed");
        Thread.sleep(3000);
    }

    /** How many small blocks a thing is over the small ground under it: -99 inside the ground, 999 with none under it. */
    private static double over(net.minecraft.world.level.Level level, net.minecraft.world.entity.Entity thing) {
        var terrain = io.github.pirut.microcosm.InPlace.terrain(level);
        if (terrain == null) return 999;
        // Under any part of it: a thing half over a step lies on the step, a block higher than the ground under its middle.
        // Only for what lies on the ground: a snowball or an arrow that struck the side of a step has its middle clear and its sides in the step.
        double reach = thing.getBbWidth() / 2 * 0.99, least = 999;
        int corners = thing instanceof net.minecraft.world.entity.projectile.Projectile ? 1 : 5;
        for (int corner = 0; corner < corners; corner++) {
            double x = thing.getX() + (corner == 0 ? 0 : corner % 2 == 0 ? reach : -reach), z = thing.getZ() + (corner == 0 ? 0 : corner > 2 ? reach : -reach);
            int ix = (int) Math.floor(x * 128), iz = (int) Math.floor(z * 128), top = (int) Math.floor(thing.getY() * 128 + 0.3);
            if (io.github.pirut.microcosm.InPlace.solid(level, terrain, ix, top, iz)) return -99;
            for (int iy = top - 1; iy >= top - 60; iy--) {
                if (io.github.pirut.microcosm.InPlace.solid(level, terrain, ix, iy, iz)) {
                    least = Math.min(least, thing.getY() * 128 - (iy + 1));
                    break;
                }
            }
        }
        return least;
    }

    /** What a small player throws down, throws and shoots is as small as they are and lands on the small ground. */
    private void smallThings() throws Exception {
        var server = mc().getSingleplayerServer();
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            // Open small ground, not the inside of a pyramid or a castle: the nearest block with no wonder on or by it.
            var level = p.serverLevel();
            var terrain = io.github.pirut.microcosm.InPlace.terrain(level);
            double tx = p.getX(), ty = p.getY(), tz = p.getZ();
            search:
            for (int far = 0; far <= 12; far++) for (int dx = -far; dx <= far; dx++) for (int dz = -far; dz <= far; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != far) continue;
                int x = p.getBlockX() + dx, z = p.getBlockZ() + dz;
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                var below = new net.minecraft.core.BlockPos(x, y - 1, z);
                var under = level.getBlockState(below);
                if (!under.isSolidRender(level, below) || under.is(net.minecraft.tags.BlockTags.LEAVES) || !level.getBlockState(below.above()).isAir()) continue;
                boolean wonder = false;
                for (int ax = -1; ax <= 1; ax++) for (int az = -1; az <= 1; az++) for (int ay = -2; ay <= 2; ay++) {
                    wonder |= io.github.pirut.microcosm.gen.Wonders.chosen(terrain.seed(), x + ax, y + ay, z + az);
                }
                if (wonder) continue;
                tx = x + 0.5;
                tz = z + 0.5;
                ty = io.github.pirut.microcosm.InPlace.floor(level, terrain, tx, y, tz);
                break search;
            }
            p.teleportTo(level, tx, ty, tz, -90, 25);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(4000);
        var dropped = server.submit(() -> server.getPlayerList().getPlayers().get(0).drop(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND), false, true))
                .get(60, TimeUnit.SECONDS);
        if (dropped == null) throw new IllegalStateException("nothing was thrown down");
        Thread.sleep(1500);
        double[] item = server.submit(() -> {
            var level = (net.minecraft.server.level.ServerLevel) dropped.level();
            var p = server.getPlayerList().getPlayers().get(0);
            return new double[] {io.github.pirut.microcosm.Sized.of(dropped), dropped.getBbWidth() * 128, over(level, dropped), dropped.onGround() ? 1 : 0,
                    Math.hypot(dropped.getX() - p.getX(), dropped.getZ() - p.getZ()) * 128, dropped.isAlive() ? 1 : 0};
        }).get(60, TimeUnit.SECONDS);
        float seen = call(() -> {
            var mine = mc().level.getEntity(dropped.getId());
            return mine == null ? -1.0F : io.github.pirut.microcosm.Sized.of(mine);
        });
        LOG.info("[smoke] small things: item size {} (this game sees {}), {} small blocks wide, {} small blocks over the small ground, on the ground {}, {} small blocks from the player, there {} {}",
                item[0], seen, item[1], item[2], item[3] == 1, item[4], item[5] == 1, where());
        shot("fabric-0691-small-item");
        server.submit(dropped::discard).get(60, TimeUnit.SECONDS);
        if (item[0] > 0.01) throw new IllegalStateException("the item a small player threw down is not small");
        if (seen > 0.01) throw new IllegalStateException("the player's game does not know the thrown item is small");
        if (item[5] == 1 && (item[2] < -0.6 || item[2] > 0.6)) throw new IllegalStateException("the small item is not lying on the small ground");

        var ball = new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.entity.projectile.Snowball>();
        var arrow = new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.entity.projectile.Arrow>();
        double[] sped = server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            var level = p.serverLevel();
            // Nothing alive in the way: a small animal that wandered up, or the cow of an earlier step standing over the player, takes the arrow.
            for (var near : level.getEntities(p, p.getBoundingBox().inflate(1.5), e -> e instanceof net.minecraft.world.entity.LivingEntity && !(e instanceof net.minecraft.world.entity.player.Player))) near.discard();
            var b = new net.minecraft.world.entity.projectile.Snowball(level, p);
            b.setItem(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SNOWBALL));
            b.shootFromRotation(p, p.getXRot(), p.getYRot(), 0.0F, 1.5F, 1.0F);
            level.addFreshEntity(b);
            ball.set(b);
            var a = new net.minecraft.world.entity.projectile.Arrow(level, p, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW), null);
            a.shootFromRotation(p, p.getXRot(), p.getYRot(), 0.0F, 1.0F, 1.0F);
            level.addFreshEntity(a);
            arrow.set(a);
            return new double[] {io.github.pirut.microcosm.Sized.of(b), b.getDeltaMovement().length() * 128, io.github.pirut.microcosm.Sized.of(a), a.getDeltaMovement().length() * 128};
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(3000);
        double[] shots = server.submit(() -> {
            var b = ball.get();
            var a = arrow.get();
            var level = (net.minecraft.server.level.ServerLevel) a.level();
            var p = server.getPlayerList().getPlayers().get(0);
            b.setPos(b.position().subtract(b.getDeltaMovement()));
            return new double[] {b.isRemoved() ? 1 : 0, over(level, b), a.saveWithoutId(new net.minecraft.nbt.CompoundTag()).getBoolean("inGround") ? 1 : 0,
                    over(level, a), Math.hypot(a.getX() - p.getX(), a.getZ() - p.getZ()) * 128, a.getBbWidth() * 128};
        }).get(60, TimeUnit.SECONDS);
        float arrowSeen = call(() -> {
            var mine = mc().level.getEntity(arrow.get().getId());
            return mine == null ? -1.0F : io.github.pirut.microcosm.Sized.of(mine);
        });
        LOG.info("[smoke] small things: snowball size {} left the hand at {} small blocks a tick, gone {} at {} small blocks over the small ground; arrow size {} (this game sees {}) left at {}, "
                + "stuck {} at {} small blocks over the small ground, {} small blocks from the player, {} wide {}",
                sped[0], sped[1], shots[0] == 1, shots[1], sped[2], arrowSeen, sped[3], shots[2] == 1, shots[3], shots[4], shots[5], where());
        shot("fabric-0692-small-arrow");
        server.submit(() -> {
            ball.get().discard();
            arrow.get().discard();
        }).get(60, TimeUnit.SECONDS);
        if (sped[0] > 0.01 || sped[2] > 0.01) throw new IllegalStateException("what a small player threw or shot is not small");
        if (sped[1] > 4 || sped[3] > 4) throw new IllegalStateException("a small throw left the hand at full-size speed");
        if (shots[0] != 1 || shots[1] < -1.6 || shots[1] > 3) throw new IllegalStateException("the small snowball did not land on the small ground");
        if (shots[2] != 1 || shots[3] < -1.6 || shots[3] > 3) throw new IllegalStateException("the small arrow did not stick in the small ground");

        // A small sheep dies: its wool, meat and experience are as small as it was.
        var sheep = new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.entity.Mob>();
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            var level = p.serverLevel();
            double x = p.getX() + 6.0 / 128, z = p.getZ();
            double y = io.github.pirut.microcosm.InPlace.floor(level, io.github.pirut.microcosm.InPlace.terrain(level), x, p.getY(), z);
            var made = io.github.pirut.microcosm.SmallMobs.spawn(level, net.minecraft.world.entity.EntityType.SHEEP, new net.minecraft.world.phys.Vec3(x, y + 1.0 / 128, z), 90);
            sheep.set(made);
            if (made != null) made.hurt(level.damageSources().playerAttack(p), 1000.0F);
        }).get(60, TimeUnit.SECONDS);
        if (sheep.get() == null) throw new IllegalStateException("no small sheep could be made");
        Thread.sleep(400);
        String left = server.submit(() -> {
            var m = sheep.get();
            var level = m.level();
            StringBuilder said = new StringBuilder();
            float biggest = 0;
            int things = 0;
            for (var near : level.getEntities(m, m.getBoundingBox().inflate(0.5), e -> e instanceof net.minecraft.world.entity.item.ItemEntity || e instanceof net.minecraft.world.entity.ExperienceOrb)) {
                things++;
                biggest = Math.max(biggest, io.github.pirut.microcosm.Sized.of(near));
                said.append(near.getType().toShortString()).append(" size ").append(io.github.pirut.microcosm.Sized.of(near)).append(' ')
                        .append(Math.hypot(near.getX() - m.getX(), near.getZ() - m.getZ()) * 128).append(" small blocks off, ").append(over(level, near)).append(" over the ground; ");
            }
            return things + " things, biggest " + biggest + ": " + said;
        }).get(60, TimeUnit.SECONDS);
        LOG.info("[smoke] small things: a small sheep dead {} left {} {}", !sheep.get().isAlive(), left, where());
        shot("fabric-0693-small-loot");
        if (left.contains("size 1.0")) throw new IllegalStateException("a small creature left something full size behind");

        // A fall of a dozen small blocks hurts a small player as a fall of a dozen blocks does.
        float[] health = new float[2];
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            p.setHealth(p.getMaxHealth());
            health[0] = p.getHealth();
            p.teleportTo(p.serverLevel(), p.getX(), p.getY() + 12.0 / 128, p.getZ(), p.getYRot(), p.getXRot());
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(3500);
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            health[1] = p.getHealth();
            p.setHealth(p.getMaxHealth());
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        }).get(60, TimeUnit.SECONDS);
        LOG.info("[smoke] small things: a fall of 12 small blocks took health from {} to {} {}", health[0], health[1], where());
        if (health[1] > health[0] - 4 || health[1] <= 0) throw new IllegalStateException("a fall of 12 small blocks did not hurt a small player as 12 blocks would");
    }

    private void mobs() throws Exception {
        var server = mc().getSingleplayerServer();
        var sheep = new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.entity.Mob>();
        var zombie = new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.entity.Mob>();
        double[] start = server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            var level = p.serverLevel();
            var terrain = io.github.pirut.microcosm.InPlace.terrain(level);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, p.getX(), p.getY(), p.getZ(), -90, 12);
            double x = p.getX() + 7.0 / 128, z = p.getZ();
            double y = io.github.pirut.microcosm.InPlace.floor(level, terrain, x, p.getY(), z);
            sheep.set(io.github.pirut.microcosm.SmallMobs.spawn(level, net.minecraft.world.entity.EntityType.SHEEP, new net.minecraft.world.phys.Vec3(x, y + 1.0 / 128, z), 90));
            double zy = io.github.pirut.microcosm.InPlace.floor(level, terrain, x, p.getY(), z + 4.0 / 128);
            zombie.set(io.github.pirut.microcosm.SmallMobs.spawn(level, net.minecraft.world.entity.EntityType.ZOMBIE, new net.minecraft.world.phys.Vec3(x, zy + 1.0 / 128, z + 4.0 / 128), 90));
            return new double[] {x, y, z};
        }).get(60, TimeUnit.SECONDS);
        if (sheep.get() == null || zombie.get() == null) throw new IllegalStateException("small mobs could not be made");
        Thread.sleep(5000);
        shot("fabric-068-small-mobs");
        double[] moved = new double[1];
        waitFor("the small sheep walking", 40_000, () -> {
            var m = sheep.get();
            moved[0] = Math.hypot(m.getX() - start[0], m.getZ() - start[2]) * 128;
            return moved[0] > 1.5;
        });
        var m = sheep.get();
        double fell = (start[1] - m.getY()) * 128;
        LOG.info("[smoke] mobs: sheep alive {} scale {} walked {} small blocks, {} below where it began, on the ground {}; zombie alive {}; made {} {}", m.isAlive(), m.getScale(),
                moved[0], fell, m.onGround(), zombie.get().isAlive(), io.github.pirut.microcosm.SmallMobs.made(), where());
        // Downhill, off a ledge or into the sea is where a sheep may go; through the ground and out of its block is not.
        if (fell > 110) throw new IllegalStateException("the small sheep did not stay on the small ground");
        shot("fabric-069-small-mobs-later");
        server.submit(() -> {
            sheep.get().discard();
            zombie.get().discard();
        }).get(60, TimeUnit.SECONDS);
    }

    /** A cow walks past a small player: each of its steps is felt. */
    private void giant() throws Exception {
        var server = mc().getSingleplayerServer();
        int[] at = call(() -> new int[] {mc().player.getBlockX(), mc().player.getBlockY(), mc().player.getBlockZ()});
        var cow = new java.util.concurrent.atomic.AtomicReference<net.minecraft.world.entity.animal.Cow>();
        java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> paddock = new java.util.LinkedHashMap<>();
        server.submit(() -> {
            var level = server.overworld();
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, at[0] + 0.5, at[1] + 30.0 / 128, at[2] + 0.5, -90, -25);
            // Level ground for it to walk on, fenced by nothing but its orders: the shore or a hole beside the player is no place to listen for steps.
            for (int dx = 1; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = -1; dy <= 2; dy++) {
                var pos = new net.minecraft.core.BlockPos(at[0] + dx, at[1] + dy, at[2] + dz);
                paddock.put(pos, level.getBlockState(pos));
                level.setBlock(pos, (dy < 0 ? net.minecraft.world.level.block.Blocks.GRASS_BLOCK : net.minecraft.world.level.block.Blocks.AIR).defaultBlockState(), 2 | 16);
            }
            var made = net.minecraft.world.entity.EntityType.COW.create(level);
            made.moveTo(at[0] + 2.5, at[1] + 0.1, at[2] - 1.5, 0, 0);
            level.addFreshEntity(made);
            cow.set(made);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(2000);
        float before = call(() -> io.github.pirut.microcosm.client.Ambience.felt()[0]);
        server.submit(() -> cow.get().getNavigation().moveTo(at[0] + 2.5, at[1], at[2] + 3.5, 1.3)).get(60, TimeUnit.SECONDS);
        Thread.sleep(1500);
        shot("fabric-065-giant");
        // A cow goes where it likes; it is sent back and forth past the player until a step of it has been felt.
        for (int turn = 0; turn < 15 && call(() -> io.github.pirut.microcosm.client.Ambience.felt()[0]) <= before; turn++) {
            int to = turn;
            server.submit(() -> {
                cow.get().getNavigation().moveTo(at[0] + 2.5, at[1], at[2] + ((to & 1) == 0 ? -2.5 : 3.5), 1.3);
                LOG.info("[smoke] giant: the cow is at {} on the ground {} walked {}", cow.get().position(), cow.get().onGround(), cow.get().walkDist);
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(2000);
        }
        waitFor("a giant's step felt", 5_000, () -> io.github.pirut.microcosm.client.Ambience.felt()[0] > before);
        LOG.info("[smoke] giant: steps felt and shake {} {}", java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.Ambience.felt())), where());
        server.submit(() -> {
            cow.get().discard();
            paddock.forEach((pos, state) -> server.overworld().setBlock(pos, state, 2 | 16));
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(1000);
    }

    private void sea() throws Exception {
        var server = mc().getSingleplayerServer();
        int[] at = call(() -> new int[] {mc().player.getBlockX(), mc().player.getBlockY(), mc().player.getBlockZ()});
        int bx = at[0], by = at[1], bz = at[2];
        java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> before = new java.util.LinkedHashMap<>();
        server.submit(() -> {
            var level = server.overworld();
            for (int dx = 1; dx <= 3; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = 0; dy >= -1; dy--) {
                var pos = new net.minecraft.core.BlockPos(bx + dx, by + dy, bz + dz);
                before.put(pos, level.getBlockState(pos));
                level.setBlock(pos, (dy == 0 ? net.minecraft.world.level.block.Blocks.AIR : net.minecraft.world.level.block.Blocks.WATER).defaultBlockState(), 2 | 16);
            }
            for (int dx = 1; dx <= 3; dx++) for (int dz = -1; dz <= 1; dz++) {
                var pos = new net.minecraft.core.BlockPos(bx + dx, by - 2, bz + dz);
                before.put(pos, level.getBlockState(pos));
                level.setBlock(pos, net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState(), 2 | 16);
            }
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            // On the land's last few small blocks, looking out to sea.
            p.teleportTo(level, bx + 1 - 14.0 / 128, by + 12.0 / 128, bz + 0.41, -90, 12);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(10_000);
        int x0 = (bx + 1) * 128, y0 = (by - 1) * 128, z = bz * 128 + 64;
        var water = clientBlock(x0 + 64, y0 + 100, z);
        var strand = clientBlock(x0 + 2, y0 + 118, z);
        var land = clientBlock(x0 - 3, by * 128, z);
        var overLand = clientBlock(x0 - 3, by * 128 + 6, z);
        int bed = call(() -> {
            var level = mc().level;
            var terrain = io.github.pirut.microcosm.InPlace.terrain(level);
            for (int y = 114; y >= 0; y--) if (io.github.pirut.microcosm.InPlace.solid(level, terrain, x0 + 64, y0 + y, z)) return y;
            return -1;
        });
        LOG.info("[smoke] sea: water {} (server {}), beach in the water block {}, land's edge {} with {} over it, bed {} rows up {}",
                name(water), name(serverBlock(x0 + 64, y0 + 100, z)), name(strand), name(land), name(overLand), bed, where());
        LOG.info("[smoke] small cubes {}", java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.SmallCubes.counts())));
        shot("fabric-062-shore");
        // From a little way up and back, flying: the land, the beach and the sea in one view.
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(server.overworld(), bx + 1 - 40.0 / 128, by + 34.0 / 128, bz + 0.3, -70, 28);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(2500);
        shot("fabric-0625-shore-from-above");
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
        }).get(60, TimeUnit.SECONDS);
        for (int out = 0; out < 128; out += 16) for (int y = 4; y < 128; y += 16) {
            if (clientBlock(x0 + out, y0 + y, z) != serverBlock(x0 + out, y0 + y, z)) throw new IllegalStateException("client and server seas differ at " + out + " " + y);
        }
        // Into the sea: under the water line, out from the shore, looking back at it.
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.teleportTo(server.overworld(), bx + 1 + 50.0 / 128, by - 1 + 104.0 / 128, bz + 0.41, 70, 8);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(2500);
        boolean wet = call(() -> mc().player.isInWater());
        LOG.info("[smoke] sea: in the water {} {}", wet, where());
        waitFor("fish in the small sea", 30_000, () -> io.github.pirut.microcosm.client.SmallLife.counts()[0] > 0);
        LOG.info("[smoke] sea: fish and bees {}, cube meshes held {} drawn {}", java.util.Arrays.toString(call(() -> io.github.pirut.microcosm.client.SmallLife.counts())),
                call(() -> io.github.pirut.microcosm.client.SmallCubes.counts()[1]), call(() -> io.github.pirut.microcosm.client.SmallCubes.drawn()));
        shot("fabric-063-in-the-sea");
        run(() -> mc().player.setXRot(55));
        Thread.sleep(1500);
        shot("fabric-064-sea-bed");
        // Up to a fish, from just outside where it would bolt.
        double[] fish = call(() -> io.github.pirut.microcosm.client.SmallLife.fishNear(mc().player.getX(), mc().player.getEyeY(), mc().player.getZ()));
        if (fish != null) {
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                p.getAbilities().mayfly = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(server.overworld(), fish[0] - 5.0 / 128, fish[1] - 1.5 / 128, fish[2], -90, 0);
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(1200);
            double[] now = call(() -> io.github.pirut.microcosm.client.SmallLife.fishNear(mc().player.getX(), mc().player.getEyeY(), mc().player.getZ()));
            LOG.info("[smoke] sea: a fish at {}, now {} {}", java.util.Arrays.toString(fish), java.util.Arrays.toString(now), where());
            shot("fabric-0645-fish");
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
            }).get(60, TimeUnit.SECONDS);
        }
        server.submit(() -> {
            var level = server.overworld();
            var p = server.getPlayerList().getPlayers().get(0);
            p.teleportTo(level, bx + 0.5, by + 30.0 / 128, bz + 0.5, -90, 30);
            before.forEach((pos, state) -> level.setBlock(pos, state, 2 | 16));
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(3000);
        if (water == null || !(water.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock)) throw new IllegalStateException("no small water in the water block: " + name(water));
        if (strand == null || !strand.blocksMotion()) throw new IllegalStateException("no beach in the water block beside the land: " + name(strand));
        if (land == null || !land.blocksMotion() || overLand == null || overLand.blocksMotion()) throw new IllegalStateException("the land does not run down to the water: " + name(land) + " under " + name(overLand));
        if (bed < 0 || bed > 95) throw new IllegalStateException("no sea bed under the water: " + bed);
        if (!wet) throw new IllegalStateException("a small player in the sea is not in water");
    }

    /** The small block at a place as the client has it, and as the server has it. */
    private static net.minecraft.world.level.block.state.BlockState clientBlock(int x, int y, int z) throws Exception {
        return call(() -> io.github.pirut.microcosm.InPlace.block(mc().level, io.github.pirut.microcosm.InPlace.terrain(mc().level), x, y, z));
    }

    private static net.minecraft.world.level.block.state.BlockState serverBlock(int x, int y, int z) throws Exception {
        var server = mc().getSingleplayerServer();
        return server.submit(() -> {
            var level = server.getPlayerList().getPlayers().get(0).serverLevel();
            return io.github.pirut.microcosm.InPlace.block(level, io.github.pirut.microcosm.InPlace.terrain(level), x, y, z);
        }).get(60, TimeUnit.SECONDS);
    }

    private static String name(net.minecraft.world.level.block.state.BlockState state) {
        return state == null ? "(no small world)" : BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    /**
     * A small plant near the player with level, open ground two small blocks to its west to stand on: its place, or
     * null. {@code not} is a plant to pass over.
     */
    private static int[] findPlant(int[] not, boolean nudged) throws Exception {
        return call(() -> {
            var level = mc().level;
            var terrain = io.github.pirut.microcosm.InPlace.terrain(level);
            var p = mc().player;
            int cx = (int) Math.floor(p.getX() * 128), cy = (int) Math.floor(p.getY() * 128), cz = (int) Math.floor(p.getZ() * 128);
            int[] best = null;
            double bestFar = Double.MAX_VALUE;
            for (int dx = -40; dx <= 40; dx++) for (int dz = -40; dz <= 40; dz++) for (int dy = 30; dy >= -30; dy--) {
                int x = cx + dx, y = cy + dy, z = cz + dz;
                var state = io.github.pirut.microcosm.InPlace.block(level, terrain, x, y, z);
                if (state == null || state.isAir() || state.blocksMotion() || !state.getFluidState().isEmpty()) continue;
                if (io.github.pirut.microcosm.InPlace.shape(state, x, y, z).isEmpty() || nudged && !state.hasOffsetFunction()) continue;
                if (not != null && Math.abs(not[0] - x) < 6 && Math.abs(not[2] - z) < 6) continue;
                boolean stand = io.github.pirut.microcosm.InPlace.solid(level, terrain, x, y - 1, z);
                for (int west = 1; west <= 2 && stand; west++) {
                    var feet = io.github.pirut.microcosm.InPlace.block(level, terrain, x - west, y, z);
                    var head = io.github.pirut.microcosm.InPlace.block(level, terrain, x - west, y + 1, z);
                    var over = io.github.pirut.microcosm.InPlace.block(level, terrain, x - west, y + 2, z);
                    stand = feet != null && feet.isAir() && head != null && head.isAir() && over != null && over.isAir()
                            && io.github.pirut.microcosm.InPlace.solid(level, terrain, x - west, y - 1, z);
                }
                double far = dx * dx + dz * dz + dy * dy;
                if (stand && far < bestFar) {
                    bestFar = far;
                    best = new int[] {x, y, z};
                }
            }
            return best;
        });
    }

    /** Stands the player two small blocks west of a small block, looking at a point of it. */
    private static void standBy(int[] at, double aimY) throws Exception {
        // In line with the middle of the plant's own outline, which for a flower is off the middle of its block.
        double middle = call(() -> {
            var state = io.github.pirut.microcosm.InPlace.block(mc().level, io.github.pirut.microcosm.InPlace.terrain(mc().level), at[0], at[1], at[2]);
            var shape = state == null ? null : io.github.pirut.microcosm.InPlace.shape(state, at[0], at[1], at[2]);
            return shape == null || shape.isEmpty() ? 0.5 : (shape.min(net.minecraft.core.Direction.Axis.Z) + shape.max(net.minecraft.core.Direction.Axis.Z)) / 2;
        });
        double x = (at[0] - 1.5) / 128, y = at[1] / 128.0, z = (at[2] + middle) / 128;
        var server = mc().getSingleplayerServer();
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            double eye = y + p.getEyeHeight();
            float pitch = (float) Math.toDegrees(Math.atan2(eye - (at[1] + aimY) / 128, 2.0 / 128));
            p.teleportTo(p.serverLevel(), x, y, z, -90, pitch);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(1500);
    }

    /**
     * The small plants are blocks: one is looked at and broken, and another goes when the ground under it is dug away.
     */
    private void plants() throws Exception {
        // A grass block is put beside the player, so the plants looked at are a meadow's grass and flowers: the game
        // draws those a little off the middle of their block, and the outline has to be there too.
        var server = mc().getSingleplayerServer();
        server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            var level = p.serverLevel();
            var ground = p.blockPosition().offset(2, -1, 0);
            level.setBlockAndUpdate(ground, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(ground.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(ground.above(2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, ground.getX() + 0.5, ground.getY() + 1 + 30.0 / 128, ground.getZ() + 0.5, -90, 30);
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(6000);
        LOG.info("[smoke] on the meadow {}", where());
        LOG.info("[smoke] meadow blocks: {}", server.submit(() -> {
            var p = server.getPlayerList().getPlayers().get(0);
            var level = p.serverLevel();
            var at = p.blockPosition();
            var terrain = io.github.pirut.microcosm.InPlace.terrain(level);
            return "server player " + p.position() + " in " + at + ": under " + level.getBlockState(at.below()) + ", at " + level.getBlockState(at) + ", over " + level.getBlockState(at.above())
                    + "; cells under " + terrain.cells().at(at.getX(), at.getY() - 1, at.getZ()).kind() + " at " + terrain.cells().at(at.getX(), at.getY(), at.getZ()).kind()
                    + "; sky " + level.getBrightness(net.minecraft.world.level.LightLayer.SKY, at) + " time " + level.getDayTime();
        }).get(60, TimeUnit.SECONDS));
        LOG.info("[smoke] meadow blocks, client: {}", call(() -> {
            var at = mc().player.blockPosition();
            var terrain = io.github.pirut.microcosm.InPlace.terrain(mc().level);
            return "under " + mc().level.getBlockState(at.below()) + ", at " + mc().level.getBlockState(at) + "; cells under " + terrain.cells().at(at.getX(), at.getY() - 1, at.getZ()).kind()
                    + " at " + terrain.cells().at(at.getX(), at.getY(), at.getZ()).kind() + "; sky " + mc().level.getBrightness(net.minecraft.world.level.LightLayer.SKY, at)
                    + " cubes " + java.util.Arrays.toString(io.github.pirut.microcosm.client.SmallCubes.counts()) + " drawn " + io.github.pirut.microcosm.client.SmallCubes.drawn();
        }));
        int[] plant = findPlant(null, true);
        if (plant == null) {
            LOG.info("[smoke] no grass or flower near: any plant will do");
            plant = findPlant(null, false);
        }
        if (plant == null) throw new IllegalStateException("no small plant with ground beside it within 40 small blocks");
        var kind = clientBlock(plant[0], plant[1], plant[2]);
        LOG.info("[smoke] plant {} at {} {} {}; the server has {}", name(kind), plant[0], plant[1], plant[2], name(serverBlock(plant[0], plant[1], plant[2])));
        if (serverBlock(plant[0], plant[1], plant[2]) != kind) throw new IllegalStateException("the server does not have the plant the client shows");
        standBy(plant, 0.3);
        int[] aimed = call(() -> io.github.pirut.microcosm.client.TinyReach.target());
        LOG.info("[smoke] looking at {} {}", aimed == null ? "nothing" : aimed[0] + " " + aimed[1] + " " + aimed[2], where());
        shot("fabric-056-plant-aimed");
        if (aimed == null || aimed[0] != plant[0] || aimed[1] != plant[1] || aimed[2] != plant[2]) throw new IllegalStateException("the plant is not what is looked at");
        holdOn = plant;
        io.github.pirut.microcosm.client.TinyReach.held = true;
        for (int i = 0; i < 150 && holdOn != null; i++) Thread.sleep(20);
        holdOn = null;
        io.github.pirut.microcosm.client.TinyReach.held = false;
        // At once, while the scraps of the plant are still in the air.
        Thread.sleep(150);
        run(() -> Screenshot.grab(out.toFile(), "fabric-0565-plant-scraps.png", mc().getMainRenderTarget(), m -> {}));
        Thread.sleep(1500);
        var left = serverBlock(plant[0], plant[1], plant[2]);
        var shown = clientBlock(plant[0], plant[1], plant[2]);
        LOG.info("[smoke] plant broken: server {}, client {}", name(left), name(shown));
        shot("fabric-057-plant-broken");
        if (left == null || !left.isAir() || shown == null || !shown.isAir()) throw new IllegalStateException("the plant was not broken");
        var under = clientBlock(plant[0], plant[1] - 1, plant[2]);
        if (under == null || !under.blocksMotion())
            throw new IllegalStateException("the ground under the broken plant went with it");

        int[] first = plant;
        int[] found = findPlant(first, true);
        int[] second = found != null ? found : findPlant(first, false);
        if (second == null) throw new IllegalStateException("no second small plant near");
        var secondKind = clientBlock(second[0], second[1], second[2]);
        standBy(second, -0.5);
        LOG.info("[smoke] second plant {} at {} {} {}", name(secondKind), second[0], second[1], second[2]);
        shot("fabric-058-plant-before-digging-under");
        // The ground under it is dug away, as a click on it would.
        run(() -> io.github.pirut.microcosm.client.TinyReach.sender.accept(new io.github.pirut.microcosm.net.TinyEditPayload(second[0], second[1] - 1, second[2], false)));
        Thread.sleep(2000);
        var ground = serverBlock(second[0], second[1] - 1, second[2]);
        var above = serverBlock(second[0], second[1], second[2]);
        var seen = clientBlock(second[0], second[1], second[2]);
        LOG.info("[smoke] dug under the plant: ground {}, plant on the server {}, on the client {}", name(ground), name(above), name(seen));
        shot("fabric-059-plant-gone-with-its-ground");
        if (ground == null || !ground.isAir()) throw new IllegalStateException("the ground under the plant was not dug");
        if (above == null || !above.isAir() || seen == null || !seen.isAir()) throw new IllegalStateException("the plant floats over the hole");
    }

    /** The player on the server. */
    private static net.minecraft.server.level.ServerPlayer serverPlayer() {
        return mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
    }

    private static <T> T onServer(Callable<T> c) throws Exception {
        var server = mc().getSingleplayerServer();
        return server.submit(() -> {
            try {
                return c.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).get(60, TimeUnit.SECONDS);
    }

    private static void edit(int[] at, int action, int face, boolean upper, net.minecraft.world.item.Item inHand) throws Exception {
        onServer(() -> {
            var p = serverPlayer();
            p.getInventory().setItem(2, new ItemStack(inHand, 4));
            p.getInventory().selected = 2;
            io.github.pirut.microcosm.InPlace.edit(p, new io.github.pirut.microcosm.net.TinyEditPayload(at[0], at[1], at[2], action, face, upper));
            return null;
        });
        Thread.sleep(600);
    }

    /**
     * What a small player handles: a small crafting table opens the crafting screen and makes things, a log lies the way
     * it was put, a slab put against the upper half of a side goes in at the top, and a chest stays in the hand.
     */
    private void benches() throws Exception {
        // Three open small blocks in a row on the ground east of the feet, within reach.
        int[] feet = onServer(() -> {
            var p = serverPlayer();
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            return new int[] {(int) Math.floor(p.getX() * 128), (int) Math.floor(p.getY() * 128 + 0.01), (int) Math.floor(p.getZ() * 128)};
        });
        int[][] spots = new int[3][];
        for (int i = 0; i < 3; i++) {
            int x = feet[0] + 2 + i, z = feet[2];
            int[] found = null;
            for (int y = feet[1] + 3; y >= feet[1] - 3 && found == null; y--) {
                var here = serverBlock(x, y, z);
                var under = serverBlock(x, y - 1, z);
                if (here != null && under != null && (here.isAir() || here.canBeReplaced()) && under.blocksMotion()) found = new int[] {x, y, z};
            }
            if (found == null) throw new IllegalStateException("no open ground " + (2 + i) + " small blocks east of the feet");
            spots[i] = found;
        }
        var items = net.minecraft.world.item.Items.class;
        edit(spots[0], io.github.pirut.microcosm.net.TinyEditPayload.PLACE, 1, false, net.minecraft.world.item.Items.CRAFTING_TABLE);
        var table = serverBlock(spots[0][0], spots[0][1], spots[0][2]);
        if (table == null || !table.is(net.minecraft.world.level.block.Blocks.CRAFTING_TABLE)) throw new IllegalStateException("no small crafting table was put down: " + name(table));
        Thread.sleep(800);
        if (clientBlock(spots[0][0], spots[0][1], spots[0][2]) != table) throw new IllegalStateException("the client does not have the small crafting table");
        edit(spots[0], io.github.pirut.microcosm.net.TinyEditPayload.USE, 1, false, net.minecraft.world.item.Items.OAK_LOG);
        boolean open = onServer(() -> serverPlayer().containerMenu instanceof net.minecraft.world.inventory.CraftingMenu);
        Thread.sleep(1500);
        String screen = call(() -> mc().screen == null ? "(none)" : mc().screen.getClass().getSimpleName());
        // A log in the grid makes planks, on the server's own say.
        String made = onServer(() -> {
            var p = serverPlayer();
            if (!(p.containerMenu instanceof net.minecraft.world.inventory.CraftingMenu menu)) return "(no menu)";
            menu.getSlot(1).set(new ItemStack(net.minecraft.world.item.Items.OAK_LOG));
            menu.slotsChanged(null);
            menu.broadcastChanges();
            return menu.getSlot(0).getItem().toString();
        });
        Thread.sleep(1500);
        boolean still = onServer(() -> serverPlayer().containerMenu instanceof net.minecraft.world.inventory.CraftingMenu);
        LOG.info("[smoke] benches: small crafting table opened {}, screen {}, a log makes {}, still open after a while {} {}", open, screen, made, still, where());
        shot("fabric-082-small-crafting-table");
        run(() -> mc().player.closeContainer());
        Thread.sleep(800);
        if (!open || !still) throw new IllegalStateException("the small crafting table did not open and stay open");
        if (!made.contains("oak_planks")) throw new IllegalStateException("the small crafting table made " + made + " of a log");

        // A log put against an east side lies east-west; a slab against the upper half of a side is a top slab.
        edit(spots[1], io.github.pirut.microcosm.net.TinyEditPayload.PLACE, net.minecraft.core.Direction.EAST.get3DDataValue(), false, net.minecraft.world.item.Items.OAK_LOG);
        var log = serverBlock(spots[1][0], spots[1][1], spots[1][2]);
        edit(spots[2], io.github.pirut.microcosm.net.TinyEditPayload.PLACE, net.minecraft.core.Direction.NORTH.get3DDataValue(), true, net.minecraft.world.item.Items.STONE_SLAB);
        var slab = serverBlock(spots[2][0], spots[2][1], spots[2][2]);
        // A chest is not put down, and is not used up.
        int[] over = {spots[1][0], spots[1][1] + 1, spots[1][2]};
        edit(over, io.github.pirut.microcosm.net.TinyEditPayload.PLACE, 1, false, net.minecraft.world.item.Items.CHEST);
        var chest = serverBlock(over[0], over[1], over[2]);
        int chests = onServer(() -> serverPlayer().getInventory().getItem(2).getCount());
        LOG.info("[smoke] benches: log {} slab {} over the log after a chest was tried {} with {} chests still in hand {}", log, slab, name(chest), chests, where());
        shot("fabric-083-log-and-slab");
        onServer(() -> {
            serverPlayer().setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            serverPlayer().getInventory().selected = 0;
            return null;
        });
        run(() -> mc().player.getInventory().selected = 0);
        if (log == null || !log.is(net.minecraft.world.level.block.Blocks.OAK_LOG)
                || log.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS) != net.minecraft.core.Direction.Axis.X) {
            throw new IllegalStateException("a log put against an east side is " + log);
        }
        if (slab == null || !slab.is(net.minecraft.world.level.block.Blocks.STONE_SLAB)
                || slab.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.SLAB_TYPE) != net.minecraft.world.level.block.state.properties.SlabType.TOP) {
            throw new IllegalStateException("a slab put against the upper half of a side is " + slab);
        }
        if (chest == null || !chest.isAir() || chests != 4) throw new IllegalStateException("a chest was put down in the small world, or used up: " + name(chest) + ", " + chests + " left");
    }

    private void waitForScale(boolean small) throws Exception {
        waitFor(small ? "small" : "full size", 120_000, () -> {
            try {
                return small ? scale() <= 1.0 / 128 * 1.01 : scale() >= 0.999;
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(2500);
    }

    /**
     * Far below the heights the small world once stopped at: a room 300 blocks under sea level has its small world too,
     * the same on client and server. And growing back: refused under a roof one block up, and eased clear of a wall.
     */
    private void deep() throws Exception {
        int[] room = onServer(() -> {
            var p = serverPlayer();
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            int x = p.getBlockX(), z = p.getBlockZ(), y = -300;
            p.teleportTo(p.serverLevel(), x + 0.5, y + 1, z + 0.5, 0, 20);
            return new int[] {x, y, z};
        });
        Thread.sleep(8000);
        int x = room[0], y = room[1], z = room[2];
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            // A room five by five and four high, walled and roofed in stone, with a mossy floor and a lamp in the roof.
            for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = 0; dy <= 5; dy++) {
                boolean shell = Math.abs(dx) == 3 || Math.abs(dz) == 3 || dy == 0 || dy == 5;
                var block = !shell ? net.minecraft.world.level.block.Blocks.AIR : dy == 0 ? net.minecraft.world.level.block.Blocks.MOSS_BLOCK
                        : dy == 5 && (dx + dz) % 2 == 0 ? net.minecraft.world.level.block.Blocks.GLOWSTONE : net.minecraft.world.level.block.Blocks.STONE;
                level.setBlock(new net.minecraft.core.BlockPos(x + dx, y + dy, z + dz), block.defaultBlockState(), 3);
            }
            var p = serverPlayer();
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, x + 0.5, y + 1, z + 0.5, 0, 20);
            return null;
        });
        Thread.sleep(3000);
        shot("fabric-084-deep-before");
        boolean started = onServer(() -> io.github.pirut.microcosm.Shrinking.start(serverPlayer()));
        if (!started) throw new IllegalStateException("the ray would not shrink a player at Y " + (y + 1));
        waitForScale(true);
        int sx = (x << 7) + 64, sz = (z << 7) + 64, top = (y + 1) << 7;
        int ground = -1;
        for (int up = 40; up >= 0 && ground < 0; up--) {
            var block = serverBlock(sx, top + up, sz);
            if (block != null && block.blocksMotion()) ground = up;
        }
        double feet = onServer(() -> serverPlayer().getY());
        int same = 0, differ = 0;
        for (int dx = -20; dx <= 20; dx += 4) for (int dz = -20; dz <= 20; dz += 4) for (int up = 0; up <= 36; up += 3) {
            if (clientBlock(sx + dx, top + up, sz + dz) == serverBlock(sx + dx, top + up, sz + dz)) same++;
            else differ++;
        }
        LOG.info("[smoke] deep: small ground {} small blocks up from the floor at Y {}, feet {} small blocks up, client and server agree at {} places and differ at {} {}",
                ground, y + 1, (feet - (y + 1)) * 128, same, differ, where());
        shot("fabric-085-deep-small");
        if (ground < 0) throw new IllegalStateException("no small ground on the floor of a room at Y " + y);
        if (differ > 0) throw new IllegalStateException("client and server small worlds differ deep down at " + differ + " places");
        if (feet < y + 1 + (ground + 0.5) / 128.0) throw new IllegalStateException("the player is not standing on the small ground deep down");

        // A roof one block over the head: no room to grow, and the player is left small.
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.setBlock(new net.minecraft.core.BlockPos(x + dx, y + 2, z + dz), net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState(), 3);
            return null;
        });
        Thread.sleep(1000);
        boolean grew = onServer(() -> io.github.pirut.microcosm.Shrinking.start(serverPlayer()));
        Thread.sleep(1500);
        double held = scale();
        LOG.info("[smoke] deep: under a roof one block up the ray started growing {} and the player's size is {}", grew, held);
        if (grew || held > 0.01) throw new IllegalStateException("a small player grew where there is no room to");

        // The roof gone, and the player right against the west wall: they grow, eased clear of it.
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.setBlock(new net.minecraft.core.BlockPos(x + dx, y + 2, z + dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            var p = serverPlayer();
            p.teleportTo(level, x - 2 + 12.0 / 128, p.getY() + 4.0 / 128, z + 0.5, 0, 20);
            return null;
        });
        Thread.sleep(2500);
        double before = onServer(() -> serverPlayer().getX());
        grew = onServer(() -> io.github.pirut.microcosm.Shrinking.start(serverPlayer()));
        if (!grew) throw new IllegalStateException("the ray would not grow a player beside a wall with room a step away");
        waitForScale(false);
        Thread.sleep(1500);
        double[] after = onServer(() -> {
            var p = serverPlayer();
            return new double[] {p.getX(), p.serverLevel().noCollision(p.getBoundingBox().deflate(1.0E-3)) ? 1 : 0, p.getHealth()};
        });
        LOG.info("[smoke] deep: grew beside the wall from x {} to x {} (wall at {}), clear of blocks {}, health {} {}", before, after[0], x - 2, after[1] == 1, after[2], where());
        shot("fabric-086-deep-grown");
        if (after[1] != 1 || after[0] < x - 2 + 0.29) throw new IllegalStateException("a player who grew beside a wall ended in it");
    }

    /** A player who dies small comes back at full size. */
    private void death() throws Exception {
        boolean started = onServer(() -> io.github.pirut.microcosm.Shrinking.start(serverPlayer()));
        if (!started) throw new IllegalStateException("the ray would not shrink the player for the last step");
        waitForScale(true);
        onServer(() -> {
            var p = serverPlayer();
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            p.kill();
            return null;
        });
        Thread.sleep(3000);
        String screen = call(() -> mc().screen == null ? "(none)" : mc().screen.getClass().getSimpleName());
        run(() -> {
            mc().player.respawn();
            mc().setScreen(null);
        });
        waitFor("the player back alive", 60_000, () -> {
            try {
                return call(() -> mc().player != null && mc().player.isAlive() && mc().player.getHealth() > 0);
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(4000);
        double size = onServer(() -> (double) serverPlayer().getScale());
        LOG.info("[smoke] death: died small (screen {}), came back at size {} (this game sees {}) {}", screen, size, scale(), where());
        shot("fabric-087-back-from-death");
        if (size < 0.999 || scale() < 0.999) throw new IllegalStateException("a player who died small came back at size " + size);
    }

    /**
     * The light of the normal world on the small one: under a roof of full blocks the small ground darkens evenly the
     * further in it lies, with no line where one block space ends and the next begins; a torch lights it by night; and
     * the small player and what they hold are in the light of the place they stand in.
     */
    private void light() throws Exception {
        int[] spot = onServer(() -> {
            var p = serverPlayer();
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            var level = p.serverLevel();
            int x = p.getBlockX() + 40, z = p.getBlockZ();
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) + 24;
            level.setDayTime(6000);
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.teleportTo(level, x + 2.5, y + 1, z + 0.5, 90, 10);
            return new int[] {x, y, z};
        });
        Thread.sleep(8000);
        int x = spot[0], y = spot[1], z = spot[2];
        java.util.ArrayList<net.minecraft.core.BlockPos> built = new java.util.ArrayList<>();
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            // A grass floor, and over its west end a stone roof three blocks up, walled at the back and along both sides.
            for (int dx = -12; dx <= 7; dx++) for (int dz = -5; dz <= 5; dz++) for (int dy = 0; dy <= 3; dy++) {
                boolean under = dx <= 0, wall = under && (dx == -12 || Math.abs(dz) == 5);
                var block = dy == 0 ? net.minecraft.world.level.block.Blocks.GRASS_BLOCK : dy == 3 ? (under ? net.minecraft.world.level.block.Blocks.STONE : null)
                        : wall ? net.minecraft.world.level.block.Blocks.STONE : null;
                if (block == null) continue;
                var pos = new net.minecraft.core.BlockPos(x + dx, y + dy, z + dz);
                level.setBlock(pos, block.defaultBlockState(), 3);
                built.add(pos);
            }
            var p = serverPlayer();
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, x + 2.5, y + 1, z + 0.5, 90, 10);
            p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_PICKAXE));
            return null;
        });
        Thread.sleep(4000);
        shot("fabric-090-light-roof-full-size");
        try {
            boolean started = onServer(() -> io.github.pirut.microcosm.Shrinking.start(serverPlayer()));
            if (!started) throw new IllegalStateException("the ray would not shrink a player for the light step");
            waitForScale(true);
            double up = y + 1 + 34.0 / 128;
            // From out in the sun, looking in under the roof.
            stand(x + 1.6, up, z + 0.5, 90, 8);
            int sun = entityLight();
            shot("fabric-091-light-looking-in");
            // Just inside, and then well inside, looking further in and back out.
            stand(x - 0.5, up, z + 0.5, 90, 8);
            shot("fabric-092-light-under-the-edge");
            stand(x - 7.5, up, z + 0.5, -90, 8);
            int shade = entityLight();
            shot("fabric-093-light-looking-out");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            shot("fabric-094-light-player-in-the-shade");
            stand(x + 1.6, up, z + 0.5, 90, 8);
            shot("fabric-095-light-player-in-the-sun");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));

            // The light along the floor, a quarter of a block at a time: it falls evenly, and never by a step.
            int[] along = call(() -> {
                int[] sky = new int[4 * 14 + 1];
                for (int i = 0; i < sky.length; i++) sky[i] = io.github.pirut.microcosm.client.SmallLight.at(mc().level, x + 3 - i * 0.25, y + 1.2, z + 0.5) >> 16;
                return sky;
            });
            int step = 0;
            for (int i = 1; i < along.length; i++) step = Math.max(step, Math.abs(along[i] - along[i - 1]));
            LOG.info("[smoke] light: sky light along the floor from the sun in under the roof (of 240) {}, greatest step {}; the player's own light in the sun {} and in the shade {}",
                    java.util.Arrays.toString(along), step, sun >> 16, shade >> 16);
            if (along[0] < 225) throw new IllegalStateException("the small world in the open sun has sky light " + along[0] + " of 240");
            if (along[along.length - 1] > along[0] - 80) throw new IllegalStateException("the small world far under a roof is no darker than in the sun: " + along[along.length - 1]);
            if (step > 8) throw new IllegalStateException("the light of the small world changes by a step of " + step + " in a quarter of a block");
            if ((shade >> 16) > (sun >> 16) - 60) throw new IllegalStateException("a small player under a roof is lit " + (shade >> 16) + ", in the sun " + (sun >> 16));

            // Night, and a torch on the floor under the roof.
            onServer(() -> {
                var level = serverPlayer().serverLevel();
                level.setDayTime(18000);
                var pos = new net.minecraft.core.BlockPos(x - 5, y + 1, z + 2);
                level.setBlock(pos, net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState(), 3);
                built.add(pos);
                return null;
            });
            stand(x - 3.5, up, z - 0.5, 30, 10);
            Thread.sleep(8000);
            int lamp = call(() -> io.github.pirut.microcosm.client.SmallLight.at(mc().level, x - 4.5, y + 1.2, z + 1.5)) & 0xFFFF;
            int torchlit = entityLight() & 0xFFFF;
            LOG.info("[smoke] light: by the torch the small world has lamp light {} of 240, the player {}", lamp, torchlit);
            shot("fabric-096-light-torch-by-night");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            shot("fabric-097-light-player-by-torchlight");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            stand(x + 4.5, up, z + 0.5, 90, 5);
            shot("fabric-098-light-night-outside");
            if (lamp < 150) throw new IllegalStateException("a torch a block away lights the small world only " + lamp + " of 240");
            if (torchlit < 100) throw new IllegalStateException("a torch two blocks away lights a small player only " + torchlit + " of 240");
        } finally {
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            onServer(() -> {
                var level = serverPlayer().serverLevel();
                level.setDayTime(6000);
                for (int i = built.size() - 1; i >= 0; i--) level.setBlock(built.get(i), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                var p = serverPlayer();
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                return null;
            });
            if (scale() < 0.5) {
                onServer(() -> io.github.pirut.microcosm.Shrinking.start(serverPlayer()));
                waitForScale(false);
            }
        }
    }

    /** Puts the small player down at a place, facing a way, and waits for them to land and the view to settle. */
    private static void stand(double x, double y, double z, float yaw, float pitch) throws Exception {
        onServer(() -> {
            var p = serverPlayer();
            p.teleportTo(p.serverLevel(), x, y, z, yaw, pitch);
            return null;
        });
        Thread.sleep(3500);
    }

    /** The light the game draws the player and their hand in, as the light map's numbers. */
    private static int entityLight() throws Exception {
        return call(() -> mc().getEntityRenderDispatcher().getPackedLightCoords(mc().player, 1.0F));
    }
}
