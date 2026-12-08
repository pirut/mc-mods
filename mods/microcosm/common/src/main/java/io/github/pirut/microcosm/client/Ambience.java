package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.MicroSpace;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What being small feels like, beyond what is seen: everything of the normal world that walks is a giant. Each step a
 * cow, a zombie or a full-size player takes near a small player lands as a thud that is heard and felt in the ground,
 * harder the heavier the giant and the nearer the foot. Client only, and only for a small player.
 */
public final class Ambience {
    private Ambience() {}

    /** How far away, in blocks, a giant's step is still felt. */
    private static final double FELT = 9;
    /** How hard the ground is shaking, 0 to 1; it dies away in about a second. */
    private static float shake, oldShake;
    private static int ticks, thuds;

    /** A giant being listened to: where it was a tick ago, how far it has walked since its last footfall, whether it stood. */
    private static final class Walker {
        double x, y, z, stride;
        boolean stood;
    }

    private static final Int2ObjectOpenHashMap<Walker> WALKERS = new Int2ObjectOpenHashMap<>();

    /** Run once a client tick. */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        oldShake = shake;
        shake *= 0.84F;
        if (shake < 0.002F) shake = 0;
        ticks++;
        if (player == null || mc.level == null || player.getScale() > 0.2F) {
            shake = oldShake = 0;
            if (!WALKERS.isEmpty()) WALKERS.clear();
            return;
        }
        if (mc.isPaused()) return;
        IntOpenHashSet near = new IntOpenHashSet();
        try {
            for (Entity entity : mc.level.getEntities(player, new AABB(player.position(), player.position()).inflate(FELT))) {
                if (!(entity instanceof LivingEntity giant) || giant.getScale() <= 0.2F || !giant.isAlive()) continue;
                near.add(entity.getId());
                Walker walker = WALKERS.get(entity.getId());
                boolean stands = entity.onGround();
                if (walker == null) {
                    WALKERS.put(entity.getId(), walker = new Walker());
                    walker.stood = stands;
                } else {
                    double dx = entity.getX() - walker.x, dz = entity.getZ() - walker.z;
                    // How much giant comes down with each foot: a chicken patters, a golem pounds.
                    float weight = (float) Math.clamp(entity.getBbWidth() * entity.getBbHeight(), 0.25, 2.5);
                    if (stands) walker.stride += Math.sqrt(dx * dx + dz * dz);
                    if (stands && !walker.stood && walker.y - entity.getY() > 0.05) {
                        // It came down from a jump or a fall.
                        thud(player, entity, weight * 1.6F);
                        walker.stride = 0;
                    } else if (walker.stride >= Math.max(0.55, entity.getBbWidth() * 0.9)) {
                        thud(player, entity, weight);
                        walker.stride = 0;
                    }
                    walker.stood = stands;
                }
                walker.x = entity.getX();
                walker.y = entity.getY();
                walker.z = entity.getZ();
            }
        } catch (RuntimeException failure) {
            // Listened for again next tick.
        }
        if (WALKERS.size() > near.size()) WALKERS.keySet().removeIf(id -> !near.contains(id));
    }

    /** A giant set a foot down. */
    private static void thud(LocalPlayer player, Entity giant, float weight) {
        Minecraft mc = Minecraft.getInstance();
        double far = Math.sqrt(giant.distanceToSqr(player));
        if (far >= FELT || !io.github.pirut.microcosm.Extras.GIANT_STEPS.on()) return;
        float near = (float) (1 - far / FELT);
        mc.level.playLocalSound(giant.getX(), giant.getY(), giant.getZ(), SoundEvents.RAVAGER_STEP, SoundSource.NEUTRAL,
                Math.min(2.0F, (0.35F + near * 1.4F) * Math.min(weight, 1.5F)), weight > 1.5F ? 0.5F : weight > 0.6F ? 0.62F : 0.9F, false);
        shake = Math.max(shake, Math.min(1.0F, near * near * weight));
        thuds++;
    }

    /** Something hit the player or the ground under them: the view shakes at least this hard. */
    static void jolt(float hard) { shake = Math.max(shake, Math.min(1.0F, hard)); }

    /** How many giants' steps have been felt, and how hard the ground shakes now: for tests. */
    public static float[] felt() { return new float[] {thuds, shake}; }

    /** How far the camera is off its place this frame, in blocks. */
    public static Vec3 sway(float partialTick) {
        float now = oldShake + (shake - oldShake) * partialTick;
        if (now <= 0) return Vec3.ZERO;
        double time = ticks + partialTick, small = 1.0 / MicroSpace.SCALE;
        return new Vec3(Math.sin(time * 2.9) * 0.22 * now * small, Math.sin(time * 3.7) * 0.6 * now * small, Math.cos(time * 2.3) * 0.22 * now * small);
    }
}
