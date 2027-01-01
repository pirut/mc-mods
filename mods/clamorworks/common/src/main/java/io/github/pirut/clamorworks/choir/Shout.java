package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.choir.Howl;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnShot;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** A Howler's look round and its shout. Only monsters are in it at all: people, animals, tame things, golems and blocks never feel it. Server thread only. */
final class Shout {
    private static final SkarnEntity[] NEAR = new SkarnEntity[1200];
    private static final double[] ANGLES = new double[NEAR.length], FAR = new double[NEAR.length];

    /** What a Howler hears in front of it. {@code aim} degrees as {@link #angle} has them, NaN for nobody. */
    record Crowd(double aim, double pitch, int bodies, int shards, double nearest) {
        static final Crowd NOBODY = new Crowd(Double.NaN, 0, 0, 0, Double.MAX_VALUE);

        boolean any() {
            return bodies + shards > 0;
        }
    }

    /** Somebody who is being thrown. */
    private record Thrown(SkarnEntity who, double x, double z) {}

    /** Flat direction of a vector in degrees: 0 is east, as {@code atan2} has it. */
    private static double angle(double x, double z) {
        return Math.toDegrees(Math.atan2(z, x));
    }

    /** Whom it may hurt. */
    static boolean foe(Entity e) {
        return e instanceof SkarnEntity s ? s.isAlive() && !s.tuned() && !s.isAsleep()
                : e instanceof LivingEntity l && l.isAlive() && e instanceof Enemy && !(e instanceof OwnableEntity o && o.getOwnerUUID() != null);
    }

    static Howl.Body body(LivingEntity e) {
        if (!(e instanceof SkarnEntity s)) return e.getBbWidth() > 1.2 ? Howl.Body.HEAVY : Howl.Body.THROWER;
        return switch (s.kind()) {
            case CHIPPER -> Howl.Body.SMALL;
            case RAM -> Howl.Body.HEAVY;
            case LOBBER -> Howl.Body.THROWER;
            case MONOLITH -> Howl.Body.HUGE;
            case SPIRE -> Howl.Body.ROOTED;
            default -> Howl.Body.GIANT;
        };
    }

    /** Looks for the thickest of them. The Skarn come from the swarm's own list; other monsters are only hit, not waited for. */
    static Crowd listen(ServerLevel level, Vec3 from, double range) {
        int n = SkarnWorld.near(level, from.x, from.z, range + 1, NEAR), found = 0;
        for (int i = 0; i < n; i++) {
            SkarnEntity e = NEAR[i];
            if (!foe(e) || Math.abs(e.getY(0.5) - from.y) > 12) continue;
            NEAR[found] = e;
            double dx = e.getX() - from.x, dz = e.getZ() - from.z;
            ANGLES[found] = angle(dx, dz);
            FAR[found++] = Math.max(0, Math.hypot(dx, dz) - e.getBbWidth() * 0.5);
        }
        double aim = Howl.aim(ANGLES, FAR, found), nearest = Double.MAX_VALUE, rise = 0, flat = 0;
        int bodies = 0;
        for (int i = 0; i < found; i++) {
            SkarnEntity e = NEAR[i];
            if (FAR[i] > range || Howl.apart(ANGLES[i], aim) > Howl.HALF) continue;
            bodies++;
            nearest = Math.min(nearest, FAR[i]);
            rise += e.getY(0.4) - from.y;
            flat += FAR[i] + 0.5;
        }
        for (int i = 0; i < n; i++) NEAR[i] = null;
        int shards = 0;
        List<Entity> flying = shards(level, from, range);
        if (bodies == 0) {
            // Nobody in reach, but what they throw is
            if (flying.size() < 3) return Crowd.NOBODY;
            for (int i = 0; i < Math.min(flying.size(), FAR.length); i++) {
                ANGLES[i] = angle(flying.get(i).getX() - from.x, flying.get(i).getZ() - from.z);
                FAR[i] = Math.hypot(flying.get(i).getX() - from.x, flying.get(i).getZ() - from.z);
            }
            aim = Howl.aim(ANGLES, FAR, Math.min(flying.size(), FAR.length));
        }
        for (Entity s : flying) {
            double dx = s.getX() - from.x, dz = s.getZ() - from.z;
            if (Howl.apart(angle(dx, dz), aim) > Howl.HALF) continue;
            shards++;
            if (bodies > 0) continue;
            rise += s.getY() - from.y;
            flat += Math.hypot(dx, dz) + 0.5;
        }
        if (bodies + shards == 0) return Crowd.NOBODY;
        return new Crowd(aim, Mth.clamp(Math.toDegrees(Math.atan2(rise, flat)), -30, 35), bodies, shards, nearest);
    }

    private static List<Entity> shards(ServerLevel level, Vec3 from, double range) {
        return level.getEntities((Entity) null, AABB.ofSize(from, range * 2, range * 1.4, range * 2), e -> e instanceof SkarnShot || e instanceof FallingPipe);
    }

    private final List<Thrown> thrown = new ArrayList<>();
    private int throwFor;

