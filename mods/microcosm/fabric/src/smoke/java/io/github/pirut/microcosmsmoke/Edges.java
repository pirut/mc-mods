package io.github.pirut.microcosmsmoke;

import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;

/**
 * Frame times while a small player crosses from block to block and turns: flies low over the small world for a minute
 * and logs how long each frame took and where the long ones fell. Only with MICROCOSM_SMOKE_EDGES set (a machine with a
 * real graphics card; on a software renderer every frame is long).
 */
final class Edges {
    private Edges() {}

    private static final int MOST = 400_000;
    private static final long[] TOOK = new long[MOST];
    private static final float[] X = new float[MOST], Z = new float[MOST];
    private static volatile boolean on;
    private static long last;
    private static int frames;

    static {
        WorldRenderEvents.END.register(context -> {
            if (!on) return;
            long now = System.nanoTime();
            var player = Minecraft.getInstance().player;
            if (last != 0 && frames < MOST && player != null) {
                TOOK[frames] = now - last;
                X[frames] = (float) player.getX();
                Z[frames] = (float) player.getZ();
                frames++;
            }
            last = now;
        });
    }

    private static void run(Runnable r) throws Exception {
        CompletableFuture<Void> done = new CompletableFuture<>();
        Minecraft.getInstance().execute(() -> {
            try {
                r.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        done.get(120, TimeUnit.SECONDS);
    }

    static void run(Logger log) throws Exception {
        if (System.getenv("MICROCOSM_SMOKE_EDGES") == null) return;
        Minecraft mc = Minecraft.getInstance();
        // Up off the ground and flying, as a player starts flying.
        run(() -> mc.options.keyJump.setDown(true));
        Thread.sleep(300);
        run(() -> {
            var abilities = mc.player.getAbilities();
            abilities.mayfly = true;
            abilities.flying = true;
            mc.player.onUpdateAbilities();
            mc.player.setYRot(-90);
            mc.player.setXRot(12);
        });
        // About forty small blocks up: over the small ground and its trees.
        Thread.sleep(4000);
        run(() -> mc.options.keyJump.setDown(false));
        Thread.sleep(1500);
        double startX = mc.player.getX(), startZ = mc.player.getZ();
        frames = 0;
        last = 0;
        on = true;
        run(() -> mc.options.keyUp.setDown(true));
        long begin = System.currentTimeMillis();
        try {
            while (System.currentTimeMillis() - begin < 60_000) {
                long t = System.currentTimeMillis() - begin;
                run(() -> {
                    // Over a cliff in the way; and from half a minute in the view swings from side to side.
                    mc.options.keyJump.setDown(mc.player.horizontalCollision);
                    if (t > 30_000) mc.player.setYRot((float) (-90 + 70 * Math.sin((t - 30_000) / 1500.0)));
                });
                Thread.sleep(50);
            }
        } finally {
            on = false;
            run(() -> {
                mc.options.keyUp.setDown(false);
                mc.options.keyJump.setDown(false);
                mc.player.getAbilities().flying = false;
                mc.player.onUpdateAbilities();
            });
        }
        int n = frames;
        if (n < 10) {
            log.info("[smoke] edges: only {} frames", n);
            return;
        }
        long[] sorted = Arrays.copyOf(TOOK, n);
        Arrays.sort(sorted);
        long total = 0;
        int over25 = 0, over50 = 0, over100 = 0, crossed = 0;
        for (int i = 0; i < n; i++) {
            total += TOOK[i];
            if (TOOK[i] > 25_000_000L) over25++;
            if (TOOK[i] > 50_000_000L) over50++;
            if (TOOK[i] > 100_000_000L) over100++;
            if (i > 0 && (Math.floor(X[i]) != Math.floor(X[i - 1]) || Math.floor(Z[i]) != Math.floor(Z[i - 1]))) crossed++;
        }
        log.info(String.format("[smoke] edges: %d frames in %.1f s, mean %.1f fps, median %.1f ms, 99%% %.1f ms, 99.9%% %.1f ms, worst %.1f ms; frames over 25 ms %d, over 50 ms %d, over 100 ms %d; block edges crossed %d; went %.2f blocks",
                n, total / 1e9, n / (total / 1e9), sorted[n / 2] / 1e6, sorted[(int) (n * 0.99)] / 1e6, sorted[(int) (n * 0.999)] / 1e6, sorted[n - 1] / 1e6,
                over25, over50, over100, crossed, Math.hypot(mc.player.getX() - startX, mc.player.getZ() - startZ)));
        // The longest frames, and how far into the block each fell (0 or 128 is a block's edge).
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Arrays.sort(order, (p, q) -> Long.compare(TOOK[q], TOOK[p]));
        for (int k = 0; k < Math.min(20, n); k++) {
            int i = order[k];
            long at = 0;
            for (int j = 0; j < i; j++) at += TOOK[j];
            log.info(String.format("[smoke] edges: long frame %.1f ms at %.1f s, small block %.1f of 128 along x, %.1f along z", TOOK[i] / 1e6, at / 1e9,
                    (X[i] - Math.floor(X[i])) * 128, (Z[i] - Math.floor(Z[i])) * 128));
        }
    }
}
