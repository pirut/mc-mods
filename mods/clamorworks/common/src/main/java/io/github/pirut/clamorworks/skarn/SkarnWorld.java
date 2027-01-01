package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.DinField;
import io.github.pirut.clamorworks.core.Waking;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.ObjDoubleConsumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The Skarn of one level: how awake they are, the geodes that are known, and the waves. Din that reaches a geode fills it;
 * a full geode musters a wave beside itself, seen and heard ten seconds ahead, which marches to the loudest works.
 */
public final class SkarnWorld extends SavedData {
    private static final String NAME = "clamorworks_skarn";

    /** A geode stirs when its chunk is at least this loud. */
    public static final double WAKES_AT = 5;
    /** How much of the Din in its chunk a geode takes in each second, and how much of that goes into its next wave. */
    private static final double HEARS = 0.25, FILLS = 0.12;
    /** What a geode takes before it sends a wave, at the first grade; half as much again for each grade after. */
    private static final double FULL = 90, FULL_AT_MOST = 700;
    /** Ticks from the first tremor to the wave, and the rests after one: of its geode, and of the whole level. */
    private static final int MUSTER = 200, REST = 3600, LEVEL_REST = 500;
    /** How far a wave will walk, and how many Skarn may be about at once. */
    private static final int REACH = 360, CROWD = 70;
    /** Spreading: geodes within this many blocks of a player count against the cap. */
    private static final int AREA = 320, AREA_CAP = 8;

    private static final class Geode {
        final BlockPos pos;
        double fill;
        long restUntil;

        Geode(BlockPos pos) {
            this.pos = pos;
        }
    }

    /** A wave on its way out of the ground. */
    private record Muster(BlockPos at, BlockPos target, Waking.Wave wave, long due) {}

    private final Waking waking = new Waking();
    private final Map<BlockPos, Geode> geodes = new HashMap<>();
    private final List<Muster> musters = new ArrayList<>();
    private long hushUntil, nextMuster;

