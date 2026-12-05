package io.github.pirut.biblestudyshots;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.biblestudy.client.BibleClient;
import io.github.pirut.biblestudy.client.BibleScreens;
import io.github.pirut.biblestudy.core.Devotional;
import io.github.pirut.biblestudy.core.Library;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.StudyPacks;
import io.github.pirut.biblestudy.core.UserData;
import io.github.pirut.biblestudy.neoforge.BibleStudyNeoForge;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

/**
 * Films the mod for a video: every frame of each clip is read straight from the game's framebuffer and piped to
 * ffmpeg, while the game's clock is stepped a sixtieth of a second a frame, so the film is smooth however slowly
 * the software renderer draws. Recording branch only.
 */
final class Film {
    static final int FPS = 60;
    private final ShotsMod shots;
    private final Path out;
    private volatile boolean virtual;
    private long base;
    private long vframe;
    private volatile long vnanos;
    private volatile boolean hideHud;
    private volatile Clip clip;
    private ByteBuffer buf;

    private record At(double t, Runnable r) {}

    private static final class Clip {
        String name;
        String crf;
        String vf = "vflip";
        String pix = "yuv420p";
        int total;
        int frame;
        int next;
        At[] acts;
        DoubleConsumer each;
        Process proc;
        WritableByteChannel ch;
        final CompletableFuture<Void> done = new CompletableFuture<>();
    }