    /**
     * Shouts.
     *
     * @param way  a unit vector
     * @return how many it hit
     */
    int out(ServerLevel level, Vec3 from, Vec3 way, double range, double bonus) {
        double yaw = angle(way.x, way.z), pitch = Math.toDegrees(Math.asin(Mth.clamp(way.y, -1, 1)));
        Howl.Fan fan = new Howl.Fan();
        for (int i = 0; i < Howl.Fan.ACROSS * Howl.Fan.UP; i++) fan.set(i, clear(level, from, way(yaw + Howl.Fan.aside(i), pitch + Howl.Fan.up(i)), range));

        int hit = 0;
        thrown.clear();
        Vec3 middle = from.add(way.scale(range / 2));
        List<LivingEntity> all = new ArrayList<>();
        int n = SkarnWorld.near(level, middle.x, middle.z, range / 2 + 6, NEAR);
        for (int i = 0; i < n; i++) {
            if (foe(NEAR[i])) all.add(NEAR[i]);
            NEAR[i] = null;
        }
        all.addAll(level.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(middle, range + 2, range + 2, range + 2), e -> !(e instanceof SkarnEntity) && foe(e)));
        for (LivingEntity e : all) {
            double distance = in(fan, from, yaw, pitch, e, range);
            if (distance < 0) continue;
            hit++;
            strike(level, e, way, from, distance, range, bonus);
        }
        for (Entity s : shards(level, from, range)) {
            if (in(fan, from, yaw, pitch, s, range) < 0) continue;
            if (s instanceof FallingPipe p) p.shatter();
            else {
                level.sendParticles(ParticleTypes.CRIT, s.getX(), s.getY(), s.getZ(), 8, 0.2, 0.2, 0.2, 0.2);
                s.discard();
            }
        }
        throwFor = thrown.isEmpty() ? 0 : Howl.THROWN;
        return hit;
    }

    /** How far off something in the cone is, or -1 if the shout misses it. */
    private static double in(Howl.Fan fan, Vec3 from, double yaw, double pitch, Entity e, double range) {
        double dx = e.getX() - from.x, dz = e.getZ() - from.z, flat = Math.hypot(dx, dz), d = Math.max(0, flat - e.getBbWidth() * 0.5);
        if (d > range) return -1;
        // As high as its nearest part: a tall one is hit wherever the cone meets it
        double high = Math.max(0, Math.max(e.getY() - from.y, from.y - e.getY(1)));
        double up = Math.toDegrees(Math.atan2(e.getY() > from.y ? high : -high, Math.max(0.5, flat)));
        if (d < 1.5 && high < 2) return d;
        double aside = Mth.wrapDegrees(angle(dx, dz) - yaw), wide = Math.toDegrees(Math.atan2(e.getBbWidth() * 0.5, Math.max(0.5, flat)));
        if (Math.abs(aside) > Howl.HALF + wide || Math.abs(up - pitch) > 26) return -1;
        return fan.reaches(aside, up - pitch, d) ? d : -1;
    }

    private void strike(ServerLevel level, LivingEntity e, Vec3 way, Vec3 from, double distance, double range, double bonus) {
        Howl.Body body = body(e);
        double force = Howl.force(distance, range);
        e.invulnerableTime = 0;
        e.hurt(level.damageSources().generic(), (float) Howl.damage(body, distance, range, bonus));
        if (!e.isAlive() || body.push <= 0) return;
        double dx = e.getX() - from.x, dz = e.getZ() - from.z, d = Math.hypot(dx, dz);
        if (d < 0.1) {
            dx = way.x;
            dz = way.z;
            d = Math.max(0.01, Math.hypot(dx, dz));
        }
        if (e instanceof SkarnEntity s) {
            s.topple((int) (body.lies * force));
            double pace = Howl.pace(body, force);
            thrown.add(new Thrown(s, dx / d * pace, dz / d * pace));
            return;
        }
        e.setDeltaMovement(e.getDeltaMovement().add(dx / d * force, 0.35, dz / d * force));
        e.hurtMarked = true;
    }

    /** Every tick: whoever was hit flies on for a moment. In small steps, so that walls stop them. */
    void tick() {
        if (throwFor <= 0) return;
        boolean first = throwFor-- == Howl.THROWN;
        for (Iterator<Thrown> i = thrown.iterator(); i.hasNext(); ) {
            Thrown t = i.next();
            if (!t.who.isAlive() || t.who.isRemoved()) {
                i.remove();
                continue;
            }
            // The swarm lets a shove die away by itself, to three fifths in each tick: this makes up for that
            double k = first ? 1 : 0.4;
            t.who.setDeltaMovement(t.x * k, first ? 0.3 : 0, t.z * k);
        }
        if (throwFor == 0) thrown.clear();
    }

    private static Vec3 way(double yaw, double pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new Vec3(Math.cos(y) * Math.cos(p), Math.sin(p), Math.sin(y) * Math.cos(p));
    }

    /** How far it is to the first wall. Starts outside the Howler's own blocks. */
    private static double clear(ServerLevel level, Vec3 from, Vec3 way, double range) {
        BlockHitResult hit = level.clip(new ClipContext(from.add(way.scale(1.1)), from.add(way.scale(range)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
        return hit.getType() == HitResult.Type.MISS ? range : hit.getLocation().distanceTo(from);
    }
}
