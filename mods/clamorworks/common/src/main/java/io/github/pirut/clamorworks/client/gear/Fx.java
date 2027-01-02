package io.github.pirut.clamorworks.client.gear;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.core.gear.Gun;
import io.github.pirut.clamorworks.gear.Flames;
import io.github.pirut.clamorworks.gear.GearContent;
import io.github.pirut.clamorworks.gear.GunPlay;
import io.github.pirut.clamorworks.gear.Targets;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.gear.WagonGun;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** What a shot looks like: streaks, muzzle stars, flame jets, sparks, the long shells high up, and the one big bang. Nothing here changes anything. */
public final class Fx {
    /** Blocks a streak flies in a tick, and its length. */
    private static final double FLIES = 11, STREAK = 3.2;
    private static final int TRACER = 0xFFE9B0, SPARK = 0xBFE8FF, EMBER = 0xFF7A2A;
    private static final int MOST = 400;
    /** Ticks an ember shell goes on smoking and glowing. */
    private static final int SMOULDERS = 150;

    private record Streak(Vec3 from, Vec3 to, double far, int born, float wide) {}

    /** @param ticks each of its two pictures is shown for */
    private record Flash(Vec3 at, int born, int ticks, float size, float angle) {}

    private record Boom(Vec3 at, float radius, int born) {}

    private record Arc(Vec3[] points, int born) {}

    private record LongShell(Vec3 from, Vec3 to, double distance, int born, int ticks) {}

    private record Jet(Gun gun, int mount, float yaw, float pitch, int until) {}

    private static final List<Streak> STREAKS = new ArrayList<>();
    private static final List<Flash> FLASHES = new ArrayList<>();
    private static final List<Boom> BOOMS = new ArrayList<>();
    private static final List<Arc> ARCS = new ArrayList<>();
    private static final List<LongShell> SHELLS = new ArrayList<>();
    private static final Map<Integer, Jet> JETS = new HashMap<>();
    /** When each vehicle last fired its gun. */
    private static final Map<Integer, Integer> FIRED = new HashMap<>();
    private static int clock;
    private static Level level;

    // ------------------------------------------------------------------ from the server

    static void shot(CompoundTag t) {
        Entity e = level == null ? null : level.getEntity(t.getInt("id"));
        int g = t.getByte("gun");
        if (e == null || g < 0 || g >= Gun.values().length) return;
        show(e, Gun.values()[g], t.getByte("m"), Math.max(1, t.getByte("n")), t.getFloat("roll"), t.getFloat("yaw"), t.getFloat("pitch"));
    }

    static void arcs(CompoundTag t) {
        if (level == null) return;
        Vec3 from = new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"));
        int[] off = t.getIntArray("to");
        RandomSource random = level.random;
        for (int i = 0; i + 2 < off.length; i += 3) {
            Vec3 to = from.add(off[i] / 32.0, off[i + 1] / 32.0, off[i + 2] / 32.0);
            int n = Math.max(3, (int) (from.distanceTo(to) * 2.5));
            Vec3[] p = new Vec3[n + 1];
            for (int k = 0; k <= n; k++) {
                Vec3 at = from.add(to.subtract(from).scale(k / (double) n));
                double wild = k == 0 || k == n ? 0 : 0.22;
                p[k] = at.add((random.nextDouble() - 0.5) * 2 * wild, (random.nextDouble() - 0.5) * 2 * wild, (random.nextDouble() - 0.5) * 2 * wild);
            }
            ARCS.add(new Arc(p, clock));
            for (int k = 0; k < 5; k++) level.addParticle(ParticleTypes.ELECTRIC_SPARK, to.x, to.y, to.z, random.nextGaussian() * 0.3, random.nextGaussian() * 0.3, random.nextGaussian() * 0.3);
        }
    }

    static void longShot(CompoundTag t) {
        Vec3 from = new Vec3(t.getDouble("x"), t.getDouble("y"), t.getDouble("z")), to = new Vec3(t.getDouble("tx"), t.getDouble("ty"), t.getDouble("tz"));
        SHELLS.add(new LongShell(from, to, Math.hypot(to.x - from.x, to.z - from.z), clock, Math.max(1, t.getInt("ticks"))));
        star(from, 3.4f, 1);
        Feel.shake(from, 1.1f, 20);
    }

