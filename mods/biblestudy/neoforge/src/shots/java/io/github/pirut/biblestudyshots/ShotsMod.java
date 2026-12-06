package io.github.pirut.biblestudyshots;

import io.github.pirut.biblestudy.client.BibleClient;
import io.github.pirut.biblestudy.client.BibleScreens;
import io.github.pirut.biblestudy.core.Devotional;
import io.github.pirut.biblestudy.core.Library;
import io.github.pirut.biblestudy.core.StudyPacks;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.UserData;
import io.github.pirut.biblestudy.neoforge.BibleStudyNeoForge;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Walks a real client through Bible Study and saves a screenshot of each screen, then quits. Runs only when
 * BIBLESTUDY_SHOTS_OUT is set (the CI workflow sets it); it is never in a release jar.
 */
@Mod("biblestudyshots")
public final class ShotsMod {
    static final Logger LOG = LoggerFactory.getLogger("biblestudyshots");
    private final Path out;
    private int titleTicks;
    private boolean started;
    private volatile String pendingName;
    private volatile CompletableFuture<Void> pendingDone;
    private int frames;
    private Film film;

    public ShotsMod(IEventBus modBus) {
        String dir = System.getenv("BIBLESTUDY_SHOTS_OUT");
        out = dir == null ? null : Path.of(dir);
        if (out == null) return;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> frame());
        if (System.getenv("BIBLESTUDY_FILM") != null) film = new Film(this, out);
    }

    private void tick() {
        if (started) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            if (++titleTicks < 40) return;
            started = true;
            Thread t = new Thread(this::run, "Bible Study screenshots");
            t.setDaemon(true);
            t.start();
        }
    }

    private void frame() {
        if (pendingName == null) return;
        if (++frames < 4) return;
        String name = pendingName;
        CompletableFuture<Void> done = pendingDone;
        pendingName = null;
        Minecraft mc = Minecraft.getInstance();
        try {
            Screenshot.grab(out.toFile(), name + ".png", mc.getMainRenderTarget(), m -> {});
            done.complete(null);
        } catch (Throwable t) {
            done.completeExceptionally(t);
        }
    }

    void shot(String name) throws Exception {
        Thread.sleep(400);
        CompletableFuture<Void> done = new CompletableFuture<>();
        frames = 0;
        pendingDone = done;
        pendingName = name;
        done.get(60, TimeUnit.SECONDS);
        LOG.info("[shots] saved {}", name);
    }

    private void show(Screen s, String name) throws Exception {
        run(() -> mc().setScreen(s));
        Thread.sleep(600);
        shot(name);
    }

    static Minecraft mc() {
        return Minecraft.getInstance();
    }

    static <T> T call(Callable<T> c) throws Exception {
        try {
            return mc().submit(() -> {
                try {
                    return c.call();
                } catch (Exception e) {
                    throw new CompletionException(e);
                }
            }).get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new RuntimeException(e.getCause());
        }
    }

    static void run(Runnable r) throws Exception {
        call(() -> {
            r.run();
            return null;
        });
    }

    static void waitFor(String what, long ms, BooleanSupplier ok) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!ok.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("timed out waiting for " + what);
            Thread.sleep(250);
        }
    }

    static boolean press(Screen screen, String key) {
        for (var child : screen.children()) {
            if (child instanceof Button b && b.getMessage().getContents() instanceof TranslatableContents t && t.getKey().equals(key)) {
                b.onPress();
                return true;
            }
        }
        return false;
    }

    private void run() {
        try {
            Files.createDirectories(out.resolve("screenshots"));
            if (film != null) film.film();
            else script();
            Files.writeString(out.resolve("done"), "ok");
        } catch (Throwable t) {
            LOG.error("[shots] failed", t);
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
        // 1. Translations: download a few, and capture the list while they come in.
        Library lib = call(BibleClient::library);
        show(BibleScreens.home(), "01-welcome");
        for (String id : new String[] {"BSB", "KJVPCE", "SpaRV", "ChiUn"}) lib.download(id);
        StudyPacks packs = call(BibleClient::packs);
        for (StudyPacks.Pack p : StudyPacks.ALL) packs.download(p.id());
        run(() -> mc().setScreen(BibleScreens.translations(null)));
        waitFor("a download to start", 60_000, () -> lib.status("BSB").state() != Library.State.NOT_INSTALLED);
        Thread.sleep(1500);
        shot("02-translations-downloading");
        for (String id : new String[] {"BSB", "KJVPCE", "SpaRV", "ChiUn"})
            waitFor(id + " to download", 300_000, () -> lib.status(id).state() == Library.State.INSTALLED || lib.status(id).state() == Library.State.FAILED);
        for (String id : new String[] {"BSB", "KJVPCE", "SpaRV", "ChiUn"}) LOG.info("[shots] {}: {}", id, lib.status(id));
        for (StudyPacks.Pack p : StudyPacks.ALL)
            waitFor(p.id() + " to download", 300_000, () -> packs.status(p.id()).state() == Library.State.INSTALLED || packs.status(p.id()).state() == Library.State.FAILED);
        for (StudyPacks.Pack p : StudyPacks.ALL) LOG.info("[shots] {}: {}", p.id(), packs.status(p.id()));
        run(() -> BibleClient.useTranslation("BSB"));
        waitFor("BSB to load", 60_000, () -> BibleClient.bible() != null);
        show(BibleScreens.translations(null), "03-translations");

        // 2. Some reading history, highlights, bookmarks, notes and plan progress.
        run(() -> {
            UserData u = BibleClient.user();
            LocalDate today = LocalDate.now();
            for (int d = 6; d >= 1; d--) u.read(Ref.chapter("John", 7 - d), today.minusDays(d));
            u.read(Ref.chapter("John", 3), today);
            u.setHighlight(new Ref("John", 3, 16), UserData.Color.YELLOW);
            u.setHighlight(new Ref("John", 3, 17), UserData.Color.GREEN);
            u.setHighlight(new Ref("Psalms", 23, 1), UserData.Color.BLUE);
            u.setHighlight(new Ref("Romans", 8, 28), UserData.Color.PINK);
            u.toggleBookmark(new Ref("John", 3, 16));
            u.toggleBookmark(new Ref("Philippians", 4, 13));
            u.toggleBookmark(new Ref("Isaiah", 40, 31));
            u.setNote(new Ref("John", 3, 16), "God's love is for the whole world. Read this with Romans 5:8.");
            u.setNote(new Ref("Psalms", 23, 1), "Memorise this psalm this week.");
            u.setActivePlan("john21");
            for (int d = 0; d < 6; d++) u.setPlanDay("john21", d, true);
            for (int d = 5; d >= 1; d--) {
                u.setStudied("spurgeon-morning-evening", Devotional.key(today.minusDays(d)) + " morning", true);
                u.setStudied("spurgeon-morning-evening", Devotional.key(today.minusDays(d)) + " evening", true);
            }
            u.setStudied("torrey", "torrey:access-to-god", true);
            u.setStudied("torrey", "torrey:faith", true);
            u.setStudied("torrey", "torrey:grace", true);
            u.setStudyNote("torrey", "torrey:prayer", "Pray without ceasing, and in Jesus' name.");
        });
        show(BibleScreens.home(), "04-home");
        show(BibleScreens.reader(null, Ref.chapter("John", 3), false), "05-reader");
        // The book opening and a page mid-turn, with the animations slowed down to catch them.
        System.setProperty("biblestudy.slowAnimations", "true");
        run(() -> mc().setScreen(BibleScreens.reader(null, Ref.chapter("John", 1), false)));
        Thread.sleep(1400);
        shot("05a-reader-opening");
        Thread.sleep(6000);
        run(() -> mc().screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT, 0, 0));
        Thread.sleep(1600);
        shot("05b-reader-page-turn");
        System.clearProperty("biblestudy.slowAnimations");
        Thread.sleep(5000);
        shot("05c-reader-next-spread");
        show(BibleScreens.reader(null, new Ref("John", 3, 16), true), "06-reader-verse-actions");
        show(BibleScreens.books(null), "07-books");
        show(BibleScreens.search(null, "love one another"), "08-search");
        show(BibleScreens.plans(null), "09-plans");
        show(BibleScreens.plan(null, "john21"), "10-plan-days");
        show(BibleScreens.planDay(null, "john21", 6), "11-plan-reading");
        show(BibleScreens.studies(null), "12-studies");
        show(BibleScreens.devotional(null, "spurgeon-morning-evening", LocalDate.now(), false), "13-devotional-morning");
        show(BibleScreens.devotional(null, "spurgeon-morning-evening", LocalDate.now(), true), "13b-devotional-evening");
        show(BibleScreens.topics(null, "torrey"), "13c-torrey-topics");
        show(call(() -> BibleScreens.topic(null, "torrey", "Prayer")), "13d-torrey-prayer");
        show(call(() -> BibleScreens.topic(null, "nave", "David")), "13e-nave-david");
        show(BibleScreens.saved(null, 2), "14-notes");
        show(BibleScreens.saved(null, 1), "15-highlights");
        run(() -> BibleClient.useTranslation("SpaRV"));
        waitFor("SpaRV to load", 60_000, () -> BibleClient.bible() != null && BibleClient.bible().id().equals("SpaRV"));
        show(BibleScreens.reader(null, Ref.chapter("Psalms", 23), false), "16-reader-spanish");
        run(() -> BibleClient.useTranslation("ChiUn"));
        waitFor("ChiUn to load", 60_000, () -> BibleClient.bible() != null && BibleClient.bible().id().equals("ChiUn"));
        show(BibleScreens.reader(null, Ref.chapter("John", 1), false), "17-reader-chinese");
        run(() -> BibleClient.useTranslation("KJVPCE"));
        waitFor("KJV to load", 60_000, () -> BibleClient.bible() != null && BibleClient.bible().id().equals("KJVPCE"));
        show(BibleScreens.reader(null, Ref.chapter("Psalms", 23), false), "18-reader-kjv");

        // 3. In a world: craft the Bible in the inventory grid, hold it, open it.
        run(() -> CreateWorldScreen.openFresh(mc(), mc().screen));
        waitFor("create world screen", 60_000, () -> mc().screen instanceof CreateWorldScreen);
        run(() -> {
            CreateWorldScreen s = (CreateWorldScreen) mc().screen;
            WorldCreationUiState ui = s.getUiState();
            ui.setName("Bible Study");
            ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(true);
            if (!press(s, "selectWorld.create")) throw new IllegalStateException("no Create button");
        });
        waitFor("world", 600_000, () -> {
            try {
                return call(() -> {
                    if (mc().screen != null && !(mc().screen instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen)
                            && mc().level == null) press(mc().screen, "gui.proceed");
                    return mc().level != null && mc().player != null && mc().screen == null;
                });
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(8000);
        // Noon, clear sky, a book and a gold ingot in the crafting grid.
        call(() -> mc().getSingleplayerServer().submit(() -> {
            var server = mc().getSingleplayerServer();
            server.overworld().setDayTime(6000);
            server.overworld().setWeatherParameters(100000, 0, false, false);
            ServerPlayer p = server.getPlayerList().getPlayers().get(0);
            p.teleportTo(p.getX(), p.getY() + 20, p.getZ());
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.setXRot(15);
            p.setYRot(p.getYRot() + 90);
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(BibleStudyNeoForge.BIBLE.get()));
            p.getInventory().setItem(1, new ItemStack(Items.BOOK, 12));
            p.getInventory().setItem(2, new ItemStack(Items.GOLD_INGOT, 9));
            p.getInventory().selected = 0;
            p.inventoryMenu.getSlot(1).set(new ItemStack(Items.BOOK));
            p.inventoryMenu.getSlot(2).set(new ItemStack(Items.GOLD_INGOT));
            p.inventoryMenu.slotsChanged(p.inventoryMenu.getCraftSlots());
            p.inventoryMenu.broadcastChanges();
        }).get(30, TimeUnit.SECONDS));
        Thread.sleep(2000);
        run(() -> {
            mc().player.getInventory().selected = 0;
            mc().getToasts().clear();
        });
        Thread.sleep(500);
        shot("19-holding-bible");
        // Survival, so the inventory has its crafting grid.
        call(() -> mc().getSingleplayerServer().submit(() -> {
            ServerPlayer p = mc().getSingleplayerServer().getPlayerList().getPlayers().get(0);
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            p.getAbilities().mayfly = true;
            p.getAbilities().flying = true;
            p.onUpdateAbilities();
            p.inventoryMenu.getSlot(1).set(new ItemStack(Items.BOOK));
            p.inventoryMenu.getSlot(2).set(new ItemStack(Items.GOLD_INGOT));
            p.inventoryMenu.slotsChanged(p.inventoryMenu.getCraftSlots());
            p.inventoryMenu.broadcastChanges();
        }).get(30, TimeUnit.SECONDS));
        Thread.sleep(1500);
        run(() -> {
            mc().getToasts().clear();
            mc().setScreen(new InventoryScreen(mc().player));
        });
        Thread.sleep(1500);
        shot("20-crafting");
        run(() -> mc().setScreen(null));
        Thread.sleep(500);
        run(() -> BibleClient.useTranslation("BSB"));
        waitFor("BSB to load", 60_000, () -> BibleClient.bible() != null && BibleClient.bible().id().equals("BSB"));
        run(() -> mc().gameMode.useItem(mc().player, net.minecraft.world.InteractionHand.MAIN_HAND));
        Thread.sleep(1500);
        shot("21-in-world-home");
        show(BibleScreens.reader(null, Ref.chapter("Psalms", 23), false), "22-in-world-reader");
        run(() -> mc().setScreen(null));
        Thread.sleep(500);
        video();
        File f = out.toFile();
        LOG.info("[shots] all screenshots in {}", f);
    }

    /**
     * A short film of the Bible in use, recorded by the workflow (ffmpeg on the virtual display) between the
     * video-start and video-end marker files: open it from the hand, read on through a few pages, highlight a
     * verse, then look at a study book.
     */
    private void video() throws Exception {
        Files.writeString(out.resolve("video-start"), "go");
        Thread.sleep(2500);
        run(() -> mc().gameMode.useItem(mc().player, net.minecraft.world.InteractionHand.MAIN_HAND));
        Thread.sleep(3500);
        run(() -> press(mc().screen, "biblestudy.home.continue"));
        Thread.sleep(3000);
        for (int i = 0; i < 3; i++) {
            run(() -> mc().screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_RIGHT, 0, 0));
            Thread.sleep(1800);
        }
        run(() -> mc().screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_LEFT, 0, 0));
        Thread.sleep(1800);
        // Click a verse on the left page, highlight it, and close the verse's actions.
        run(() -> mc().screen.mouseClicked(160, 44 + 6 * 10 + 4, 0));
        Thread.sleep(1800);
        run(() -> press(mc().screen, "biblestudy.color.yellow"));
        Thread.sleep(1500);
        run(() -> press(mc().screen, "gui.done"));
        Thread.sleep(1500);
        run(() -> mc().screen.onClose());
        Thread.sleep(1500);
        run(() -> press(mc().screen, "biblestudy.studies"));
        Thread.sleep(2000);
        run(() -> mc().setScreen(BibleScreens.devotional(mc().screen, "spurgeon-morning-evening", LocalDate.now(), false)));
        Thread.sleep(3000);
        run(() -> mc().setScreen(BibleScreens.topic(mc().screen, "torrey", "Prayer")));
        Thread.sleep(3000);
        run(() -> mc().setScreen(null));
        Thread.sleep(1500);
        Files.writeString(out.resolve("video-end"), "done");
        Thread.sleep(1000);
    }
}
