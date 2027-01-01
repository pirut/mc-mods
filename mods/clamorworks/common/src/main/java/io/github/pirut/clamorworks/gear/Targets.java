package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.skarn.GeodeBlockEntity;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Lands;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.AbstractGolem;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.npc.AbstractVillager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Who may be hit, and who is there to be hit. Every shot asks the level once for a box, never once per creature. */
public final class Targets {
    /** Skarn and other monsters, and whatever is after a player right now: what blasts, flames and turrets go for. */
    public static boolean foe(Entity e) {
        return e instanceof LivingEntity l && l.isAlive() && !tuned(e) && (e instanceof Enemy || e instanceof Mob m && m.getTarget() instanceof Player);
    }

    /** One of ours: woken by a player at a tuning stand. */
    private static boolean tuned(Entity e) {
        return e instanceof SkarnEntity s && s.tuned();
    }

    private static boolean teamed(Player p) {
        return p instanceof ServerPlayer s && Teams.team(s) != Teams.EVERYONE;
    }

    /** What a bolt may hit: anything living but friends, and other players only where that is allowed. */
    static boolean fair(@Nullable Entity shooter, Entity e) {
        if (!(e instanceof LivingEntity l) || !l.isAlive() || e.isSpectator() || e == shooter || e instanceof ArmorStand || tuned(e)) return false;
        if (shooter != null && e.isPassengerOfSameVehicle(shooter)) return false;
        // Between players only as the server has it, and never where there are teams: not at one's own, nor at anybody else's
        if (e instanceof Player p) return shooter instanceof Player s && s.canHarmPlayer(p) && !teamed(s) && !teamed(p);
        return !(e instanceof AbstractVillager || e instanceof AbstractGolem || e instanceof TamableAnimal t && t.isTame()
                || e instanceof AbstractHorse h && h.isTamed() || e instanceof OwnableEntity o && o.getOwnerUUID() != null);
    }

    static List<LivingEntity> foes(ServerLevel level, AABB box) {
        return level.getEntitiesOfClass(LivingEntity.class, box, Targets::foe);
    }

    /** Foes whose box comes within {@code radius} of a point. */
    static List<LivingEntity> foes(ServerLevel level, Vec3 at, double radius) {
        List<LivingEntity> out = foes(level, AABB.ofSize(at, radius * 2, radius * 2, radius * 2));
        out.removeIf(e -> gap(at, e.getBoundingBox()) > radius);
        return out;
    }

    /** The nearest foe in reach that passes, or null. Looks through walls unless {@code sees} says otherwise. */
    @Nullable
    static LivingEntity nearest(ServerLevel level, Vec3 at, double radius, Predicate<LivingEntity> sees) {
        List<LivingEntity> near = foes(level, at, radius);
        near.sort(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(at)));
        int looks = 10;
        for (LivingEntity e : near) {
            if (looks-- <= 0) break;
            if (sees.test(e)) return e;
        }
        return null;
    }

    /** Foes in a cone, nearest first, at most {@code most}; walls stop it. */
    static List<LivingEntity> cone(ServerLevel level, Vec3 from, Vec3 dir, double range, double half, int most) {
        double cos = Math.cos(Math.toRadians(half));
        Vec3 mid = from.add(dir.scale(range / 2));
        List<LivingEntity> out = foes(level, AABB.ofSize(mid, range, range, range).minmax(new AABB(from, from).inflate(1)));
        out.removeIf(e -> {
            Vec3 way = middle(e).subtract(from);
            double d = way.length();
            if (d > range + e.getBbWidth() / 2) return true;
            // Right at the nozzle the cone is as wide as its target
            return d > 1.5 && way.dot(dir) / d < cos - 0.35 * e.getBbWidth() / d;
        });
        out.sort(java.util.Comparator.comparingDouble(e -> e.distanceToSqr(from)));
        List<LivingEntity> hit = new ArrayList<>();
        for (LivingEntity e : out) {
            if (hit.size() >= most) break;
            if (clear(level, from, middle(e))) hit.add(e);
        }
        return hit;
    }

    static Vec3 middle(Entity e) {
        return e.position().add(0, e.getBbHeight() * 0.55, 0);
    }

    static boolean clear(Level level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty())).getType() == HitResult.Type.MISS;
    }

    /** Distance from a point to a box; 0 inside. */
    static double gap(Vec3 p, AABB b) {
        double x = Math.max(0, Math.max(b.minX - p.x, p.x - b.maxX)), y = Math.max(0, Math.max(b.minY - p.y, p.y - b.maxY)),
                z = Math.max(0, Math.max(b.minZ - p.z, p.z - b.maxZ));
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** The first block along a line of sight. Only looks at land that is loaded: a far look must never load or make chunks. */
    public static BlockHitResult sight(Level level, Vec3 from, Vec3 dir, double range) {
        double far = 0;
        while (far < range && level.isLoaded(BlockPos.containing(from.add(dir.scale(Math.min(range, far + 8)))))) far += 8;
        Vec3 to = from.add(dir.scale(Math.min(range, far)));
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
    }

    // ------------------------------------------------------------------ nests

    /** The nest a block belongs to, or null. */
    @Nullable
    static GeodeBlockEntity nest(ServerLevel level, BlockPos pos) {
        return level.getBlockEntity(BigBlock.resolve(level, pos)) instanceof GeodeBlockEntity g ? g : null;
    }

    /**
     * The Skarn that a place has to do with: all there are in its level, but where a Nether lies under the same land only those of the land it is in.
     * What goes by x and z alone would take those far below for its neighbours.
     */
    static void skarn(ServerLevel level, BlockPos pos, Consumer<SkarnWorld> what) {
        if (Lands.stacked(level)) what.accept(SkarnWorld.at(level, pos));
        else SkarnWorld.each(level, what);
    }

    /** Known nests within {@code radius} of a point whose chunk is loaded. */
    static List<BlockPos> nests(ServerLevel level, Vec3 at, double radius) {
        List<BlockPos> out = new ArrayList<>();
        SkarnWorld.each(level, skarn -> skarn.forEachGeode((pos, fill) -> {
            if (gap(at, BigBlock.box(pos, 1, 2)) <= radius && level.isLoaded(pos)) out.add(pos);
        }));
        return out;
    }

    private Targets() {}
}
