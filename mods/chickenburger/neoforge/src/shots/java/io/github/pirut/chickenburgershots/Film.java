package io.github.pirut.chickenburgershots;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pirut.chickenburger.neoforge.ChickenBurgerNeoForge;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.WritableByteChannel;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleConsumer;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CraftingScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL11;
import org.lwjgl.system.MemoryUtil;

/**
 * Films clips for a vertical YouTube Short: each frame is read from the framebuffer and piped to ffmpeg while the
 * game clock is stepped a sixtieth of a second per frame, so the film is smooth however slowly llvmpipe draws.
 * Recording only; runs when CHICKENBURGER_FILM is set.
 */
final class Film {
    static final int FPS = 60;
    private static Film current;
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
        int total;
        int frame;
        int next;
        At[] acts;
        DoubleConsumer each;
        Process proc;
        WritableByteChannel ch;
        final CompletableFuture<Void> done = new CompletableFuture<>();
    }

    Film(Path out) {
        this.out = out;
        current = this;
    }

    /** Registered at mod construction; idle until a Film exists. */
    static void listen() {
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> {
            if (current != null) current.pre();
        });
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> {
            if (current != null) current.post();
        });
        NeoForge.EVENT_BUS.addListener(RenderGuiLayerEvent.Pre.class, e -> {
            if (current != null && current.hideHud) e.setCanceled(true);
        });
    }

    private static Minecraft mc() {
        return Minecraft.getInstance();
    }

    private java.lang.reflect.Field mouseX, mouseY;
    private boolean mouseFailed;

    /** Keeps the pointer in a corner, so no slot is drawn hovered. */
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
                    "-video_size", w + "x" + h, "-framerate", String.valueOf(FPS), "-i", "pipe:0", "-vf", "vflip", "-c:v", "libx264",
                    "-preset", "medium", "-crf", "16", "-pix_fmt", "yuv420p", out.resolve(c.name + ".mp4").toString());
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

    private void rec(String name, double secs, DoubleConsumer each, At... acts) throws Exception {
        Clip c = new Clip();
        c.name = name;
        c.total = (int) Math.round(secs * FPS);
        c.acts = acts;
        c.each = each;
        long start = System.currentTimeMillis();
        clip = c;
        c.done.get(40, TimeUnit.MINUTES);
        if (!c.proc.waitFor(10, TimeUnit.MINUTES) || c.proc.exitValue() != 0) throw new IllegalStateException("ffmpeg failed for " + name);
        ShotsMod.LOG.info("[shots] filmed {} ({} frames in {} s)", name, c.total, (System.currentTimeMillis() - start) / 1000);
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
        ShotsMod.LOG.info("[shots] window asked {}x{}, is {}x{}", w, h, mc().getWindow().getWidth(), mc().getWindow().getHeight());
        vsleep(500);
    }

    private void guiScale(int s) throws Exception {
        ShotsMod.run(() -> {
            mc().options.guiScale().set(s);
            mc().resizeDisplay();
        });
        vsleep(300);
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

    private static void camera(CameraType type) {
        mc().options.setCameraType(type);
    }

    private static void use(boolean down) {
        mc().options.keyUse.setDown(down);
    }

    private static void hungry() {
        mc().getSingleplayerServer().execute(() -> {
            ServerPlayer p = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            p.getFoodData().setFoodLevel(2);
            p.getFoodData().setSaturation(0);
            p.getInventory().setItem(0, new ItemStack(ChickenBurgerNeoForge.CHICKEN_BURGER.get()));
            p.getInventory().selected = 0;
        });
    }

    private static void grid(int slot, Item item) {
        mc().getSingleplayerServer().execute(() -> {
            ServerPlayer p = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            if (!(p.containerMenu instanceof CraftingMenu m)) return;
            m.getSlot(slot).set(new ItemStack(item));
            m.broadcastChanges();
        });
    }

    private interface Shot {
        void run() throws Exception;
    }

    private void attempt(String name, Shot s) {
        try {
            s.run();
        } catch (Throwable t) {
            ShotsMod.LOG.warn("[shots] shot {} failed", name, t);
            mc().execute(() -> use(false));
        }
    }

    void film() throws Exception {
        ShotsMod.newWorld();
        // A clearing at the surface: grass, an oak beside it, a crafting table, noon light and no weather.
        int[] g = new int[3];
        ShotsMod.server(p -> {
            var server = mc().getSingleplayerServer();
            server.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
            server.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
            ServerLevel l = p.serverLevel();
            l.setWeatherParameters(100000, 0, false, false);
            int x = p.blockPosition().getX(), z = p.blockPosition().getZ();
            int y = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            g[0] = x;
            g[1] = y;
            g[2] = z;
            BlockPos o = new BlockPos(x, y, z);
            for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) {
                for (int dy = 0; dy <= 8; dy++) l.setBlock(o.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                l.setBlock(o.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                for (int dy = -4; dy <= -2; dy++) l.setBlock(o.offset(dx, dy, dz), Blocks.DIRT.defaultBlockState(), 2);
            }
            l.setBlock(o.offset(2, 0, -1), Blocks.CRAFTING_TABLE.defaultBlockState(), 2);
            p.setGameMode(GameType.SURVIVAL);
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(x + 0.5, y + 0.05, z + 0.5);
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(ChickenBurgerNeoForge.CHICKEN_BURGER.get()));
            p.getInventory().setItem(1, new ItemStack(Items.BREAD, 12));
            p.getInventory().setItem(2, new ItemStack(Items.COOKED_CHICKEN, 6));
            p.getInventory().selected = 0;
            l.setDayTime(Long.parseLong(System.getenv().getOrDefault("CHICKENBURGER_FILM_TIME", "7000")));
        });
        ShotsMod.run(() -> {
            mc().options.fovEffectScale().set(0.0);
            mc().options.renderDistance().set(8);
        });
        Thread.sleep(15000);
        ShotsMod.run(() -> {
            mc().getToasts().clear();
            base = Util.getNanos();
            vnanos = base;
            vframe = 0;
            Util.timeSource = () -> vnanos;
            virtual = true;
        });
        resize(1080, 1920);
        guiScale(4);
        vsleep(1500);
        float yaw0 = ShotsMod.call(() -> mc().player.getYRot());

        // 1. Hook: the player holding a burger, the camera swinging round in front of them.
        attempt("orbit", () -> {
            ShotsMod.run(() -> camera(CameraType.THIRD_PERSON_FRONT));
            hideHud = true;
            look(yaw0, 6);
            vsleep(1000);
            rec("orbit", 5.0, t -> lookNow((float) (yaw0 + 9 * t), 6));
        });

        // 2. Crafting: bread, cooked chicken, bread down the middle column, big.
        attempt("craft", () -> {
            hideHud = false;
            ShotsMod.run(() -> camera(CameraType.FIRST_PERSON));
            guiScale(6);
            ShotsMod.server(p -> {
                BlockPos table = new BlockPos(g[0] + 2, g[1], g[2] - 1);
                p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new CraftingMenu(id, inv, ContainerLevelAccess.create(p.serverLevel(), table)),
                        Component.translatable("container.crafting")));
            });
            ShotsMod.waitFor("crafting screen", 30_000, () -> mc().screen instanceof CraftingScreen);
            vsleep(800);
            rec("craft", 4.5, null, at(0.6, () -> grid(2, Items.BREAD)), at(1.3, () -> grid(5, Items.COOKED_CHICKEN)),
                    at(2.0, () -> grid(8, Items.BREAD)));
            ShotsMod.server(p -> {
                for (int s : new int[] {2, 5, 8}) p.containerMenu.getSlot(s).set(ItemStack.EMPTY);
                p.closeContainer();
            });
            ShotsMod.run(() -> mc().setScreen(null));
            guiScale(4);
        });

        // 3. Eating in first person: the burger comes up, the hunger bar goes from nearly empty to full.
        attempt("eat", () -> {
            hideHud = false;
            ShotsMod.run(() -> camera(CameraType.FIRST_PERSON));
            ShotsMod.run(Film::hungry);
            look(yaw0 + 30, 4);
            vsleep(1200);
            rec("eat", 4.0, t -> lookNow((float) (yaw0 + 30 + 1.0 * t), 4), at(0.5, () -> use(true)), at(2.6, () -> use(false)));
        });

        // 4. Eating seen from the front: crumbs flying.
        attempt("eat-front", () -> {
            ShotsMod.run(() -> camera(CameraType.THIRD_PERSON_FRONT));
            hideHud = true;
            ShotsMod.run(Film::hungry);
            look(yaw0 + 200, 8);
            vsleep(1200);
            rec("eat-front", 3.5, t -> lookNow((float) (yaw0 + 200 + 2 * t), 8), at(0.3, () -> use(true)), at(2.4, () -> use(false)));
        });

        // 5. Full and happy: a hop.
        attempt("hop", () -> {
            ShotsMod.run(() -> camera(CameraType.THIRD_PERSON_FRONT));
            hideHud = true;
            look(yaw0 + 200, 8);
            vsleep(800);
            rec("hop", 2.5, t -> lookNow((float) (yaw0 + 200 + 2 * t), 8), at(0.3, () -> mc().options.keyJump.setDown(true)),
                    at(0.5, () -> mc().options.keyJump.setDown(false)), at(1.2, () -> mc().options.keyJump.setDown(true)),
                    at(1.4, () -> mc().options.keyJump.setDown(false)));
        });
        // 6. The punchline: a chicken right in the camera's face.
        attempt("chicken", () -> {
            ShotsMod.run(() -> camera(CameraType.FIRST_PERSON));
            hideHud = true;
            ShotsMod.server(p -> {
                var l = p.serverLevel();
                var dir = net.minecraft.world.phys.Vec3.directionFromRotation(0, yaw0 + 200);
                var c = net.minecraft.world.entity.EntityType.CHICKEN.create(l);
                double cx = p.getX() + dir.x * 1.6, cz = p.getZ() + dir.z * 1.6;
                c.moveTo(cx, p.getY(), cz, yaw0 + 20, 0);
                c.setYHeadRot(yaw0 + 20);
                c.setYBodyRot(yaw0 + 20);
                c.setNoAi(true);
                c.setSilent(true);
                l.addFreshEntity(c);
            });
            look(yaw0 + 200, 38);
            vsleep(1500);
            rec("chicken", 3.0, null);
        });
        ShotsMod.run(() -> camera(CameraType.FIRST_PERSON));
        ShotsMod.LOG.info("[shots] film done");
    }
}
