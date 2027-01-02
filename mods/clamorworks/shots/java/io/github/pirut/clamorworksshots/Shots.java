package io.github.pirut.clamorworksshots;

import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.lib.ServerEvents;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Walks a real client through the Clamorworks demo, checks that it works, saves a screenshot of each part, then quits. Runs
 * only when CLAMORWORKS_SHOTS_OUT is set (the CI workflow sets it); it is never in a release jar. The same for both loaders: each has a
 * small mod of its own that hands it the client's ticks and frames.
 */
public final class Shots {
    static final Logger LOG = LoggerFactory.getLogger("clamorworksshots");

    /** Skarn that died, by what killed them. */
    static final Map<String, Integer> DEATHS = new TreeMap<>();

    final Path out;
    private int titleTicks;
    private boolean started;
    private volatile String pendingName;
    private volatile boolean pendingGui, pendingKick;
    private volatile BooleanSupplier pendingWhen;
    private volatile CompletableFuture<Void> pendingDone;
    private int frames;
    private float lastPitch;

    /** Fewer pictures, for the second loader: one or two of each system and every screen. All checks are the same. */
    final boolean few = "few".equals(System.getenv("CLAMORWORKS_SHOTS"));

    /** Only what a list of recipes from another mod shows of ours: a run with that mod in it (CLAMORWORKS_WITH=jei). */
    final boolean list = "jei".equals(System.getenv("CLAMORWORKS_SHOTS"));

    private Shots(Path out) {
        this.out = out;
        ServerEvents.onDeath((entity, source) -> {
            if (!(entity instanceof SkarnEntity)) return;
            synchronized (DEATHS) {
                DEATHS.merge(source.getMsgId(), 1, Integer::sum);
            }
        });
    }

    /** Null unless this run is for pictures. */
    public static Shots start() {
        String dir = System.getenv("CLAMORWORKS_SHOTS_OUT");
        return dir == null ? null : new Shots(Path.of(dir));
    }

    static int deaths() {
        synchronized (DEATHS) {
            return DEATHS.values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    /** The use key is held down: guns take the game's note of it away every tick, so it has to be pressed again each time. */
    volatile boolean use;
    private boolean used;

    /** The start of each client tick. */
    public void before() {
        if (!use && !used) return;
        Minecraft.getInstance().options.keyUse.setDown(use);
        used = use;
    }

    /** The end of each client tick. */
    public void after() {
        if (started) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            if (++titleTicks < 40) return;
            started = true;
            Thread t = new Thread(new Script(this), "Clamorworks screenshots");
            t.setDaemon(true);
            t.start();
        }
    }

    /** Each frame, when everything is drawn and before it is shown. */
    public void frame() {
        String name = pendingName;
        if (name == null) return;
        Minecraft mc = Minecraft.getInstance();
        // Some frames with the GUI on or off as asked, so the one that is saved has it
        mc.options.hideGui = !pendingGui;
        float pitch = mc.player == null ? 0 : mc.player.getXRot();
        // A gun throws the view up in the tick it goes off: that is the frame with the flash in it
        boolean kicked = pitch < lastPitch - 0.05f;
        lastPitch = pitch;
        // Nothing may pop up over a screen
        if (pendingGui) mc.getToasts().clear();
        CompletableFuture<Void> done = pendingDone;
        try {
            if (++frames < 4 || pendingWhen == null && pendingKick && !kicked && frames < 400 || pendingWhen != null && !pendingWhen.getAsBoolean()) return;
        } catch (Throwable t) {
            pendingName = null;
            mc.options.hideGui = false;
            done.completeExceptionally(t);
            return;
        }
        pendingName = null;
        try {
            Screenshot.grab(out.toFile(), name + ".png", mc.getMainRenderTarget(), m -> {});
            done.complete(null);
        } catch (Throwable t) {
            done.completeExceptionally(t);
        } finally {
            mc.options.hideGui = false;
        }
    }

    /** Saves screenshots/{name}.png from one of the next frames. Call it from the script's thread. */
    void shot(String name, boolean gui) throws Exception {
        shot(name, gui, false);
    }

    /** With {@code kick} it waits for the gun in the player's hand to go off. */
    void shot(String name, boolean gui, boolean kick) throws Exception {
        pendingKick = kick;
        pendingWhen = null;
        take(name, gui);
    }

    /** Takes the first frame in which something holds: it is asked on the client's thread, after each one. */
    void shot(String name, boolean gui, BooleanSupplier when) throws Exception {
        pendingKick = false;
        pendingWhen = when;
        take(name, gui);
    }

    private void take(String name, boolean gui) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        frames = 0;
        pendingDone = done;
        pendingGui = gui;
        pendingName = name;
        try {
            done.get(120, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            pendingName = null;
            throw new IllegalStateException("the moment for " + name + " never came");
        }
        LOG.info("[shots] saved {}", name);
    }
}
