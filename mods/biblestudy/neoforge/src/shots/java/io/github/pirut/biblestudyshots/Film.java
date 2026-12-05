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

    void film() throws Exception {
        String[] ids = {"BSB", "KJVPCE", "SpaRV", "ChiUn", "GerBoLut", "FreBDM1744", "KorRV", "RusSynodal", "JapKougo"};
        Library lib = ShotsMod.call(BibleClient::library);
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