    Film(ShotsMod shots, Path out) {
        this.shots = shots;
        this.out = out;
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> pre());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> post());
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ScreenEvent.BackgroundRendered.class, e -> {
            if (key) e.getGuiGraphics().fill(0, 0, e.getScreen().width, e.getScreen().height, 0xFFFF00FF);
        });
        NeoForge.EVENT_BUS.addListener(RenderGuiLayerEvent.Pre.class, e -> {
            if (hideHud) e.setCanceled(true);
        });
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private java.lang.reflect.Field mouseX, mouseY;
    private boolean mouseFailed;

    /** Keeps the pointer in the corner, so nothing on a page is drawn hovered. */
    private void parkMouse() {
        if (mouseFailed || !virtual) return;
        try {
            if (mouseX == null) {
                mouseX = net.minecraft.client.MouseHandler.class.getDeclaredField("xpos");
                mouseY = net.minecraft.client.MouseHandler.class.getDeclaredField("ypos");
                mouseX.setAccessible(true);
                mouseY.setAccessible(true);
            }
            mouseX.setDouble(mc().mouseHandler, 0);
            mouseY.setDouble(mc().mouseHandler, 0);
        } catch (Throwable t) {
            mouseFailed = true;
            ShotsMod.LOG.warn("[shots] cannot park the mouse", t);
        }
    }

    private void pre() {
        parkMouse();
        Clip c = clip;
        if (c == null) return;
        try {
            double t = c.frame / (double) FPS;
            while (c.next < c.acts.length && c.acts[c.next].t <= t) c.acts[c.next++].r.run();
            if (c.each != null) c.each.accept(t);
        } catch (Throwable t) {
            clip = null;
            c.done.completeExceptionally(t);
        }
    }

    private void post() {
        Clip c = clip;
        if (c != null) {
            try {
                capture(c);
                if (++c.frame >= c.total) {
                    clip = null;
                    c.ch.close();
                    c.done.complete(null);
                }
            } catch (Throwable t) {
                clip = null;
                c.done.completeExceptionally(t);
            }
        }
        if (virtual) {
            vframe++;
            vnanos = base + vframe * 1_000_000_000L / FPS;
        }
    }

    private void capture(Clip c) throws Exception {
        RenderTarget rt = mc().getMainRenderTarget();
        int w = rt.width, h = rt.height, n = w * h * 4;
        if (c.proc == null) {
            ProcessBuilder pb = new ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "rawvideo", "-pix_fmt", "rgb0",
                    "-video_size", w + "x" + h, "-framerate", String.valueOf(FPS), "-i", "pipe:0", "-vf", c.vf, "-c:v", "libx264",
                    "-preset", "medium", "-crf", c.crf, "-pix_fmt", c.pix, out.resolve(c.name + ".mp4").toString());
            pb.redirectErrorStream(true);
            pb.redirectOutput(out.resolve("ffmpeg-" + c.name + ".log").toFile());
            c.proc = pb.start();
            c.ch = Channels.newChannel(c.proc.getOutputStream());
            ShotsMod.LOG.info("[shots] filming {} at {}x{}", c.name, w, h);
        }
        if (buf == null || buf.capacity() != n) {
            if (buf != null) MemoryUtil.memFree(buf);
            buf = MemoryUtil.memAlloc(n);
        }
        buf.clear();
        RenderSystem.bindTexture(rt.getColorTextureId());
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glGetTexImage(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buf);
        buf.clear();
        while (buf.hasRemaining()) c.ch.write(buf);
    }

    private static At at(double t, Runnable r) {
        return new At(t, r);
    }

    private String vf = "vflip";
    /** Screens are drawn over plain magenta instead of the blurred world, to be cut out and laid over other footage. */
    private volatile boolean key;

    private void rec(String name, double secs, String crf, DoubleConsumer each, At... acts) throws Exception {
        Clip c = new Clip();
        c.vf = vf;
        c.pix = key ? "yuv444p" : "yuv420p";
        c.name = name;
        c.crf = crf;
        c.total = (int) Math.round(secs * FPS);
        c.acts = acts;
        c.each = each;
        long start = System.currentTimeMillis();
        clip = c;
        c.done.get(40, TimeUnit.MINUTES);
        if (!c.proc.waitFor(10, TimeUnit.MINUTES) || c.proc.exitValue() != 0) throw new IllegalStateException("ffmpeg failed for " + name);
        ShotsMod.LOG.info("[shots] filmed {} ({} frames in {} s)", name, c.total, (System.currentTimeMillis() - start) / 1000);
    }

    private void gui(String name, double secs, At... acts) throws Exception {
        rec(name, secs, "10", null, acts);
    }

    private void vsleep(long ms) throws InterruptedException {
        if (!virtual) {
            Thread.sleep(ms);
            return;
        }
        long target = vnanos + ms * 1_000_000L;
        while (vnanos < target) Thread.sleep(2);
    }

    private void resize(int w, int h) throws Exception {
        ShotsMod.run(() -> GLFW.glfwSetWindowSize(mc().getWindow().getWindow(), w, h));
        long end = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < end && !(mc().getWindow().getWidth() == w && mc().getWindow().getHeight() == h
                && mc().getMainRenderTarget().width == w && mc().getMainRenderTarget().height == h)) Thread.sleep(100);
        ShotsMod.LOG.info("[shots] window asked {}x{}, is {}x{}, gui {}x{}", w, h, mc().getWindow().getWidth(), mc().getWindow().getHeight(),
                mc().getWindow().getGuiScaledWidth(), mc().getWindow().getGuiScaledHeight());
        vsleep(500);
    }

    private static void lookNow(float yaw, float pitch) {
        LocalPlayer p = mc().player;
        if (p == null) return;
        p.setYRot(yaw);
        p.yRotO = yaw;
        p.setXRot(pitch);
        p.xRotO = pitch;
        p.yHeadRot = yaw;
        p.yHeadRotO = yaw;
        p.yBodyRot = yaw;
        p.yBodyRotO = yaw;
    }

    private void look(float yaw, float pitch) throws Exception {
        ShotsMod.run(() -> {
            lookNow(yaw, pitch);
            mc().player.yBob = mc().player.yBobO = yaw;
            mc().player.xBob = mc().player.xBobO = pitch;
        });
    }

    private void screen(Screen s) throws Exception {
        ShotsMod.run(() -> setScreenNow(s));
    }

    private static void setScreenNow(Screen s) {
        mc().setScreen(s);
        GLFW.glfwSetCursorPos(mc().getWindow().getWindow(), 1, 1);
    }

    private void time(long t) throws Exception {
        ShotsMod.call(() -> mc().getSingleplayerServer().submit(() -> mc().getSingleplayerServer().overworld().setDayTime(t)).get(30, TimeUnit.SECONDS));
        vsleep(1600);
    }

    private static void slot(int i) {
        mc().player.getInventory().selected = i;
    }

    private void still(String name) throws Exception {
        vsleep(300);
        shots.shot(name);
    }

    private boolean translation(Library lib, String id) throws Exception {
        if (lib.status(id).state() != Library.State.INSTALLED) return false;
        ShotsMod.run(() -> BibleClient.useTranslation(id));
        ShotsMod.waitFor(id + " to load", 90_000, () -> BibleClient.bible() != null && BibleClient.bible().id().equals(id));
        return true;
    }

    private static boolean verseMode() {
        return "verse".equals(System.getenv("BIBLESTUDY_FILM_MODE"));
    }

    private static boolean worldMode() {
        return "world".equals(System.getenv("BIBLESTUDY_FILM_MODE"));
    }

    private static void camera(net.minecraft.client.CameraType type) {
        mc().options.setCameraType(type);
    }

    /** Runs on the server thread and waits. */
    private static void server(java.util.function.Consumer<ServerPlayer> r) throws Exception {
        ShotsMod.call(() -> mc().getSingleplayerServer().submit(() -> r.accept(mc().getSingleplayerServer().getPlayerList().getPlayers().get(0))).get(60, TimeUnit.SECONDS));
    }

    private interface Shot {
        void run() throws Exception;
    }

    private static void attempt(String name, Shot s) {
        try {
            s.run();
        } catch (Throwable t) {
            ShotsMod.LOG.warn("[shots] shot {} failed", name, t);
            mc().execute(() -> mc().options.keyUp.setDown(false));
        }
    }

    /** A walk filmed from in front or behind: the forward key is held, so the legs really walk. */
    private void walk(String name, double secs, float yaw, float pitch, net.minecraft.client.CameraType type) throws Exception {
        ShotsMod.run(() -> camera(type));
        look(yaw, pitch);
        vsleep(800);
        rec(name, secs, "18", t -> {
            lookNow(yaw, pitch);
            mc().options.keyUp.setDown(true);
        });
        ShotsMod.run(() -> mc().options.keyUp.setDown(false));
        vsleep(400);
    }

    /** The player stands and the camera swings slowly round in front of them. */
    private void orbit(String name, double secs, float yaw, float pitch, float degPerSec) throws Exception {
        ShotsMod.run(() -> camera(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
        look(yaw, pitch);
        vsleep(800);
        rec(name, secs, "18", t -> lookNow((float) (yaw + degPerSec * t), pitch));
    }

    /** A mine tunnel, 24 long, running east to west from o. */
    private static void buildTunnel(net.minecraft.server.level.ServerLevel l, net.minecraft.core.BlockPos o) {
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        net.minecraft.world.level.block.state.BlockState[] rock = {
            net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), net.minecraft.world.level.block.Blocks.ANDESITE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.COBBLESTONE.defaultBlockState(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.COAL_ORE.defaultBlockState(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.IRON_ORE.defaultBlockState(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.GRAVEL.defaultBlockState(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.GOLD_ORE.defaultBlockState(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.DIAMOND_ORE.defaultBlockState(), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.STONE.defaultBlockState()};
        var HF = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        var torch = net.minecraft.world.level.block.Blocks.WALL_TORCH.defaultBlockState();
        for (int x = -1; x <= 24; x++) for (int y = 0; y <= 4; y++) for (int z = -2; z <= 2; z++) {
            boolean inside = x >= 0 && x <= 23 && y >= 1 && y <= 3 && Math.abs(z) <= 1;
            int h = Math.floorMod(x * 31 + y * 17 + z * 7 + x * y * 3 + z * z * 5, rock.length * 3);
            put(l, o, x, y, z, inside ? air : y == 0 ? rock[h % 6] : rock[h % rock.length]);
        }
        for (int x = 2; x <= 22; x += 5) {
            put(l, o, x, 2, -1, torch.setValue(HF, net.minecraft.core.Direction.SOUTH));
            put(l, o, x + 2, 2, 1, torch.setValue(HF, net.minecraft.core.Direction.NORTH));
        }
    }

    private void world() throws Exception {
        ShotsMod.run(() -> {
            mc().options.autoJump().set(true);
            mc().options.fovEffectScale().set(0.0);
            mc().options.renderDistance().set(10);
        });
        // The chapel and a mine tunnel are built in the sky; the ground below is the open world.
        int[] g = new int[3];
        net.minecraft.core.BlockPos[] sets = new net.minecraft.core.BlockPos[2];
        server(p -> {
            var l = p.serverLevel();
            int x = p.blockPosition().getX(), z = p.blockPosition().getZ();
            g[0] = x;
            g[2] = z;
            g[1] = l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            sets[0] = new net.minecraft.core.BlockPos(x, g[1] + 70, z);
            sets[1] = new net.minecraft.core.BlockPos(x + 40, g[1] + 70, z);
            buildChapel(l, sets[0]);
            buildTunnel(l, sets[1]);
            p.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.MOVEMENT_SLOWDOWN, 20 * 3600, 3, false, false, false));
        });
        ShotsMod.LOG.info("[shots] ground {} {} {}", g[0], g[1], g[2]);
        ShotsMod.run(() -> slot(0));

        // Outdoors at sunrise, the sun behind the walker.
        attempt("outdoors", () -> {
            server(p -> {
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                p.teleportTo(g[0] + 0.5, g[1] + 0.1, g[2] + 0.5);
            });
            time(23650);
            vsleep(2500);
            ShotsMod.run(() -> camera(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
            look(90, 4);
            still("survey-out-front");
            orbit("t-sunrise-orbit", 6.0, 70, 4, 6);
            walk("t-sunrise-walk", 6.0, 90, 4, net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            server(p -> p.teleportTo(g[0] + 0.5, g[1] + 0.1, g[2] + 0.5));
            time(6000);
            vsleep(1500);
            walk("t-noon-walk-back", 6.0, 0, 8, net.minecraft.client.CameraType.THIRD_PERSON_BACK);
        });

        // By a campfire at night.
        attempt("campfire", () -> {
            server(p -> {
                var l = p.serverLevel();
                int x = g[0] + 6, z = g[2] + 6;
                int y = l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                var o = new net.minecraft.core.BlockPos(x, y, z);
                var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int dy = 0; dy <= 5; dy++) put(l, o, dx, dy, dz, air);
                for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) put(l, o, dx, -1, dz, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
                put(l, o, 0, 0, 0, net.minecraft.world.level.block.Blocks.CAMPFIRE.defaultBlockState());
                var log = net.minecraft.world.level.block.Blocks.SPRUCE_LOG.defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS, net.minecraft.core.Direction.Axis.Z);
                put(l, o, -2, 0, -1, log);
                put(l, o, -2, 0, 0, log);
                put(l, o, -2, 0, 1, log);
                put(l, o, 2, 0, 2, net.minecraft.world.level.block.Blocks.LANTERN.defaultBlockState());
                p.teleportTo(x + 0.5, y + 0.1, z + 2.5);
            });
            time(18500);
            vsleep(2500);
            ShotsMod.run(() -> camera(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
            look(150, 6);
            still("survey-campfire");
            orbit("t-campfire-orbit", 6.0, 140, 6, 7);
        });

        // Down the mine.
        attempt("mine", () -> {
            server(p -> p.teleportTo(sets[1].getX() + 20.5, sets[1].getY() + 1.1, sets[1].getZ() + 0.5));
            vsleep(2500);
            ShotsMod.run(() -> camera(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
            look(90, 2);
            still("survey-mine");
            walk("t-mine-walk", 6.0, 90, 2, net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            server(p -> p.teleportTo(sets[1].getX() + 20.5, sets[1].getY() + 1.1, sets[1].getZ() + 0.5));
            vsleep(800);
            walk("t-mine-walk-back", 6.0, 90, 6, net.minecraft.client.CameraType.THIRD_PERSON_BACK);
        });

        // Up the chapel aisle, toward the window.
        attempt("chapel", () -> {
            server(p -> p.teleportTo(sets[0].getX() + 12.5, sets[0].getY() + 1.1, sets[0].getZ() + 0.5));
            time(11700);
            vsleep(2500);
            ShotsMod.run(() -> camera(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
            look(90, 2);
            still("survey-chapel-back");
            walk("t-chapel-walk-back", 5.5, 90, 2, net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            server(p -> p.teleportTo(sets[0].getX() + 9.5, sets[0].getY() + 1.1, sets[0].getZ() + 0.5));
            vsleep(800);
            orbit("t-chapel-orbit", 6.0, -110, 4, 7);
        });
        ShotsMod.run(() -> camera(net.minecraft.client.CameraType.FIRST_PERSON));
    }

    private static boolean chapelMode() {
        return "chapel".equals(System.getenv("BIBLESTUDY_FILM_MODE"));
    }

    private static void put(net.minecraft.server.level.ServerLevel l, net.minecraft.core.BlockPos o, int x, int y, int z, net.minecraft.world.level.block.state.BlockState s) {
        l.setBlock(o.offset(x, y, z), s, 2);
    }

    /** A small chapel in the sky: the altar and its window to the west (x = 0), the door end at x = 14. */
    private static void buildChapel(net.minecraft.server.level.ServerLevel l, net.minecraft.core.BlockPos o) {
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        var planks = net.minecraft.world.level.block.Blocks.SPRUCE_PLANKS.defaultBlockState();
        var brick = net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState();
        var wall = net.minecraft.world.level.block.Blocks.WHITE_TERRACOTTA.defaultBlockState();
        var log = net.minecraft.world.level.block.Blocks.SPRUCE_LOG.defaultBlockState();
        var stairs = net.minecraft.world.level.block.Blocks.SPRUCE_STAIRS.defaultBlockState();
        var HF = net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING;
        for (int x = -1; x <= 15; x++) for (int y = 0; y <= 13; y++) for (int z = -6; z <= 6; z++) put(l, o, x, y, z, air);
        for (int x = 0; x <= 14; x++) for (int z = -5; z <= 5; z++) put(l, o, x, 0, z, planks);
        for (int x = 0; x <= 14; x++) {
            for (int y = 1; y <= 6; y++) {
                var s = x % 4 == 2 || x == 0 || x == 14 ? log : y == 1 ? brick : wall;
                put(l, o, x, y, -5, s);
                put(l, o, x, y, 5, s);
            }
        }
        for (int z = -4; z <= 4; z++) {
            for (int y = 1; y <= 6; y++) {
                put(l, o, 0, y, z, y == 1 ? brick : wall);
                put(l, o, 14, y, z, y == 1 ? brick : wall);
            }
        }
        for (int y = 7; y <= 11; y++) for (int z = -(11 - y); z <= 11 - y; z++) {
            put(l, o, 0, y, z, wall);
            put(l, o, 14, y, z, wall);
        }
        for (int x = 0; x <= 14; x++) {
            for (int k = 0; k <= 4; k++) {
                put(l, o, x, 7 + k, -(5 - k), stairs.setValue(HF, net.minecraft.core.Direction.SOUTH));
                put(l, o, x, 7 + k, 5 - k, stairs.setValue(HF, net.minecraft.core.Direction.NORTH));
            }
            put(l, o, x, 12, 0, planks);
        }
        // Side windows.
        var glass = new net.minecraft.world.level.block.state.BlockState[] {
            net.minecraft.world.level.block.Blocks.ORANGE_STAINED_GLASS.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.YELLOW_STAINED_GLASS.defaultBlockState(),
            net.minecraft.world.level.block.Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState()};
        int[] wx = {4, 8, 12};
        for (int i = 0; i < 3; i++) for (int y = 3; y <= 5; y++) {
            put(l, o, wx[i], y, -5, glass[(i + y) % 3]);
            put(l, o, wx[i], y, 5, glass[(i + y + 1) % 3]);
        }
        // The altar window: a golden cross in blue glass.
        for (int y = 3; y <= 8; y++) for (int z = -2; z <= 2; z++) {
            boolean cross = z == 0 || (y == 6 && Math.abs(z) <= 1);
            put(l, o, 0, y, z, cross ? glass[1] : (Math.abs(z) == 2 ? net.minecraft.world.level.block.Blocks.WHITE_STAINED_GLASS.defaultBlockState() : glass[2]));
        }
        // Dais, altar, candles, lectern.
        var slab = net.minecraft.world.level.block.Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState();
        for (int x = 1; x <= 3; x++) for (int z = -3; z <= 3; z++) put(l, o, x, 1, z, slab);
        var quartz = net.minecraft.world.level.block.Blocks.QUARTZ_BLOCK.defaultBlockState();
        var candle = net.minecraft.world.level.block.Blocks.WHITE_CANDLE.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT, true);
        var CANDLES = net.minecraft.world.level.block.state.properties.BlockStateProperties.CANDLES;
        for (int z = -1; z <= 1; z++) put(l, o, 1, 1, z, quartz);
        put(l, o, 1, 2, -1, candle.setValue(CANDLES, 3));
        put(l, o, 1, 2, 1, candle.setValue(CANDLES, 3));
        for (int z : new int[] {-3, 3}) {
            put(l, o, 2, 1, z, net.minecraft.world.level.block.Blocks.CHISELED_QUARTZ_BLOCK.defaultBlockState());
            put(l, o, 2, 2, z, candle.setValue(CANDLES, 4));
        }
        put(l, o, 3, 1, 0, net.minecraft.world.level.block.Blocks.LECTERN.defaultBlockState().setValue(HF, net.minecraft.core.Direction.EAST)
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HAS_BOOK, true));
        // Aisle, pews, lanterns.
        var carpet = net.minecraft.world.level.block.Blocks.RED_CARPET.defaultBlockState();
        for (int x = 4; x <= 13; x++) put(l, o, x, 1, 0, carpet);
        for (int x = 6; x <= 12; x += 2) for (int z = 2; z <= 4; z++) {
            put(l, o, x, 1, z, stairs.setValue(HF, net.minecraft.core.Direction.EAST));
            put(l, o, x, 1, -z, stairs.setValue(HF, net.minecraft.core.Direction.EAST));
        }
        var chain = net.minecraft.world.level.block.Blocks.CHAIN.defaultBlockState();
        var lantern = net.minecraft.world.level.block.Blocks.LANTERN.defaultBlockState()
                .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HANGING, true);
        for (int x = 3; x <= 11; x += 4) for (int z : new int[] {-3, 3}) {
            put(l, o, x, 8, z, chain);
            put(l, o, x, 7, z, chain);
            put(l, o, x, 6, z, lantern);
        }
    }

    private static void standAt(double x, double y, double z) {
        LocalPlayer p = mc().player;
        if (p == null) return;
        p.setPos(x, y, z);
        p.xo = p.xOld = x;
        p.yo = p.yOld = y;
        p.zo = p.zOld = z;
        p.setDeltaMovement(0, 0, 0);
    }

    private void chapel(float yaw0) throws Exception {
        net.minecraft.core.BlockPos o = ShotsMod.call(() -> mc().getSingleplayerServer().submit(() -> {
            var server = mc().getSingleplayerServer();
            ServerPlayer p = server.getPlayerList().getPlayers().get(0);
            net.minecraft.core.BlockPos at = p.blockPosition().above(60);
            buildChapel(server.overworld(), at);
            server.overworld().setDayTime(11700);
            p.teleportTo(at.getX() + 12.5, at.getY() + 1, at.getZ() + 0.5);
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            return at;
        }).get(60, TimeUnit.SECONDS));
        double ox = o.getX(), oy = o.getY() + 1, oz = o.getZ() + 0.5;
        ShotsMod.LOG.info("[shots] chapel at {}", o);
        vsleep(4000);
        ShotsMod.run(() -> slot(8));
        look(90, -4);
        still("survey-chapel-west");
        look(90, -40);
        still("survey-chapel-up");
        look(-90, 0);
        ShotsMod.run(() -> standAt(ox + 4.5, oy, oz));
        vsleep(600);
        still("survey-chapel-east");
        ShotsMod.run(() -> standAt(ox + 12.5, oy, oz));
        look(60, 0);
        vsleep(600);
        still("survey-chapel-side");
        for (long t : new long[] {11300, 12000, 12300}) {
            look(90, -4);
            time(t);
            still("survey-chapel-west-" + t);
        }
        time(11700);
        // A slow walk up the aisle.
        look(90, -4);
        vsleep(600);
        rec("c-dolly", 7.0, "18", t -> {
            standAt(ox + 12.5 - 0.55 * t, oy, oz);
            lookNow(90, -4);
        });
        time(12000);
        rec("c-dolly-late", 7.0, "18", t -> {
            standAt(ox + 12.5 - 0.55 * t, oy, oz);
            lookNow(90, -4);
        });
        time(11700);
        // The Bible in hand, in the wide window (the kept part looks about 35 degrees right of the camera).
        resize(3414, 1920);
        vf = "vflip,crop=1080:1920:2334:0";
        ShotsMod.run(() -> {
            standAt(ox + 11.5, oy, oz);
            slot(0);
        });
        look(55, -3);
        vsleep(1000);
        rec("c-hand", 7.0, "18", t -> {
            standAt(ox + 11.5 - 0.3 * t, oy, oz);
            lookNow((float) (53 + 0.6 * t), -3);
        });
        ShotsMod.run(() -> slot(8));
        vsleep(600);
        rec("c-hand-raise", 5.0, "18", t -> {
            standAt(ox + 11.5 - 0.3 * t, oy, oz);
            lookNow((float) (53 + 0.6 * t), -3);
        }, at(0.8, () -> slot(0)));
        vf = "vflip";
        resize(1080, 1920);
    }

    private void prepare(Library lib) throws Exception {
        String[] ids = {"BSB", "KJVPCE", "SpaRV", "ChiUn", "GerBoLut", "FreBDM1744", "KorRV", "RusSynodal", "JapKougo"};
        for (String id : ids) lib.download(id);
        StudyPacks packs = ShotsMod.call(BibleClient::packs);
        for (StudyPacks.Pack p : StudyPacks.ALL) packs.download(p.id());
        for (String id : ids)
            ShotsMod.waitFor(id + " to download", 300_000, () -> lib.status(id).state() == Library.State.INSTALLED || lib.status(id).state() == Library.State.FAILED);
        for (String id : ids) ShotsMod.LOG.info("[shots] {}: {}", id, lib.status(id));
        for (StudyPacks.Pack p : StudyPacks.ALL)
            ShotsMod.waitFor(p.id() + " to download", 300_000, () -> packs.status(p.id()).state() == Library.State.INSTALLED || packs.status(p.id()).state() == Library.State.FAILED);
        translation(lib, "BSB");
        ShotsMod.run(() -> {
            UserData u = BibleClient.user();
            LocalDate today = LocalDate.now();
            for (int d = 6; d >= 1; d--) u.read(Ref.chapter("John", 7 - d), today.minusDays(d));
            u.read(Ref.chapter("Psalms", 23), today);
            u.setHighlight(new Ref("Psalms", 23, 1), UserData.Color.BLUE);
            u.setHighlight(new Ref("Romans", 8, 28), UserData.Color.PINK);
            u.setHighlight(new Ref("Philippians", 4, 13), UserData.Color.GREEN);
            u.toggleBookmark(new Ref("Philippians", 4, 13));
            u.toggleBookmark(new Ref("Isaiah", 40, 31));
            u.toggleBookmark(new Ref("Romans", 8, 28));
            u.setNote(new Ref("Psalms", 23, 1), "Memorise this psalm this week.");
            u.setNote(new Ref("Romans", 5, 8), "Read this with John 3:16.");
            u.setActivePlan("john21");
            for (int d = 0; d < 6; d++) u.setPlanDay("john21", d, true);
            for (int d = 5; d >= 1; d--) {
                u.setStudied("spurgeon-morning-evening", Devotional.key(today.minusDays(d)) + " morning", true);
                u.setStudied("spurgeon-morning-evening", Devotional.key(today.minusDays(d)) + " evening", true);
            }
            u.setStudied("torrey", "torrey:access-to-god", true);
            u.setStudied("torrey", "torrey:faith", true);
            u.setStudied("torrey", "torrey:grace", true);
        });
    }

    void film() throws Exception {
        Library lib = ShotsMod.call(BibleClient::library);
        if (verseMode()) {
            lib.download("BSB");
            ShotsMod.waitFor("BSB to download", 300_000, () -> lib.status("BSB").state() == Library.State.INSTALLED || lib.status("BSB").state() == Library.State.FAILED);
            translation(lib, "BSB");
        } else if (!chapelMode() && !worldMode()) prepare(lib);

        // A world to film in.
        ShotsMod.run(() -> CreateWorldScreen.openFresh(mc(), mc().screen));
        ShotsMod.waitFor("create world screen", 60_000, () -> mc().screen instanceof CreateWorldScreen);
        ShotsMod.run(() -> {
            CreateWorldScreen s = (CreateWorldScreen) mc().screen;
            WorldCreationUiState ui = s.getUiState();
            ui.setName("Bible Study");
            ui.setSeed(System.getenv().getOrDefault("BIBLESTUDY_FILM_SEED", "Psalm23"));
            ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(true);
            if (!ShotsMod.press(s, "selectWorld.create")) throw new IllegalStateException("no Create button");
        });
        ShotsMod.waitFor("world", 600_000, () -> {
            try {
                return ShotsMod.call(() -> {
                    if (mc().screen != null && !(mc().screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen)
                            && mc().level == null) ShotsMod.press(mc().screen, "gui.proceed");
                    return mc().level != null && mc().player != null && mc().screen == null;
                });
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(8000);
        ShotsMod.call(() -> mc().getSingleplayerServer().submit(() -> {
            var server = mc().getSingleplayerServer();
            server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            server.overworld().setDayTime(6000);
            server.overworld().setWeatherParameters(100000, 0, false, false);
            ServerPlayer p = server.getPlayerList().getPlayers().get(0);
            p.teleportTo(p.getX(), p.getY() + 20, p.getZ());
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(BibleStudyNeoForge.BIBLE.get()));
        }).get(30, TimeUnit.SECONDS));
        hideHud = true;
        Thread.sleep(15000);
        float yaw0 = ShotsMod.call(() -> mc().player.getYRot());
        ShotsMod.LOG.info("[shots] yaw0 {} pos {}", yaw0, ShotsMod.call(() -> mc().player.position().toString()));
        ShotsMod.run(() -> {
            mc().getToasts().clear();
            slot(8);
            base = Util.getNanos();
            vnanos = base;
            vframe = 0;
            Util.timeSource = () -> vnanos;
            virtual = true;
        });
        resize(1080, 1920);
        vsleep(1000);

        float yawB = yaw0 + 90;
        if (chapelMode()) {
            chapel(yaw0);
            ShotsMod.LOG.info("[shots] film done");
            return;
        }
        if (worldMode()) {
            world();
            ShotsMod.LOG.info("[shots] film done");
            return;
        }
        if (verseMode()) {
            // One verse: Proverbs 27:17 highlighted and bookmarked, and found by search.
            ShotsMod.run(() -> mc().options.renderDistance().set(2));
            look(yawB, -75);
            resize(1080, 1500);
            Ref verse = new Ref("Proverbs", 27, 17);
            screen(BibleScreens.reader(null, verse, false));
            vsleep(1600);
            gui("g-verse", 6.0,
                    at(1.0, () -> BibleClient.user().setHighlight(verse, UserData.Color.YELLOW)),
                    at(2.6, () -> BibleClient.user().toggleBookmark(verse)));
            screen(BibleScreens.search(null, "iron sharpens iron"));
            vsleep(1500);
            gui("g-search-verse", 3.0);
            screen(null);
            ShotsMod.LOG.info("[shots] film done");
            return;
        }
        // In the world, in a wide window whose right-hand 1080 columns are kept: a tall window alone leaves the hand
        // out of view. What is kept looks about 35 degrees to the right of the camera.
        resize(3414, 1920);
        vf = "vflip,crop=1080:1920:2334:0";
        time(23600);
        look(-128, 3);
        vsleep(1000);
        rec("h-sunrise", 6.0, "19", t -> lookNow((float) (-128 + 1.6 * t), 3), at(1.0, () -> slot(0)));
        time(12300);
        look(52, 3);
        vsleep(1000);
        rec("h-sunset", 7.0, "19", t -> lookNow((float) (52 + 1.4 * t), 3));
        ShotsMod.run(() -> slot(8));
        vsleep(600);
        rec("h-sunset-raise", 5.0, "19", t -> lookNow((float) (52 + 1.6 * t), 3), at(1.0, () -> slot(0)));
        ShotsMod.run(() -> slot(8));
        time(6000);
        look(278, 8);
        vsleep(1000);
        rec("h-noon", 5.0, "19", t -> lookNow((float) (278 + 1.6 * t), 8), at(1.0, () -> slot(0)));
        vf = "vflip";
        resize(1080, 1920);

        // Crafting it: a book, then a gold ingot, with the inventory as large as the window allows.
        look(yawB, 15);
        ShotsMod.call(() -> mc().getSingleplayerServer().submit(() -> {
            ServerPlayer p = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            p.getInventory().clearContent();
            p.setGameMode(GameType.SURVIVAL);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
        }).get(30, TimeUnit.SECONDS));
        key = true;
        ShotsMod.run(() -> {
            mc().options.guiScale().set(6);
            mc().resizeDisplay();
        });
        vsleep(1500);
        screen(new InventoryScreen(ShotsMod.call(() -> mc().player)));
        vsleep(800);
        rec("w-craft", 5.0, "10", null, at(0.8, () -> craft(1, Items.BOOK)), at(1.6, () -> craft(2, Items.GOLD_INGOT)));
        screen(null);
        ShotsMod.run(() -> {
            mc().options.guiScale().set(3);
            mc().resizeDisplay();
        });
        ShotsMod.call(() -> mc().getSingleplayerServer().submit(() -> {
            ServerPlayer p = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            p.setGameMode(GameType.CREATIVE);
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(BibleStudyNeoForge.BIBLE.get()));
        }).get(30, TimeUnit.SECONDS));

        // The screens, in a shorter window so each fits a vertical video with room for a caption.
        ShotsMod.run(() -> mc().options.renderDistance().set(2));
        look(yawB, -75);
        resize(1080, 1500);
        screen(BibleScreens.home());
        vsleep(600);
        gui("g-home", 4.0);
        screen(null);
        vsleep(300);
        gui("g-open", 6.0, at(0.25, () -> setScreenNow(BibleScreens.reader(null, Ref.chapter("Psalms", 23), false))));
        gui("g-turn", 7.0, at(0.6, Film::right), at(2.2, Film::right), at(3.8, Film::right), at(5.4, Film::right));
        screen(BibleScreens.reader(null, new Ref("John", 3, 16), false));
        vsleep(1600);
        gui("g-john", 6.0,
                at(1.0, () -> BibleClient.user().setHighlight(new Ref("John", 3, 16), UserData.Color.YELLOW)),
                at(2.2, () -> BibleClient.user().setHighlight(new Ref("John", 3, 17), UserData.Color.BLUE)),
                at(3.4, () -> BibleClient.user().toggleBookmark(new Ref("John", 3, 16))));
        screen(BibleScreens.reader(null, new Ref("John", 3, 16), true));
        vsleep(1600);
        gui("g-john-actions", 2.5);
        screen(BibleScreens.translations(null));
        vsleep(600);
        rec("g-translations-scroll", 6.0, "10", t -> {
            if (t > 0.4 && mc().screen != null) mc().screen.mouseScrolled(180, 250, 0, -0.14);
        });
        screen(BibleScreens.books(null));
        vsleep(600);
        gui("g-books", 2.5);
        screen(BibleScreens.studies(null));
        vsleep(600);
        gui("g-studies", 3.0);
        screen(BibleScreens.devotional(null, "spurgeon-morning-evening", LocalDate.now(), false));
        vsleep(600);
        gui("g-devotional", 4.0);
        Screen topic = ShotsMod.call(() -> BibleScreens.topic(null, "torrey", "Prayer"));
        if (topic != null) {
            screen(topic);
            vsleep(600);
            gui("g-topic", 3.0);
        }
        screen(BibleScreens.plan(null, "john21"));
        vsleep(600);
        gui("g-plan", 3.0);
        screen(BibleScreens.search(null, "love one another"));
        vsleep(1500);
        gui("g-search", 3.0);
        screen(BibleScreens.saved(null, 1));
        vsleep(600);
        gui("g-highlights", 2.5);
        for (String id : new String[] {"SpaRV", "ChiUn", "GerBoLut", "FreBDM1744", "KorRV", "RusSynodal", "JapKougo", "KJVPCE"}) {
            try {
                if (!translation(lib, id)) continue;
                screen(BibleScreens.reader(null, new Ref("John", 3, 16), false));
                vsleep(1800);
                gui("g-lang-" + id, 1.5);
            } catch (Exception e) {
                ShotsMod.LOG.warn("[shots] no clip for {}", id, e);
            }
        }
        screen(null);
        ShotsMod.LOG.info("[shots] film done");
    }

    private static void right() {
        if (mc().screen != null) mc().screen.keyPressed(GLFW.GLFW_KEY_RIGHT, 0, 0);
    }

    private static void craft(int slot, net.minecraft.world.item.Item item) {
        mc().getSingleplayerServer().execute(() -> {
            ServerPlayer p = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            p.inventoryMenu.getSlot(slot).set(new ItemStack(item));
            p.inventoryMenu.slotsChanged(p.inventoryMenu.getCraftSlots());
            p.inventoryMenu.broadcastChanges();
        });
    }
}
