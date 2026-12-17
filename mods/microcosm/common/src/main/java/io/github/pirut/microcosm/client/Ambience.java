package io.github.pirut.microcosm.client;

import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.FlyingMob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ambient.AmbientCreature;
import net.minecraft.world.entity.animal.FlyingAnimal;
import net.minecraft.world.entity.animal.WaterAnimal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A giant's feet are tracked in normal blocks, even when the listener stands among real small blocks. */
public final class Ambience {
    private Ambience() {}

    private static final Int2ObjectOpenHashMap<Footfalls> WALKERS = new Int2ObjectOpenHashMap<>();
    private static LocalPlayer listener;
    private static Slots.Slot slot;
    private static float shake, oldShake, strongest, weight;
    private static int ticks, thuds, quiet;
    private static Vec3 source;

    /** Start a tick with a fresh choice of the strongest nearby step. */
    static void tick(Slots.Slot here) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (mc.level == null || player == null || mc.getCameraEntity() != player
                || (!Extras.GIANT_STEPS.on() && !Extras.SMALL_RAIN.on())
                || (Shrinking.inside(player) ? here == null : player.getScale() > 0.2F)) player = null;
        if (listener != player || !Objects.equals(slot, here)) {
            WALKERS.clear();
            shake = oldShake = 0;
            quiet = ticks = 0;
            listener = player;
            slot = here;
        }
        strongest = 0;
        source = null;
        if (listener == null || mc.isPaused()) return;
        oldShake = shake;
        shake *= 0.78F;
        if (shake < 0.002F) shake = 0;
        ticks++;
        if (quiet > 0) quiet--;
        // During the shrink the giants are still ordinary nearby entities, with a real ground flag.
        if (slot == null && Extras.GIANT_STEPS.on()) {
            IntOpenHashSet near = new IntOpenHashSet();
            for (Entity entity : mc.level.getEntities(player, new AABB(player.position(), player.position()).inflate(9))) {
                if (!(entity instanceof LivingEntity giant) || !walks(giant)) continue;
                near.add(entity.getId());
                Footfalls feet = WALKERS.computeIfAbsent(entity.getId(), id -> new Footfalls());
                double dx = entity.getX() - entity.xo, dy = entity.getY() - entity.yo, dz = entity.getZ() - entity.zo;
                if (Footfalls.discontinuity(dx, dy, dz)) {
                    feet.reset();
                    continue;
                }
                double walked = Math.hypot(dx, dz);
                feet.target(entity.getY(), dy, walked, 1);
                if (entity.onGround()) step(giant, feet.advance(walked, 0, giant.getBbWidth()));
            }
            WALKERS.keySet().removeIf(id -> !near.contains(id));
            finish();
        }
    }

    static boolean walks(LivingEntity giant) {
        if (giant.getPose() != Pose.STANDING && giant.getPose() != Pose.CROUCHING) return false;
        if (!giant.isAlive() || giant.getScale() <= 0.2F || giant.isPassenger() || giant.isNoGravity()
                || giant.isFallFlying() || giant.isSwimming() || giant instanceof Player p && p.getAbilities().flying) return false;
        EntityType<?> type = giant.getType();
        return !(giant instanceof FlyingMob || giant instanceof FlyingAnimal || giant instanceof AmbientCreature || giant instanceof WaterAnimal)
                && type != EntityType.VEX && type != EntityType.BLAZE && type != EntityType.WITHER && type != EntityType.ENDER_DRAGON
                && type != EntityType.ARMOR_STAND && type != EntityType.GUARDIAN && type != EntityType.ELDER_GUARDIAN;
    }

    static void step(LivingEntity giant, float impact) {
        if (impact == 0 || listener == null || quiet > 0 || !Extras.GIANT_STEPS.on()) return;
        Vec3 foot = giant.position();
        if (slot != null) foot = new Vec3(slot.toRealX(foot.x), slot.toRealY(foot.y), slot.toRealZ(foot.z));
        double distance = foot.distanceTo(listener.position()) / (slot == null ? 1 : MicroSpace.SCALE);
        float mass = Math.clamp(giant.getBbWidth() * giant.getBbHeight(), 0.25F, 2.5F) * impact;
        float force = Footfalls.strength(distance, mass);
        if (force <= strongest) return;
        strongest = force;
        weight = mass;
        source = foot;
    }

    /** A herd makes one thud at a time. A footfall in the zone can be far beyond vanilla sound range. */
    static void finish() {
        if (source == null) return;
        Vec3 ear = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 delta = source.subtract(ear);
        Vec3 sound = ear.add(delta.scale(Footfalls.projection(delta.length())));
        listener.level().playLocalSound(sound.x, sound.y, sound.z, SoundEvents.RAVAGER_STEP, SoundSource.NEUTRAL,
                0.85F * (float) Math.sqrt(strongest), weight > 1.5F ? 0.54F : weight > 0.6F ? 0.67F : 0.9F, false);
        jolt(strongest);
        quiet = 4;
        thuds++;
        source = null;
    }

    static void jolt(float hard) {
        if (listener != null) shake = Math.max(shake, Math.min(1.0F, hard));
    }

    /** How many giants' steps have been felt, and how hard the ground shakes now: for tests. */
    public static float[] felt() { return new float[] {thuds, shake}; }

    /** A short, damped movement, at most eight hundredths of one small block. */
    public static Vec3 sway(float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (listener == null || listener != mc.getCameraEntity() || (slot != null) != Shrinking.inside(listener)) return Vec3.ZERO;
        double now = (oldShake + (shake - oldShake) * partialTick) * mc.options.screenEffectScale().get();
        if (now <= 0) return Vec3.ZERO;
        double time = ticks + partialTick, unit = slot == null ? 1.0 / MicroSpace.SCALE : 1;
        return new Vec3(Math.sin(time * 1.6) * 0.025, Math.sin(time * 2.1) * 0.07, Math.cos(time * 1.5) * 0.025).scale(now * unit);
    }
}
