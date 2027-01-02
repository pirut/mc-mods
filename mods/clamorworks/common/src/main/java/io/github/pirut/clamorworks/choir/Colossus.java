package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.choir.Giant;
import io.github.pirut.clamorworks.core.choir.Hide;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.gear.LongGunBlockEntity;
import io.github.pirut.clamorworks.gear.Vehicle;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import io.github.pirut.clamorworks.skarn.SkarnLoner;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.skarn.Swarm;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Hurtable;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A piece of the Nether's floor that stood up. {@link Giant} decides what it does and when it hurts, {@link Hide} what hurts it; here is where that
 * happens: how it walks, through rock if it must and through lava as if that were a puddle, whom it goes for, and what its blows do. It belongs to a
 * {@link SeamWorld.Seam}, which remembers how it is doing while nobody is near.
 */
public class Colossus extends SkarnLoner {
    private static final EntityDataAccessor<Integer> MOVE = SynchedEntityData.defineId(Colossus.class, EntityDataSerializers.INT),
            PHASE = SynchedEntityData.defineId(Colossus.class, EntityDataSerializers.INT), LOOKS = SynchedEntityData.defineId(Colossus.class, EntityDataSerializers.INT);
    /** Blocks: whom it sees, and whom it finds when they shoot at it from farther away; who sees its bar, how far it sees turrets, and how far from its seam it goes: farther for long guns. */
    private static final double SEES = 72, SEES_FAR = 150, BAR = 96, TURRETS = 40, LEASH = 130, FAR_LEASH = 240;
    /** Ticks without anybody after which it goes back into the ground. */
    private static final int BORED = 600;
    private static final double STEP = 1.05, TALL_STEP = 3.05, HALF = SkarnKind.COLOSSUS.width * 0.5, TALL = SkarnKind.COLOSSUS.height;
    private static final float TURN = 3.2f;

    private final ServerBossEvent bar = new ServerBossEvent(getDisplayName(), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_6);
    final Hide hide = new Hide();
    private final Giant giant = new Giant(random.nextLong());
    private final Giant.Eye eye = new Giant.Eye();
    /** Null for one out of an egg. */
    @Nullable
    SeamWorld.Seam seam;
    /** What each of them did to it, and for how many seconds they were there. */
    final Map<UUID, SeamWorld.Part> parts = new HashMap<>();
    @Nullable
    private LivingEntity foe;
    /** The turret or gun it goes for while nobody else is near. */
    @Nullable
    private BlockPos prey;
    /** Somebody far away shoots at it: until then it looks that far. */
    private long farUntil;
    private long shelledUntil, hurtAt, soughtFar = Long.MIN_VALUE / 2;
    private int bored, guards;
    /** It doesn't get up again where it sinks: nobody is there any more. */
    private boolean leaves;
    /** It has sunk: it may get up somewhere else. Otherwise it stays where it was put. */
    private boolean sank;

    private double fall, nearest = Double.MAX_VALUE;
    private int noNearer;
    private final Set<Entity> swept = new HashSet<>();
    /** Rings in the ground: where each began, since when, and whom it has passed. */
    private final List<Ring> rings = new ArrayList<>();
    private final List<Throw> throwing = new ArrayList<>();

    private record Ring(Vec3 from, long began, Set<Entity> passed) {}

    /** A pipe that is about to leave: to whom, and the how manieth for them. */
    private record Throw(long when, int pipe, int round, @Nullable LivingEntity at, Vec3 otherwise) {}

    // Client
    private int moveSeen;

    public Colossus(EntityType<? extends Colossus> type, Level level) {
        super(type, level);
        xpReward = 0;
    }

    @Override
    public SkarnKind kind() {
        return SkarnKind.COLOSSUS;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(MOVE, 0);
        builder.define(PHASE, 1);
        builder.define(LOOKS, -1);
    }

    /** Makes one, ready to add to the level. He is one of the Cinder Skarn: fire does nothing to him, and light twice as much. */
    @Nullable
    static Colossus make(ServerLevel level, double x, double y, double z) {
        return SkarnEntity.create(level, SkarnKind.COLOSSUS, 3, true, x, y, z, level.random.nextFloat() * 360) instanceof Colossus c ? c : null;
    }

    private static double strength() {
        return AllSettings.COLOSSUS.number();
    }

    /** Begins something, and tells the clients. */
    void begin(Giant.Move move) {
        giant.begin(move);
        began((ServerLevel) level());
    }

