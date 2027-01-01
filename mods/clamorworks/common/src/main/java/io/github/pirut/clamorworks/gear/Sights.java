package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import java.util.Arrays;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Whom a turret shoots at, standing or on a train. Server thread only. */
public final class Sights {
    /** Whoever asks within so many blocks and ticks of somebody else gets the same list: turrets and wagons stand side by side. */
    private static final double SHARED = 6;
    private static final int KEEPS = 2;

    private static final SkarnEntity[] LIST = new SkarnEntity[1200];
    private static int listed;
    @Nullable
    private static ServerLevel listLevel;
    private static long listTick;
    private static double listX, listZ, listReach;

    private static final SkarnEntity[] FIRST = new SkarnEntity[4];
    private static final double[] FIRST_D = new double[FIRST.length];

    /** Those awake around a point, and some a little farther out: {@link #LIST}, the first so many of it. */
    private static int near(ServerLevel level, Vec3 from, double range) {
        long now = level.getGameTime();
        double x = from.x - listX, z = from.z - listZ;
        // Skarn hardly go a block in that time
        if (level == listLevel && now >= listTick && now - listTick <= KEEPS && Math.sqrt(x * x + z * z) + range + 1 <= listReach) return listed;
        int was = listed;
        listLevel = level;
        listTick = now;
        listX = from.x;
        listZ = from.z;
        listReach = range + SHARED;
        listed = SkarnWorld.near(level, listX, listZ, listReach, LIST);
        if (was > listed) Arrays.fill(LIST, listed, was, null);
        return listed;
    }

    /** How many Skarn are on the march in a level, of every kind. */
    public static int marching(ServerLevel level) {
        int[] n = {0};
        SkarnWorld.each(level, skarn -> n[0] += skarn.swarm().marching());
        return n[0];
    }

    /** The world is gone. */
    static void clear() {
        Arrays.fill(LIST, null);
        listed = 0;
        listLevel = null;
    }

    /**
     * The nearest awake Skarn in sight, since those are at the wall, but not one that others have already promised enough to kill. Guards asleep round a
     * nest are left to sleep.
     *
     * @param ahead  how far {@code from} will have moved by the time it shoots: zero for what stands
     * @param having whom it is on now: that one will do, unless it is much farther off than the best
     * @param free   further says whether it can shoot at a point; null: always
     */
    @Nullable
    public static SkarnEntity pick(ServerLevel level, Vec3 from, double range, Vec3 ahead, @Nullable SkarnEntity having, @Nullable Predicate<Vec3> free) {
        long now = level.getGameTime();
        Vec3 then = from.add(ahead);
        int n = near(level, from, range), found = 0;
        for (int i = 0; i < n; i++) {
            SkarnEntity e = LIST[i];
            if (!e.isAlive() || e != having && e.spoken(now) <= 0) continue;
            double d = e.distanceToSqr(then);
            if (d > range * range || e.distanceToSqr(from) > range * range) continue;
            // The few nearest, in order: looking along a line is the dear part
            int at = found < FIRST.length ? found++ : FIRST.length;
            for (; at > 0 && FIRST_D[at - 1] > d; at--) {
                if (at == FIRST.length) continue;
                FIRST[at] = FIRST[at - 1];
                FIRST_D[at] = FIRST_D[at - 1];
            }
            if (at == FIRST.length) continue;
            FIRST[at] = e;
            FIRST_D[at] = d;
        }
        SkarnEntity best = null;
        for (int i = 0; i < found; i++) {
            if (best == null && sees(level, from, range, FIRST[i], free)) best = FIRST[i];
            FIRST[i] = null;
        }
        // Not from one to the other and back
        boolean stay = best != null && having != null && best != having && having.spoken(now) > 0 && having.distanceToSqr(then) < 2 * best.distanceToSqr(then)
                && sees(level, from, range, having, free);
        return stay ? having : best;
    }

    /** Whether it is there, near enough, and nothing is between. */
    public static boolean sees(ServerLevel level, Vec3 from, double range, SkarnEntity e, @Nullable Predicate<Vec3> free) {
        if (!e.isAlive() || e.level() != level || e.distanceToSqr(from) > range * range) return false;
        // The middle, or for tall ones the top
        Vec3 middle = e.position().add(0, e.getBbHeight() * 0.55, 0);
        if ((free == null || free.test(middle)) && clear(level, from, middle, null)) return true;
        if (e.getBbHeight() <= 1) return false;
        Vec3 top = e.position().add(0, e.getBbHeight() * 0.9, 0);
        return (free == null || free.test(top)) && clear(level, from, top, null);
    }

    /** Nothing solid between. {@code end}: a geode whose own blocks don't count. */
    public static boolean clear(ServerLevel level, Vec3 from, Vec3 to, @Nullable BlockPos end) {
        Vec3 way = to.subtract(from);
        double far = way.length();
        if (far < 1.2) return true;
        // From outside the turret's own upper block
        Vec3 start = from.add(way.scale(0.9 / far));
        for (int walls = 0; walls < 4; walls++) {
            BlockHitResult hit = level.clip(new ClipContext(start, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (hit.getType() == HitResult.Type.MISS || end != null && BigBlock.resolve(level, hit.getBlockPos()).equals(end)) return true;
            // Fences and walls stop feet half a block above what there is to see of them: bolts go over
            double over = hit.getBlockPos().getY() + 1, beyond = hit.getLocation().distanceTo(from) + 1.1;
            if (hit.getLocation().y < over || beyond >= far) return false;
            start = from.add(way.scale(beyond / far));
            if (start.y < over) return false;
        }
        return false;
    }

    private Sights() {}
}