    /** An ember shell has gone off. */
    static void boom(CompoundTag t) {
        if (level == null) return;
        Vec3 at = new Vec3(t.getDouble("x"), t.getDouble("y") + 0.5, t.getDouble("z"));
        float r = t.getFloat("r");
        BOOMS.add(new Boom(at, r, clock));
        star(at.add(0, 1, 0), r * 1.9f, 3);
        Feel.shake(at, 4.5f, 70);
        RandomSource random = level.random;
        for (int i = 0; i < 70; i++) {
            // A ring along the ground, and sparks thrown up out of it
            double a = random.nextDouble() * Math.PI * 2, v = 0.25 + random.nextDouble() * 0.3;
            level.addParticle(i % 3 == 0 ? ParticleTypes.CAMPFIRE_COSY_SMOKE : ParticleTypes.LARGE_SMOKE, true, at.x, at.y, at.z, Math.cos(a) * v, 0.02 + random.nextDouble() * 0.04, Math.sin(a) * v);
            level.addParticle(ParticleTypes.FLAME, true, at.x, at.y, at.z, Math.cos(a) * v * 0.7, 0.1 + random.nextDouble() * 0.4, Math.sin(a) * v * 0.7);
            if (i % 2 == 0) level.addParticle(ParticleTypes.LAVA, true, at.x + Math.cos(a), at.y + 0.3, at.z + Math.sin(a), 0, 0, 0);
        }
        for (int i = 0; i < 5; i++) {
            level.addParticle(ParticleTypes.EXPLOSION, true, at.x + random.nextGaussian() * r * 0.3, at.y + random.nextDouble() * 2, at.z + random.nextGaussian() * r * 0.3, 0, 0, 0);
        }
    }

    /** A muzzle star, or a bigger one. {@code ticks} each of its two pictures stays. */
    static void star(Vec3 at, float size, int ticks) {
        if (level != null) FLASHES.add(new Flash(at, clock, ticks, size, level.random.nextFloat() * 6.2832f));
    }

    // ------------------------------------------------------------------ showing

    /** Where a shot seems to leave the gun. */
    private static Vec3 mouth(Entity e, Gun gun, int mount, float yaw, float pitch) {
        if (e instanceof Vehicle v) return v.muzzle(yaw, pitch, mount == 2);
        return Muzzle.at(e, gun, yaw, pitch);
    }

    /** Shows one shot of anyone's. {@code yaw, pitch}: where it goes. */
    static void show(Entity e, Gun gun, int mount, int pellets, float roll, float yaw, float pitch) {
        if (level == null) return;
        if (gun == Gun.LANCE) {
            JETS.put(e.getId(), new Jet(gun, mount, yaw, pitch, clock + gun.every + 2));
            return;
        }
        Vec3 mouth = mouth(e, gun, mount, yaw, pitch), dir = Vec3.directionFromRotation(pitch, yaw);
        if (mount == 1) FIRED.put(e.getId(), clock);
        if (mount == 0 && Muzzle.onScreen(e)) Muzzle.fired(gun, level.random.nextFloat());
        else star(mouth, mount == 1 ? gun == Gun.REPEATER ? 0.7f : 2.1f : Muzzle.size(gun) * 1.3f, 1);
        if (gun != Gun.REPEATER) {
            for (int i = 0; i < (mount == 1 ? 12 : 4); i++) {
                level.addParticle(ParticleTypes.SMOKE, mouth.x, mouth.y, mouth.z, dir.x * 0.1 + level.random.nextGaussian() * 0.02, dir.y * 0.1 + 0.02, dir.z * 0.1 + level.random.nextGaussian() * 0.02);
            }
        }
        if (gun == Gun.LAUNCHER) return;
        Vec3 eye = mount == 0 ? e.getEyePosition() : mouth, right = GunPlay.right(dir), up = right.cross(dir);
        double spread = gun.spread * (e.isCrouching() ? 0.5 : 1);
        double[] off = new double[2];
        for (int i = 0; i < pellets && STREAKS.size() < MOST; i++) {
            Gun.stray(i, pellets, spread, roll, off);
            Vec3 way = dir.add(right.scale(Math.tan(Math.toRadians(off[0])))).add(up.scale(Math.tan(Math.toRadians(off[1])))).normalize();
            Vec3 to = Targets.sight(level, eye, way, gun.range).getLocation();
            double far = to.distanceTo(mouth);
            if (far > 1) STREAKS.add(new Streak(mouth, to, far, clock, gun == Gun.SCATTER ? 0.022f : 0.032f));
        }
    }

    /** One bolt of the gun on a wagon. */
    static void bolt(WagonGun gun) {
        if (level == null) return;
        Vec3 mouth = gun.mouth(), dir = gun.direction();
        star(mouth, 0.55f, 1);
        double far = gun.firedDistance() - 1;
        if (far > 1 && STREAKS.size() < MOST) STREAKS.add(new Streak(mouth, mouth.add(dir.scale(far)), far, clock, 0.032f));
        Feel.wagonKick(gun);
    }

