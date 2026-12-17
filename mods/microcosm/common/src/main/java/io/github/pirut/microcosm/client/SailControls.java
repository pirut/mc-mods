package io.github.pirut.microcosm.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.SailItem;
import io.github.pirut.microcosm.mixin.client.SailAdvancementsAccess;
import java.util.Arrays;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientAdvancements;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** One gesture per continuous Use press, local to this connection. */
public final class SailControls {
    /** Implemented by the connection's game mode. Consult before vanilla sends Use or animates the hand. */
    public interface Input {
        boolean microcosm$allowUse(InteractionHand hand);
    }

    private boolean spent, retryGlide, wasOpen;
    private ItemStack held;

    public boolean press(boolean down, boolean clearDescent, ItemStack stack) {
        // One launch per press. A retry must use the same sail, in clear air, on the way down.
        if (down && spent && !(retryGlide && clearDescent && held == stack)) return false;
        spent = down;
        held = down ? stack : null;
        retryGlide = down && !clearDescent;
        wasOpen = false;
        return true;
    }

    /** A server use flag can arrive after a quick tap, even when a screen has suspended normal key handling. */
    public boolean release(boolean down, boolean usingSail, boolean grounded, ItemStack current) {
        if (!down || held != current) held = null;
        // A landing or a brush with a vine folds the sail. Keep the retry until the path is clear.
        if (held == null) retryGlide = false;
        else if (grounded || wasOpen && !usingSail) retryGlide = true;
        else if (usingSail) retryGlide = false;
        wasOpen = usingSail && held != null;
        spent = down && (spent || usingSail);
        return !down && usingSail;
    }

    private InteractionHand hand;
    private int waiting;
    private boolean launched;

    public void prepareWake(InteractionHand hand) {
        this.hand = hand;
        launched = false;
        waiting = Extras.DUST_MOTES.on() ? 20 : 0;
    }

    public void tickWake(LocalPlayer player) {
        if (waiting == 0) return;
        if (player == null || !player.isAlive() || !(player.getItemInHand(hand).getItem() instanceof SailItem sail)) {
            waiting = 0;
            return;
        }
        waiting--;
        // 1.21.1 applies lerpMotion before travel. The synced use flag can follow the impulse.
        if (!launched) {
            if (!sail.highLaunch(player.getDeltaMovement().y)) return;
            launched = true;
            waiting = 5;
        }
        if (player.getDeltaMovement().y <= 0 || player.getUseItem() != player.getItemInHand(hand)) return;
        var mc = Minecraft.getInstance();
        // The last stamp may be in the next advancement update when Use immediately follows a discovery.
        if (segments(mc.options.particles().get()) == 0 || !complete(player.connection.getAdvancements())) return;
        waiting = 0;
        mc.particleEngine.add(new Ribbon(player, -1));
        mc.particleEngine.add(new Ribbon(player, 1));
        ribbonsAdded += 2;
    }

    private static boolean complete(ClientAdvancements advancements) {
        var progress = ((SailAdvancementsAccess) advancements).microcosm$progress();
        for (int i = 0; i < 8; i++) {
            var holder = advancements.get(Microcosm.id("journal/" + i));
            var chapter = holder == null ? null : progress.get(holder);
            if (chapter == null || !chapter.isDone()) return false;
        }
        return true;
    }

    // Cumulative counts let the flight smoke distinguish this pair from ambient dust.
    private static int ribbonsAdded, ribbonsDrawn;
    public static int ribbonsAdded() { return ribbonsAdded; }
    public static int ribbonsDrawn() { return ribbonsDrawn; }

    private static final int[] COLOURS = {0xff5875, 0xffaa43, 0xffee64, 0x48f2aa, 0x28cfff, 0x766aff, 0xf674ff};

    static int segments(ParticleStatus particles) {
        return switch (particles) {
            case ALL -> 6;
            case DECREASED -> 3;
            case MINIMAL -> 0;
        };
    }

    // Follow the tips of the rotated outer panels in petal_sail_pilot, even when looking straight up.
    static Vec3 tip(Vec3 feet, float bodyYaw, int side) {
        return tip(feet, bodyYaw, side, false);
    }

    static Vec3 tip(Vec3 feet, float bodyYaw, int side, boolean crouching) {
        // Crouching lowers the renderer 2 px and the shoulders another 3.2 px at 15/16 scale.
        double height = 1.65 - (crouching ? 5.0 / 16 : 0);
        double yaw = Math.toRadians(bodyYaw);
        return feet.add(side * 1.77 * Math.cos(yaw) - 0.18 * Math.sin(yaw), height,
                side * 1.77 * Math.sin(yaw) + 0.18 * Math.cos(yaw));
    }

