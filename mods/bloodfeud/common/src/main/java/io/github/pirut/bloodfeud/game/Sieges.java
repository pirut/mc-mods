package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.SiegeRules;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sieges ({@code sieges=true}, off by default): what a pack sends after a player breaks in when a wall is in its way.
 * Rules:
 * <ul>
 * <li>Only mobs the feud sent out (Brutes, and the members of their outings) that are after a player, within
 * {@value #RANGE} blocks, and have stood still with no way to them for {@value #STUCK_TICKS} ticks. A wall
 * doesn't hide a player from them: with no target of its own, such a mob is after the nearest player in reach.</li>
 * <li>They break the block in their way toward the player, one at a time, with the cracks and sounds of a player
 * digging. The block drops as if mined, so nothing is lost for good.</li>
 * <li>How hard a block they can break grows with their pack ({@link SiegeRules#maxHardness}): a camp gets through wood, glass
 * and stone; a Town through anything short of obsidian. Never a block that holds something (chests, furnaces,
 * beds, signs: any block entity), never bedrock, never a liquid.</li>
 * <li>Never with the {@code mobGriefing} game rule off.</li>
 * <li>A creeper that came with a siege party lights itself at the wall instead of digging.</li>
 * </ul>
 */
final class Sieges {
    /** Ticks between two looks at each mob. */
    static final int PERIOD = 5;
    /** How near its player a mob must be to start on a wall. */
    static final int RANGE = 24;
    /** A mob with no way to its player has to stand still this long first. */
    static final int STUCK_TICKS = 20;

    /** What one mob is breaking, and how far it has got. */
    private static final class Job {
        final ResourceKey<Level> dimension;
        final int entityId;
        BlockPos pos;
        int done, total;
        double lastX, lastY, lastZ;
        int still;
        long seen;

        Job(ResourceKey<Level> dimension, int entityId) {
            this.dimension = dimension;
            this.entityId = entityId;
        }
    }

    private final Map<UUID, Job> jobs = new HashMap<>();

    /** Looks at everything the feud has out. Called every {@link #PERIOD} ticks while sieges are on. */
    void tick(Live live, long gameTime) {
        live.eachSieger((mob, tier) -> {
            if (!(mob.level() instanceof ServerLevel level)) return;
            LivingEntity target = mob.getTarget();
            if (target == null) {
                // The game only goes after what it can see, and forgets a target it hasn't seen for three seconds.
                // A siege knows its player is in there: the nearest one in reach is who it is after.
                Player near = level.getNearestPlayer(mob.getX(), mob.getY(), mob.getZ(), RANGE,
                        e -> e instanceof Player q && q.isAlive() && !q.isCreative() && !q.isSpectator());
                if (near != null) {
                    mob.setTarget(near);
                    target = near;
                }
            }
            if (!(target instanceof Player p) || p.isCreative() || p.isSpectator()) {
                stop(live.server, mob.getUUID());
                return;
            }
            work(level, mob, target, tier, gameTime);
        });
        // A mob that is gone, or that nothing looked at this time, leaves no cracks behind.
        List<UUID> gone = new ArrayList<>();
        for (Map.Entry<UUID, Job> e : jobs.entrySet()) if (e.getValue().seen != gameTime) gone.add(e.getKey());
        for (UUID id : gone) stop(live.server, id);
    }

    /** One look at one mob after {@code target}: it starts on, carries on with, or gives up the block in its way. */
    void work(ServerLevel level, Mob mob, LivingEntity target, int tier, long gameTime) {
        Job job = jobs.get(mob.getUUID());
        if (job == null) {
            job = new Job(level.dimension(), mob.getId());
            job.lastX = mob.getX();
            job.lastY = mob.getY();
            job.lastZ = mob.getZ();
            jobs.put(mob.getUUID(), job);
        }
        job.seen = gameTime;
        double moved = Math.abs(mob.getX() - job.lastX) + Math.abs(mob.getY() - job.lastY) + Math.abs(mob.getZ() - job.lastZ);
        job.still = moved < 0.3 ? job.still + PERIOD : 0;
        job.lastX = mob.getX();
        job.lastY = mob.getY();
        job.lastZ = mob.getZ();

        if (!mob.isAlive() || !target.isAlive() || target.level() != level
                || !level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING)
                || mob.distanceToSqr(target) > RANGE * RANGE || mob.distanceToSqr(target) < 2.5 * 2.5
                || (mob instanceof RangedAttackMob && mob.hasLineOfSight(target))) {
            drop(level, job);
            return;
        }
        if (job.pos != null) {
            BlockState state = level.getBlockState(job.pos);
            boolean near = job.pos.distToCenterSqr(mob.getX(), mob.getY() + 1, mob.getZ()) <= 3.5 * 3.5;
            if (!near || !inTheWay(level, job.pos, state)
                    || !SiegeRules.breakable(state.getDestroySpeed(level, job.pos), state.hasBlockEntity(), !state.getFluidState().isEmpty(), tier)) {
                drop(level, job);
            } else {
                dig(level, mob, job, state);
                return;
            }
        }
        Path path = mob.getNavigation().getPath();
        boolean noWay = path == null || path.isDone() || !path.canReach();
        if (!noWay || job.still < STUCK_TICKS) return;

        BlockPos feet = mob.blockPosition();
        double dx = target.getX() - mob.getX(), dz = target.getZ() - mob.getZ(), dy = target.getY() - mob.getY();
        // The way straight at the target first. Only if something there can't be broken, the way round the corner.
        for (boolean other : new boolean[]{false, true}) {
            int[] s = SiegeRules.step(dx, dz, other);
            if (other && s[0] == 0 && s[1] == 0) return;
            boolean shut = false;
            for (int[] o : SiegeRules.wayThrough(s[0], s[1], dy)) {
                BlockPos pos = feet.offset(o[0], o[1], o[2]);
                BlockState state = level.getBlockState(pos);
                if (!inTheWay(level, pos, state)) continue;
                float hardness = state.getDestroySpeed(level, pos);
                if (!SiegeRules.breakable(hardness, state.hasBlockEntity(), !state.getFluidState().isEmpty(), tier)) {
                    shut = true;
                    break;
                }
                if (mob instanceof Creeper creeper) {
                    creeper.ignite();
                    BloodFeud.LOG.debug("Blood Feud: a siege creeper lit itself at the wall at {}", pos);
                    return;
                }
                job.pos = pos;
                job.done = 0;
                job.total = SiegeRules.ticksToBreak(hardness, tier);
                dig(level, mob, job, state);
                return;
            }
            if (!shut) return; // nothing in the way here: it is kept off by a gap or a drop, not a wall
        }
    }

    private static boolean inTheWay(ServerLevel level, BlockPos pos, BlockState state) {
        return !state.isAir() && !state.getCollisionShape(level, pos).isEmpty();
    }

    private void dig(ServerLevel level, Mob mob, Job job, BlockState state) {
        job.done += PERIOD;
        mob.getNavigation().stop();
        mob.getLookControl().setLookAt(job.pos.getX() + 0.5, job.pos.getY() + 0.5, job.pos.getZ() + 0.5);
        mob.swing(InteractionHand.MAIN_HAND);
        SoundType sound = state.getSoundType();
        level.playSound(null, job.pos, sound.getHitSound(), SoundSource.HOSTILE, (sound.getVolume() + 1) / 4, sound.getPitch() * 0.5f);
        if (job.done < job.total) {
            level.destroyBlockProgress(job.entityId, job.pos, Math.min(9, job.done * 10 / job.total));
            return;
        }
        level.destroyBlockProgress(job.entityId, job.pos, -1);
        level.destroyBlock(job.pos, true, mob);
        job.pos = null;
        job.still = 0; // a second for the way to open before it starts on the next block
    }

    private static void drop(ServerLevel level, Job job) {
        if (job.pos != null) level.destroyBlockProgress(job.entityId, job.pos, -1);
        job.pos = null;
        job.done = 0;
    }

    private void stop(MinecraftServer server, UUID mob) {
        Job job = jobs.remove(mob);
        if (job == null || job.pos == null) return;
        ServerLevel level = server.getLevel(job.dimension);
        if (level != null) level.destroyBlockProgress(job.entityId, job.pos, -1);
    }

    /** Sieges were turned off, or the server is stopping: every half-broken block loses its cracks. */
    void clear(MinecraftServer server) {
        for (Iterator<UUID> it = new ArrayList<>(jobs.keySet()).iterator(); it.hasNext(); ) stop(server, it.next());
    }

    /** Test hook: the block a mob is breaking, or null. */
    BlockPos breaking(UUID mob) {
        Job job = jobs.get(mob);
        return job == null ? null : job.pos;
    }
}