    // ------------------------------------------------------------------ every tick

    /** The swarm calls this. */
    @Override
    public void stand(ServerLevel level, Swarm swarm, long now) {
        hide.tick();
        if (now % 20 == 0) second(level, now);
        if (now % 10 == 0) look(level, now);
        see(level, now);
        if (giant.tick(eye, hide.phase())) {
            hide.part(giant.phase());
            if (giant.phase() != entityData.get(PHASE)) entityData.set(PHASE, giant.phase());
            began(level);
            if (isRemoved()) return;
        }
        act(level, now);
        for (int i = rings.size() - 1; i >= 0; i--) if (ring(level, rings.get(i), now)) rings.remove(i);
        for (int i = throwing.size() - 1; i >= 0; i--) if (throwing.get(i).when <= now) cast(level, throwing.remove(i));
        walk(level);
    }

    private void second(ServerLevel level, long now) {
        int n = 0;
        // Who went through a portal is no longer among the players here
        for (ServerPlayer p : List.copyOf(bar.getPlayers())) if (p.level() != level || p.isRemoved()) bar.removePlayer(p);
        for (ServerPlayer p : level.players()) {
            double d = p.distanceToSqr(this);
            boolean fights = p.isAlive() && !p.isSpectator() && d < SEES * SEES;
            if (d < BAR * BAR) bar.addPlayer(p);
            else bar.removePlayer(p);
            if (!fights) continue;
            if (!p.isCreative()) n++;
            parts.computeIfAbsent(p.getUUID(), k -> new SeamWorld.Part()).seconds++;
        }
        hide.against(Math.max(1, n), strength());
        bar.setProgress((float) hide.health());
        if (seam != null) seam.remember(this);
        bored = foe == null && prey == null && now - hurtAt > 200 ? bored + 20 : 0;
        if (bored >= BORED && giant.move() == Giant.Move.WALK && seam != null) {
            leaves = true;
            begin(Giant.Move.SINK);
        }
    }

    /** Whom it is after. People first; with nobody near, whatever shoots at it. */
    private void look(ServerLevel level, long now) {
        ServerPlayer best = null;
        double bestD = Mth.square(now < farUntil ? SEES_FAR : SEES);
        for (ServerPlayer p : people(level)) {
            // Who is as high or as low as itself is nearer to it than the map says
            double dy = (p.getY() - getY()) * 1.5, d = Mth.square(p.getX() - getX()) + dy * dy + Mth.square(p.getZ() - getZ());
            if (p == foe) d *= 0.6;
            if (d >= bestD) continue;
            bestD = d;
            best = p;
        }
        LivingEntity other = best;
        if (bestD > 400) {
            // Tuned ones that stand at its feet are closer than somebody far away
            for (SkarnEntity s : level.getEntitiesOfClass(SkarnEntity.class, getBoundingBox().inflate(14, 4, 14), s -> s.tuned() && s.isAlive())) {
                double d = s.distanceToSqr(this);
                if (d >= bestD) continue;
                bestD = d;
                other = s;
            }
        }
        if (foe != other) {
            foe = other;
            nearest = Double.MAX_VALUE;
            entityData.set(LOOKS, other == null ? -1 : other.getId());
        }
        if (now % 40 == 0) {
            List<BlockEntity> near = Deafened.turrets(level, position(), TURRETS);
            eye.turrets = near.size();
            if (bestD > 40 * 40) prey = nearest(near);
            else prey = null;
        }
        eye.shelled = now < shelledUntil && prey == null && (foe == null || bestD > 48 * 48);
        if (eye.shelled && now - soughtFar > 100) {
            // Something hits it from where it can't see: a long gun, and it finds that by the sound
            soughtFar = now;
            List<BlockEntity> far = Deafened.turrets(level, position(), FAR_LEASH - 40);
            far.removeIf(be -> !(be instanceof LongGunBlockEntity));
            BlockPos gun = nearest(far);
            if (gun != null) prey = gun;
        }
        if (prey != null && !Deafened.turret(level.getBlockEntity(prey))) prey = null;
    }

    @Nullable
    private BlockPos nearest(List<BlockEntity> of) {
        BlockPos best = null;
        for (BlockEntity be : of) if (best == null || be.getBlockPos().distToCenterSqr(position()) < best.distToCenterSqr(position())) best = be.getBlockPos();
        return best;
    }

