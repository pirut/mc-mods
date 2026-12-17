package io.github.pirut.microcosmshots;

import io.github.pirut.microcosm.FieldJournal;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.Waymark;
import io.github.pirut.microcosm.client.GiantsClient;
import io.github.pirut.microcosm.client.JournalScreen;
import io.github.pirut.microcosm.client.TinyBuilds;
import io.github.pirut.microcosm.client.TinySurface;
import io.github.pirut.microcosm.neoforge.MicrocosmNeoForge;
import io.github.pirut.microcosm.net.JournalPayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.commands.arguments.EntityAnchorArgument.Anchor;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Plays a real client through Microcosm and saves screenshots along the way, then quits: makes a world, lays out a
 * patch of each block that has a biome, shrinks with the Shrink Ray, looks around the small world, digs and builds
 * in it as in any world, and grows back. Runs only when MICROCOSM_SHOTS_OUT is set (the CI workflow sets it); it is
 * never in a release jar.
 *
 * <p>A shrunken player is really among real blocks: they shrink where they stand, and are then moved, at their own
 * size, into the hidden part of the same world where the small world is kept ({@code Shrinking.inside}). So everything
 * done while small here is done as the game itself does it: the attack button held on a block, a block used on a
 * block. Places there are <em>real</em>; the same place in the normal world is had through the player's slot.
 */
@Mod("microcosmshots")
public final class ShotsMod {
    static final Logger LOG = LoggerFactory.getLogger("microcosmshots");
    private static final boolean FIELDWORK = "1".equals(System.getenv("MICROCOSM_FIELDWORK"));
    private static final boolean EXPEDITION = FIELDWORK && "1".equals(System.getenv("MICROCOSM_EXPEDITION"));
    private final Path out;
    private int titleTicks;
    private boolean started;
    private volatile String pendingName;
    private volatile CompletableFuture<Void> pendingDone;
    private int frames;
    private int failures;
    /** Set while the HUD is left out of the picture (the hand stays). */
    private static volatile boolean noHud;
    /** For the teaser's close look: the field of view in degrees, and the hand left out; NaN when the game's own. */
    private static volatile double fov = Double.NaN;
    private static volatile boolean noHand;

    /** Set when this run films a video of play instead of taking the screenshots. */
    private Film film;