    public static SkarnWorld of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(SkarnWorld::new, SkarnWorld::load, DataFixTypes.LEVEL), NAME);
    }

    // ------------------------------------------------------------------ asking

    /** How awake they are, 0..1. It only ever rises (except by {@link #setWaking}). */
    public double waking() {
        return waking.level;
    }

    /** What the next ones will be: 0 slate, 1 clay, 2 chalk, 3 obsidian. */
    public int grade() {
        return waking.grade();
    }

    public void setWaking(double level) {
        waking.level = Mth.clamp(level, 0, 1);
        setDirty();
    }

    /** Ticks for which the Skarn sleep whatever happens; 0 if they don't. */
    public int hushLeft(ServerLevel level) {
        return (int) Mth.clamp(hushUntil - level.getGameTime(), 0, Integer.MAX_VALUE);
    }

    @Nullable
    public BlockPos nearestGeode(BlockPos pos) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos g : geodes.keySet()) {
            double d = g.distSqr(pos);
            if (d >= bestD) continue;
            bestD = d;
            best = g;
        }
        return best;
    }

    /** Every known geode and how full it is, 0..1. */
    public void forEachGeode(ObjDoubleConsumer<BlockPos> out) {
        for (Geode g : geodes.values()) out.accept(g.pos, Math.min(1, g.fill / need()));
    }

    private double need() {
        return FULL * (1 + 0.5 * waking.grade());
    }

    /** Whether the Skarn may do anything at all here. */
    private boolean asleep(ServerLevel level) {
        return !SkarnConfig.skarn() || level.getDifficulty() == Difficulty.PEACEFUL || level.getGameTime() < hushUntil;
    }

    // ------------------------------------------------------------------ changing

    /** Puts every Skarn in the level to sleep for a while: those about fall to rubble, geodes stop listening. The great bell. */
    public static void hush(ServerLevel level, int ticks) {
        SkarnWorld w = of(level);
        w.hushUntil = Math.max(w.hushUntil, level.getGameTime() + ticks);
        w.musters.clear();
        for (Geode g : w.geodes.values()) g.fill = 0;
        w.setDirty();
        for (SkarnEntity e : alive(level)) if (!e.hasCustomName()) e.crumble();
    }

    void geodeFound(BlockPos pos) {
        if (geodes.containsKey(pos)) return;
        BlockPos p = pos.immutable();
        geodes.put(p, new Geode(p));
        setDirty();
    }

    void geodeBroken(ServerLevel level, BlockPos pos) {
        geodes.remove(pos);
        waking.geodeBroken();
        setDirty();
    }

    /** A geode is being broken: a few small ones come out at whoever does it. */
    void defend(ServerLevel level, BlockPos geode, @Nullable LivingEntity against) {
        if (asleep(level) || alive(level).size() >= CROWD) return;
        int n = 1 + level.random.nextInt(2) + waking.grade() / 2;
        for (int i = 0; i < n; i++) {
            SkarnEntity e = place(level, SkarnKind.CHIPPER, waking.grade(), geode, 2.6, 4);
            if (e == null) continue;
            if (against != null) e.setTarget(against);
            else e.march(DinData.of(level).loudest(geode, 64));
        }
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (ServerLevel level : server.getAllLevels()) {
            DinData.of(level).tick(level);
            of(level).tick(level);
        }
    }

    private void tick(ServerLevel level) {
        long now = level.getGameTime();
        if (now % 100 == 0) BlockWounds.fade(level);
        if (!musters.isEmpty()) muster(level, now);
        if (geodes.isEmpty()) return;
        if (now % 20 == 10) listen(level, now);
        if (now % 1200 == 610) spread(level);
    }

    /** Once a second: geodes take in the Din that reaches them, and the fullest may send a wave. */
    private void listen(ServerLevel level, long now) {
        if (asleep(level) || level.players().isEmpty()) return;
        DinField field = DinData.of(level).field;
        waking.timePassed(20);
        Geode ready = null;
        double need = need();
        for (Geode g : geodes.values()) {
            int cx = g.pos.getX() >> 4, cz = g.pos.getZ() >> 4;
            double here = field.at(cx, cz);
            if (here >= WAKES_AT) {
                double took = field.absorb(cx, cz, here * HEARS);
                waking.heard(took);
                g.fill = Math.min(FULL_AT_MOST, g.fill + took * FILLS);
            } else if (g.fill > 0) {
                g.fill = Math.max(0, g.fill - 0.05);
            }
            if (g.fill >= need && now >= g.restUntil && (ready == null || g.fill > ready.fill)) ready = g;
        }
        setDirty();
        if (ready != null && now >= nextMuster) call(level, ready, now);
    }

    /** Chooses where a wave comes out and where it goes. Does nothing if no one is near enough to either. */
    private void call(ServerLevel level, Geode geode, long now) {
        BlockPos target = DinData.of(level).loudest(geode.pos, REACH);
        if (target == null) return;
        BlockPos at = musterSpot(level, geode.pos, target);
        if (at == null) return;
        if (level.isLoaded(geode.pos)) {
            BlockState s = level.getBlockState(geode.pos);
            if (!(s.getBlock() instanceof GeodeBlock)) {
                geodes.remove(geode.pos);
                return;
            }
            if (s.getValue(GeodeBlock.GRADE) != waking.grade()) level.setBlock(geode.pos, s.setValue(GeodeBlock.GRADE, waking.grade()), Block.UPDATE_ALL);
        }
        Waking.Wave wave = waking.wave(geode.fill, level.random.nextLong());
        if (wave.size() == 0 || alive(level).size() + wave.size() > CROWD) return;
        geode.fill = 0;
        geode.restUntil = now + REST + level.random.nextInt(REST / 2);
        nextMuster = now + LEVEL_REST;
        begin(level, at, target, wave);
    }

    /**
     * Starts a wave: ten seconds of tremors at {@code at}, then it marches to {@code target}. For geodes, and for commands.
     * The place must be in a part of the level where entities move.
     */
    public void begin(ServerLevel level, BlockPos at, BlockPos target, Waking.Wave wave) {
        musters.add(new Muster(at.immutable(), target.immutable(), wave, level.getGameTime() + MUSTER));
        DinMap.announce(level, at, target, wave.grade());
    }

    /** Beside the geode, or if nobody is near it, where the way to the works enters the part of the level that is awake. */
    @Nullable
    private static BlockPos musterSpot(ServerLevel level, BlockPos geode, BlockPos target) {
        double dx = target.getX() - geode.getX(), dz = target.getZ() - geode.getZ(), d = Math.sqrt(dx * dx + dz * dz);
        for (double s = Math.min(6, d / 2); s < d; s += 8) {
            BlockPos p = BlockPos.containing(geode.getX() + dx / d * s, geode.getY(), geode.getZ() + dz / d * s);
            if (!level.isPositionEntityTicking(p)) continue;
            // Never on top of the works
            if (s > 8 && d - s < 40) return null;
            return ground(level, p.getX(), p.getZ());
        }
        return null;
    }

    private static BlockPos ground(ServerLevel level, int x, int z) {
        return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
    }

    private void muster(ServerLevel level, long now) {
        if (asleep(level)) {
            musters.clear();
            return;
        }
        RandomSource random = level.random;
        for (Iterator<Muster> i = musters.iterator(); i.hasNext(); ) {
            Muster m = i.next();
            long left = m.due - now;
            double wide = 2.5 + Math.min(4, m.wave.size() * 0.25);
            if (left > 0) {
                // The ground shakes loose, more and more of it
                if (left % 4 == 0) {
                    float near = 1 - left / (float) MUSTER;
                    for (int k = 0; k < 3 + near * 9; k++) {
                        double a = random.nextDouble() * Mth.TWO_PI, r = Math.sqrt(random.nextDouble()) * wide;
                        int x = Mth.floor(m.at.getX() + 0.5 + Math.cos(a) * r), z = Mth.floor(m.at.getZ() + 0.5 + Math.sin(a) * r);
                        BlockPos g = ground(level, x, z);
                        BlockState s = level.getBlockState(g.below());
                        if (s.isAir()) continue;
                        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, random.nextInt(3) == 0 ? SkarnEntity.rubble(m.wave.grade()) : s),
                                g.getX() + 0.5, g.getY() + 0.1, g.getZ() + 0.5, 3 + (int) (near * 5), 0.4, 0.1, 0.4, 0.1 + near * 0.15);
                    }
                }
                if (left % 40 == 0) {
                    float pitch = 0.5f + 0.15f * (1 - left / (float) MUSTER);
                    level.playSound(null, m.at, SoundEvents.GRINDSTONE_USE, SoundSource.HOSTILE, 4, pitch);
                    level.playSound(null, m.at, SoundEvents.DEEPSLATE_BREAK, SoundSource.HOSTILE, 3, 0.5f);
                }
                continue;
            }
            i.remove();
            spawn(level, m.at, m.target, m.wave, wide);
            level.playSound(null, m.at, SoundEvents.DEEPSLATE_BREAK, SoundSource.HOSTILE, 5, 0.5f);
            level.playSound(null, m.at, SoundEvents.STONE_BREAK, SoundSource.HOSTILE, 4, 0.5f);
        }
    }

    /** Puts a wave down at once, without the tremors, and sends it off. Returns how many came. Also for commands. */
    public static int spawn(ServerLevel level, BlockPos at, BlockPos target, Waking.Wave wave, double wide) {
        int n = 0;
        n += spawn(level, SkarnKind.MONOLITH, wave.monoliths(), at, target, wave.grade(), wide);
        n += spawn(level, SkarnKind.RAM, wave.rams(), at, target, wave.grade(), wide);
        n += spawn(level, SkarnKind.LOBBER, wave.lobbers(), at, target, wave.grade(), wide);
        n += spawn(level, SkarnKind.CHIPPER, wave.chippers(), at, target, wave.grade(), wide);
        return n;
    }

    private static int spawn(ServerLevel level, SkarnKind kind, int count, BlockPos at, BlockPos target, int grade, double wide) {
        int n = 0;
        for (int i = 0; i < count; i++) {
            SkarnEntity e = place(level, kind, grade, at, 0, wide);
            if (e == null) continue;
            e.march(target.offset(level.random.nextInt(7) - 3, 0, level.random.nextInt(7) - 3));
            n++;
        }
        return n;
    }

    @Nullable
    private static SkarnEntity place(ServerLevel level, SkarnKind kind, int grade, BlockPos round, double near, double far) {
        for (int tries = 0; tries < 8; tries++) {
            double a = level.random.nextDouble() * Mth.TWO_PI, r = near + Math.sqrt(level.random.nextDouble()) * (far - near);
            double x = round.getX() + 0.5 + Math.cos(a) * r, z = round.getZ() + 0.5 + Math.sin(a) * r;
            BlockPos g = ground(level, Mth.floor(x), Mth.floor(z));
            if (Math.abs(g.getY() - round.getY()) > 12 && tries < 6) continue;
            SkarnEntity e = SkarnEntity.create(level, kind, grade, x, g.getY(), z, level.random.nextFloat() * 360);
            if (e == null) return null;
            // The last try takes what it gets: it can break out
            if (tries < 7 && !level.noCollision(e)) continue;
            if (!level.addFreshEntity(e)) return null;
            e.chips(20);
            return e;
        }
        return null;
    }

    private static List<? extends SkarnEntity> alive(ServerLevel level) {
        return level.getEntities(EntityTypeTest.forClass(SkarnEntity.class), LivingEntity::isAlive);
    }

    // ------------------------------------------------------------------ spreading

    /** Once a minute: now and then a new geode grows some way from an old one, on quiet ground, up to a cap around each player. */
    private void spread(ServerLevel level) {
        if (asleep(level)) return;
        RandomSource random = level.random;
        int cap = AREA_CAP + 3 * waking.grade();
        for (ServerPlayer p : level.players()) {
            if (random.nextDouble() > 0.05 + 0.1 * waking.level) continue;
            List<Geode> near = new ArrayList<>();
            for (Geode g : geodes.values()) if (flat(g.pos, p.blockPosition()) < AREA) near.add(g);
            if (near.isEmpty() || near.size() >= cap) continue;
            BlockPos from = near.get(random.nextInt(near.size())).pos;
            double a = random.nextDouble() * Mth.TWO_PI, r = 40 + random.nextDouble() * 55;
            BlockPos to = BlockPos.containing(from.getX() + Math.cos(a) * r, from.getY(), from.getZ() + Math.sin(a) * r);
            if (!level.isPositionEntityTicking(to) || GeodeFeature.calm(level, to) || crowded(level, to)) continue;
            BlockPos at = GeodeFeature.put(level, to.getX(), to.getZ(), waking.grade(), random);
            if (at == null) continue;
            geodeFound(at);
            level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, SkarnEntity.rubble(waking.grade())), at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5,
                    60, 1.2, 0.8, 1.2, 0.1);
            level.playSound(null, at, SoundEvents.GRINDSTONE_USE, SoundSource.HOSTILE, 2, 0.5f);
            return;
        }
    }

    private boolean crowded(ServerLevel level, BlockPos at) {
        for (BlockPos g : geodes.keySet()) if (flat(g, at) < 9) return true;
        for (ServerPlayer p : level.players()) if (flat(p.blockPosition(), at) < 40) return true;
        DinData din = DinData.of(level);
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) if (din.works((at.getX() >> 4) + x, (at.getZ() >> 4) + z)) return true;
        return false;
    }

    private static double flat(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("waking", waking.level);
        tag.putLong("hushUntil", hushUntil);
        ListTag list = new ListTag();
        for (Geode g : geodes.values()) {
            CompoundTag t = new CompoundTag();
            t.putLong("pos", g.pos.asLong());
            t.putDouble("fill", g.fill);
            t.putLong("rest", g.restUntil);
            list.add(t);
        }
        tag.put("geodes", list);
        return tag;
    }

    private static SkarnWorld load(CompoundTag tag, HolderLookup.Provider registries) {
        SkarnWorld w = new SkarnWorld();
        w.waking.level = Mth.clamp(tag.getDouble("waking"), 0, 1);
        w.hushUntil = tag.getLong("hushUntil");
        ListTag list = tag.getList("geodes", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            Geode g = new Geode(BlockPos.of(t.getLong("pos")));
            g.fill = t.getDouble("fill");
            g.restUntil = t.getLong("rest");
            w.geodes.put(g.pos, g);
        }
        return w;
    }
}