    /** Where it wants to be: null if it is fine where it is. */
    @Nullable
    private Vec3 goal() {
        if (foe != null && (prey == null || foe.distanceToSqr(this) < 40 * 40)) return foe.position();
        if (prey != null) return Vec3.atBottomCenterOf(prey);
        if (foe != null) return foe.position();
        return seam == null || seam.at == null || flat(Vec3.atBottomCenterOf(seam.at)) < 14 ? null : Vec3.atBottomCenterOf(seam.at);
    }

    private double flat(Vec3 to) {
        return Math.hypot(to.x - getX(), to.z - getZ());
    }

    private void see(ServerLevel level, long now) {
        if (foe != null && (!foe.isAlive() || foe.isRemoved() || foe.level() != level)) foe = null;
        Vec3 to = foe == null && prey == null ? null : goal();
        if (to == null) {
            eye.gap = Double.POSITIVE_INFINITY;
            eye.stuck = eye.high = false;
            nearest = Double.MAX_VALUE;
            return;
        }
        double d = flat(to), rise = to.y - getY();
        eye.gap = Math.max(0, d - HALF);
        eye.aside = aside(to);
        eye.high = rise > 7 || rise < -4;
        // It must get a block nearer every few seconds, or it is stuck
        double whole = Math.hypot(d, rise);
        if (whole < nearest - 1) {
            nearest = whole;
            noNearer = 0;
        } else {
            noNearer++;
            if (whole > nearest + 12) nearest = whole;
        }
        boolean beyond = seam != null && seam.at != null && Math.sqrt(seam.at.distToCenterSqr(position())) > (now < shelledUntil ? FAR_LEASH : LEASH);
        eye.stuck = (eye.gap > Giant.SWEEPS || eye.high) && noNearer > 60 || beyond;
    }

    /** Degrees a place is off the way it looks; to its right is positive. */
    private double aside(Vec3 to) {
        return Mth.wrapDegrees(Mth.atan2(to.z - getZ(), to.x - getX()) * Mth.RAD_TO_DEG - 90 - getYRot());
    }

    private Vec3 ahead() {
        return Vec3.directionFromRotation(0, getYRot());
    }

    /** A place on it: blocks to its right, up, and ahead. */
    private Vec3 on(double right, double up, double ahead) {
        Vec3 f = ahead();
        return new Vec3(getX() - f.z * right + f.x * ahead, getY() + up, getZ() + f.x * right + f.z * ahead);
    }

    // ------------------------------------------------------------------ walking

    private void walk(ServerLevel level) {
        Giant.Move m = giant.move();
        Vec3 to = goal();
        boolean aims = m == Giant.Move.STOMP && giant.at() < 22 || m == Giant.Move.SWEEP && giant.at() < 24 || m == Giant.Move.WALK;
        if (to != null && aims) setYRot(Mth.approachDegrees(getYRot(), (float) (Mth.atan2(to.z - getZ(), to.x - getX()) * Mth.RAD_TO_DEG) - 90, TURN));
        double pace = 0;
        if (m == Giant.Move.WALK && to != null && Math.abs(aside(to)) < 50 && (flat(to) > HALF + 1.5)) pace = giant.pace() * Mth.clamp(strength(), 0.6, 1.3);
        Vec3 f = ahead();
        double x = getX() + f.x * pace, z = getZ() + f.z * pace;
        boolean digs = Terrain.mayBreak(level);
        if (pace > 0 && !clear(level, x, z, digs)) {
            x = getX();
            z = getZ();
        }
        // Two feet and a middle: the second highest floor carries it, so that neither a hole nor a stone makes it hop
        double up = digs ? STEP : TALL_STEP, best = Terrain.PIT, second = Terrain.PIT;
        for (int i = 0; i < 5; i++) {
            double fx = i == 0 ? 0 : i < 3 ? 1.5 : -1.5, fz = i == 0 ? 0 : i % 2 == 0 ? 1.5 : -1.5;
            double y = Terrain.floor(level, Mth.floor(x + fx), Mth.floor(z + fz), getY(), up, 24);
            if (Double.isNaN(y)) return;
            if (y == Terrain.WALL) y = getY() + (digs ? 1 : 0);
            if (y > best) {
                second = best;
                best = y;
            } else if (y > second) {
                second = y;
            }
        }
        double floor = second == Terrain.PIT ? best : second, y = getY();
        if (floor == Terrain.PIT) floor = y - 1;
        if (floor < y - 0.01) {
            fall = Math.min(1.4, fall + 0.08);
            y = Math.max(floor, y - fall);
            if (y <= floor && fall > 0.7) thud(level, 14);
            if (y <= floor) fall = 0;
        } else {
            fall = 0;
            y = Math.min(floor, y + 0.2);
        }
        if (x != getX() || y != getY() || z != getZ()) setPos(x, y, z);
        setOnGround(fall == 0);
        int cycle = (int) (SkarnKind.COLOSSUS.stride / 2 / Math.max(0.01, giant.pace()));
        if (pace > 0 && giant.at() % cycle == 0) {
            Sounds.COLOSSUS_STEP.from(this);
            thud(level, 8);
        }
    }