    /** Seconds since a vehicle's gun last fired. */
    static float firedSeconds(Vehicle v, float partial) {
        Integer at = FIRED.get(v.getId());
        return at == null ? 1e6f : (clock - at + partial) / 20;
    }

    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != level) {
            level = mc.level;
            STREAKS.clear();
            FLASHES.clear();
            BOOMS.clear();
            ARCS.clear();
            SHELLS.clear();
            JETS.clear();
            FIRED.clear();
        }
        if (level == null) return;
        clock++;
        Muzzle.tick();
        STREAKS.removeIf(s -> (clock - s.born) * FLIES > s.far + STREAK);
        FLASHES.removeIf(f -> clock - f.born >= f.ticks * Glow.STAR.length);
        BOOMS.removeIf(b -> clock - b.born > SMOULDERS);
        for (Boom b : BOOMS) {
            // A column that stands for a while, and thins out
            int age = clock - b.born;
            if (age > 90 && age % 3 != 0) continue;
            double x = b.at.x + level.random.nextGaussian() * b.radius * 0.16, z = b.at.z + level.random.nextGaussian() * b.radius * 0.16;
            level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, x, b.at.y, z, 0, 0.07 + level.random.nextDouble() * 0.05, 0);
        }
        ARCS.removeIf(a -> clock - a.born > 4);
        for (LongShell s : SHELLS) {
            // It is heard before it is seen
            if (s.ticks - (clock - s.born) == 24) Sounds.LONG_GUN_FALL.at(level, s.to.x, s.to.y + 8, s.to.z);
            Vec3 at = place(s, 0);
            if (clock - s.born <= s.ticks) level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, at.x, at.y, at.z, 0, 0, 0);
        }
        SHELLS.removeIf(s -> clock - s.born > s.ticks);
        JETS.values().removeIf(j -> clock > j.until);
        for (Map.Entry<Integer, Jet> j : JETS.entrySet()) {
            Entity e = level.getEntity(j.getKey());
            if (e == null) continue;
            Jet jet = j.getValue();
            boolean mine = e == mc.player;
            float yaw = mine ? e.getYRot() : jet.yaw, pitch = mine ? e.getXRot() : jet.pitch;
            Flames.jet(level, mouth(e, jet.gun, jet.mount, yaw, pitch), Vec3.directionFromRotation(pitch, yaw), jet.gun.range + (jet.mount == 2 ? 2 : 0), jet.gun.spread, mine ? 5 : 4);
        }
        if (clock % 1200 == 0) FIRED.values().removeIf(t -> clock - t > 200);
    }

    private static Vec3 place(LongShell s, float partial) {
        double t = Math.min(1, (clock - s.born + partial) / s.ticks);
        return s.from.add(s.to.subtract(s.from).scale(t)).add(0, Blast.rise(s.distance, t), 0);
    }

    /** {@link io.github.pirut.clamorworks.client.WorldDraw.Painter} */
    static void paint(PoseStack ps, MultiBufferSource buf, Camera camera, float partial) {
        if (STREAKS.isEmpty() && FLASHES.isEmpty() && ARCS.isEmpty() && SHELLS.isEmpty() && BOOMS.isEmpty()) return;
        Vec3 cam = camera.getPosition();
        ps.pushPose();
        ps.translate(-cam.x, -cam.y, -cam.z);
        for (Streak s : STREAKS) {
            double head = Math.min(s.far, (clock - s.born + partial + 0.3) * FLIES), tail = Math.max(0, Math.min(s.far, head - STREAK));
            Vec3 dir = s.to.subtract(s.from).scale(1 / s.far);
            // Thicker far off, so it doesn't thin out to nothing
            double wide = s.wide * (1 + cam.distanceTo(s.from.add(dir.scale(head))) * 0.03);
            Glow.bar(ps, buf, s.from.add(dir.scale(tail)), s.from.add(dir.scale(head)), wide, TRACER, 0.85f);
        }
        for (Flash f : FLASHES) {
            int picture = (clock - f.born) / f.ticks;
            if (picture < Glow.STAR.length) Glow.star(ps, buf, camera, f.at, f.size, f.angle, picture, 1);
        }
        for (Boom b : BOOMS) {
            float age = clock - b.born + partial, left = 1 - age / SMOULDERS;
            if (left <= 0) continue;
            // Blinding at first, then an ember that breathes
            float bright = age < 8 ? 1 - age * 0.07f : left * (0.42f + 0.06f * (float) Math.sin(age * 0.35));
            Glow.halo(ps, buf, camera, b.at, b.radius * (0.55 + 0.5 * Math.min(1, age / 4)) * (0.6 + 0.4 * left), EMBER, bright);
        }
        for (Arc a : ARCS) {
            float k = 1 - (clock - a.born + partial) / 5;
            if (k <= 0) continue;
            for (int i = 1; i < a.points.length; i++) Glow.bar(ps, buf, a.points[i - 1], a.points[i], 0.06 * k, SPARK, 0.9f * k);
        }
        if (!SHELLS.isEmpty()) {
            ItemStack shell = new ItemStack(GearContent.LONG_SHELL.get());
            for (LongShell s : SHELLS) {
                Vec3 at = place(s, partial);
                ps.pushPose();
                ps.translate(at.x, at.y, at.z);
                ps.mulPose(camera.rotation());
                ps.scale(2.5f, 2.5f, 2.5f);
                Minecraft.getInstance().getItemRenderer().renderStatic(shell, ItemDisplayContext.GROUND, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ps, buf, level, 0);
                ps.popPose();
            }
        }
        ps.popPose();
    }

    private Fx() {}
}