    /** One short-lived particle per wing. Vanilla owns the queue, depth testing and blending. */
    private static final class Ribbon extends Particle {
        private final LocalPlayer player;
        private final int side;
        private final Trail trail;

        Ribbon(LocalPlayer player, int side) {
            super(player.clientLevel, player.getX(), player.getY(), player.getZ());
            this.player = player;
            this.side = side;
            lifetime = 21;
            // A single white texel leaves the gradient to the vertices.
            var white = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS)
                    .apply(ResourceLocation.withDefaultNamespace("block/snow"));
            trail = new Trail(tip(player.position(), player.yBodyRot, side, player.isCrouching()),
                    white.getU(0.5F), white.getV(0.5F));
        }

        @Override public ParticleRenderType getRenderType() { return ParticleRenderType.TERRAIN_SHEET; }

        @Override public void tick() {
            if (++age >= lifetime || !player.isAlive() || player.onGround() || player != Minecraft.getInstance().player
                    || !(player.getUseItem().getItem() instanceof SailItem)) {
                remove();
                return;
            }
            Vec3 head = tip(player.position(), player.yBodyRot, side, player.isCrouching());
            // ParticleEngine enqueues new particles after its tick. Fill in that first step before interpolating.
            if (age == 1) trail.advance(tip(player.getPosition(0), player.yBodyRotO, side, player.isCrouching()));
            trail.advance(head);
            setPos(head.x, head.y, head.z);
        }

        @Override public void render(VertexConsumer buffer, Camera camera, float partial) {
            int count = segments(Minecraft.getInstance().options.particles().get());
            if (age == 0 || camera.getPosition().distanceToSqr(player.position()) > 32 * 32) return;
            Vec3 eye = camera.getPosition();
            double yaw = Math.toRadians(player.yBodyRot);
            Vec3 outward = new Vec3(side * Math.cos(yaw), 0, side * Math.sin(yaw));
            float fade = Math.min(1, (lifetime - age - partial) / 6);
            if (trail.draw(buffer, eye, outward, count, partial, fade)) ribbonsDrawn++;
        }
    }

    static final class Trail {
        private final float u, v;
        private Vec3[] path = new Vec3[COLOURS.length], previous = new Vec3[COLOURS.length];

        Trail(Vec3 tip, float u, float v) {
            this.u = u;
            this.v = v;
            Arrays.fill(path, tip);
        }

        // Shorten long steps during the initial vertical burst. Keep at most 2.16 blocks of history.
        void advance(Vec3 tip) {
            Vec3[] swap = previous;
            previous = path;
            path = swap;
            path[0] = tip;
            for (int i = 1; i < path.length; i++) {
                Vec3 back = previous[i - 1].subtract(path[i - 1]);
                path[i] = back.lengthSqr() > 0.36 * 0.36
                        ? path[i - 1].add(back.normalize().scale(0.36)) : previous[i - 1];
            }
        }

        boolean draw(VertexConsumer buffer, Vec3 eye, Vec3 outward, int count, float partial, float fade) {
            if (count == 0) return false;
            Vec3 start = previous[0].lerp(path[0], partial).subtract(eye);
            Vec3 width = null;
            int stride = (path.length - 1) / count;
            for (int i = stride; i < path.length; i += stride) {
                double t = (double) i / (path.length - 1);
                Vec3 end = previous[i].lerp(path[i], partial).subtract(eye)
                        .add(outward.scale(0.62 * t * t)).add(0, -0.32 * t * t, 0);
                // Trim any segment that curls back into the camera during a sharp turn.
                if (start.lengthSqr() < 1 || end.lengthSqr() < 1) return width != null;
                // A camera-facing strip stays visible on a vertical climb. Share edges across colour stops.
                Vec3 across = start.cross(end).normalize();
                if (width == null) width = across.scale(0.067);
                Vec3 next = across.scale(0.067 * (1 - 0.88 * t * t));
                vertex(buffer, start.subtract(width), i - stride, fade);
                vertex(buffer, start.add(width), i - stride, fade);
                vertex(buffer, end.add(next), i, fade);
                vertex(buffer, end.subtract(next), i, fade);
                width = next;
                start = end;
            }
            return true;
        }

        private void vertex(VertexConsumer buffer, Vec3 p, int i, float fade) {
            int alpha = (int) (fade * (228 - 4 * i * i));
            buffer.addVertex((float) p.x, (float) p.y, (float) p.z).setUv(u, v)
                    .setColor(alpha << 24 | COLOURS[i]).setLight(LightTexture.FULL_BRIGHT);
        }
    }
}