    public ShotsMod(IEventBus modBus) {
        String dir = System.getenv("MICROCOSM_SHOTS_OUT");
        out = dir == null ? null : Path.of(dir);
        if (out == null) return;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
        if (EXPEDITION) NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Pre.class, e -> aimAtShrinkingPlayer());
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post.class, e -> frame());
        // The teaser has no HUD but keeps the hand, which the game's own hide-the-HUD key would hide too.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderGuiEvent.Pre.class, e -> { if (noHud) e.setCanceled(true); });
        // In a window this narrow the hand would sit off the right edge: it is brought in where it can be seen.
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderHandEvent.class, e -> {
            if (noHand) e.setCanceled(true);
            else if (noHud && e.getHand() == InteractionHand.MAIN_HAND) e.getPoseStack().translate(-0.34, 0.06, 0);
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.ViewportEvent.ComputeFov.class, e -> {
            double to = fov;
            if (!Double.isNaN(to) && e.usedConfiguredFov()) e.setFOV(to);
        });
        String filming = System.getenv("MICROCOSM_FILM");
        if (filming != null && !filming.isEmpty()) film = new Film(out);
    }

    /** The block the attack button is held on until it is gone, as a player digs one block; null when it is not held so. */
    private static volatile BlockPos digAt;
    /** Set while the attack button is simply held, on whatever is under the crosshair (for the films). */
    private static volatile boolean digging;

    /** The block under the crosshair, or null when it is on none. */
    private static BlockHitResult aimed() {
        return mc().hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    /** One tick of a held attack button, as the game's own {@code continueAttack} does it. */
    private static void hold(Minecraft mc) {
        BlockPos at = digAt;
        if (at == null && !digging) return;
        if (mc.player == null || mc.level == null || mc.gameMode == null) return;
        BlockHitResult hit = aimed();
        boolean on = hit != null && mc.screen == null && (at == null || hit.getBlockPos().equals(at)) && !mc.level.getBlockState(hit.getBlockPos()).isAir();
        if (!on) {
            // Let go: the block is gone, or the crosshair has left it.
            if (at != null) {
                digAt = null;
                mc.gameMode.stopDestroyBlock();
            }
            return;
        }
        if (mc.gameMode.continueDestroyBlock(hit.getBlockPos(), hit.getDirection())) {
            mc.particleEngine.crack(hit.getBlockPos(), hit.getDirection());
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
    }

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        hold(mc);
        if (EXPEDITION) SailTrial.tick(this);
        if (started) return;
        if (mc.screen instanceof TitleScreen && mc.getOverlay() == null) {
            if (++titleTicks < 40) return;
            started = true;
            Thread t = new Thread(this::run, "Microcosm screenshots");
            t.setDaemon(true);
            t.start();
        }
    }

    private static final String SHRINKING_SHOT = "duo-02-big-sees-small-shrinking";
    private static final String SPYGLASS_SHOT = "duo-06d-big-spyglass";
    private static final String DIAMOND_SHOT = "47-giant-villager-and-diamond";
    private long nextDiamondSample, diamondDeadline;
    private float shrinkingScale = Float.NaN;

    // Software rendering can take longer than Small spends in the target scale range.
    // Aim before drawing and capture that same frame, without waiting for a second one.
    private void aimAtShrinkingPlayer() {
        shrinkingScale = Float.NaN;
        if (!SHRINKING_SHOT.equals(pendingName)) return;
        var small = mc().level == null ? null : other("Small");
        shrinkingScale = small == null ? 0 : small.getScale();
        if (shrinkingScale >= 0.18F && shrinkingScale <= 0.60F)
            mc().player.lookAt(Anchor.EYES, small.getBoundingBox().getCenter());
    }

    private void frame() {
        String name = pendingName;
        if (name == null) return;
        CompletableFuture<Void> done = pendingDone;
        Minecraft mc = Minecraft.getInstance();
        try {
            if (EXPEDITION && name.equals(SHRINKING_SHOT)) {
                if (Float.isNaN(shrinkingScale) || shrinkingScale > 0.60F) return;
                if (shrinkingScale < 0.18F) throw new IllegalStateException("missed Small shrinking, scale " + shrinkingScale);
                LOG.info("[shots] duo: Big sees Small shrinking at scale {}", shrinkingScale);
            } else if (++frames < 4) return;
            if (EXPEDITION && name.equals(DIAMOND_SHOT) && !Minecraft.useShaderTransparency()
                    && !net.neoforged.fml.ModList.get().isLoaded("iris") && !diamondVisible(mc)) return;
            if (name.equals(SPYGLASS_SHOT) && (!mc.player.isScoping() || !mc.options.getCameraType().isFirstPerson()
                    || noHud || mc.options.hideGui || !Double.isNaN(fov)))
                throw new IllegalStateException("missing vanilla spyglass view");
            pendingName = null;
            Screenshot.grab(out.toFile(), name + ".png", mc.getMainRenderTarget(), m -> {});
            if (EXPEDITION && (name.equals("duo-05-big-sees-small-zoomed") || name.equals("duo-06c-big-sees-the-builds"))) {
                checkCloseUp(name);
            }
            done.complete(null);
        } catch (Throwable t) {
            pendingName = null;
            done.completeExceptionally(t);
        }
    }

    // At 46 degrees vertical FOV, measure both axes in 1/200ths of the image height from the top centre.
    // Wait for the spinning diamond to face us. The lake used to leave just a thin cyan strip below y=0.69.
    private boolean diamondVisible(Minecraft mc) {
        long now = net.minecraft.Util.getMillis();
        if (now < nextDiamondSample) return false;
        nextDiamondSample = now + 150;
        int cyan = 0, upper = 0, leftWater = 0, rightWater = 0;
        try (var image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int w = image.getWidth(), h = image.getHeight();
            for (int y = 108; y < 164; y++) {
                for (int x = 30; x < 68 && w / 2 + x * h / 200 < w; x++) {
                    int abgr = image.getPixelRGBA(w / 2 + x * h / 200, y * h / 200);
                    int r = abgr & 255, g = abgr >> 8 & 255, b = abgr >> 16 & 255;
                    if (g > r + 25 && b > r + 25 && g > 62 && Math.abs(g - b) < 35) {
                        cyan++;
                        if (y < 136) upper++;
                    }
                    // A sand bar behind the diamond would let the old renderer pass. Sample the lake
                    // on both sides at the same height as the part of the sprite it used to cover.
                    if (y >= 116 && y < 136 && b > g + 34 && g > r + 12 && g > 85 && g < 181) {
                        if (x < 38) leftWater++;
                        if (x >= 60) rightWater++;
                    }
                }
            }
        }
        if (cyan >= 160 && upper >= 20 && leftWater >= 50 && rightWater >= 50) {
            LOG.info("[shots] diamond facing camera, {} cyan samples, {} above lake, lake on both sides {}/{}",
                    cyan, upper, leftWater, rightWater);
            return true;
        }
        if (now < diamondDeadline) return false;
        Screenshot.grab(out.toFile(), DIAMOND_SHOT + ".png", mc.getMainRenderTarget(), m -> {});
        throw new IllegalStateException("No clear broadside diamond against the lake in 30s, last frame had " + cyan
                + "/160 cyan samples, " + upper + "/20 above lake, water left " + leftWater + "/50 and right " + rightWater + "/50");
    }

    CompletableFuture<Void> queueShot(String name) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        frames = 0;
        if (name.equals(DIAMOND_SHOT)) {
            nextDiamondSample = net.minecraft.Util.getMillis();
            diamondDeadline = nextDiamondSample + 30_000;
        }
        pendingDone = done;
        pendingName = name;
        return done;
    }

    void shot(String name) throws Exception {
        Thread.sleep(300);
        queueShot(name).get(120, TimeUnit.SECONDS);
        LOG.info("[shots] saved {} {}", name, where());
    }

    void landscape(String name, BlockPos subject) throws Exception {
        lookAt(subject.getX() + 0.5, subject.getY() + 0.4, subject.getZ() + 0.5);
        portrait(name, 54);
    }

    private void portrait(String name, double degrees) throws Exception {
        run(() -> mc().getToasts().clear());
        try {
            noHud = noHand = true;
            fov = degrees;
            shot(name);
        } finally {
            noHud = noHand = false;
            fov = Double.NaN;
        }
    }

    /** Where the player is and how big, for the log next to each screenshot. */
    private static String where() {
        try {
            return call(() -> {
                var p = mc().player;
                if (p == null) return "(no player)";
                BlockPos below = BlockPos.containing(p.getX(), p.getY() - 0.2, p.getZ());
                String small = "";
                if (Shrinking.inside(p)) {
                    Slots.Slot slot = Slots.CLIENT.atReal(p.getBlockX(), p.getBlockZ());
                    small = slot == null ? " in the small world (slot not known)" : String.format(" in the small world of %.3f %.3f %.3f (slot %d)",
                            slot.toNormalX(p.getX()), slot.toNormalY(p.getY()), slot.toNormalZ(p.getZ()), slot.index());
                }
                return String.format("at %.1f %.1f %.1f%s scale %.4f on %s ground=%s fps=%d", p.getX(), p.getY(), p.getZ(), small, p.getScale(),
                        p.level().getBlockState(below).getBlock(), p.onGround(), mc().getFps());
            });
        } catch (Exception e) {
            return "(unknown: " + e + ")";
        }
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
            }).get(120, TimeUnit.SECONDS);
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

    interface OnServer {
        void run(ServerLevel level, ServerPlayer player) throws Exception;
    }

    static void server(OnServer work) throws Exception {
        var server = mc().getSingleplayerServer();
        server.submit(() -> {
            try {
                work.run(server.overworld(), server.getPlayerList().getPlayers().get(0));
            } catch (Exception e) {
                throw new CompletionException(e);
            }
        }).get(120, TimeUnit.SECONDS);
    }

    static void waitFor(String what, long ms, BooleanSupplier ok) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (!ok.getAsBoolean()) {
            if (System.currentTimeMillis() > end) throw new IllegalStateException("timed out waiting for " + what);
            Thread.sleep(100);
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

    /** The way, of eight, in which the ground ahead of the player stays level longest: a yaw. */
    private static float openWay() {
        var p = mc().player;
        var level = p.level();
        BlockPos feet = BlockPos.containing(p.getX(), p.getY() + 0.01, p.getZ());
        float best = -45;
        int bestRun = -1;
        for (int i = 0; i < 8; i++) {
            float yaw = -180 + 45 * i;
            double dx = -Math.sin(Math.toRadians(yaw)), dz = Math.cos(Math.toRadians(yaw));
            int run = 0;
            for (int d = 1; d <= 8; d++) {
                BlockPos at = feet.offset((int) Math.round(dx * d), 0, (int) Math.round(dz * d));
                boolean floor = !level.getBlockState(at.below()).getCollisionShape(level, at.below()).isEmpty();
                boolean clear = level.getBlockState(at).getCollisionShape(level, at).isEmpty() && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty();
                if (!floor || !clear) break;
                run++;
            }
            if (run > bestRun) {
                bestRun = run;
                best = yaw;
            }
        }
        return best;
    }

    /** Whether the player is in the small world itself, among its real blocks. */
    private static boolean in() {
        var p = mc().player;
        return p != null && Shrinking.inside(p);
    }

    /** Whether the player has shrunk and been handed into the small world: there, and their own size again. */
    static boolean arrived() {
        return in() && scale() >= 0.999;
    }

    /** Whether the player is back in the normal world at full size. */
    static boolean back() {
        return mc().player != null && !in() && scale() >= 0.999;
    }

    /** Where the player is in the normal world, as their own game knows it: where they stand, or where the small world round them belongs. */
    private static double[] normal() throws Exception {
        return call(() -> {
            var p = mc().player;
            if (!Shrinking.inside(p)) return new double[] {p.getX(), p.getY(), p.getZ()};
            Slots.Slot slot = Slots.CLIENT.atReal(p.getBlockX(), p.getBlockZ());
            if (slot == null) throw new IllegalStateException("this game was not told the slot of the small world it is in");
            return new double[] {slot.toNormalX(p.getX()), slot.toNormalY(p.getY()), slot.toNormalZ(p.getZ())};
        });
    }

    /** The same, as the server knows it. Server thread. */
    private static double[] normal(ServerLevel level, ServerPlayer p) {
        var generator = Microcosm.generator(level);
        Slots.Slot slot = generator == null || !Shrinking.inside(p) ? null : generator.slots().atReal(p.getBlockX(), p.getBlockZ());
        if (slot == null) return new double[] {p.getX(), p.getY(), p.getZ()};
        return new double[] {slot.toNormalX(p.getX()), slot.toNormalY(p.getY()), slot.toNormalZ(p.getZ())};
    }

    /**
     * A point of the normal world as the real place it has in the small world this player is in: where a giant standing
     * there is seen from down here.
     */
    private static double[] real(double x, double y, double z) throws Exception {
        return call(() -> {
            var p = mc().player;
            Slots.Slot slot = Slots.CLIENT.atReal(p.getBlockX(), p.getBlockZ());
            if (slot == null) throw new IllegalStateException("this game was not told the slot of the small world it is in");
            return new double[] {slot.toRealX(x), slot.toRealY(y), slot.toRealZ(z)};
        });
    }

    /** Uses the Shrink Ray in hand and waits to be in the small world, shrunk and handed over. */
    static void shrink(long ms) throws Exception {
        run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
        waitFor("the hand-off into the small world", ms, ShotsMod::arrived);
    }

    /** Uses the Shrink Ray in hand and waits to be back in the normal world at full size. */
    private static void grow(long ms) throws Exception {
        run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
        waitFor("full size in the normal world", ms, ShotsMod::back);
    }

    /**
     * Digs the block under the crosshair as a player does, the attack button held on it until it breaks, and checks it
     * stayed dug (a server that refused would have put it back). What the block was.
     */
    private static BlockState dig(long ms) throws Exception {
        BlockHitResult hit = call(ShotsMod::aimed);
        if (hit == null) throw new IllegalStateException("nothing to dig under the crosshair");
        BlockPos at = hit.getBlockPos();
        BlockState was = call(() -> mc().level.getBlockState(at));
        digAt = at;
        try {
            waitFor("the block at " + at.toShortString() + " to break", ms, () -> digAt == null);
        } finally {
            digAt = null;
            run(() -> mc().gameMode.stopDestroyBlock());
        }
        Thread.sleep(1200);
        BlockState now = call(() -> mc().level.getBlockState(at));
        LOG.info("[shots] dug {} at {}: now {}", was, at.toShortString(), now);
        if (!now.isAir()) throw new IllegalStateException("the block at " + at.toShortString() + " was not dug: " + now);
        return was;
    }

    /**
     * Builds as a player does: uses the block in hand on the block under the crosshair, and checks it is there a moment
     * later (a server that refused would have taken it away). Where the block went, or null if it did not go anywhere.
     */
    static BlockPos place(Block block) throws Exception {
        BlockHitResult hit = call(ShotsMod::aimed);
        if (hit == null) return null;
        BlockPos put = call(() -> mc().level.getBlockState(hit.getBlockPos()).canBeReplaced() ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection()));
        boolean used = call(() -> {
            boolean did = mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, hit).consumesAction();
            if (did) mc().player.swing(InteractionHand.MAIN_HAND);
            return did;
        });
        Thread.sleep(1200);
        BlockState now = call(() -> mc().level.getBlockState(put));
        LOG.info("[shots] built against {} ({}): used {}, at {} there is now {}", hit.getBlockPos().toShortString(), hit.getDirection(), used, put.toShortString(), now);
        return now.is(block) ? put : null;
    }

    /** The player's feet as a block. */
    static BlockPos feet() {
        var p = mc().player;
        return BlockPos.containing(p.getX(), p.getY() + 0.01, p.getZ());
    }

    /**
     * The way, of the four straight ones, in which the ground ahead is a level floor three blocks long and three wide
     * with nothing standing on it but plants: {@code {x, z}} of one step that way, or null where there is none.
     */
    private static int[] levelWay() {
        var level = mc().player.level();
        BlockPos feet = feet();
        for (int[] way : new int[][] {{0, 1}, {1, 0}, {0, -1}, {-1, 0}}) {
            boolean level3 = true;
            for (int ahead = 1; ahead <= 3 && level3; ahead++) for (int aside = -1; aside <= 1 && level3; aside++) {
                BlockPos at = feet.offset(way[0] * ahead - way[1] * aside, 0, way[1] * ahead + way[0] * aside);
                level3 = level.getBlockState(at.below()).isCollisionShapeFullBlock(level, at.below())
                        && level.getBlockState(at).getCollisionShape(level, at).isEmpty() && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty();
            }
            if (level3) return way;
        }
        return null;
    }

    /** An offset flower can block placement even when the crosshair sees the ground through it. */
    private static Vec3 buildAim(BlockPos block, boolean placing) {
        if (placing) {
            var level = mc().level;
            BlockPos above = block.above();
            BlockState state = level.getBlockState(above);
            if (!state.canBeReplaced()) {
                var shape = state.getShape(level, above);
                if (shape.isEmpty() || !state.getCollisionShape(level, above).isEmpty()) return null;
                return shape.bounds().move(above).getCenter();
            }
        }
        return Vec3.atBottomCenterOf(block).add(0, 0.98, 0);
    }

    /** Dig through intervening plants, then aim at the support or a plant the held block can replace. */
    static boolean clearTo(BlockPos block, boolean placing) throws Exception {
        for (int tries = 0; tries < 6; tries++) {
            Vec3 aim = call(() -> buildAim(block, placing));
            if (aim == null) return false;
            lookAt(aim.x, aim.y, aim.z);
            Thread.sleep(500);
            BlockHitResult hit = call(ShotsMod::aimed);
            if (hit == null) return false;
            BlockPos on = hit.getBlockPos();
            if (on.equals(block)) return !placing || call(() -> mc().level.getBlockState(block.above()).canBeReplaced());
            boolean soft = ShotsMod.<Boolean>call(() -> mc().level.getBlockState(on).getCollisionShape(mc().level, on).isEmpty());
            if (!soft) {
                LOG.info("[shots] aimed at {} but {} is in the way", block.toShortString(), on.toShortString());
                return false;
            }
            // Only a plant a click replaces (grass) may stay on the block: a flower or sapling there sends the block beside it.
            if (placing && on.equals(block.above()) && ShotsMod.<Boolean>call(() -> mc().level.getBlockState(on).canBeReplaced())) return true;
            dig(20_000);
        }
        return false;
    }

    /**
     * Digs and builds as a player does, in a way that does not hang on where exactly they stand: steps to the middle of
     * their block, digs the ground block two ahead (not the one under their feet), lays three planks in a row on the
     * ground three blocks ahead and two more on top of them, well clear of their own body, and requires every one.
     * The hotbar slots of the digging tool and of the planks are given. What the dug block was.
     */
    private BlockState digAndBuild(int tool, int planks, String shotDug, String shotBuilt) throws Exception {
        // On a block's corner a player's body is in four columns at once, and blocks beside them cannot be placed.
        double[] at = call(() -> new double[] {Math.floor(mc().player.getX()) + 0.5, mc().player.getY(), Math.floor(mc().player.getZ()) + 0.5});
        command(String.format(java.util.Locale.ROOT, "tp @s %.1f %.3f %.1f", at[0], at[1], at[2]));
        Thread.sleep(1500);
        int[] way = call(ShotsMod::levelWay);
        if (way == null) {
            // No level ground beside them: a floor is laid, as an operator may, so that the digging and building are what is tried.
            LOG.info("[shots] no level ground round {}: laying a floor to dig and build on", where());
            command("fill ~-4 ~-1 ~-4 ~4 ~-1 ~4 minecraft:dirt");
            command("fill ~-4 ~ ~-4 ~4 ~2 ~4 minecraft:air");
            Thread.sleep(1500);
            way = call(ShotsMod::levelWay);
            if (way == null) throw new IllegalStateException("no level ground to dig and build on, even laid: " + where());
        }
        int wx = way[0], wz = way[1];
        BlockPos feet = call(ShotsMod::feet), ground = feet.below();
        LOG.info("[shots] digging and building from {} towards {} {}", feet.toShortString(), wx, wz);

        // Dig: two blocks ahead. A plant standing on it is in the way of the crosshair, and goes first.
        select(tool);
        BlockPos target = ground.offset(wx * 2, 0, wz * 2);
        if (!clearTo(target, false)) throw new IllegalStateException("could not get the crosshair on the block to dig at " + target.toShortString());
        BlockState dug = dig(60_000);
        shot(shotDug);

        // Build: a row of three on the ground three ahead, then two on top of it.
        select(planks);
        BlockPos middle = ground.offset(wx * 3, 0, wz * 3);
        BlockPos[] bases = {middle.offset(wz, 0, -wx), middle, middle.offset(-wz, 0, wx), middle.above(), middle.offset(-wz, 1, wx)};
        int built = 0;
        StringBuilder missed = new StringBuilder();
        for (BlockPos base : bases) {
            BlockPos put = clearTo(base, true) ? place(Blocks.OAK_PLANKS) : null;
            if (base.above().equals(put)) built++;
            else missed.append(" on ").append(base.toShortString()).append(put == null ? " (not placed)" : " (went to " + put.toShortString() + ")");
        }
        lookAt(middle.getX() + 0.5, middle.getY() + 1.5, middle.getZ() + 0.5);
        Thread.sleep(500);
        shot(shotBuilt);
        if (built < bases.length) throw new IllegalStateException("only " + built + " of " + bases.length + " planks could be placed:" + missed);
        if (FIELDWORK) {
            wallCenter = middle.above().getCenter().add(0, 0.5, 0);
            // Only the first plank has no second course. Its banner stays inside the two
            // clear blocks checked by levelWay, below any leaves overhanging the wall.
            bannerSite = bases[0].above(2);
        }
        return dug;
    }

    /** Whether the blocks at the player's feet and head and under them are in the way, as this game has them. */
    private static String stuck() throws Exception {
        return call(() -> {
            var p = mc().player;
            var level = p.level();
            BlockPos feet = BlockPos.containing(p.getX(), p.getY() + 0.01, p.getZ());
            return "feet in " + level.getBlockState(feet).getBlock() + ", head in " + level.getBlockState(feet.above()).getBlock() + ", standing over " + level.getBlockState(feet.below()).getBlock();
        });
    }

    /** Turns to look at a point. */
    private static void lookAt(double x, double y, double z) throws Exception {
        run(() -> {
            var eye = mc().player.getEyePosition();
            double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
            lookNow((float) Math.toDegrees(Math.atan2(-dx, dz)), (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        });
    }

    private static double scale() {
        var p = mc().player;
        return p == null ? 1 : p.getScale();
    }

    private static void look(float yaw, float pitch) throws Exception {
        server((level, p) -> p.teleportTo(level, p.getX(), p.getY(), p.getZ(), yaw, pitch));
        Thread.sleep(700);
    }

    private static void camera(CameraType type) throws Exception {
        run(() -> mc().options.setCameraType(type));
    }

    private interface Stage {
        void run() throws Exception;
    }

    /** One part of the tour. A part that fails is logged and the tour goes on, so one fault does not hide the rest. */
    private void stage(String name, Stage stage) {
        try {
            LOG.info("[shots] stage {}", name);
            stage.run();
        } catch (Throwable t) {
            failures++;
            LOG.error("[shots] stage {} failed {}", name, where(), t);
        }
    }

    private void run() {
        try {
            Files.createDirectories(out.resolve("screenshots"));
            String duo = System.getenv("MICROCOSM_DUO");
            if (duo != null && !duo.isEmpty()) duo(duo);
            else script();
            Files.writeString(out.resolve("done"), failures == 0 ? "ok" : "failed: " + failures + " stages");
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

    static void lookNow(float yaw, float pitch) {
        var p = mc().player;
        if (p == null) return;
        p.setYRot(yaw);
        p.yRotO = yaw;
        p.setXRot(pitch);
        p.xRotO = pitch;
        p.yHeadRot = yaw;
        p.yHeadRotO = yaw;
        p.yBodyRot = yaw;
        p.yBodyRotO = yaw;
        p.yBob = p.yBobO = yaw;
        p.xBob = p.xBobO = pitch;
    }

    private static double ease(double t) {
        t = Math.clamp(t, 0, 1);
        return t * t * (3 - 2 * t);
    }

    /** A short film of play: shrink beside some animals, look round, see them as giants, build, grow back. */
    /** What the player has on them, as the client knows it. */
    private static String carrying() {
        StringBuilder all = new StringBuilder();
        var inventory = mc().player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) all.append(stack.getCount()).append(' ').append(stack.getItem()).append(", ");
        }
        return all.toString();
    }

    /**
     * The shots of a teaser for a phone screen: no HUD, a tall window, a smooth clock. Each shot is its own clip, cut
     * and set to music afterwards.
     */
    private void teaser() throws Exception {
        BlockPos start = this.start;
        camera(CameraType.FIRST_PERSON);
        Thread.sleep(4000);
        run(() -> {
            mc().getToasts().clear();
            noHud = true;
            film.stepClock();
        });
        // A. The close look: at full size, the eye closes in on one block's top until the trees on it are seen.
        // A meadow of its own away from where the animals go, so nothing stands between the eye and the block.
        server((level, p) -> {
            for (BlockPos at : BlockPos.betweenClosed(start.offset(-15, -1, -4), start.offset(-6, -1, 4))) {
                level.setBlock(at, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                level.setBlock(at.below(), net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState(), 3);
                for (int up = 1; up <= 4; up++) level.setBlock(at.above(up), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            p.teleportTo(level, start.getX() - 13.5, start.getY(), start.getZ() + 0.5, -90, 30);
            level.setDayTime(1500);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        });
        film.sleep(4000);
        // One block of podzol in the meadow: its small world is a spruce forest, whose tops stand out of the block.
        BlockPos[] target = {start.offset(-10, -1, 0)};
        server((level, p) -> level.setBlock(target[0], net.minecraft.world.level.block.Blocks.PODZOL.defaultBlockState(), 3));
        film.sleep(3000);
        double[] most = call(() -> io.github.pirut.microcosm.client.MiniWorlds.treesOn(target[0]));
        if (most == null) most = new double[] {0, target[0].getX() + 0.5, target[0].getY() + 1, target[0].getZ() + 0.5};
        LOG.info("[shots] teaser: close look at {} trees {}", target[0], java.util.Arrays.toString(most));
        if (target[0] != null) {
            BlockPos on = target[0];
            // Stood three blocks off, with the plants on the block and in the way cleared.
            server((level, p) -> {
                level.setBlock(on.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                BlockPos stand = on.offset(-3, 0, 0);
                for (int up = 1; up <= 3; up++) {
                    for (int dx = 1; dx <= 3; dx++) level.setBlock(on.offset(-dx, up, 0), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                }
                if (level.getBlockState(stand).isAir()) level.setBlock(stand, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                p.teleportTo(level, stand.getX() + 0.5, stand.getY() + 1, stand.getZ() + 0.5, -90, 30);
            });
            film.sleep(8000);
            double[] now = call(() -> io.github.pirut.microcosm.client.MiniWorlds.treesOn(on));
            if (now != null && now[0] > 0) most = now;
            LOG.info("[shots] teaser: close look, stood by it: trees {}", java.util.Arrays.toString(most));
            double tx = most[1], ty = most[2], tz = most[3];
            run(() -> noHand = true);
            film.start("a-look", t -> {
                var eye = mc().player.getEyePosition();
                double dx = tx - eye.x, dy = ty - eye.y, dz = tz - eye.z;
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz)), pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz)));
                // Closing in slowly at first, then all the way: a field of view a few degrees across at the end.
                double k = ease(Math.clamp((t - 0.8) / 7.5, 0, 1));
                fov = 70 * Math.pow(1.1 / 70, k);
                lookNow(yaw + (float) (0.25 * Math.sin(t * 0.7) * (1 - k * 0.8)), pitch + (float) (0.2 * Math.sin(t * 0.5)));
            });
            film.sleep(10_000);
            film.stop();
            run(() -> {
                fov = Double.NaN;
                noHand = false;
            });
            server((level, p) -> p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 90, 0));
            film.sleep(3000);
        }


        server((level, p) -> {
            var cow = net.minecraft.world.entity.EntityType.COW.create(level);
            cow.moveTo(start.getX() + 2.5, start.getY(), start.getZ() + 1.5, 120, 0);
            cow.setNoAi(true);
            level.addFreshEntity(cow);
            var villager = net.minecraft.world.entity.EntityType.VILLAGER.create(level);
            villager.moveTo(start.getX() + 3.5, start.getY(), start.getZ() - 0.5, 90, 0);
            villager.setNoAi(true);
            level.addFreshEntity(villager);
            var sheep = net.minecraft.world.entity.EntityType.SHEEP.create(level);
            sheep.moveTo(start.getX() + 2.5, start.getY(), start.getZ() - 2.0, 60, 0);
            sheep.setNoAi(true);
            level.addFreshEntity(sheep);
            // Plain meadow between the player and the camera in front of them, so the shrink is seen across grass.
            for (BlockPos at : BlockPos.betweenClosed(start.offset(-5, -1, -3), start.offset(-1, -1, 3))) {
                level.setBlock(at, net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                level.setBlock(at.above(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                level.setBlock(at.above(2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 90, 0);
            p.getInventory().setItem(2, new ItemStack(net.minecraft.world.item.Items.OAK_PLANKS, 64));
            p.getInventory().setItem(3, new ItemStack(net.minecraft.world.item.Items.IRON_SHOVEL));
            p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            level.setDayTime(1500);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        });
        camera(CameraType.FIRST_PERSON);
        film.sleep(4000);
        run(() -> mc().getToasts().clear());
        film.sleep(1000);

        // B. Shrink, seen from the front: the animals behind tower up as the player gets small.
        camera(CameraType.THIRD_PERSON_FRONT);
        film.start("b-shrink", t -> lookNow((float) (90 - 15 * Math.sin(t * 0.35)), (float) (8 - 4 * ease(t / 9))));
        film.sleep(1200);
        run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
        for (int i = 0; i < 60 && !call(() -> in()); i++) {
            film.sleep(250);
            LOG.info("[shots] teaser: shrinking, scale {} feet y {} camera {} eye {}", call(() -> scale()), call(() -> mc().player.getY()),
                    call(() -> mc().gameRenderer.getMainCamera().getPosition()), call(() -> mc().player.getEyePosition()));
        }
        waitFor("the hand-off into the small world", 600_000, ShotsMod::arrived);
        film.sleep(1500);
        film.stop();
        LOG.info("[shots] teaser: small {} giants in sight {}", where(), GiantsClient.count());

        // C. From the ground: the animals as giants, the cow walking right over the player.
        camera(CameraType.FIRST_PERSON);
        server((level, p) -> {
            // The animals are in the normal world, where the player's spot is a point on the grass.
            double[] spot = normal(level, p);
            for (var cow : level.getEntitiesOfClass(net.minecraft.world.entity.animal.Cow.class, new AABB(start).inflate(8))) {
                cow.setNoAi(false);
                cow.getNavigation().moveTo(spot[0] - 4, spot[1], spot[2] - 1.5, 0.7);
            }
        });
        film.start("c-giants", t -> lookNow((float) (-140 + 70 * ease(t / 6)), (float) (-28 + 8 * Math.sin(t * 0.6))));
        film.sleep(6000);
        film.stop();

        // H. Looking up at the villager from its feet: the eye rises slowly up the giant to its face.
        server((level, p) -> {
            for (var villager : level.getEntitiesOfClass(net.minecraft.world.entity.npc.Villager.class, new AABB(start).inflate(8))) {
                villager.setYRot(90);
                villager.yHeadRot = 90;
                villager.yBodyRot = 90;
            }
        });
        // Where the villager was stood in the normal world, as the place it towers over in the small one: feet, and eyes.
        double[] soles = real(start.getX() + 3.5, start.getY(), start.getZ() - 0.5), eyes = real(start.getX() + 3.5, start.getY() + 1.62, start.getZ() - 0.5);
        double[] giant = {soles[0], soles[1], soles[2], eyes[1]};
        LOG.info("[shots] teaser: villager {}, giants in sight {}", java.util.Arrays.toString(giant), GiantsClient.count());
        {
            film.start("h-villager", t -> {
                var eye = mc().player.getEyePosition();
                double dx = giant[0] - eye.x, dz = giant[2] - eye.z, flat = Math.hypot(dx, dz);
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                // From its feet up to its face, slowly, ending on the face.
                double y = giant[1] + 0.1 + (giant[3] - giant[1] - 0.1) * ease(t / 6.5);
                float pitch = (float) -Math.toDegrees(Math.atan2(y - eye.y, flat));
                lookNow(yaw + (float) (1.5 * Math.sin(t * 0.4)), pitch);
            });
            film.sleep(8000);
            film.stop();
        }

        // D. Run off across the small world, from behind.
        camera(CameraType.THIRD_PERSON_BACK);
        film.start("d-run", t -> lookNow((float) (-45 + 10 * Math.sin(t * 0.5)), 12));
        run(() -> {
            mc().options.keyUp.setDown(true);
            mc().options.keySprint.setDown(true);
            mc().options.keyJump.setDown(true);
        });
        film.sleep(5000);
        run(() -> {
            mc().options.keyUp.setDown(false);
            mc().options.keySprint.setDown(false);
            mc().options.keyJump.setDown(false);
        });
        film.sleep(700);
        film.stop();

        // E. Dig into the ground and build: the grass on a dug block goes with it.
        camera(CameraType.FIRST_PERSON);
        server((level, p) -> p.getInventory().selected = 3);
        run(() -> mc().player.getInventory().selected = 3);
        // Faces the way the small ground runs on level, so the digging is not done against a step of the ground.
        float facing = call(() -> openWay());
        LOG.info("[shots] teaser: digging facing {}", facing);
        film.start("e-build", t -> lookNow((float) (facing + 12 * Math.sin(t * 0.9)), (float) (40 + 6 * Math.sin(t * 0.7))));
        film.sleep(500);
        // The attack button held, as a player digs: the blocks here are the game's own.
        digging = true;
        film.sleep(2500);
        LOG.info("[shots] teaser: particles while digging {}", call(() -> mc().particleEngine.countParticles()));
        film.sleep(2500);
        digging = false;
        run(() -> mc().gameMode.stopDestroyBlock());
        server((level, p) -> p.getInventory().selected = 2);
        run(() -> mc().player.getInventory().selected = 2);
        for (int i = 0; i < 8; i++) {
            run(() -> {
                BlockHitResult hit = aimed();
                if (hit != null && mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, hit).consumesAction()) mc().player.swing(InteractionHand.MAIN_HAND);
            });
            film.sleep(300);
        }
        film.sleep(1000);
        film.stop();
        LOG.info("[shots] teaser: carrying after digging and building: {}", call(() -> carrying()));

        // G. Grow back, from the front, with no full-size grass blades in the camera's way.
        server((level, p) -> {
            p.getInventory().selected = 0;
            double[] spot = normal(level, p);
            BlockPos feet = BlockPos.containing(spot[0], spot[1], spot[2]);
            for (BlockPos at : BlockPos.betweenClosed(feet.offset(-2, 0, -2), feet.offset(2, 1, 2))) {
                if (level.getBlockState(at).canBeReplaced() && !level.getBlockState(at).isAir() && level.getFluidState(at).isEmpty()) level.removeBlock(at, false);
            }
        });
        run(() -> mc().player.getInventory().selected = 0);
        camera(CameraType.THIRD_PERSON_FRONT);
        film.start("g-grow", t -> lookNow((float) (135 + 10 * Math.sin(t * 0.4)), 6));
        film.sleep(800);
        grow(600_000);
        film.sleep(2000);
        film.stop();
        LOG.info("[shots] teaser done {}", where());
    }

    private void film() throws Exception {
        BlockPos start = this.start;
        long patient = 1_200_000;
        server((level, p) -> {
            var cow = net.minecraft.world.entity.EntityType.COW.create(level);
            cow.moveTo(start.getX() + 2.5, start.getY(), start.getZ() + 2.5, 135, 0);
            level.addFreshEntity(cow);
            var villager = net.minecraft.world.entity.EntityType.VILLAGER.create(level);
            villager.moveTo(start.getX() + 3.5, start.getY(), start.getZ() + 0.5, 90, 0);
            villager.setNoAi(true);
            level.addFreshEntity(villager);
            var sheep = net.minecraft.world.entity.EntityType.SHEEP.create(level);
            sheep.moveTo(start.getX() + 2.5, start.getY(), start.getZ() - 1.5, 45, 0);
            level.addFreshEntity(sheep);
            level.addFreshEntity(new net.minecraft.world.entity.item.ItemEntity(level, start.getX() + 3.5, start.getY(), start.getZ() + 1.5,
                    new ItemStack(net.minecraft.world.item.Items.DIAMOND), 0, 0, 0));
            p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, -90, 12);
        });
        camera(CameraType.FIRST_PERSON);
        Thread.sleep(4000);
        run(() -> {
            mc().getToasts().clear();
            film.stepClock();
        });
        film.sleep(1000);

        // 0. The tiny worlds on the blocks, seen at full size.
        LOG.info("[shots] film: blocks with a tiny world in sight: {}", io.github.pirut.microcosm.client.MiniWorlds.count());
        run(() -> mc().options.fov().set(30));
        film.start("0-tiny", t -> lookNow((float) (-135 + 50 * ease(t / 4.5)), (float) (62 - 22 * ease(t / 4.5))));
        film.sleep(4500);
        film.stop();
        run(() -> mc().options.fov().set(70));
        film.sleep(300);

        // 1. Shrink where you stand, looking at the animals: they and the grass tower up, the small world comes up
        // underfoot, and the hand-off into its real blocks is somewhere in the shot, not to be seen.
        film.start("1-shrink", t -> lookNow((float) (-110 + 40 * ease(t / 3)), 12));
        film.sleep(1500);
        long began = System.nanoTime();
        run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
        try {
            waitFor("the hand-off into the small world", 300_000, ShotsMod::arrived);
        } catch (IllegalStateException slow) {
            // Too slow to be right: say what the game is busy with.
            for (int sample = 0; sample < 6; sample++) {
                for (var entry : Thread.getAllStackTraces().entrySet()) {
                    String name = entry.getKey().getName();
                    if (!name.equals("Render thread") && !name.equals("Server thread")) continue;
                    StringBuilder at = new StringBuilder();
                    StackTraceElement[] stack = entry.getValue();
                    for (int i = 0; i < Math.min(18, stack.length); i++) at.append(" < ").append(stack[i].getClassName().replaceAll(".*\\.", "")).append('.').append(stack[i].getMethodName()).append(':').append(stack[i].getLineNumber());
                    LOG.info("[shots] busy {} {}:{}", sample, name, at);
                }
                Thread.sleep(700);
            }
            throw slow;
        } finally {
            LOG.info("[shots] film: shrinking took {} s of real time for {} s of film; size now {}", (System.nanoTime() - began) / 1_000_000_000L, film.elapsed(), scale());
        }
        double arrived = film.elapsed();
        film.each = t -> lookNow((float) (-70 + 25 * ease((t - arrived) / 4)), (float) (12 - 22 * ease((t - arrived) / 4)));
        film.sleep(3000);
        film.stop();
        LOG.info("[shots] film: small {} on ground {}", where(), call(() -> mc().player.onGround()));

        LOG.info("[shots] film: giants in sight on arrival: {}", GiantsClient.count());
        // 2. Look all the way round from the ground.
        film.start("2-around", t -> lookNow((float) (-45 + 36 * t), (float) (-6 - 10 * Math.sin(t * 0.7))));
        film.sleep(6000);
        film.stop();

        // 3. Walk off across the small world, jumping what is in the way.
        film.start("3-walk", t -> lookNow((float) (-45 + 8 * Math.sin(t * 0.5)), 6));
        run(() -> {
            mc().options.keyUp.setDown(true);
            mc().options.keyJump.setDown(true);
        });
        for (int second = 1; second <= 6; second++) {
            film.sleep(1000);
            LOG.info("[shots] film: walking, second {}: {} {} {} on ground {}", second,
                    call(() -> mc().player.getX()), call(() -> mc().player.getY()), call(() -> mc().player.getZ()),
                    call(() -> mc().player.onGround()));
        }
        run(() -> {
            mc().options.keyUp.setDown(false);
            mc().options.keyJump.setDown(false);
        });
        film.sleep(600);
        film.stop();
        LOG.info("[shots] film: walked to {} on ground {}", where(), call(() -> mc().player.onGround()));

        // 3b. Dig into the small ground, then build on it with planks.
        server((level, p) -> p.getInventory().setItem(2, new ItemStack(net.minecraft.world.item.Items.OAK_PLANKS, 64)));
        film.start("4-build", t -> lookNow((float) (-45 + 14 * Math.sin(t * 1.3)), (float) (36 + 9 * Math.sin(t * 0.9))));
        film.sleep(900);
        // In survival: the ground takes time to break by hand, and what it drops is kept.
        server((level, p) -> p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL));
        film.sleep(300);
        // The attack button held, as a player digs: the blocks here are the game's own.
        digging = true;
        for (int i = 0; i < 16; i++) {
            BlockHitResult at = call(ShotsMod::aimed);
            LOG.info("[shots] film: digging at {}", at == null ? "nothing" : at.getBlockPos().toShortString() + " " + call(() -> mc().level.getBlockState(at.getBlockPos())));
            film.sleep(500);
        }
        digging = false;
        run(() -> mc().gameMode.stopDestroyBlock());
        film.sleep(300);
        LOG.info("[shots] film: carrying after digging: {}", call(() -> carrying()));
        server((level, p) -> p.getInventory().selected = 2);
        run(() -> mc().player.getInventory().selected = 2);
        film.sleep(500);
        for (int i = 0; i < 10; i++) {
            BlockHitResult at = call(ShotsMod::aimed);
            boolean did = at != null && call(() -> {
                boolean used = mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, at).consumesAction();
                if (used) mc().player.swing(InteractionHand.MAIN_HAND);
                return used;
            });
            LOG.info("[shots] film: build {} against {}: {}", i, at == null ? "nothing" : at.getBlockPos().toShortString(), did);
            film.sleep(350);
        }
        film.sleep(1500);
        film.stop();
        LOG.info("[shots] film: carrying after building: {}", call(() -> carrying()));
        server((level, p) -> p.setGameMode(net.minecraft.world.level.GameType.CREATIVE));
        server((level, p) -> p.getInventory().selected = 0);
        run(() -> mc().player.getInventory().selected = 0);
        film.sleep(300);

        // 4b. Across the edge of a block into the next block's small world, then all the way round. A block of the
        // normal world is 128 blocks across down here, and its edges fall on multiples of 128.
        server((level, p) -> p.teleportTo(level, Math.floor(p.getX() / 128) * 128 + 121.5, p.getY() + 3, Math.floor(p.getZ() / 128) * 128 + 64.5, -90, 6));
        film.sleep(1500);
        film.start("6-edge", t -> lookNow((float) (-90 + 6 * Math.sin(t * 0.6)), 4));
        run(() -> {
            mc().options.keyUp.setDown(true);
            mc().options.keyJump.setDown(true);
        });
        for (int half = 1; half <= 10; half++) {
            film.sleep(500);
            LOG.info("[shots] film: edge, {} s: at {}", half / 2.0, where());
        }
        run(() -> {
            mc().options.keyUp.setDown(false);
            mc().options.keyJump.setDown(false);
        });
        film.sleep(1500);
        film.stop();
        film.start("7-turn", t -> lookNow((float) (-90 + 120 * t), (float) (10 * Math.sin(t * 1.1))));
        film.sleep(3000);
        film.stop();

        // 4. Grow back, on the same spot.
        film.start("5-grow", t -> lookNow(-45, (float) (6 + 14 * ease(t / 2))));
        film.sleep(2200);
        grow(480_000);
        film.sleep(2500);
        film.stop();
        LOG.info("[shots] film: block spaces with something small players built, seen from full size: {}", TinyBuilds.count());
        LOG.info("[shots] film done {}", where());
    }

    /** A stone tower with a red roof and a gold-tipped spire, a dozen blocks from these feet, built as a small player would. */
    private static void tower(ServerLevel level, BlockPos feet) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int y = -6; y <= 52; y++) for (int dx = 0; dx < 22; dx++) for (int dz = 0; dz < 22; dz++) {
            boolean wall = dx == 0 || dz == 0 || dx == 21 || dz == 21;
            boolean roof = y == 52 || y == 40 && dx > 0 && dz > 0;
            boolean window = y % 12 > 6 && (dx % 6 == 3 || dz % 6 == 3);
            if (!(wall || roof) || window && !roof) continue;
            Block block = y == 52 ? Blocks.RED_WOOL : y > 44 && (dx + dz) % 2 == 0 ? Blocks.AIR : y % 12 == 0 ? Blocks.POLISHED_ANDESITE : Blocks.STONE_BRICKS;
            if (block == Blocks.AIR) continue;
            pos.set(feet.getX() + 12 + dx, feet.getY() + y, feet.getZ() + 12 + dz);
            level.setBlock(pos, block.defaultBlockState(), 2);
            io.github.pirut.microcosm.TinyWorld.built(level, pos);
        }
        for (int y = 53; y < 70; y++) {
            pos.set(feet.getX() + 23, feet.getY() + y, feet.getZ() + 23);
            level.setBlock(pos, (y == 69 ? Blocks.GOLD_BLOCK : Blocks.OAK_FENCE).defaultBlockState(), 2);
            io.github.pirut.microcosm.TinyWorld.built(level, pos);
        }
    }

    /** The patch of blocks the tour shrinks onto: a grass block in the middle, and round it one of each kind of ground. */
    private static final Block[][] PATCH = {
            {Blocks.STONE, Blocks.GRAVEL, Blocks.DEEPSLATE, Blocks.SNOW_BLOCK, Blocks.PACKED_ICE, Blocks.SNOW_BLOCK, Blocks.PODZOL},
            {Blocks.GRANITE, Blocks.STONE, Blocks.MOSS_BLOCK, Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.PODZOL, Blocks.OAK_LOG},
            {Blocks.NETHERRACK, Blocks.CRIMSON_NYLIUM, Blocks.MOSS_BLOCK, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.MYCELIUM, Blocks.MYCELIUM},
            {Blocks.SOUL_SAND, Blocks.WARPED_NYLIUM, Blocks.WATER, Blocks.GRASS_BLOCK, Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT},
            {Blocks.BASALT, Blocks.WATER, Blocks.WATER, Blocks.SAND, Blocks.GRASS_BLOCK, Blocks.MUD, Blocks.CLAY},
            {Blocks.END_STONE, Blocks.SCULK, Blocks.SAND, Blocks.SAND, Blocks.RED_SAND, Blocks.ORANGE_TERRACOTTA, Blocks.OAK_PLANKS},
            {Blocks.OBSIDIAN, Blocks.END_STONE, Blocks.SANDSTONE, Blocks.SAND, Blocks.RED_SANDSTONE, Blocks.RED_SAND, Blocks.WHITE_WOOL},
    };
    private static final int REACH = PATCH.length / 2;

    /** Flies to the air over a block of the patch (counted from the middle one) and takes a screenshot looking across it. */
    private void visit(String name, int dx, int dz, float yaw) throws Exception {
        double[] home = this.home;
        server((level, p) -> p.teleportTo(level, home[0] + dx * 128.0, home[1] + 34, home[2] + dz * 128.0, yaw, 22));
        Thread.sleep(9000);
        shot(name);
    }

    /** Where the player stood in the normal world when the patch was laid. */
    private volatile BlockPos start;
    /** The observer frames the wall independently of the banner on its lower end. */
    private Vec3 wallCenter;
    private BlockPos bannerSite;

    /** Where the player first stood in the small world: the middle of the patch's middle block. */
    private double[] home;

    /** Where the player stood in the small world the second time down, on the ground: the tower is built from there. */
    private volatile double[] stood;

    // ---------------------------------------------------------------------------------------------------------------
    // Two players on a real dedicated server (.github/workflows/microcosm-duo.yml). "Small" shrinks and is handed into
    // the small world, where they dig and build as the game itself does it; "Big" watches from full size, and must see
    // Small as a speck where they shrank and what they built as a tiny model. Then Big shrinks beside them and the two
    // meet among the same real blocks, and Small grows back where they began. Each client runs this with its own role;
    // they keep step through marker files in a shared folder.
    // ---------------------------------------------------------------------------------------------------------------

    static Path sync() {
        return Path.of(System.getenv("MICROCOSM_DUO_SYNC"));
    }

    static void mark(String what) throws Exception {
        Files.writeString(sync().resolve(what), "1");
        LOG.info("[shots] duo: marked {}", what);
    }

    private static void await(String what, long ms) throws Exception {
        waitFor("mark " + what, ms, () -> Files.exists(sync().resolve(what)));
        LOG.info("[shots] duo: saw {}", what);
    }

    static void command(String command) throws Exception {
        run(() -> mc().player.connection.sendCommand(command));
        Thread.sleep(400);
    }

    /** Picks a hotbar slot as the player would: the server is told at once. */
    static void select(int slot) throws Exception {
        run(() -> {
            mc().player.getInventory().selected = slot;
            mc().player.connection.send(new net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket(slot));
        });
        Thread.sleep(300);
    }

    /** The other player, as this client sees them. */
    static net.minecraft.world.entity.player.Player other(String name) {
        for (var p : mc().level.players()) if (p.getGameProfile().getName().equals(name)) return p;
        return null;
    }

    private static String seen(String name) {
        try {
            return call(() -> {
                var o = other(name);
                if (o == null) return name + " not seen";
                return String.format("%s seen at %.3f %.3f %.3f scale %.5f", name, o.getX(), o.getY(), o.getZ(), o.getScale());
            });
        } catch (Exception e) {
            return "(unknown: " + e + ")";
        }
    }

    /** Turns to look at the other player's eyes. */
    private static void lookAt(String name) throws Exception {
        run(() -> {
            var o = other(name);
            if (o == null) return;
            var eye = mc().player.getEyePosition();
            var at = o.getEyePosition();
            double dx = at.x - eye.x, dy = at.y - eye.y, dz = at.z - eye.z;
            lookNow((float) Math.toDegrees(Math.atan2(-dx, dz)), (float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        });
    }

    /** Keep spawn cliffs out of the sight line in both worlds. The sand strip has a stone foundation. */
    private static void meadow() throws Exception {
        BlockPos here = call(() -> feet().above(8));
        command("fill ~-4 ~8 ~-4 ~5 ~15 ~4 minecraft:air");
        command("fill ~-4 ~6 ~-4 ~5 ~6 ~4 minecraft:stone");
        command("fill ~-4 ~7 ~-4 ~5 ~7 ~2 minecraft:grass_block");
        command("fill ~-4 ~7 ~3 ~5 ~7 ~4 minecraft:sand");
        command("tp @s " + here.getX() + " " + here.getY() + " " + here.getZ() + " -90 0");
        waitClient("Small on the meadow", () -> feet().equals(here) && mc().player.onGround()
                && mc().level.getBlockState(here.below()).is(Blocks.GRASS_BLOCK));
    }

    private static BlockHitResult sightLine(Vec3 target) {
        var player = mc().player;
        return mc().level.clip(new ClipContext(player.getEyePosition(), target, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
    }

    private static void checkView(Vec3 target) {
        var hit = sightLine(target);
        if (hit.getType() != HitResult.Type.MISS)
            throw new IllegalStateException("view to " + target + " blocked by " + hit.getBlockPos());
    }

    // The surface relief can move the speck many pixels away from the original point at this magnification.
    private static void shareTarget(String name, Vec3 at) throws Exception {
        Slots.Slot slot = call(() -> Slots.CLIENT.atReal(feet().getX(), feet().getZ()));
        Files.writeString(sync().resolve(name), slot.toNormalX(at.x) + " " + slot.toNormalY(at.y) + " " + slot.toNormalZ(at.z));
    }

    // A full-size white particle once covered both subjects despite the correct player and build counts.
    // Sample the same frame after requesting the save so a failed shot is still available for inspection.
    private static void checkCloseUp(String name) {
        try (var image = Screenshot.takeScreenshot(mc().getMainRenderTarget())) {
            int white = 0, samples = 0;
            for (int y = image.getHeight() / 4; y < 3 * image.getHeight() / 4; y += 8) {
                for (int x = image.getWidth() / 4; x < 3 * image.getWidth() / 4; x += 8) {
                    if ((image.getPixelRGBA(x, y) & 0xF0F0F0) == 0xF0F0F0) white++;
                    samples++;
                }
            }
            if (white * 2 > samples) throw new IllegalStateException("white flash obscures " + name);
        }
    }

    private static Vec3 displayedTarget(String target) throws Exception {
        String[] xyz = Files.readString(sync().resolve(target)).split(" ");
        double x = Double.parseDouble(xyz[0]), y = Double.parseDouble(xyz[1]), z = Double.parseDouble(xyz[2]);
        return call(() -> new Vec3(x, TinySurface.displayY(x, y, z), z));
    }

    private void zoom(String name, String target, double[] spot, int degrees) throws Exception {
        if (EXPEDITION) {
            Vec3 at = displayedTarget(target);
            boolean wall = target.equals("wall");
            Vec3 person = wall ? displayedTarget("builder") : at;
            if (wall) {
                // From directly east the row can be edge-on. Look across the builder's shoulder at the wall.
                Vec3 forward = new Vec3(at.x - person.x, 0, at.z - person.z).normalize();
                Vec3 eye = new Vec3(spot[0], spot[1], spot[2]).subtract(forward.scale(1.5))
                        .add(2 * forward.z, 0, -2 * forward.x);
                command(String.format(java.util.Locale.ROOT, "tp @s %.3f %.3f %.3f", eye.x, eye.y, eye.z));
                waitClient("oblique view of wall", () -> mc().player.position().distanceToSqr(eye) < 0.001);
            }
            run(() -> {
                checkView(at);
                checkView(person);
            });
            Vec3 center = person.lerp(at, 0.5);
            lookAt(center.x, center.y, center.z);
            double distance = call(() -> mc().player.getEyePosition().distanceTo(center));
            double height = (wall ? 6.5 : 4.0) / MicroSpace.SCALE;
            LOG.info("[shots] duo: {} displayed at {}, person at {}", target, at, person);
            portrait(name, Math.toDegrees(2 * Math.atan(height / (2 * distance))));
        } else {
            lookAt(spot[0], spot[1], spot[2]);
            fov = degrees;
            shot(name);
            fov = Double.NaN;
        }
    }

    private void spyglass() throws Exception {
        // Keep the wall portrait's position and aim. Its FOV and HUD overrides have already been released.
        int previous = call(() -> mc().player.getInventory().selected);
        if (!call(() -> mc().player.getInventory().getItem(8).isEmpty()))
            throw new IllegalStateException("Big's spyglass slot is occupied");
        try {
            command("item replace entity @s hotbar.8 with minecraft:spyglass");
            select(8);
            waitClient("spyglass in hand", () -> mc().player.getMainHandItem().is(Items.SPYGLASS));
            run(() -> {
                var use = mc().options.keyUse;
                use.setDown(true);
                KeyMapping.click(use.getKey());
            });
            waitClient("steady spyglass", () -> mc().player.isScoping() && mc().player.getTicksUsingItem() >= 20);
            shot(SPYGLASS_SHOT);
        } finally {
            run(() -> mc().options.keyUse.setDown(false));
            select(previous);
            command("item replace entity @s hotbar.8 with minecraft:air");
            waitClient("spyglass put away", () -> !mc().player.isUsingItem() && mc().player.getInventory().getItem(8).isEmpty());
        }
    }

    private void duo(String role) throws Exception {
        boolean small = role.equals("small");
        String me = small ? "Small" : "Big", them = small ? "Big" : "Small";
        String host = "127.0.0.1";
        run(() -> net.minecraft.client.gui.screens.ConnectScreen.startConnecting(mc().screen, mc(),
                net.minecraft.client.multiplayer.resolver.ServerAddress.parseString(host),
                new net.minecraft.client.multiplayer.ServerData("duo", host, net.minecraft.client.multiplayer.ServerData.Type.OTHER), false, null));
        waitFor("joined", 900_000, () -> {
            try {
                return call(() -> mc().level != null && mc().player != null && mc().screen == null);
            } catch (Exception e) {
                return false;
            }
        });
        Thread.sleep(8000);
        LOG.info("[shots] duo: {} in the world {}", me, where());
        run(() -> mc().getToasts().clear());
        mark(me + "-in");
        await(them + "-in", 900_000);
        Thread.sleep(3000);
        long patient = 600_000;

        // Where Small stands before any of it, in the normal world: the spot Big watches, and Small comes back to.
        double[] spot;
        if (small) {
            command("time set 6000");
            command("gamerule doDaylightCycle false");
            command("weather clear");
            command("gamerule doMobSpawning false");
            command("gamemode survival");
            command("fill ~-5 ~ ~-5 ~5 ~2 ~5 air replace minecraft:short_grass");
            command("fill ~-5 ~ ~-5 ~5 ~2 ~5 air replace minecraft:tall_grass");
            if (EXPEDITION) meadow();
            command("clear");
            command("give @s microcosm:shrink_ray");
            command("give @s minecraft:oak_planks 16");
            command("give @s minecraft:iron_shovel");
            command(EXPEDITION ? "execute at @s run tp Big ~2 ~ ~ 90 25" : "execute at @s run tp Big ~3 ~ ~ 90 25");
            command("gamemode survival Big");
            Thread.sleep(3000);
            select(0);
            LOG.info("[shots] duo: small carrying {}", call(() -> carrying()));
            spot = normal();
            mark("ready");
        } else {
            await("ready", patient);
            Thread.sleep(2000);
            spot = call(() -> {
                var o = other(them);
                return o == null ? null : new double[] {o.getX(), o.getY(), o.getZ()};
            });
            if (spot == null) throw new IllegalStateException("Big does not see Small beside them before anything began");
            stage("big sees small before", () -> {
                if (EXPEDITION) {
                    run(() -> checkView(other(them).getEyePosition()));
                    lookAt(spot[0], spot[1] + 0.95, spot[2]);
                    portrait("duo-01-big-sees-small-before", 64);
                } else {
                    lookAt(them);
                    shot("duo-01-big-sees-small-before");
                }
            });
        }
        LOG.info("[shots] duo: the spot is {} {} {}", spot[0], spot[1], spot[2]);

        // Small shrinks and is handed into the small world; Big watches, and is left looking at a speck.
        if (small) {
            if (EXPEDITION) await("before-seen", patient);
            else Thread.sleep(2000);
            mark("shrinking");
            stage("small shrinks", () -> {
                shrink(patient);
                Thread.sleep(4000);
                LOG.info("[shots] duo: small is in the small world {}", where());
                double[] now = normal();
                if (Math.hypot(now[0] - spot[0], now[2] - spot[2]) > 0.5 || Math.abs(now[1] - spot[1]) > 1.5)
                    throw new IllegalStateException("the small world Small is in is not that of where they shrank: " + java.util.Arrays.toString(now));
                // Big stands just east in the normal world, a giant from down here.
                double[] giant = real(spot[0] + (EXPEDITION ? 2 : 3), spot[1] + (EXPEDITION ? 0.95 : 1.2), spot[2]);
                if (EXPEDITION) {
                    shareTarget("speck", call(() -> mc().player.position().add(0, 0.9, 0)));
                    Vec3 chest = new Vec3(giant[0], giant[1], giant[2]);
                    // A tiny tree can still stand directly in front of the camera on an open normal grass block.
                    if (call(() -> sightLine(chest).getType() != HitResult.Type.MISS)) {
                        command("fill ~1 ~1 ~-1 ~32 ~17 ~1 minecraft:air");
                        waitClient("clear view east", () -> sightLine(chest).getType() == HitResult.Type.MISS);
                    }
                    run(() -> checkView(chest));
                }
                lookAt(giant[0], giant[1], giant[2]);
                Thread.sleep(1500);
                int giants = GiantsClient.count();
                LOG.info("[shots] duo: small sees {} giants; {}", giants, seen(them));
                if (EXPEDITION) portrait("duo-03-small-sees-big", 58);
                else shot("duo-03-small-sees-big");
                camera(CameraType.THIRD_PERSON_FRONT);
                Thread.sleep(800);
                shot("duo-04-small-third-person");
                camera(CameraType.FIRST_PERSON);
                if (giants < 1) throw new IllegalStateException("Small does not see Big as a giant");
            });
            mark("small");
            if (EXPEDITION) await("speck-seen", patient);
        } else {
            if (EXPEDITION) {
                stage("big sees small shrinking", () -> {
                    try {
                        noHud = noHand = true;
                        fov = 64;
                        var captured = queueShot(SHRINKING_SHOT);
                        mark("before-seen");
                        await("shrinking", patient);
                        captured.get(120, TimeUnit.SECONDS);
                        LOG.info("[shots] saved {} {}", SHRINKING_SHOT, where());
                    } finally {
                        if (SHRINKING_SHOT.equals(pendingName)) pendingName = null;
                        noHud = noHand = false;
                        fov = Double.NaN;
                    }
                });
            } else {
                await("shrinking", patient);
                for (int i = 0; i < 4; i++) {
                    Thread.sleep(2500);
                    LOG.info("[shots] duo: big sees {}", seen(them));
                }
                lookAt(them);
                stage("big sees small shrinking", () -> shot(SHRINKING_SHOT));
            }
            await("small", patient);
            stage("big sees the speck", () -> {
                Thread.sleep(2000);
                // Small is far away in the small world now: what Big has of them is the speck the server tells of.
                int specks = GiantsClient.count();
                LOG.info("[shots] duo: big sees {} specks; the player themself: {}", specks, seen(them));
                zoom("duo-05-big-sees-small-zoomed", "speck", spot, 12);
                if (specks < 1) throw new IllegalStateException("Big does not see Small as a speck where they shrank");
            });
            if (EXPEDITION) mark("speck-seen");
        }

        // Small digs and builds, by the game's own rules; Big should see what was built, from full size.
        if (small) {
            stage("small digs and builds", () -> {
                String had = call(() -> carrying());
                BlockState dug = digAndBuild(2, 1, "duo-06a-small-dug", "duo-06-small-dug-and-built");
                if (EXPEDITION) {
                    shareTarget("wall", wallCenter);
                    shareTarget("builder", call(() -> mc().player.position().add(0, 0.9, 0)));
                }
                LOG.info("[shots] duo: small dug {} and built 5 of 5; carried {} before, carries {} now", dug.getBlock(), had, call(() -> carrying()));
            });
            mark("dug");
            if (FIELDWORK) {
                await("builds-seen", patient);
                stage("Small pins the banner", () -> pinBanner("duo-06c-small-banner"));
                stage("Small's journal", () -> {
                    select(0);
                    journal("duo-06d-small-journal", true);
                });
                mark("small-journal");
            }
        } else {
            await("dug", patient);
            stage("big sees the builds", () -> {
                Thread.sleep(4000);
                int models = TinyBuilds.count();
                LOG.info("[shots] duo: big has {} block spaces with something Small built", models);
                zoom("duo-06c-big-sees-the-builds", "wall", spot, 6);
                if (models < 1) throw new IllegalStateException("Big was not shown what Small built");
            });
            if (EXPEDITION) stage("Big views Small and the wall through a spyglass", this::spyglass);
            if (FIELDWORK) {
                mark("builds-seen");
                await("small-journal", patient);
            }
            // Big comes down beside Small: a dozen small blocks off from where Small shrank, clear of what they built.
            stage("both small", () -> {
                command(String.format(java.util.Locale.ROOT, "tp @s %.3f %.3f %.3f", spot[0] + 0.09, spot[1], spot[2] + 0.05));
                command("give @s microcosm:shrink_ray");
                Thread.sleep(2000);
                if (FIELDWORK) waitClient("Big's ray", () -> mc().player.getInventory()
                        .contains(stack -> stack.is(MicrocosmNeoForge.SHRINK_RAY.get())));
                int ray = call(() -> {
                    var inv = mc().player.getInventory();
                    for (int i = 0; i < 9; i++) if (inv.getItem(i).getItem() instanceof io.github.pirut.microcosm.ShrinkRayItem) return i;
                    return 0;
                });
                select(ray);
                Thread.sleep(500);
                if (FIELDWORK) stage("Big's journal", () -> journal("duo-06e-big-journal", false));
                shrink(patient);
                Thread.sleep(5000);
                LOG.info("[shots] duo: big is in the small world too {}; {}", where(), stuck());
                LOG.info("[shots] duo: big sees {}", seen(them));
                lookAt(them);
                Thread.sleep(500);
                shot("duo-07-both-small");
                camera(CameraType.THIRD_PERSON_BACK);
                Thread.sleep(800);
                shot("duo-08-both-small-behind");
                camera(CameraType.FIRST_PERSON);
                // Walk towards Small for a moment: two players on the same ground of real blocks.
                run(() -> {
                    mc().options.keyUp.setDown(true);
                    mc().options.keyJump.setDown(true);
                });
                Thread.sleep(2000);
                run(() -> {
                    mc().options.keyUp.setDown(false);
                    mc().options.keyJump.setDown(false);
                });
                Thread.sleep(1000);
                LOG.info("[shots] duo: big walked {}; {}", where(), stuck());
                LOG.info("[shots] duo: big sees {}", seen(them));
                double apart = call(() -> {
                    var o = other(them);
                    return o == null ? -1.0 : (double) o.distanceTo(mc().player);
                });
                if (apart < 0 || apart > 48) throw new IllegalStateException("Big, small too, does not have Small near them: " + apart);
            });
            mark("both");
        }
        if (small) {
            await("both", patient);
            if (FIELDWORK) stage("Small received no journal from Big", () -> run(ShotsMod::checkPrivateJournal));
            stage("small sees big small", () -> {
                LOG.info("[shots] duo: small sees {}", seen(them));
                lookAt(them);
                Thread.sleep(500);
                shot("duo-09-small-sees-big-small");
                if (call(() -> other(them)) == null) throw new IllegalStateException("Small does not see Big, who shrank beside them");
            });
        }
        if (EXPEDITION) {
            stage("shared sail in Survival", () -> FlightCourse.duo(this, small));
        }
        if (small) {
            // And back: Small grows where the small world they are in belongs.
            stage("small grows back", () -> {
                select(0);
                double[] from = normal();
                grow(patient);
                Thread.sleep(2500);
                double[] now = normal();
                LOG.info("[shots] duo: small grew back {}, {} blocks from where they were small", where(), Math.hypot(now[0] - from[0], now[2] - from[2]));
                run(() -> lookNow(mc().player.getYRot(), 60));
                shot("duo-10-small-grown-back");
                if (Math.hypot(now[0] - from[0], now[2] - from[2]) > 1.6 || Math.abs(now[1] - from[1]) > 2.5)
                    throw new IllegalStateException("Small grew back somewhere else: " + java.util.Arrays.toString(now) + " from " + java.util.Arrays.toString(from));
            });
            mark("small-done");
        } else {
            await("small-done", patient);
        }
        command("say duo done");
        Thread.sleep(2000);
    }

    static void waitClient(String what, BooleanSupplier ready) throws Exception {
        waitFor(what, 120_000, () -> mc().submit(ready::getAsBoolean).orTimeout(120, TimeUnit.SECONDS).join());
    }

    private static void checkPrivateJournal() {
        if (mc().screen instanceof JournalScreen) {
            mc().screen.onClose();
            throw new IllegalStateException("received another player's journal");
        }
    }

    private static void crouchWithRay() throws Exception {
        var ray = MicrocosmNeoForge.SHRINK_RAY.get();
        waitClient("equipped ray off cooldown", () -> mc().player.getMainHandItem().is(ray)
                && !mc().player.getCooldowns().isOnCooldown(ray));
        int tick = call(() -> {
            mc().options.keyShift.setDown(true);
            return mc().player.tickCount;
        });
        // Let the client send its crouch packet ahead of use, even at a low frame rate.
        waitClient("crouch", () -> mc().player.isSecondaryUseActive() && mc().player.tickCount >= tick + 3);
    }

    private void pinBanner(String name) throws Exception {
        BlockPos pos = bannerSite;
        if (pos == null) throw new IllegalStateException("missing plank wall for the banner");
        command("setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " minecraft:blue_banner");
        waitClient("blue banner", () -> mc().level.getBlockState(pos).is(Blocks.BLUE_BANNER));
        pin(pos, DyeColor.BLUE);
        shot(name);
    }

    static void pin(BlockPos pos, DyeColor color) throws Exception {
        select(0);
        try {
            crouchWithRay();
            lookAt(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            waitClient("marker in crosshair", () -> aimed() != null && pos.equals(aimed().getBlockPos()));
            run(() -> {
                var hit = aimed();
                if (hit == null || !pos.equals(hit.getBlockPos())
                        || !mc().gameMode.useItemOn(mc().player, InteractionHand.MAIN_HAND, hit).consumesAction())
                    throw new IllegalStateException("ray missed marker at " + pos);
            });
            waitClient("server-synced " + color + " marker", () -> {
                var pin = Waymark.read(mc().player.getMainHandItem());
                return pin != null && pin.color() == color;
            });
        } finally {
            run(() -> mc().options.keyShift.setDown(false));
        }
        run(() -> {
            var p = mc().player;
            var pin = Waymark.read(p.getMainHandItem());
            if (pin == null) throw new IllegalStateException("lost the synced marker");
            var offset = pin.offset(mc().level.dimension(), p.position(), Slots.CLIENT);
            if (!in() || p.getCooldowns().isOnCooldown(p.getMainHandItem().getItem()) || pin.color() != color
                    || offset == null || offset.add(p.position()).distanceToSqr(pos.getCenter()) > 1.0e-8)
                throw new IllegalStateException("incorrect marker " + pin + " at " + pos);
        });
    }

    long journal(String name, boolean small) throws Exception {
        run(ShotsMod::checkPrivateJournal);
        float[] aim = call(() -> new float[]{mc().player.getYRot(), mc().player.getXRot()});
        long mask;
        try {
            crouchWithRay();
            int tick = call(() -> {
                var p = mc().player;
                // A tree above Small may block a straight-up pick.
                for (int i = 0; i <= 8; i++) {
                    lookNow(aim[0] + 45 * i, i == 0 ? -90 : -45);
                    if (p.pick(p.blockInteractionRange(), 1, false).getType() == HitResult.Type.MISS) return p.tickCount;
                }
                throw new IllegalStateException("no clear view of the sky for " + name);
            });
            waitClient("look packet before use", () -> mc().player.tickCount >= tick + 2);
            run(() -> {
                var p = mc().player;
                if (mc().screen != null || in() != small || p.pick(p.blockInteractionRange(), 1, false).getType() != HitResult.Type.MISS)
                    throw new IllegalStateException("expected a clear view of the sky for " + name);
                mc().gameMode.useItem(p, InteractionHand.MAIN_HAND);
            });
            waitClient("journal screen", () -> mc().screen instanceof JournalScreen);
            mask = call(() -> {
                var journal = (JournalScreen) mc().screen;
                LOG.info("[shots] {} mask {}, selected {}", name, journal.seen(), journal.selected());
                return journal.seen();
            });
            shot(name);
            if (EXPEDITION) {
                run(() -> toggleGear(true));
                shot(name + "-gear");
                run(() -> toggleGear(false));
            }
            if ((mask != 0) != small) throw new IllegalStateException("unexpected survey for " + name + ": " + mask);
        } finally {
            run(() -> {
                mc().options.keyShift.setDown(false);
                if (mc().screen instanceof JournalScreen journal) journal.onClose();
                lookNow(aim[0], aim[1]);
            });
            waitClient("journal closed and crouch released", () -> mc().screen == null && !mc().player.isSecondaryUseActive());
        }
        if (call(() -> in() != small || mc().player.getCooldowns().isOnCooldown(MicrocosmNeoForge.SHRINK_RAY.get())))
            throw new IllegalStateException("journal changed size or started a cooldown");
        return mask;
    }

    private static void toggleGear(boolean open) {
        var journal = (JournalScreen) mc().screen;
        journal.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_G, 0, 0);
        if (journal.gearOpen() != open) throw new IllegalStateException("G did not toggle Gear to " + open);
    }

    /** On the integrated server we can also compare the outgoing payload with what the client received. */
    private void firstJournal() throws Exception {
        var sent = new CompletableFuture<JournalPayload>();
        var send = FieldJournal.sender;
        server((level, player) -> FieldJournal.sender = (recipient, payload) -> {
            send.accept(recipient, payload);
            if (recipient == player) sent.complete(payload);
        });
        try {
            long mask = journal("01a-journal", false);
            JournalPayload snapshot = sent.get(10, TimeUnit.SECONDS);
            if (snapshot.seen() != mask || snapshot.current() != -1)
                throw new IllegalStateException("unexpected first journal snapshot " + snapshot);
        } finally {
            server((level, p) -> FieldJournal.sender = send);
        }
        server((level, p) -> {
            if (Shrinking.onTrip(p) || Shrinking.inside(p) || p.getCooldowns().isOnCooldown(MicrocosmNeoForge.SHRINK_RAY.get()))
                throw new IllegalStateException("journal started a trip or cooldown");
        });
    }

    private void script() throws Exception {
        // 1. A new world. The mod should have made it a Cubic one without being asked.
        run(() -> CreateWorldScreen.openFresh(mc(), mc().screen));
        waitFor("create world screen", 60_000, () -> mc().screen instanceof CreateWorldScreen);
        run(() -> {
            CreateWorldScreen s = (CreateWorldScreen) mc().screen;
            WorldCreationUiState ui = s.getUiState();
            ui.setName("Microcosm");
            ui.setSeed("microcosm");
            ui.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            ui.setAllowCommands(true);
            LOG.info("[shots] world type {}", ui.getWorldType().preset() == null ? "(none)" : ui.getWorldType().preset().unwrapKey());
        });
        stage("create world screen", () -> {
            Thread.sleep(500);
            shot("01-create-world");
        });
        run(() -> {
            if (!press(mc().screen, "selectWorld.create")) throw new IllegalStateException("no Create button");
        });
        waitFor("world", 900_000, () -> {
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
        Thread.sleep(10_000);
        LOG.info("[shots] in the world {}", where());

        // 2. Noon, clear sky, and the patch of blocks under the player.
        server((level, p) -> {
            level.setDayTime(6000);
            level.setWeatherParameters(100000, 0, false, false);
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DAYLIGHT).set(false, level.getServer());
            level.getGameRules().getRule(net.minecraft.world.level.GameRules.RULE_DOMOBSPAWNING).set(false, level.getServer());
            // On this seed the lake lies behind the spinning diamond here. Random spawn can put sand behind it.
            BlockPos feet = EXPEDITION && film == null ? new BlockPos(-2, 70, -1) : p.blockPosition();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dx = -REACH; dx <= REACH; dx++) {
                for (int dz = -REACH; dz <= REACH; dz++) {
                    for (int dy = 0; dy <= 12; dy++) level.setBlock(pos.set(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz), Blocks.AIR.defaultBlockState(), 3);
                    level.setBlock(pos.set(feet.getX() + dx, feet.getY() - 2, feet.getZ() + dz), Blocks.STONE.defaultBlockState(), 3);
                    level.setBlock(pos.set(feet.getX() + dx, feet.getY() - 1, feet.getZ() + dz), PATCH[dz + REACH][dx + REACH].defaultBlockState(), 3);
                }
            }
            // Plants on the grass round the middle block: they are giants from below.
            Block[] plants = {Blocks.SHORT_GRASS, Blocks.POPPY, Blocks.DANDELION, Blocks.FERN, Blocks.OXEYE_DAISY, Blocks.RED_MUSHROOM, Blocks.OAK_SAPLING, Blocks.CORNFLOWER};
            int[][] spots = {{1, 0}, {0, -1}, {1, -1}, {1, 1}, {0, -2}, {2, -1}, {1, -2}, {2, 0}};
            for (int i = 0; i < spots.length; i++) {
                BlockPos spot = feet.offset(spots[i][0], 0, spots[i][1]);
                if (level.getBlockState(spot.below()).isSolidRender(level, spot.below())) level.setBlock(spot, plants[i].defaultBlockState(), 3);
                LOG.info("[shots] planted {} on {}: {}", plants[i], level.getBlockState(spot.below()).getBlock(), level.getBlockState(spot).getBlock());
            }
            p.getInventory().clearContent();
            p.getInventory().setItem(0, new ItemStack(MicrocosmNeoForge.SHRINK_RAY.get()));
            p.getInventory().selected = 0;
            p.getAbilities().flying = false;
            p.onUpdateAbilities();
            p.teleportTo(level, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, -45, 20);
            start = feet;
            LOG.info("[shots] patch laid round {}", feet);
        });
        Thread.sleep(3000);
        run(() -> {
            mc().player.getInventory().selected = 0;
            mc().getToasts().clear();
        });
        if (film != null) {
            if ("teaser".equals(System.getenv("MICROCOSM_FILM"))) teaser();
            else film();
            return;
        }
        if (FIELDWORK) stage("journal", this::firstJournal);
        stage("before", () -> {
            LOG.info("[shots] blocks with a tiny world in sight: {}", io.github.pirut.microcosm.client.MiniWorlds.count());
            look(-45, 55);
            shot("02a-tiny-worlds-on-the-blocks");
            look(-45, 20);
            shot("02-holding-the-ray");
            camera(CameraType.THIRD_PERSON_BACK);
            Thread.sleep(500);
            shot("03-before-shrinking");
        });

        // 3. Shrink. It is seen where the player stands, down to 1/128; then they are handed, unseen, into the small
        // world itself, among its real blocks and their own size again.
        stage("shrink", () -> {
            BlockPos start = this.start;
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            waitFor("shrinking to start", 20_000, () -> scale() < 0.9);
            waitFor("half size", 20_000, () -> scale() < 0.5 || in());
            shot("04-shrinking");
            waitFor("a fifth", 20_000, () -> scale() < 0.2 || in());
            shot("05-shrinking-smaller");
            waitFor("nearly small", 30_000, () -> scale() < 0.02 || in());
            shot("05b-nearly-small");
            waitFor("the hand-off into the small world", 120_000, ShotsMod::arrived);
            LOG.info("[shots] handed off {}", where());
            Thread.sleep(600);
            shot("06-arriving");
            Thread.sleep(3000);
            shot("07-arrived");
            double[] now = normal();
            if (Math.hypot(now[0] - (start.getX() + 0.5), now[2] - (start.getZ() + 0.5)) > 0.5 || Math.abs(now[1] - start.getY()) > 1.5)
                throw new IllegalStateException("the small world the player is in is not that of where they shrank: " + java.util.Arrays.toString(now) + ", shrank at " + start);
        });

        // 4. Look around the small world: from the ground, then from above.
        stage("on the ground", () -> {
            camera(CameraType.FIRST_PERSON);
            Thread.sleep(8000);
            float[] yaws = {-45, 45, 135, -135};
            for (int i = 0; i < yaws.length; i++) {
                look(yaws[i], 0);
                shot("08-ground-" + (i + 1));
            }
            look(-45, -50);
            shot("09-looking-up");
        });
        // 4b. Dig and build, in survival, as in any world: the blocks here are the game's own.
        stage("dig and build", () -> {
            server((level, p) -> {
                p.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
                p.getInventory().setItem(2, new ItemStack(net.minecraft.world.item.Items.OAK_PLANKS, 16));
                p.getInventory().setItem(3, new ItemStack(net.minecraft.world.item.Items.IRON_SHOVEL));
            });
            Thread.sleep(1000);
            try {
                BlockState dug = digAndBuild(3, 2, "13-dug", "14-built");
                LOG.info("[shots] dug {} and built 5 of 5 planks in survival; carrying {}", dug.getBlock(), call(() -> carrying()));
                if (FIELDWORK) stage("pin banner", () -> pinBanner("14a-banner"));
            } finally {
                // Whatever came of it, the tour goes on in creative: the stages after this one fly.
                server((level, p) -> p.setGameMode(net.minecraft.world.level.GameType.CREATIVE));
                select(0);
            }
        });
        stage("from above", () -> {
            home = call(() -> new double[]{mc().player.getX(), mc().player.getY(), mc().player.getZ()});
            server((level, p) -> {
                p.getAbilities().mayfly = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(level, p.getX(), p.getY() + 50, p.getZ(), -45, 25);
            });
            Thread.sleep(12_000);
            float[] yaws = {-45, 45, 135, -135};
            for (int i = 0; i < yaws.length; i++) {
                look(yaws[i], 25);
                shot("10-above-" + (i + 1));
            }
            server((level, p) -> p.teleportTo(level, p.getX(), p.getY() + 250, p.getZ(), -45, 40));
            Thread.sleep(25_000);
            for (int i = 0; i < yaws.length; i++) {
                look(yaws[i], 40);
                shot("11-high-" + (i + 1));
            }
            look(-45, 89);
            shot("12-straight-down");
        });

        // 5. The other blocks of the patch, each its own country.
        stage("other blocks", () -> {
            visit("20-taiga", 2, -2, -90);
            visit("21-mushrooms", 3, -1, -90);
            visit("22-ice", 1, -3, 0);
            visit("23-crimson", -2, -1, 90);
            visit("24-warped", -2, 0, 90);
            visit("25-nether", -3, -1, 90);
            visit("26-souls", -3, 0, 90);
            visit("27-end", -2, 3, 135);
            visit("28-desert", 0, 2, 0);
            visit("29-badlands", 1, 2, -45);
            visit("30-log", 3, -2, -90);
            visit("31-mud", 2, 1, -90);
            visit("32-sculk", -2, 2, 90);
            visit("33-wool-and-planks", 3, 3, -45);
        });

        // 7. Grow back: handed out of the small world, a speck where its ground belongs, then up to full size there.
        stage("grow", () -> {
            double[] ground = this.home;
            server((level, p) -> {
                p.getInventory().selected = 0;
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                if (ground != null) p.teleportTo(level, ground[0], ground[1], ground[2], -45, 10);
            });
            run(() -> mc().player.getInventory().selected = 0);
            Thread.sleep(8000);
            double[] from = normal();
            run(() -> mc().gameMode.useItem(mc().player, InteractionHand.MAIN_HAND));
            waitFor("the hand-off back", 60_000, () -> !in());
            LOG.info("[shots] handed back {}", where());
            waitFor("growing", 120_000, () -> !in() && scale() > 0.05);
            shot("15-growing");
            waitFor("full size in the normal world", 120_000, ShotsMod::back);
            Thread.sleep(2000);
            shot("16-back-to-normal");
            double[] now = normal();
            LOG.info("[shots] grew back {} blocks from where the small world they stood in belongs", Math.hypot(now[0] - from[0], now[2] - from[2]));
            if (Math.hypot(now[0] - from[0], now[2] - from[2]) > 1.6 || Math.abs(now[1] - from[1]) > 2.5)
                throw new IllegalStateException("grew back somewhere else: " + java.util.Arrays.toString(now) + " from " + java.util.Arrays.toString(from));
        });
        // 8. Change the normal world next to where the small world was already made, and go back down: it has followed.
        stage("the small world follows", () -> {
            BlockPos start = this.start;
            server((level, p) -> {
                p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                p.getInventory().selected = 0;
                level.setBlock(start.offset(-1, 0, 0), Blocks.BROWN_MUSHROOM.defaultBlockState(), 18);
                level.setBlock(start.offset(0, 0, 1), Blocks.PUMPKIN.defaultBlockState(), 18);
                level.setBlock(start.offset(-1, -1, -1), Blocks.AIR.defaultBlockState(), 18);
                level.setBlock(start.offset(-1, 0, 1), Blocks.OAK_STAIRS.defaultBlockState(), 18);
                // Company in the normal world: they are giants from below.
                CowWalk.meadow(level, start);
                var villager = net.minecraft.world.entity.EntityType.VILLAGER.create(level);
                villager.moveTo(start.getX() + 3.5, start.getY(), start.getZ() + 0.5, 90, 0);
                villager.setNoAi(true);
                villager.yHeadRot = villager.yBodyRot = 90;
                level.addFreshEntity(villager);
                var sheep = net.minecraft.world.entity.EntityType.SHEEP.create(level);
                sheep.moveTo(start.getX() + 2.5, start.getY(), start.getZ() - 1.5, 45, 0);
                sheep.setNoAi(true);
                level.addFreshEntity(sheep);
                var diamond = new net.minecraft.world.entity.item.ItemEntity(level, start.getX() + 3.5, start.getY(), start.getZ() + 1.5,
                        new ItemStack(net.minecraft.world.item.Items.DIAMOND), 0, 0, 0);
                level.addFreshEntity(diamond);
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, 70, 30);
            });
            run(() -> mc().player.getInventory().selected = 0);
            camera(CameraType.FIRST_PERSON);
            Thread.sleep(3000);
            shot("40-changed-the-normal-world");
            shrink(120_000);
            Thread.sleep(8000);
            // The pumpkin put down beside the player's block is a wall of pumpkin 64 blocks off now: its inside, a way in from this face.
            BlockState[] there = new BlockState[2];
            server((level, p) -> {
                var generator = Microcosm.generator(level);
                Slots.Slot slot = generator == null ? null : generator.slots().atReal(p.getBlockX(), p.getBlockZ());
                if (slot == null) throw new IllegalStateException("the server has no slot for where the player is");
                BlockPos pumpkin = start.offset(0, 0, 1), pit = start.offset(-1, -1, -1);
                there[0] = level.getBlockState(new BlockPos(slot.realX((pumpkin.getX() << 7) + 64), slot.realY((pumpkin.getY() << 7) + 64), slot.realZ((pumpkin.getZ() << 7) + 20)));
                there[1] = level.getBlockState(new BlockPos(slot.realX((pit.getX() << 7) + 110), slot.realY((pit.getY() << 7) + 110), slot.realZ((pit.getZ() << 7) + 110)));
            });
            LOG.info("[shots] in the small world after the changes: inside the new pumpkin {}, in the new pit {}", there[0], there[1]);
            look(90, -10);
            shot("41-new-giant-mushroom");
            look(0, -15);
            shot("42-new-pumpkin");
            look(135, 10);
            shot("43-new-pit");
            look(45, -10);
            shot("44-new-stairs");
            int giants = GiantsClient.count();
            LOG.info("[shots] giants in sight: {}", giants);
            look(-135, -20);
            shot("48-giant-sheep");
            double[] before = new double[3];
            server((level, p) -> {
                before[0] = p.getX();
                before[1] = p.getY();
                before[2] = p.getZ();
            });
            stage("a cow walks over the meadow", () -> {
                CowWalk walk = new CowWalk(start);
                try {
                    Vec3 chest = walk.prepare();
                    run(() -> {
                        checkView(chest);
                        checkView(chest.add(0, 0, -0.4 * MicroSpace.SCALE));
                        checkView(chest.add(0, 0, 0.4 * MicroSpace.SCALE));
                    });
                    portrait("46-giant-cow", 55);
                    walk.approach();
                    run(() -> lookNow(-90, -27));
                    queueShot("54-the-cow-comes").get(120, TimeUnit.SECONDS);
                    LOG.info("[shots] saved 54-the-cow-comes {}", where());
                    walk.checkLanding();
                    run(() -> lookNow(-90, -48));
                    shot("55-after-the-cow");
                    walk.checkDamage();
                } finally {
                    server(walk::restore);
                }
            });
            stood = before;
            Vec3 vantage = new Vec3(before[0], before[1] + 150, before[2]);
            server((level, p) -> {
                p.getAbilities().mayfly = true;
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(level, vantage.x, vantage.y, vantage.z, -86, 7);
            });
            // Ground contact can cancel flight before the first teleport reaches the client.
            waitClient("airborne above the meadow", () -> mc().player.getAbilities().mayfly && mc().player.getY() > vantage.y - 50);
            // The client can still report ground contact on the arrival tick and cancel flight.
            int arrived = call(() -> mc().player.tickCount);
            waitClient("clear of the ground", () -> mc().player.tickCount - arrived >= 4 && !mc().player.onGround());
            run(() -> {
                mc().player.getAbilities().flying = true;
                mc().player.onUpdateAbilities();
            });
            // Restore the exact viewpoint after any fall. Moving 40 blocks closer misses the distant water overlap.
            server((level, p) -> {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                p.teleportTo(level, vantage.x, vantage.y, vantage.z, -86, 7);
            });
            BooleanSupplier hovering = () -> mc().player.getAbilities().flying
                    && mc().player.position().distanceToSqr(vantage) < 0.001;
            waitClient("hovering for the distant diamond", hovering);
            Thread.sleep(15_000);
            stage("distant water behind the giants", () -> {
                if (!call(hovering::getAsBoolean)) throw new IllegalStateException("drifted from " + vantage);
                portrait(DIAMOND_SHOT, 46);
            });
            server((level, p) -> p.teleportTo(level, before[0] + 40, before[1] + 150, before[2], 90, 45));
            Thread.sleep(15_000);
            LOG.info("[shots] from above {}", where());
            shot("45-changes-from-above");
            look(-90, 10);
            shot("49-giants-from-above");
            if (there[0].isAir()) throw new IllegalStateException("the small world did not follow: there is no pumpkin where one was put down in the normal world");
            if (giants < 1) throw new IllegalStateException("no giants are seen from the small world");
        });
        // 9. Build a tower while small, grow back, and look down at it from full size.
        stage("builds show at full size", () -> {
            BlockPos start = this.start;
            double[] stood = this.stood;
            if (stood == null) throw new IllegalStateException("the stage before this one did not get as far as the small world");
            server((level, p) -> {
                p.getAbilities().flying = false;
                p.onUpdateAbilities();
                p.teleportTo(level, stood[0], stood[1], stood[2], -45, 0);
            });
            Thread.sleep(6000);
            Vec3[] towerCenter = new Vec3[1];
            server((level, p) -> {
                BlockPos feet = p.blockPosition();
                tower(level, feet);
                var slot = Microcosm.generator(level).slots().atReal(feet.getX(), feet.getZ());
                // Walls span [12, 34) in X and Z. Foundation to spire spans [-6, 70) in Y.
                towerCenter[0] = new Vec3(slot.toNormalX(feet.getX() + 23), slot.toNormalY(feet.getY() + 32),
                        slot.toNormalZ(feet.getZ() + 23));
                LOG.info("[shots] built a tower by {}, the small world of {}", feet, java.util.Arrays.toString(normal(level, p)));
            });
            Thread.sleep(4000);
            look(-45, -25);
            shot("50-tower-built-while-small");
            grow(180_000);
            server((level, p) -> p.teleportTo(level, start.getX() + 0.5, start.getY(), start.getZ() + 0.5, -45, 78));
            Thread.sleep(5000);
            int models = TinyBuilds.count();
            LOG.info("[shots] tiny builds in sight: {}", models);
            shot("51-the-tower-at-full-size");
            run(() -> mc().options.fov().set(30));
            Thread.sleep(1000);
            shot("52-the-tower-up-close");
            server((level, p) -> {
                p.getAbilities().flying = true;
                p.onUpdateAbilities();
                // Look across the water from the west, clear of the solid edges of the pit.
                p.teleportTo(level, start.getX() - 0.55, start.getY() - 0.86, start.getZ(), -60, 16);
            });
            Thread.sleep(1500);
            Vec3 center = towerCenter[0];
            lookAt(center.x, call(() -> TinySurface.displayY(center.x, center.y, center.z)), center.z);
            portrait("53-the-tower-from-beside", 32);
            run(() -> mc().options.fov().set(70));
            if (models < 1) throw new IllegalStateException("what was built while small is not shown at full size");
        });
        if (EXPEDITION) stage("garden expedition", () -> GardenTour.play(this, start));
        LOG.info("[shots] finished with {} failed stages", failures);
    }
}
