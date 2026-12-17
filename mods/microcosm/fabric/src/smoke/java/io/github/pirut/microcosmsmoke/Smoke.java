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
 * Cubic, shrinks with the ray, is handed into the small world of real blocks, walks, digs and builds there, grows
 * back, and takes screenshots on the way; then shrinks and grows deep underground, and dies small. Idle unless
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

    static Minecraft mc() {
        return Minecraft.getInstance();
    }

    static <T> T call(Callable<T> c) throws Exception {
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

    static void run(Runnable r) throws Exception {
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
            threads(name);
        }
    }

    /** What the server and the engine's workers were doing when a step failed: a hang shows as the same stacks at every failure. */
    private static void threads(String step) {
        StringBuilder all = new StringBuilder();
        java.util.Map<String, Integer> same = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<Thread, StackTraceElement[]> each : Thread.getAllStackTraces().entrySet()) {
            String name = each.getKey().getName();
            if (!name.equals("Server thread") && !name.contains("Cube") && !name.contains("Far") && !name.contains("Zoom")) continue;
            StringBuilder stack = new StringBuilder();
            StackTraceElement[] frames = each.getValue();
            for (int i = 0; i < Math.min(frames.length, 18); i++) stack.append("\n    at ").append(frames[i]);
            // Workers of one kind standing at the same place are said once, with how many.
            same.merge(name.replaceAll("[0-9]+$", "#") + " " + each.getKey().getState() + stack, 1, Integer::sum);
        }
        for (java.util.Map.Entry<String, Integer> each : same.entrySet()) all.append("\n  ").append(each.getValue()).append(" x ").append(each.getKey());
        LOG.info("[smoke] threads when step {} failed:{}", step, all);
    }

    private void run() {
        String restart = System.getenv("MICROCOSM_SMOKE_RESTART");
        if (restart != null) {
            RestartSmoke.run(out, restart, Smoke::press);
            return;
        }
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

    private static boolean inZone() throws Exception {
        return call(() -> mc().player != null && io.github.pirut.microcosm.MicroSpace.inZone(mc().player.getX(), mc().player.getZ()));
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
                // Up the terraces too, as anyone walking would: a step of one block stopped the walk before.
                mc().options.keyJump.setDown(true);
            });
            Thread.sleep(3000);
            run(() -> {
                mc().options.keyUp.setDown(false);
                mc().options.keyJump.setDown(false);
            });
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
        // What stood where the step put something of its own in place of it (a layer of snow, grass): put back after.
        java.util.HashMap<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState> stood = new java.util.HashMap<>();
        try {
            Thread.sleep(6000);
            int[] open = zoneLightAt();
            LOG.info("[smoke] zone light: in the block space {} {} {} of the normal world, in the open: client sky {} lamp {}, server sky {} lamp {} {}", nx, ny, nz, open[0], open[1], open[2], open[3], where());
            shot("fabric-17-light-open");
            if (open[0] < 15 || open[2] < 15) {
                // At noon, and not under the open sky: say what stands between the player and the sky, on both worlds.
                String why = onServer(() -> {
                    var p = serverPlayer();
                    var level = p.serverLevel();
                    int x = p.getBlockX(), z = p.getBlockZ(), eye = net.minecraft.util.Mth.floor(p.getEyeY());
                    StringBuilder said = new StringBuilder("eye at " + eye);
                    if (io.github.pirut.chunks3.CubicLevel.at(level, x, z) instanceof io.github.pirut.chunks3.CubeWorld cubes) said.append(", the world's sky top ").append(cubes.skyTop(x, z));
                    said.append(", the generator's sky top ").append(io.github.pirut.microcosm.Microcosm.generator(level).skyTopY(x, z)).append("; over the eye:");
                    var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
                    int found = 0;
                    for (int y = eye; y <= eye + 400 && found < 4; y++) {
                        var state = level.getBlockState(pos.set(x, y, z));
                        if (state.isAir()) continue;
                        said.append(' ').append(state.getBlock()).append(" at +").append(y - eye);
                        found++;
                    }
                    if (found == 0) said.append(" air for 400 blocks");
                    said.append("; in the normal world at ").append(nx).append(' ').append(ny).append(' ').append(nz).append(": ")
                            .append(level.getBlockState(pos.set(nx, ny, nz)).getBlock()).append(", sky ")
                            .append(level.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos)).append(", over it:");
                    found = 0;
                    for (int y = ny + 1; y <= ny + 64 && found < 4; y++) {
                        var state = level.getBlockState(pos.set(nx, y, nz));
                        if (state.isAir()) continue;
                        said.append(' ').append(state.getBlock()).append(" at +").append(y - ny);
                        found++;
                    }
                    if (found == 0) said.append(" air for 64 blocks");
                    return said.toString();
                });
                LOG.warn("[smoke] zone light: not under the open sky at noon: {}", why);
            }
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
            // The roof shuts the sky over the small world, and the light follows.
            int[] shade = open;
            long until = System.currentTimeMillis() + 120_000;
            int steady = 0;
            while (System.currentTimeMillis() < until && steady < 5) {
                Thread.sleep(2000);
                int[] now = zoneLightAt();
                // The roof itself is too far overhead to be loaded as blocks: what is asked is whether the sky is shut.
                // The world's sky top over the player, the generator's, and the eye's height: the roof is told by the first,
                // and where it never comes the second says whether the generator saw the roof at all.
                int[] tops = onServer(() -> {
                    var p = serverPlayer();
                    int world = io.github.pirut.chunks3.CubicLevel.at(p.serverLevel(), p.getBlockX(), p.getBlockZ()) instanceof io.github.pirut.chunks3.CubeWorld cubes
                            ? cubes.skyTop(p.getBlockX(), p.getBlockZ()) : Integer.MIN_VALUE;
                    return new int[] {world, io.github.pirut.microcosm.Microcosm.generator(p.serverLevel()).skyTopY(p.getBlockX(), p.getBlockZ()), net.minecraft.util.Mth.floor(p.getEyeY())};
                });
                boolean roofed = tops[0] > tops[2];
                // Steady only once both sides have the shade: the server works its light out some ticks after the client.
                steady = roofed && now[0] < 15 && now[2] < 15 && java.util.Arrays.equals(now, shade) ? steady + 1 : 0;
                shade = now;
                LOG.info("[smoke] zone light: under the roof (the sky shut over the small world: {}): client sky {} lamp {}, server sky {} lamp {}; sky top {} in the world, {} by the generator, eye at {}", roofed, now[0], now[1], now[2], now[3], tops[0], tops[1], tops[2]);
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
                // In the first block space beside the player's that is open: east, west, south, north.
                for (var side : new net.minecraft.core.Direction[] {net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST, net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.NORTH}) {
                    var pos = new net.minecraft.core.BlockPos(nx, ny, nz).relative(side);
                    var there = level.getBlockState(pos);
                    // Open, or holding only what gives way to a block put there (a layer of snow, grass, a flower).
                    if (!there.isAir() && !(there.canBeReplaced() && there.getFluidState().isEmpty())) continue;
                    if (!there.isAir()) stood.put(pos, there);
                    // No word to its neighbours: it stays whatever it stands on.
                    level.setBlock(pos, net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState(), 2 | 16);
                    laid.add(pos);
                    LOG.info("[smoke] zone light: a torch stands at {} {} {} of the normal world, in place of {}", pos.getX(), pos.getY(), pos.getZ(), there.getBlock());
                    return null;
                }
                throw new IllegalStateException("no open block space beside " + nx + " " + ny + " " + nz + " of the normal world to stand a torch in");
            });
            run(() -> mc().player.setYRot(-90));
            int[] lit = shade;
            until = System.currentTimeMillis() + 60_000;
            steady = 0;
            while (System.currentTimeMillis() < until && steady < 4) {
                Thread.sleep(2000);
                int[] now = zoneLightAt();
                steady = now[1] > 0 && now[3] > 0 && java.util.Arrays.equals(now, lit) ? steady + 1 : 0;
                lit = now;
                LOG.info("[smoke] zone light: by night beside a torch: client sky {} lamp {}, server sky {} lamp {}", now[0], now[1], now[2], now[3]);
            }
            shot("fabric-18-light-torch-by-night");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            shot("fabric-18-light-torch-player");
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            // Night in the open, for judging it: torch and roof taken away again, the sky left dark.
            onServer(() -> {
                var level = serverPlayer().serverLevel();
                for (int i = laid.size() - 1; i >= 0; i--) level.setBlock(laid.get(i), stood.getOrDefault(laid.get(i), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()), 3);
                laid.clear();
                return null;
            });
            int[] night = lit;
            until = System.currentTimeMillis() + 60_000;
            steady = 0;
            while (System.currentTimeMillis() < until && steady < 4) {
                Thread.sleep(2000);
                int[] now = zoneLightAt();
                steady = now[0] == 15 && now[1] == 0 && java.util.Arrays.equals(now, night) ? steady + 1 : 0;
                night = now;
            }
            float darken = call(() -> mc().level.getSkyDarken(1.0F));
            LOG.info("[smoke] zone light: by night in the open again: client sky {} lamp {}, server sky {} lamp {}, the sky's brightness {}", night[0], night[1], night[2], night[3], darken);
            shot("fabric-19-light-night-open");
            if (night[0] != 15 || night[1] != 0) throw new IllegalStateException("with roof and torch gone the small world has sky " + night[0] + " lamp " + night[1] + " on the client");
            if (lit[3] < 6) throw new IllegalStateException("a torch in the next block space lights the small world " + lit[3] + " of 15 on the server");
            if (lit[1] < 6) throw new IllegalStateException("a torch in the next block space lights the small world " + lit[1] + " of 15 on the client");
        } finally {
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            onServer(() -> {
                var p = serverPlayer();
                var level = p.serverLevel();
                for (int i = laid.size() - 1; i >= 0; i--) level.setBlock(laid.get(i), stood.getOrDefault(laid.get(i), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()), 3);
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
            // On the sand (fewer trees in the way), looking west across the line to the grass; and standing on the line, looking south along it.
            seamShot(slot, x0 + 2.4, y0 + 1, z0 + 2.0, 90, 15, "fabric-17-seam-grass-to-sand");
            // The ground of the real blocks either side of the line between grass and sand, column by column along it:
            // measured from here, fifty blocks from the line, while the world round it is loaded.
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
                    if (seen == 0 && z % 16 == 0) LOG.info("[smoke] seams: tops at {} {}: {} and {} (block's top {})", line, z, tops[0], tops[1], floor - 1);
                    if (tops[0] == Integer.MIN_VALUE || tops[1] == Integer.MIN_VALUE) continue;
                    seen++;
                    most = Math.max(most, Math.abs(tops[0] - tops[1]));
                }
                return new int[] {most, seen};
            });
            LOG.info("[smoke] seams: the biggest step across the line between grass and sand is {} blocks, over {} columns", worst[0], worst[1]);
            // Said once the shots are taken: they are what shows why.
            String wrong = worst[1] < 20 ? "the small world at the line between grass and sand was not there to measure: " + worst[1] + " columns"
                    : worst[0] > 3 ? "a step of " + worst[0] + " blocks at the line between two blocks at one height" : null;
            // The line itself, from in the air over it: along it looking south, and across it from over the grass looking east.
            seamShot(slot, x0 + 2.0, y0 + 1, z0 + 1.2, 0, 35, "fabric-17-seam-along-the-line", 8);
            seamShot(slot, x0 + 1.75, y0 + 1, z0 + 2.0, -90, 45, "fabric-17-seam-across-the-line", 10);
            // The step down: from its top looking south over the edge, from its foot looking back up, and along its foot.
            seamShot(slot, x0 + 2.6, y0 + 1, z0 + 3.55, 0, 30, "fabric-17-seam-step-from-above");
            seamShot(slot, x0 + 2.0, y0, z0 + 4.7, 180, -25, "fabric-17-seam-step-from-below");
            seamShot(slot, x0 + 0.5, y0, z0 + 4.2, -90, -5, "fabric-17-seam-step-along-its-foot");
            // The sand running down into the block of water.
            seamShot(slot, x0 + 3.88, y0 + 1, z0 + 1.5, -90, 35, "fabric-17-seam-shore");
            if (wrong != null) throw new IllegalStateException(wrong);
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

    /** Logs how lit the water is at the eye: sky and lamp light on both sides, how far the eye has got used to the water, and the fog's colour and far end. */
    private static void waterLight(String when, double top) throws Exception {
        int[] light = zoneLightAt();
        String fog = call(() -> {
            float[] colour = com.mojang.blaze3d.systems.RenderSystem.getShaderFogColor();
            return String.format("water vision %.2f, fog colour %.2f %.2f %.2f to %.1f", mc().player.getWaterVision(), colour[0], colour[1], colour[2], com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd());
        });
        LOG.info("[smoke] underwater light {}: eye {} under the top, client sky {} lamp {}, server sky {} lamp {}, {}", when, String.format("%.1f", top - call(() -> mc().player.getEyeY())), light[0], light[1], light[2], light[3], fog);
    }

    /**
     * Water in the small world of real blocks: a pool three blocks square and one deep is laid in the normal world, walled
     * with sandstone, well away from anything seen so far. The small player is stood on a block over the middle of it,
     * the block is taken away and they fall into it in survival (the splash, frame by frame from before the fall), sink
     * under it (the game's own water fog and overlay, breath running down), meet fish, go down to the bed, and swim back
     * up. The water must be the game's own still water all through: none of it running.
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
            // A basin of sandstone, five blocks by five and three high, and the water in the three by three of its top layer.
            for (int y = y0 - 2; y <= y0; y++) for (int x = x0 - 1; x <= x0 + 3; x++) for (int z = z0 - 1; z <= z0 + 3; z++) {
                boolean inside = y == y0 && x >= x0 && x <= x0 + 2 && z >= z0 && z <= z0 + 2;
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
        // A block of the small world to stand on, three over the water: taken away again for the fall.
        var perch = net.minecraft.core.BlockPos.containing(x, top + 3, z);
        LOG.info("[smoke] underwater: pool built at {} {} {}, slot {}, its middle {} {} {} in the small world", x0, y0, z0, slot, x, top, z);
        try {
            onServer(() -> {
                var p = serverPlayer();
                p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                p.serverLevel().setBlock(perch, net.minecraft.world.level.block.Blocks.BARRIER.defaultBlockState(), 2);
                p.teleportTo(p.serverLevel(), perch.getX() + 0.5, perch.getY() + 1, perch.getZ() + 0.5, 0, 60);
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
            // The perch may have been made over when the pool came: laid again, and the player stood on it again.
            onServer(() -> {
                var p = serverPlayer();
                p.serverLevel().setBlock(perch, net.minecraft.world.level.block.Blocks.BARRIER.defaultBlockState(), 2);
                p.teleportTo(p.serverLevel(), perch.getX() + 0.5, perch.getY() + 1, perch.getZ() + 0.5, 0, 60);
                return null;
            });
            Thread.sleep(5000);
            double over = call(() -> mc().player.getY()) - top;
            LOG.info("[smoke] underwater: stood {} over the pool, the water there is {} {}", String.format("%.2f", over), call(() -> mc().level.getBlockState(under)), where());
            shot("fabric-19-water-from-above");
            waterLight("over the pool", top);
            if (over < 1 || call(() -> mc().player.isInWater())) throw new IllegalStateException("the player was to stand over the pool before the fall, and is " + over + " over its top");

            // The block taken from under them, in survival: the frames from here on are the fall and the splash.
            onServer(() -> {
                serverPlayer().setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                return null;
            });
            // Seen from behind and a little above, as anyone watching a splash would: the eye's own view is under the water a frame after meeting it.
            run(() -> {
                mc().player.setXRot(25);
                mc().options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            });
            Thread.sleep(1000);
            int before = call(() -> Integer.parseInt(mc().particleEngine.countParticles()));
            onServer(() -> serverPlayer().serverLevel().setBlock(perch, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2));
            int most = before, met = -1;
            for (int i = 0; i < 45; i++) {
                double[] now = call(() -> new double[] {mc().player.getY(), mc().player.isInWater() ? 1 : 0, Integer.parseInt(mc().particleEngine.countParticles())});
                if (now[1] > 0 && met < 0) met = i;
                most = Math.max(most, (int) now[2]);
                String name = String.format("fabric-19-water-splash-%02d", i);
                LOG.info("[smoke] underwater: {} feet {} over the water, in water {}, {} particles", name, String.format("%.2f", now[0] - top), now[1] > 0, (int) now[2]);
                run(() -> Screenshot.grab(out.toFile(), name + ".png", mc().getMainRenderTarget(), m -> {}));
                // Once in, a dozen frames more is the whole of a splash.
                if (met >= 0 && i > met + 12) break;
                Thread.sleep(30);
            }
            LOG.info("[smoke] underwater: met the water at frame {}, particles {} before and {} at the most after", met, before, most);
            run(() -> mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
            waitFor("the player in the water", 20_000, () -> mc().player != null && mc().player.isInWater());

            // Down under it.
            run(() -> mc().options.keyShift.setDown(true));
            waitFor("the player's eyes under the water", 30_000, () -> mc().player != null && mc().player.isUnderWater());
            Thread.sleep(2500);
            run(() -> {
                mc().options.keyShift.setDown(false);
                mc().player.setYRot(0);
                mc().player.setXRot(0);
            });
            // Breath runs down, as anywhere. Read now, and the rest done in creative: the way to the bed is longer than a breath.
            int[] air = onServer(() -> {
                var p = serverPlayer();
                int[] breath = {p.getAirSupply(), p.getMaxAirSupply()};
                p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                return breath;
            });
            LOG.info("[smoke] underwater: breath {} of {}", air[0], air[1]);
            waterLight("just under", top);
            // The fog's far end only: its near end is not kept by the game once the world is drawn.
            String seen = call(() -> mc().gameRenderer.getMainCamera().getFluidInCamera() + ", fog to " + com.mojang.blaze3d.systems.RenderSystem.getShaderFogEnd());
            boolean inWater = call(() -> mc().gameRenderer.getMainCamera().getFluidInCamera() == net.minecraft.world.level.material.FogType.WATER);
            LOG.info("[smoke] underwater: the camera is in {}, {} under the top, biome {} {}", seen, String.format("%.2f", top - call(() -> mc().player.getEyeY())),
                    call(() -> mc().level.getBiome(mc().player.blockPosition()).unwrapKey().map(key -> key.location().toString()).orElse("?")), where());
            shot("fabric-19-underwater");
            run(() -> mc().player.setXRot(-60));
            shot("fabric-19-underwater-looking-up");
            if (!inWater) throw new IllegalStateException("under the water the camera is in " + seen);

            // Fish of the game's own, put in the water close ahead.
            run(() -> mc().player.setXRot(5));
            int alive = onServer(() -> {
                var p = serverPlayer();
                for (int i = 0; i < 4; i++) {
                    var at = net.minecraft.core.BlockPos.containing(p.getX() - 1.5 + i, p.getEyeY(), p.getZ() + 2);
                    var one = (i % 2 == 0 ? net.minecraft.world.entity.EntityType.TROPICAL_FISH : net.minecraft.world.entity.EntityType.COD).spawn(p.serverLevel(), at, net.minecraft.world.entity.MobSpawnType.COMMAND);
                    if (one != null) fish.add(one);
                }
                return fish.size();
            });
            Thread.sleep(1500);
            int still = onServer(() -> (int) fish.stream().filter(one -> one.isAlive() && one.isInWater()).count());
            LOG.info("[smoke] underwater: {} fish put in the water, {} alive and swimming after", alive, still);
            shot("fabric-19-underwater-fish");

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

            // Down to the bed, which the fog hides from higher up, as it would in any sea so deep.
            run(() -> {
                mc().player.setXRot(35);
                mc().options.keyShift.setDown(true);
            });
            // How the light goes with the depth, on the way down: the game takes one off the sky's light for every block of water.
            double[] depths = {2, 5, 10, 14, 20, 40, 80};
            int passed = 0;
            long down = System.currentTimeMillis() + 90_000;
            while (!call(() -> mc().player.onGround()) && System.currentTimeMillis() < down) {
                double deep = top - call(() -> mc().player.getEyeY());
                if (passed < depths.length && deep >= depths[passed]) {
                    while (passed < depths.length && deep >= depths[passed]) passed++;
                    waterLight("going down", top);
                }
                Thread.sleep(100);
            }
            boolean landed = call(() -> mc().player.onGround());
            run(() -> mc().options.keyShift.setDown(false));
            Thread.sleep(3000);
            waterLight("on the bed", top);
            LOG.info("[smoke] underwater: on the bed {}, {} under the top {}", landed, String.format("%.2f", top - call(() -> mc().player.getY())), where());
            shot("fabric-19-underwater-bed");
            run(() -> mc().player.setXRot(0));
            shot("fabric-19-underwater-along-the-bed");

            // And up again.
            run(() -> {
                mc().player.setXRot(-30);
                mc().options.keyJump.setDown(true);
            });
            waitFor("the player's head out of the water", 120_000, () -> mc().player != null && !mc().player.isUnderWater());
            Thread.sleep(1500);
            run(() -> mc().player.setXRot(10));
            LOG.info("[smoke] underwater: up again, eyes {} over the top {}", String.format("%.2f", call(() -> mc().player.getEyeY()) - top), where());
            shot("fabric-19-water-swimming");
            run(() -> mc().options.keyJump.setDown(false));

            if (met < 0) throw new IllegalStateException("the player was not seen meeting the water in the frames kept for the splash");
            if (most < before + 5) throw new IllegalStateException("no splash: " + before + " particles before the fall into the water and at the most " + most + " after");
            if (air[0] >= air[1]) throw new IllegalStateException("under the water in survival the player's breath stayed at " + air[0] + " of " + air[1]);
            if (waters[0] < 1000) throw new IllegalStateException("only " + waters[0] + " blocks of still water found round a player under a pool");
            if (waters[1] > 0) throw new IllegalStateException(waters[1] + " blocks of the pool's water are running: the small world's water must stay where it is made");
        } finally {
            run(() -> {
                mc().options.keyShift.setDown(false);
                mc().options.keyJump.setDown(false);
                mc().options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            });
            onServer(() -> {
                var p = serverPlayer();
                for (var one : fish) one.discard();
                p.setGameMode(net.minecraft.world.level.GameType.byId((int) back[5]));
                p.setAirSupply(p.getMaxAirSupply());
                var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                if (p.serverLevel().getBlockState(perch).is(net.minecraft.world.level.block.Blocks.BARRIER)) p.serverLevel().setBlock(perch, air, 2);
                p.teleportTo(p.serverLevel(), back[0], back[1] + 0.2, back[2], (float) back[3], (float) back[4]);
                for (int i = laid.size() - 1; i >= 0; i--) p.serverLevel().setBlock(laid.get(i), air, 2);
                return null;
            });
            Thread.sleep(6000);
        }
    }

    /** Stands the small player on the small ground over a place of the normal world ({@code ny} is the height of the air over the block there), and takes a shot. */
    private void seamShot(io.github.pirut.microcosm.Slots.Slot slot, double nx, int ny, double nz, float yaw, float pitch, String name) throws Exception {
        seamShot(slot, nx, ny, nz, yaw, pitch, name, 0);
    }

    /**
     * As above, or with {@code up} over nothing, hung in the air that many blocks over the highest the small ground
     * stands: a line between two kinds of ground shows from above, and is lost among the grass from down on it.
     */
    private void seamShot(io.github.pirut.microcosm.Slots.Slot slot, double nx, int ny, double nz, float yaw, float pitch, String name, int up) throws Exception {
        double x = slot.toRealX(nx), y = slot.toRealY(ny), z = slot.toRealZ(nz);
        onServer(() -> {
            var abilities = serverPlayer().getAbilities();
            abilities.mayfly = true;
            abilities.flying = true;
            serverPlayer().onUpdateAbilities();
            return null;
        });
        boolean hovering = up > 0;
        Thread.sleep(500);
        stand(x, y + io.github.pirut.microcosm.InPlace.RELIEF + 3 + up, z, yaw, pitch);
        run(() -> {
            mc().player.getAbilities().flying = true;
            mc().player.setDeltaMovement(0, 0, 0);
        });
        // Held in the air until the small world under the spot is there on both sides: dropped sooner, they fall through
        // cubes not made yet, and the ground they were to land on is far overhead by the time it is.
        long asked = System.currentTimeMillis();
        boolean there = false;
        while (!there && System.currentTimeMillis() - asked < 60_000) {
            var under = net.minecraft.core.BlockPos.containing(x, y - 8, z);
            // Ground or water, not air: a cube not sent yet reads as air on the client.
            boolean server = onServer(() -> serverPlayer().serverLevel().isLoaded(under) && !serverPlayer().serverLevel().getBlockState(under).isAir());
            boolean client = call(() -> mc().level != null && !mc().level.getBlockState(under).isAir());
            there = server && client;
            if (!there) Thread.sleep(250);
        }
        var spot = net.minecraft.core.BlockPos.containing(x, y - 8, z);
        String found = onServer(() -> String.valueOf(serverPlayer().serverLevel().getBlockState(spot).getBlock())) + " on the server, " + call(() -> String.valueOf(mc().level.getBlockState(spot).getBlock())) + " on the client";
        LOG.info("[smoke] seams: the small world under {} was there after {} ms: {} (8 under the spot: {})", name, System.currentTimeMillis() - asked, there, found);
        if (up == 0) {
            onServer(() -> {
                serverPlayer().getAbilities().flying = false;
                serverPlayer().onUpdateAbilities();
                return null;
            });
            run(() -> mc().player.getAbilities().flying = false);
        }
        if (up > 0) {
            run(() -> {
                mc().player.getAbilities().flying = true;
                mc().player.setDeltaMovement(0, 0, 0);
            });
        } else {
            // Down on the small ground, or in its water: a shot is taken either way, and the log says which it was.
            // Five seconds is more than any fall onto small ground takes. With nothing there to land on, or water with no
            // floor, the shot is taken hovering where they were dropped, and the log says what lies under that spot.
            boolean landed = false;
            for (int i = 0; i < 50 && !landed; i++) {
                landed = call(() -> mc().player != null && mc().player.onGround());
                if (!landed) Thread.sleep(100);
            }
            if (!landed) {
                boolean wet = call(() -> mc().player.isInWater());
                StringBuilder under = new StringBuilder();
                double top = y + io.github.pirut.microcosm.InPlace.RELIEF + 3;
                for (int down = 0; down <= 160; down += 8) {
                    int at = (int) Math.floor(top) - down;
                    String block = onServer(() -> serverPlayer().serverLevel().getBlockState(net.minecraft.core.BlockPos.containing(x, at, z)).getBlock().toString());
                    under.append(down == 0 ? "" : ", ").append(down).append(" down ").append(block);
                }
                String server = onServer(() -> {
                    var p = serverPlayer();
                    var at = net.minecraft.core.BlockPos.containing(x, top, z);
                    return "the server has the player at " + p.getX() + " " + p.getY() + " " + p.getZ() + ", inside the zone " + io.github.pirut.microcosm.Shrinking.inside(p)
                            + ", the spot loaded there " + p.serverLevel().isLoaded(at) + ", the player's own place loaded " + p.serverLevel().isLoaded(p.blockPosition());
                });
                LOG.warn("[smoke] seams: {}", server);
                LOG.warn("[smoke] seams: no ground within 5 s for {} (in water: {}); under the spot: {} {}", name, wet, under, where());
                onServer(() -> {
                    serverPlayer().getAbilities().flying = true;
                    serverPlayer().onUpdateAbilities();
                    return null;
                });
                stand(x, wet ? call(() -> mc().player.getY()) : top, z, yaw, pitch);
                run(() -> {
                    mc().player.getAbilities().flying = true;
                    mc().player.setDeltaMovement(0, 0, 0);
                });
                hovering = true;
            }
        }
        Thread.sleep(4000);
        run(() -> {
            mc().player.setYRot(yaw);
            mc().player.setXRot(pitch);
        });
        LOG.info("[smoke] seams: {} from {} blocks over the block's top, yaw {} pitch {} {}", name, String.format("%.1f", call(() -> mc().player.getY()) - y),
                call(() -> mc().player.getYRot()), call(() -> mc().player.getXRot()), where());
        shot(name);
        if (hovering) {
            onServer(() -> {
                serverPlayer().getAbilities().flying = false;
                serverPlayer().onUpdateAbilities();
                return null;
            });
            run(() -> mc().player.getAbilities().flying = false);
        }
    }

    private void script() throws Exception {
        boolean survival = "1".equals(System.getenv("MICROCOSM_SURVIVAL"));
        run(() -> CreateWorldScreen.openFresh(mc(), mc().screen));
        waitFor("create world screen", 60_000, () -> mc().screen instanceof CreateWorldScreen);
        run(() -> {
            var ui = ((CreateWorldScreen) mc().screen).getUiState();
            ui.setName("Microcosm smoke");
            ui.setSeed("microcosm");
            ui.setGameMode(survival ? net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.SelectedGameMode.SURVIVAL
                    : net.minecraft.client.gui.screens.worldselection.WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(!survival);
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
        if (survival) {
            step("Survival", () -> new Survival(out).play());
            return;
        }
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
        // MICROCOSM_SMOKE_AT="x,z" starts the whole script at that place of the normal world (say "19000000,0", far
        // out where small-block numbers have wrapped): the player is put on the ground there and the land is waited for.
        double[] at = startAt();
        if (at != null) {
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                p.teleportTo(server.overworld(), at[0], 320, at[1], -45, 30);
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(20_000);
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                var level = server.overworld();
                int x = net.minecraft.util.Mth.floor(at[0]), z = net.minecraft.util.Mth.floor(at[1]);
                // Dry land to stand on: the asked column, or the nearest along Z (north and south by turns, so a start
                // just short of a line across X stays just short of it), or failing that the first to the east.
                boolean found = dry(level, x, z);
                for (int far = 1; !found && far <= 4096; far += far < 8 ? 1 : 16) {
                    for (int side = -1; side <= 1 && !found; side += 2) {
                        if (dry(level, x, z + side * far)) {
                            at[1] = z + side * far + 0.5;
                            found = true;
                        }
                    }
                }
                for (int far = 1; !found && far <= 16384; far += far < 8 ? 1 : 64) {
                    if (dry(level, x + far, z)) {
                        at[0] = x + far + 0.5;
                        found = true;
                    }
                }
                int fx = net.minecraft.util.Mth.floor(at[0]), fz = net.minecraft.util.Mth.floor(at[1]);
                // Still in the air over it: moved a long way, the land there is still to come.
                p.teleportTo(level, at[0], 320, at[1], -45, 30);
                if (!found) LOG.info("[smoke] no dry land found near {} {}: standing where asked", x, z);
                else if (fx != x || fz != z) LOG.info("[smoke] the place asked for is no dry land: moved {} east, {} south", fx - x, fz - z);
            }).get(600, TimeUnit.SECONDS);
            Thread.sleep(15_000);
            server.submit(() -> {
                var p = server.getPlayerList().getPlayers().get(0);
                int y = server.overworld().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, net.minecraft.util.Mth.floor(at[0]), net.minecraft.util.Mth.floor(at[1]));
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                p.teleportTo(server.overworld(), at[0], y, at[1], -45, 30);
                LOG.info("[smoke] started far out as asked: {} {} {}", at[0], y, at[1]);
            }).get(60, TimeUnit.SECONDS);
            Thread.sleep(6000);
            LOG.info("[smoke] far out {}", where());
        }
        // The steps that follow want open ground to shrink on: solid, and not a tree's top.
        var plain = mc().getSingleplayerServer();
        plain.submit(() -> {
            var p = plain.getPlayerList().getPlayers().get(0);
            var level = p.serverLevel();
            for (int far = 0; far <= 12; far++) for (int dx = -far; dx <= far; dx++) for (int dz = -far; dz <= far; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != far) continue;
                int x = p.getBlockX() + dx, z = p.getBlockZ() + dz;
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                var under = level.getBlockState(new net.minecraft.core.BlockPos(x, y - 1, z));
                if (!under.isSolidRender(level, new net.minecraft.core.BlockPos(x, y - 1, z)) || under.is(net.minecraft.tags.BlockTags.LEAVES)) continue;
                if (far > 0) LOG.info("[smoke] moved {} {} blocks off to open ground, {} {} {}", dx, dz, x, y, z);
                // A place asked for is kept to the fraction of a block where its own block will do: a start just short
                // of a line the walk is to cross.
                if (at != null && far == 0) p.teleportTo(level, at[0], y, at[1], p.getYRot(), p.getXRot());
                else p.teleportTo(level, x + 0.5, y, z + 0.5, p.getYRot(), p.getXRot());
                return;
            }
        }).get(60, TimeUnit.SECONDS);
        Thread.sleep(3000);
        step("before", () -> shot("fabric-01-before"));
        zone();
        step("deep", this::deep);
        step("light", this::light);
        step("death", this::death);
    }

    /** The player on the server. */
    /**
     * Whether a column of the normal world is dry land by what the world's generator says of it: ground over the sea
     * and over any water of its own. Asked of the generator, so columns far off need not be loaded. Server thread.
     */
    private static boolean dry(net.minecraft.server.level.ServerLevel level, int x, int z) {
        if (!(io.github.pirut.chunks3.CubicLevel.at(level, x, z) instanceof io.github.pirut.chunks3.ServerCubeWorld world)) return false;
        var generator = world.generator();
        int ground = generator.surfaceY(x, z), water = generator.waterY(x, z);
        return ground > generator.seaLevel() && (water == Integer.MIN_VALUE || ground > water);
    }

    /** Where MICROCOSM_SMOKE_AT says to start, as normal X and Z; null when it is not set. */
    private static double[] startAt() {
        String at = System.getenv("MICROCOSM_SMOKE_AT");
        if (at == null || at.isBlank()) return null;
        String[] parts = at.split(",");
        if (parts.length != 2) throw new IllegalStateException("MICROCOSM_SMOKE_AT wants \"x,z\", got " + at);
        return new double[] {Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim())};
    }

    static net.minecraft.server.level.ServerPlayer serverPlayer() {
        return mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
    }

    static <T> T onServer(Callable<T> c) throws Exception {
        var server = mc().getSingleplayerServer();
        return server.submit(() -> {
            try {
                return c.call();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }).get(60, TimeUnit.SECONDS);
    }

    private void waitForScale(boolean small) throws Exception {
        waitFor(small ? "small" : "full size", 120_000, () -> {
            try {
                // Small is in the small world, handed over and their own size there; full size is back out of it.
                return inZone() == small && scale() >= 0.999;
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(2500);
    }

    /** Where the player is in the normal world, as the server has it: where they stand, or where the small world round them belongs. Server thread. */
    private static double[] normal() {
        var p = serverPlayer();
        var generator = io.github.pirut.microcosm.Microcosm.generator(p.serverLevel());
        var slot = generator == null || !io.github.pirut.microcosm.Shrinking.inside(p) ? null : generator.slots().atReal(p.getBlockX(), p.getBlockZ());
        if (slot == null) return new double[] {p.getX(), p.getY(), p.getZ()};
        return new double[] {slot.toNormalX(p.getX()), slot.toNormalY(p.getY()), slot.toNormalZ(p.getZ())};
    }

    /**
     * Far below the heights the small world once stopped at: a room 300 blocks under sea level has its small world too,
     * and a player who shrinks there is handed into it and stands on its ground. And growing back: refused under a roof
     * one block up, and eased clear of a wall.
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
        Thread.sleep(3000);
        // In the small world of the room: over its floor, on ground of real blocks.
        double[] at = onServer(Smoke::normal);
        String under = onServer(() -> {
            var p = serverPlayer();
            var below = net.minecraft.core.BlockPos.containing(p.getX(), p.getY() - 0.2, p.getZ());
            var state = p.serverLevel().getBlockState(below);
            return (state.blocksMotion() ? "solid " : "open ") + state.getBlock() + (p.onGround() ? ", on the ground" : ", in the air");
        });
        LOG.info("[smoke] deep: in the small world of {} {} {} (the room's floor is at Y {}), standing over {} {}", at[0], at[1], at[2], y + 1, under, where());
        shot("fabric-085-deep-small");
        if (Math.abs(at[0] - (x + 0.5)) > 0.5 || Math.abs(at[2] - (z + 0.5)) > 0.5 || at[1] < y + 1 - 0.02 || at[1] > y + 2)
            throw new IllegalStateException("a player who shrank at Y " + (y + 1) + " is not in the small world of the room: " + java.util.Arrays.toString(at));
        if (!under.startsWith("solid")) throw new IllegalStateException("the player is not standing on the small ground deep down: " + under);

        // A roof one block over the head: no room to grow, and the player is left small.
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.setBlock(new net.minecraft.core.BlockPos(x + dx, y + 2, z + dz), net.minecraft.world.level.block.Blocks.GLASS.defaultBlockState(), 3);
            return null;
        });
        Thread.sleep(1000);
        boolean grew = onServer(() -> io.github.pirut.microcosm.Shrinking.start(serverPlayer()));
        Thread.sleep(1500);
        boolean stayed = inZone();
        LOG.info("[smoke] deep: under a roof one block up the ray started growing {} and the player is still in the small world {}", grew, stayed);
        if (grew || !stayed) throw new IllegalStateException("a small player grew where there is no room to");

        // The roof gone, and the player right against the west wall: they grow, eased clear of it.
        onServer(() -> {
            var level = serverPlayer().serverLevel();
            for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) level.setBlock(new net.minecraft.core.BlockPos(x + dx, y + 2, z + dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            var p = serverPlayer();
            var generator = io.github.pirut.microcosm.Microcosm.generator(level);
            var slot = generator.slots().atReal(p.getBlockX(), p.getBlockZ());
            // Twelve small blocks out from the wall, a few up from where they stand.
            p.teleportTo(level, slot.toRealX(x - 2 + 12.0 / 128), p.getY() + 4, slot.toRealZ(z + 0.5), 0, 20);
            return null;
        });
        Thread.sleep(2500);
        double before = onServer(Smoke::normal)[0];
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
        if (inZone()) throw new IllegalStateException("a player who died small came back in the small world, not where players come back");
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