    /** Makes room where it is about to be. Rock simply goes; what people have built takes blows. False as long as something is in the way. */
    private boolean clear(ServerLevel level, double x, double z, boolean digs) {
        double up = digs ? STEP : TALL_STEP;
        Vec3 f = ahead();
        boolean free = true, hits = giant.at() % 5 == 0;
        int gone = 0, struck = 0;
        int y0 = Mth.floor(getY() + up), y1 = Mth.floor(getY() + TALL);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int bx = Mth.floor(x - HALF); bx <= Mth.floor(x + HALF); bx++) {
            for (int bz = Mth.floor(z - HALF); bz <= Mth.floor(z + HALF); bz++) {
                double dx = bx + 0.5 - getX(), dz = bz + 0.5 - getZ();
                // Only what lies ahead: it has room where it stands
                if (dx * f.x + dz * f.z < 0.5) continue;
                for (int y = y0; y <= y1; y++) {
                    BlockState s = Chunks.state(level, p.set(bx, y, bz));
                    if (s == null) return false;
                    if (Terrain.top(level, p, s) <= 0) continue;
                    if (!digs) return false;
                    if (Terrain.natural(s)) {
                        level.setBlock(p, Blocks.AIR.defaultBlockState(), Terrain.QUIET);
                        if (gone++ % 12 == 0) level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s), bx + 0.5, y + 0.5, bz + 0.5, 8, 0.6, 0.6, 0.6, 0.1);
                        continue;
                    }
                    free = false;
                    if (hits && struck < 16) {
                        struck++;
                        smash(level, p.immutable(), 55);
                    }
                }
            }
        }
        if (gone > 20) level.playSound(null, blockPosition().above(6), Blocks.NETHERRACK.defaultBlockState().getSoundType().getBreakSound(), net.minecraft.sounds.SoundSource.HOSTILE, 2, 0.5f);
        return free;
    }

    /** For its pipes: breaks something somebody has built, or the rock over their head. */
    void crush(ServerLevel level, BlockPos pos, float damage) {
        BlockState s = Chunks.state(level, pos);
        if (s == null || !Terrain.mayBreak(level)) return;
        if (Terrain.natural(s)) level.setBlock(pos, Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
        else smash(level, pos, damage);
    }

    private void thud(ServerLevel level, int n) {
        BlockState ground = level.getBlockState(blockPosition().below());
        if (ground.isAir()) ground = Blocks.BLACKSTONE.defaultBlockState();
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, ground), getX(), getY() + 0.2, getZ(), n * 3, 2, 0.1, 2, 0.15);
    }

    // ------------------------------------------------------------------ what it does

    private void began(ServerLevel level) {
        Giant.Move m = giant.move();
        // The same move twice has to be seen as two
        entityData.set(MOVE, m.ordinal() | (entityData.get(MOVE) >> 8) + 1 << 8);
        swept.clear();
        switch (m) {
            case STOMP -> Sounds.COLOSSUS_STOMP_UP.from(this);
            case SWEEP -> Sounds.COLOSSUS_SWEEP_UP.from(this);
            case RAIN -> Sounds.COLOSSUS_RAIN_UP.from(this);
            case ROAR -> Sounds.COLOSSUS_ROAR_UP.from(this);
            case STAGGER -> {
                Sounds.COLOSSUS_STAGGER.from(this);
                // Each time it goes down it calls more of those who sleep round it
                SkarnWorld.at(level, blockPosition()).rouse(blockPosition(), 30 + 28 * ++guards, foe);
                throwing.clear();
            }
            case SINK -> {
                sank = true;
                Sounds.COLOSSUS_SINK.from(this);
            }
            case GATHER -> {
                if (leaves) {
                    discard();
                    return;
                }
                if (sank) elsewhere(level);
                sank = false;
                Sounds.COLOSSUS_GATHER.from(this);
            }
            case RISE -> Sounds.COLOSSUS_RISE.from(this);
            default -> {}
        }
    }

    private void act(ServerLevel level, long now) {
        int at = giant.at();
        switch (giant.move()) {
            case STOMP -> {
                if (giant.lands()) stomp(level, now);
            }
            case SWEEP -> {
                if (at == Giant.Move.SWEEP.from) Sounds.COLOSSUS_SWEEP.from(this);
                if (giant.lands()) sweep(level);
            }
            case RAIN -> {
                if (giant.lands()) rain(level, now);
            }
            case ROAR -> roar(level, at);
            case STAGGER -> {
                if (giant.kneels() && at % 4 == 0) level.sendParticles(ParticleTypes.LAVA, on(0, 5, HALF).x, getY() + 5, on(0, 5, HALF).z, 3, 0.4, 1.2, 0.4, 0);
            }
            case RISE, GATHER, SINK -> {
                if (at % 3 == 0) thud(level, giant.move() == Giant.Move.RISE ? 16 : 10);
            }
            default -> {}
        }
    }

    /** Whom its blows may hit: people, tuned ones, animals, golems, and vehicles and cars with whoever is in them. Never its own kind. */
    private List<Entity> within(ServerLevel level, double radius, double down, double up) {
        return level.getEntities(this, new AABB(getX() - radius, getY() - down, getZ() - radius, getX() + radius, getY() + up, getZ() + radius), Colossus::fair);
    }

    private static boolean fair(Entity e) {
        return e instanceof SkarnEntity s ? s.tuned() && s.isAlive() : e instanceof LivingEntity l ? l.isAlive() && !e.isSpectator() && !(e instanceof ArmorStand)
                : e instanceof Hurtable h ? h.intact() : e instanceof Vehicle;
    }

    /** One of its blows at somebody. */
    private void blow(ServerLevel level, Entity e, double base, Vec3 push, double lift, boolean burns) {
        float damage = (float) giant.hurts(base, strength());
        if (e instanceof Hurtable h) {
            h.wreck(level, damage * 1.5f, this);
            return;
        }
        if (!e.hurt(damageSources().mobAttack(this), damage)) return;
        if (burns) e.igniteForSeconds(4);
        double hold = e instanceof LivingEntity l ? 1 - l.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE) * 0.7 : 0.5;
        e.setDeltaMovement(e.getDeltaMovement().add(push.x * hold, lift * hold, push.z * hold));
        e.hurtMarked = true;
    }

    /** Hits what somebody has built round a place. */
    private void wreck(ServerLevel level, Vec3 at, double radius, float damage) {
        if (!Terrain.mayBreak(level)) return;
        int left = 24;
        for (int cx = Mth.floor(at.x - radius) >> 4; cx <= Mth.floor(at.x + radius) >> 4; cx++) {
            for (int cz = Mth.floor(at.z - radius) >> 4; cz <= Mth.floor(at.z + radius) >> 4; cz++) {
                for (BlockEntity be : Chunks.things(level, cx, cz, Mth.floor(at.y), 8)) {
                    if (left > 0 && be.getBlockPos().distToCenterSqr(at) <= radius * radius) {
                        smash(level, be.getBlockPos(), damage);
                        left--;
                    }
                }
            }
        }
    }

    private void stomp(ServerLevel level, long now) {
        Vec3 foot = on(1.3, 0, 1.9);
        for (Entity e : within(level, HALF + Giant.FOOT + 1, 3, 5)) {
            double d = Math.hypot(e.getX() - foot.x, e.getZ() - foot.z) - e.getBbWidth() * 0.5;
            if (d <= Giant.FOOT) blow(level, e, Giant.HURT_STOMP, e.position().subtract(foot).multiply(1, 0, 1).normalize().scale(0.9), 0.55, false);
        }
        rings.add(new Ring(foot, now, new HashSet<>()));
        wreck(level, foot, 5, 70);
        Sounds.COLOSSUS_STOMP.at(level, foot.x, foot.y, foot.z);
        thud(level, 40);
    }

    /** One tick of a ring that runs through the ground. Who is in the air while it passes feels nothing. True when it is over. */
    private boolean ring(ServerLevel level, Ring r, long now) {
        int t = (int) (now - r.began);
        double far = Giant.ring(t);
        for (Entity e : within(level, Giant.RING_REACH + 6, 5, 6)) {
            double d = Math.hypot(e.getX() - r.from.x, e.getZ() - r.from.z);
            if (Math.abs(d - far) > Giant.RING_WIDE * 0.5 + 0.3 || !e.onGround() || d < Giant.FOOT || !r.passed.add(e)) continue;
            blow(level, e, Giant.HURT_RING * (1 - 0.5 * far / Giant.RING_REACH), e.position().subtract(r.from).multiply(1, 0, 1).normalize().scale(0.5), 0.45, false);
        }
        if (t % 2 == 0) {
            int n = (int) (far * 3);
            for (int i = 0; i < n; i++) {
                double a = i * Math.PI * 2 / n, x = r.from.x + Math.cos(a) * far, z = r.from.z + Math.sin(a) * far;
                double y = Terrain.floor(level, Mth.floor(x), Mth.floor(z), r.from.y, 3, 4);
                if (Double.isNaN(y) || Double.isInfinite(y)) continue;
                BlockState s = level.getBlockState(BlockPos.containing(x, y - 0.5, z));
                level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, s.isAir() ? Blocks.NETHERRACK.defaultBlockState() : s), x, y + 0.1, z, 3, 0.15, 0.1, 0.15, 0.12);
            }
        }
        return t >= Giant.ringTicks();
    }

    private void sweep(ServerLevel level) {
        int at = giant.at();
        for (Entity e : within(level, Giant.SWEEPS + 4, 3, 6)) {
            double d = Math.hypot(e.getX() - getX(), e.getZ() - getZ());
            if (swept.contains(e) || !Giant.swept(at, d, aside(e.position()), e.getY() - getY())) continue;
            swept.add(e);
            // Along with the arm, from its right to its left, and a little outwards
            Vec3 out = e.position().subtract(position()).multiply(1, 0, 1).normalize(), along = new Vec3(out.z, 0, -out.x);
            blow(level, e, Giant.HURT_SWEEP, along.scale(1.3).add(out.scale(0.5)), 0.4, true);
        }
        double a = Math.toRadians(Giant.fist(at));
        for (double d = Giant.UNDER; d <= Giant.SWEEPS + 2; d += 1.4) {
            Vec3 p = on(Math.sin(a) * d, 1.6, Math.cos(a) * d);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, p.x, p.y, p.z, 2, 0.3, 0.3, 0.3, 0.02);
            if (!Terrain.mayBreak(level)) continue;
            for (int y = 1; y <= 3; y++) {
                BlockPos b = BlockPos.containing(p.x, getY() + y, p.z);
                BlockState s = Chunks.state(level, b);
                if (s != null && Terrain.top(level, b, s) > 0) crush(level, b, 60);
            }
        }
    }

    private void rain(ServerLevel level, long now) {
        List<LivingEntity> at = new ArrayList<>();
        for (ServerPlayer p : people(level)) if (p.distanceToSqr(this) < Giant.RAINS * Giant.RAINS) at.add(p);
        if (at.isEmpty() && foe != null) at.add(foe);
        int n = Giant.pipes(at.size());
        for (int i = 0; i < n; i++) {
            LivingEntity who = at.isEmpty() ? null : at.get(i % at.size());
            throwing.add(new Throw(now + i * (long) Giant.PIPE_AFTER * 7 / n, i % 7, at.isEmpty() ? i : i / at.size(), who, prey == null ? position().add(ahead().scale(12)) : Vec3.atBottomCenterOf(prey)));
        }
    }

    /** One pipe leaves its back. */
    private void cast(ServerLevel level, Throw t) {
        Vec3 to = t.at == null || !t.at.isAlive() ? t.otherwise : t.at.position();
        double[] off = new double[2];
        giant.spot(t.round, off);
        double x = to.x + off[0], z = to.z + off[1], y = Terrain.floor(level, Mth.floor(x), Mth.floor(z), to.y, 2, 24);
        // In the air, on wings or in a ship, one is no safer: it bursts up there
        if (Double.isNaN(y) || Double.isInfinite(y) || to.y - y > 5) y = to.y;
        // Under a roof it comes out of that; under one right over somebody's head it goes through it
        int room = Terrain.room(level, Mth.floor(x), Mth.floor(y + 0.1), Mth.floor(z), Giant.PIPE_HIGH);
        level.addFreshEntity(new FallingPipe(level, this, on((t.pipe - 3) * 0.55, 9.5, 3.9), new Vec3(x, y, z), room < 7 ? Giant.PIPE_HIGH : room));
    }

    void pipeLands(ServerLevel level, Vec3 at, double force) {
        AABB box = AABB.ofSize(at.add(0, 1, 0), Giant.PIPE_WIDE * 2 + 1, 5, Giant.PIPE_WIDE * 2 + 1);
        for (Entity e : level.getEntities(this, box, Colossus::fair)) {
            double d = Math.hypot(e.getX() - at.x, e.getZ() - at.z) - e.getBbWidth() * 0.5;
            if (d > Giant.PIPE_WIDE) continue;
            blow(level, e, Giant.HURT_PIPE * force * (d <= Giant.PIPE_WIDE / 2 ? 1 : 0.5), e.position().subtract(at).multiply(1, 0, 1).normalize().scale(0.4), 0.3, true);
        }
        wreck(level, at, Giant.PIPE_WIDE, 80);
    }

    private void roar(ServerLevel level, int at) {
        // Seven pipes light up, one after the other
        if (at < Giant.Move.ROAR.from && at % 5 == 2 && at / 5 < 7) {
            Vec3 p = on((at / 5 - 3) * 0.55, 12, -1.4);
            level.sendParticles(ParticleTypes.FLAME, p.x, p.y, p.z, 12, 0.15, 0.3, 0.15, 0.03);
        }
        if (at == Giant.Move.ROAR.from) {
            Sounds.COLOSSUS_ROAR.from(this);
            Deafened.roar(level, position(), 48, Giant.DEAF);
            for (Entity e : within(level, 14, 4, 12)) blow(level, e, Giant.HURT_ROAR, e.position().subtract(position()).multiply(1, 0, 1).normalize().scale(1.1), 0.3, false);
        }
        if (giant.lands() && at % 4 == 0) level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, on(0, 0, 4).x, getY() + 7.6, on(0, 0, 4).z, 6, 0.8, 0.4, 0.8, 0.08);
    }

    /** It has come apart. It puts itself together where whoever it is after can be got at. */
    private void elsewhere(ServerLevel level) {
        Vec3 near = foe != null ? foe.position() : prey != null ? Vec3.atBottomCenterOf(prey) : seam != null && seam.at != null ? Vec3.atBottomCenterOf(seam.at) : position();
        if (seam != null && seam.at != null && Math.sqrt(seam.at.distToCenterSqr(near)) > (level.getGameTime() < shelledUntil ? FAR_LEASH : LEASH)) near = Vec3.atBottomCenterOf(seam.at);
        Vec3 to = spot(level, near, 6, 11);
        if (to != null) setPos(to);
        nearest = Double.MAX_VALUE;
        noNearer = 0;
        fall = 0;
    }

    /** Somewhere in a ring round a place where it can stand, the roomier the better; null if all of that is lava, rock or not there. */
    @Nullable
    static Vec3 spot(ServerLevel level, Vec3 near, double from, double to) {
        Vec3 best = null;
        double bestScore = 0;
        for (int i = 0; i < 24; i++) {
            double a = level.random.nextDouble() * Math.PI * 2, d = from + level.random.nextDouble() * (to - from);
            int x = Mth.floor(near.x + Math.cos(a) * d), z = Mth.floor(near.z + Math.sin(a) * d);
            double y = Terrain.floor(level, x, z, near.y, 3, 10);
            if (Double.isNaN(y) || Double.isInfinite(y)) continue;
            double score = 1 + Terrain.room(level, x, Mth.floor(y + 0.1), z, 12);
            if (score <= bestScore) continue;
            bestScore = score;
            best = new Vec3(x + 0.5, y, z + 0.5);
        }
        return best;
    }

    // ------------------------------------------------------------------ being hurt

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!(level() instanceof ServerLevel level) || isDeadOrDying() || isRemoved()) return false;
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            hide.health(0);
            setHealth(0);
            die(source);
            return true;
        }
        if (giant.move() == Giant.Move.RISE || source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypeTags.IS_DROWNING)) return false;
        if (source.getEntity() instanceof SkarnEntity s && !s.tuned()) return false;
        // The moment of grace after a hit, as for everybody
        if (invulnerableTime > 10 && !source.is(DamageTypeTags.BYPASSES_COOLDOWN)) {
            if (amount <= lastHurt) return false;
            amount -= lastHurt;
            lastHurt += amount;
        } else {
            lastHurt = amount;
            invulnerableTime = 20;
        }
        Vec3 from = source.getSourcePosition();
        Entity by = source.getEntity();
        double took = hide.hit(amount, from == null ? by == null ? Double.NaN : aside(by.position()) : aside(from), giant.kneels());
        if (took <= 0) return false;
        long now = level.getGameTime();
        hurtAt = now;
        if (by instanceof Player p) {
            parts.computeIfAbsent(p.getUUID(), k -> new SeamWorld.Part()).dealt += took / hide.points();
            if (p.distanceToSqr(this) > 60 * 60) farUntil = now + 300;
        }
        else if (foe == null || foe.distanceToSqr(this) > 48 * 48) shelledUntil = now + 600;
        setHealth((float) Math.max(hide.health() > 0 ? 1 : 0, getMaxHealth() * hide.health()));
        if (hurtTime == 0) {
            hurtTime = hurtDuration = 10;
            level.broadcastDamageEvent(this, source);
            if (random.nextInt(3) == 0) Sounds.COLOSSUS_HURT.from(this);
        }
        if (hide.health() <= 0) die(source);
        return true;
    }

    /** No goo and no mud holds it. */
    @Override
    public void slow(float to, int ticks) {}

    @Override
    public void topple(int ticks) {}

    @Override
    public void knockback(double strength, double x, double z) {}

    @Override
    public void die(DamageSource source) {
        boolean first = !dead;
        super.die(source);
        if (!first || !dead || !(level() instanceof ServerLevel level)) return;
        giant.begin(Giant.Move.DEATH);
        began(level);
        Sounds.COLOSSUS_DEATH.from(this);
        rings.clear();
        throwing.clear();
        bar.setProgress(0);
        SeamWorld.of(level).fell(level, this);
    }

    /** Nothing but a heart, and that is not left to chance: see {@link SeamWorld#fell}. */
    @Override
    protected boolean shouldDropLoot() {
        return false;
    }

    @Override
    public void remove(Entity.RemovalReason reason) {
        bar.removeAllPlayers();
        super.remove(reason);
    }

    /** Where it will be in so many ticks if it goes on like this, for guns whose shells take their time; null while it can't be hurt. */
    @Nullable
    Vec3 soon(double ticks) {
        if (isDeadOrDying() || isRemoved() || giant.move() == Giant.Move.RISE || giant.move() == Giant.Move.SINK) return null;
        Vec3 to = goal();
        double go = giant.move() != Giant.Move.WALK || to == null ? 0 : Math.min(giant.pace() * ticks, Math.max(0, flat(to) - HALF - 1.5));
        return position().add(ahead().scale(go));
    }

    public int phase() {
        return entityData.get(PHASE);
    }

    Giant.Move move() {
        return giant.move();
    }

    // ------------------------------------------------------------------ coming back

    /** As the seam remembers it. */
    void as(double health, int phase, int people) {
        hide.health(health);
        hide.against(people, strength());
        hide.part(phase);
        giant.phase(phase);
        guards = phase - 1;
        entityData.set(PHASE, phase);
        setHealth((float) Math.max(1, getMaxHealth() * hide.health()));
    }

    long hurtAt() {
        return hurtAt;
    }

    /** One that has a seam is kept by that, as a few numbers; one out of an egg by its chunk. */
    @Override
    public boolean shouldBeSaved() {
        return seam == null && super.shouldBeSaved();
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putDouble("share", hide.health());
        tag.putInt("part", giant.phase());
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("share")) as(Mth.clamp(tag.getDouble("share"), 0.001, 1), Mth.clamp(tag.getInt("part"), 1, 3), 1);
    }

    // ------------------------------------------------------------------ client

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (key.equals(MOVE)) moveSeen = tickCount;
    }

    /** Client: what it is doing, and since how many seconds. */
    public Giant.Move shown() {
        return Giant.Move.values()[Mth.clamp(entityData.get(MOVE) & 255, 0, Giant.Move.values().length - 1)];
    }

    public float moveSeconds(float partial) {
        return (tickCount - moveSeen + partial) / 20f;
    }

    /** Client: whom it looks at, or null. */
    @Nullable
    public Entity looksAt() {
        int id = entityData.get(LOOKS);
        return id < 0 ? null : level().getEntity(id);
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        return getBoundingBox().inflate(7, 2, 7);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 192 * 192;
    }

    /** Whether this place is where such a thing belongs: for the egg. */
    static boolean fits(ServerLevel level, BlockPos pos) {
        return Nether.at(level, pos);
    }
}
