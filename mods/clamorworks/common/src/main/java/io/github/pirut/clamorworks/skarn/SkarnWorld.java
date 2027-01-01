package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.core.DinField;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.swarm.Columns;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.ObjDoubleConsumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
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
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * The Skarn of one level: how awake they are, the fields of nests that are known, and when they attack. Din that reaches a field fills it;
 * once it is full, and the works have had their pause, an attack sets out in columns from several sides. Who hurts a nest is paid back
 * at once. The bodies themselves are the {@link Swarm}'s.
 */
public final class SkarnWorld extends SavedData {
    private static final String NAME = "clamorworks_skarn";

    /** A nest stirs when its chunk is at least this loud; from {@link #ROUSES} on its guards come as well. */
    public static final double WAKES_AT = 5;
    private static final double ROUSES = 30;
    /** How much of the Din in a chunk a nest takes in each second, and how much of that goes into the next attack. */
    private static final double HEARS = 0.25, FILLS = 0.12;
    /** How much shorter than core's the pauses between attacks are: they are meant to come often. */
    private static final double OFTEN = 0.6;
    /** How far an attack will walk. */
    private static final int REACH = 480;
    /** What each geode can send at most, and what it sends when one of its field is hit. */
    private static final int EACH = 45;
    /** Ticks between two acts of revenge of a field. */
    private static final int ANGER = 2400;
    /** Spreading: fields within this many blocks of a player count against the cap. */
    private static final int AREA = 420, AREA_CAP = 4;
    /** Geodes this close to each other are one field. */
    private static final int ONE_FIELD = 26;

    /** Works that were attacked, and until when they are left alone. */
    private record Truce(BlockPos at, long until) {}

    private final Waking waking = new Waking();
    private final List<NestField> nests = new ArrayList<>();
    private final Map<BlockPos, NestField> byGeode = new HashMap<>();
    private final List<Truce> truces = new ArrayList<>();
    private long hushUntil;
    /** Both set the first time somebody asks for this; the saved file knows nothing of levels. */
    private ServerLevel level;
    private Swarm swarm;
    /** Columns from the saved file, for the swarm to take on. */
    private final List<CompoundTag> saved = new ArrayList<>();

    public static SkarnWorld of(ServerLevel level) {
        SkarnWorld w = level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(SkarnWorld::new, SkarnWorld::load, DataFixTypes.LEVEL), NAME);
        if (w.swarm == null) w.wake(level);
        return w;
    }

    private void wake(ServerLevel level) {
        this.level = level;
        swarm = new Swarm(level, this);
        for (CompoundTag t : saved) {
            int[] n = t.getIntArray("who");
            if (n.length != 4) continue;
            swarm.send(BlockPos.of(t.getLong("to")), t.getDouble("x"), t.getDouble("z"), new Waking.Wave(n[SkarnKind.CHIPPER.ordinal()],
                    n[SkarnKind.RAM.ordinal()], n[SkarnKind.LOBBER.ordinal()], n[SkarnKind.MONOLITH.ordinal()], t.getInt("grade")), t.getInt("wait"));
        }
        saved.clear();
    }

    // ------------------------------------------------------------------ asking

    public Swarm swarm() {
        return swarm;
    }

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
        for (BlockPos g : byGeode.keySet()) {
            double d = g.distSqr(pos);
            if (d >= bestD) continue;
            bestD = d;
            best = g;
        }
        return best;
    }

    /** Every known geode and how full its field is, 0..1. */
    public void forEachGeode(ObjDoubleConsumer<BlockPos> out) {
        for (NestField n : nests) {
            double full = Math.min(1, n.fill / waking.fill());
            for (BlockPos g : n.geodes) out.accept(g, full);
        }
    }

    /** How many fields of nests are known. */
    public int fields() {
        return nests.size();
    }

    @Nullable
    BlockPos loudest(BlockPos near, int blocks) {
        return DinData.of(level).loudest(near, blocks);
    }

    /** Whether the Skarn may do anything at all here. */
    private boolean asleep() {
        return !SkarnConfig.skarn() || level.getDifficulty() == Difficulty.PEACEFUL || level.getGameTime() < hushUntil;
    }

    // ------------------------------------------------------------------ changing

    /** Puts every Skarn in the level to sleep for a while: those about fall to rubble, geodes stop listening. The great bell. */
    public static void hush(ServerLevel level, int ticks) {
        SkarnWorld w = of(level);
        w.hushUntil = Math.max(w.hushUntil, level.getGameTime() + ticks);
        for (NestField n : w.nests) n.fill = 0;
        w.swarm.hush();
        w.setDirty();
    }

    void geodeFound(BlockPos pos) {
        if (byGeode.containsKey(pos)) return;
        BlockPos at = pos.immutable();
        NestField field = null;
        for (NestField n : nests) {
            if (n.distance(at) > NestFields.WIDE + 12) continue;
            boolean close = n.distance(at) < ONE_FIELD;
            for (BlockPos g : n.geodes) close |= g.closerThan(at, ONE_FIELD);
            if (close) field = n;
        }
        if (field == null) {
            // The field as the world planned it, so that all of its geodes find each other whichever is seen first
            NestFields.Plan plan = NestFields.round(level.getSeed(), at.getX(), at.getZ(), level.getLevelData().getSpawnPos());
            BlockPos centre = plan == null ? at : new BlockPos(plan.x(), at.getY(), plan.z());
            for (NestField n : nests) if (plan != null && n.distance(centre) < 2) field = n;
            if (field == null) nests.add(field = new NestField(centre));
        }
        field.add(at);
        byGeode.put(at, field);
        setDirty();
    }

    void geodeBroken(ServerLevel level, BlockPos pos) {
        NestField n = byGeode.remove(pos);
        if (n != null) n.remove(pos);
        waking.geodeBroken();
        setDirty();
    }

    /**
     * A geode is hit. Its field wakes, and now and then sends out an attack at once: at the works, or if there are none, at where
     * {@code by} stands. That also goes for whoever shells it from far away.
     */
    void defend(ServerLevel level, BlockPos geode, @Nullable LivingEntity by) {
        NestField n = byGeode.get(geode);
        if (n == null || asleep()) return;
        long now = level.getGameTime();
        n.alarm(swarm, geode.getX(), geode.getZ(), 200, by);
        if (now < n.angryUntil) return;
        n.angryUntil = now + ANGER;
        BlockPos target = loudest(n.centre, REACH);
        if (target == null) target = by instanceof Player ? by.blockPosition() : null;
        if (target == null) return;
        Waking.Wave wave = Waking.wave(Math.max(0.05, waking.level), waking.fill(), level.random.nextLong()).times(0.6 * SkarnConfig.swarm());
        attack(target, List.of(n), wave);
    }

    // ------------------------------------------------------------------ attacks

    /** Sends an attack from some fields, in as many columns as its size makes. Returns how many set out. */
    private int attack(BlockPos target, List<NestField> from, Waking.Wave wave) {
        wave = wave.capped(SkarnConfig.cap() - swarm.marching());
        if (wave.size() == 0 || from.isEmpty()) return 0;
        int n = from.size();
        double[] x = new double[n], z = new double[n];
        int[] free = new int[n];
        for (int i = 0; i < n; i++) {
            NestField f = from.get(i);
            x[i] = f.centre.getX() + 0.5;
            z[i] = f.centre.getZ() + 0.5;
            free[i] = f.geodes.size() * EACH;
        }
        int sent = 0;
        for (Columns.Start s : Columns.plan(target.getX() + 0.5, target.getZ() + 0.5, x, z, free, wave, Swarm.PACE, level.random.nextLong())) {
            swarm.send(target, s.x(), s.z(), s.wave(), s.delay());
            DinMap.announce(level, BlockPos.containing(s.x(), target.getY(), s.z()), target, wave.grade());
            sent += s.wave().size();
        }
        setDirty();
        return sent;
    }

    /**
     * Sends a group of the caller's choice from a nest, as an attack of its own. The nest may be gone by now. Returns how many set out.
     */
    public int begin(ServerLevel level, BlockPos nest, BlockPos target, Waking.Wave wave) {
        NestField n = byGeode.get(nest);
        if (n != null) return attack(target, List.of(n), wave);
        wave = wave.capped(SkarnConfig.cap() - swarm.marching());
        if (wave.size() == 0) return 0;
        swarm.send(target, nest.getX() + 0.5, nest.getZ() + 0.5, wave, 0);
        DinMap.announce(level, nest, target, wave.grade());
        setDirty();
        return wave.size();
    }

    /**
     * Puts a group down at once at a place, without tremors, and sends it to another. Returns how many came. For commands and tests: nothing
     * but the cap limits it.
     */
    public static int spawn(ServerLevel level, BlockPos at, BlockPos target, Waking.Wave wave, double wide) {
        Swarm swarm = of(level).swarm;
        Swarm.Attack attack = swarm.attackOn(target);
        int came = 0;
        int[] n = {wave.monoliths(), wave.rams(), wave.lobbers(), wave.chippers()};
        SkarnKind[] kinds = {SkarnKind.MONOLITH, SkarnKind.RAM, SkarnKind.LOBBER, SkarnKind.CHIPPER};
        wide = Math.max(wide, Math.sqrt(wave.size()) * 0.7);
        for (int k = 0; k < 4; k++) {
            for (int i = 0; i < n[k]; i++) {
                SkarnEntity e = swarm.place(kinds[k], wave.grade(), at.getX() + 0.5, at.getZ() + 0.5, 0, wide, at.getY() + 2);
                if (e == null) e = swarm.place(kinds[k], wave.grade(), at.getX() + 0.5, at.getZ() + 0.5, 0, wide, Integer.MIN_VALUE);
                if (e == null) continue;
                swarm.join(e, attack);
                swarm.line(e, attack, at.getX() + 0.5, at.getZ() + 0.5, wave.size());
                came++;
            }
        }
        return came;
    }

    /**
     * An attack of a given size on a place, as it would come: its columns stand {@code distance} blocks away on several sides and set off
     * together. For {@code /clamorworks swarm}.
     */
    public int swarm(BlockPos target, int size, double distance) {
        // The mix that attacks of this size have
        double lv = 0;
        while (lv < 1 && Waking.wave(lv, 90, 1).size() < size) lv += 0.02;
        Waking.Wave wave = Waking.wave(lv, 90, 1);
        wave = wave.times((double) size / wave.size()).capped(size);
        wave = new Waking.Wave(wave.chippers() + size - wave.size(), wave.rams(), wave.lobbers(), wave.monoliths(), grade());
        int came = 0;
        for (Columns.Column c : Columns.split(wave, level.random.nextDouble() * Math.PI * 2, level.random.nextLong())) {
            BlockPos at = BlockPos.containing(c.x(target.getX() + 0.5, distance), target.getY(), c.z(target.getZ() + 0.5, distance));
            came += spawn(level, at, target, c.wave(), 4);
        }
        return came;
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (ServerLevel level : server.getAllLevels()) {
            DinData.of(level).tick(level);
            of(level).tick();
        }
    }

    private void tick() {
        long now = level.getGameTime();
        swarm.tick();
        if (now % 100 == 0) {
            BlockWounds.fade(level);
            if (swarm.marching() > 0) setDirty();
        }
        if (nests.isEmpty()) return;
        // Each field has its turn once a second
        for (int i = (int) (now % 20); i < nests.size(); i += 20) {
            NestField n = nests.get(i);
            if (level.getDifficulty() != Difficulty.PEACEFUL && SkarnConfig.skarn()) n.tick(level, swarm, waking.level, now);
            if (!n.geodes.isEmpty()) continue;
            // Broken to the last geode: whoever is left has no home
            nests.remove(i);
            n.disband(swarm);
            setDirty();
            break;
        }
        if (now % 20 == 10) listen(now);
        if (now % 1200 == 610) spread();
    }

    /** Once a second: nests take in the Din that reaches them, and those that are full send an attack. */
    private void listen(long now) {
        if (asleep() || level.players().isEmpty()) return;
        DinField field = DinData.of(level).field;
        waking.timePassed(20);
        truces.removeIf(t -> t.until <= now);
        double full = waking.fill();
        NestField ready = null;
        for (NestField n : nests) {
            double loud = 0;
            for (int i = 0; i < n.ears.length; i += 2) {
                double here = field.at(n.ears[i], n.ears[i + 1]);
                loud = Math.max(loud, here);
                if (here < WAKES_AT) continue;
                double took = field.absorb(n.ears[i], n.ears[i + 1], here * HEARS);
                waking.heard(took);
                n.fill = Math.min(full * 4, n.fill + took * FILLS);
            }
            if (loud < WAKES_AT && n.fill > 0) n.fill = Math.max(0, n.fill - 0.05);
            // Works right beside a nest: the guards don't wait for the others
            if (loud >= ROUSES && now >= n.angryUntil) {
                BlockPos target = loudest(n.centre, 160);
                if (target != null && n.rouse(swarm, target) > 0) n.angryUntil = now + ANGER;
            }
            if (n.fill >= full && now >= n.restUntil && (ready == null || n.fill > ready.fill)) ready = n;
        }
        setDirty();
        if (ready != null) call(ready, now);
    }

    /** The attack a full field asks for, with its neighbours, unless the works it would go for have just had one. */
    private void call(NestField first, long now) {
        BlockPos target = loudest(first.centre, REACH);
        if (target == null) return;
        for (Truce t : truces) {
            if (!t.at.closerThan(target, 128)) continue;
            first.restUntil = Math.min(t.until, now + 600);
            return;
        }
        if (swarm.marching() > SkarnConfig.cap() * 0.6) return;
        List<NestField> from = new ArrayList<>();
        double gathered = 0;
        for (NestField n : nests) {
            if (n != first && (n.distance(target) > REACH || n.fill < waking.fill() * 0.3)) continue;
            from.add(n);
            gathered += n.fill;
            n.fill = 0;
            colour(n);
        }
        int sent = attack(target, from, waking.wave(gathered, level.random.nextLong()).times(SkarnConfig.swarm()));
        if (sent > 0) truces.add(new Truce(target, now + (long) (waking.pause(level.random.nextLong()) * OFTEN)));
    }

    /** The geodes of a field take on the grade of those they send. */
    private void colour(NestField n) {
        for (BlockPos g : n.geodes) {
            if (!level.isLoaded(g)) continue;
            BlockState s = level.getBlockState(g);
            if (s.getBlock() instanceof GeodeBlock && s.getValue(GeodeBlock.GRADE) != waking.grade()) {
                level.setBlock(g, s.setValue(GeodeBlock.GRADE, waking.grade()), Block.UPDATE_ALL);
            }
        }
    }

    // ------------------------------------------------------------------ spreading

    /**
     * Once a minute: where nobody breaks them, nests spread. A field gets another geode or two, or a whole new one of 6 to 10 grows some way
     * off on quiet ground. There is a limit round each player.
     */
    private void spread() {
        if (asleep()) return;
        RandomSource random = level.random;
        for (ServerPlayer p : level.players()) {
            if (random.nextDouble() > 0.06 + 0.12 * waking.level) continue;
            List<NestField> near = new ArrayList<>();
            for (NestField n : nests) if (n.distance(p.blockPosition()) < AREA) near.add(n);
            if (near.isEmpty()) continue;
            NestField from = near.get(random.nextInt(near.size()));
            boolean grow = from.geodes.size() < 20 && (near.size() >= AREA_CAP + waking.grade() || random.nextBoolean());
            if (!grow && near.size() >= AREA_CAP + waking.grade()) continue;
            double a = random.nextDouble() * Math.PI * 2, r = 110 + random.nextDouble() * 90;
            int x = grow ? from.centre.getX() : from.centre.getX() + (int) (Math.cos(a) * r);
            int z = grow ? from.centre.getZ() : from.centre.getZ() + (int) (Math.sin(a) * r);
            int want = grow ? 1 + random.nextInt(3) : 6 + random.nextInt(5);
            int[] at = NestFields.scatter(x, z, want, grow ? 34 : 24, new SplittableRandom(random.nextLong()));
            int made = 0;
            for (int i = 0; i < at.length; i += 2) {
                BlockPos to = new BlockPos(at[i], from.centre.getY(), at[i + 1]);
                if (!level.isPositionEntityTicking(to) || GeodeFeature.calm(level, to) || crowded(to)) continue;
                BlockPos g = GeodeFeature.put(level, to.getX(), to.getZ(), waking.grade(), random);
                if (g == null) continue;
                geodeFound(g);
                level.playSound(null, g, SoundEvents.GRINDSTONE_USE, SoundSource.HOSTILE, 1.5f, 0.5f);
                made++;
            }
            if (made > 0) return;
        }
    }

    private boolean crowded(BlockPos at) {
        for (BlockPos g : byGeode.keySet()) if (Math.hypot(g.getX() - at.getX(), g.getZ() - at.getZ()) < 7) return true;
        for (ServerPlayer p : level.players()) if (Math.hypot(p.getX() - at.getX(), p.getZ() - at.getZ()) < 48) return true;
        DinData din = DinData.of(level);
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) if (din.works((at.getX() >> 4) + x, (at.getZ() >> 4) + z)) return true;
        return false;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("waking", waking.level);
        tag.putLong("hushUntil", hushUntil);
        ListTag fields = new ListTag(), columns = new ListTag(), rests = new ListTag();
        for (NestField n : nests) fields.add(n.save());
        tag.put("fields", fields);
        if (swarm != null) {
            for (Swarm.Far f : swarm.snapshot()) {
                CompoundTag t = new CompoundTag();
                t.putLong("to", f.attack.target.asLong());
                t.putDouble("x", f.x);
                t.putDouble("z", f.z);
                t.putIntArray("who", f.left);
                t.putInt("grade", f.grade);
                t.putInt("wait", f.wait);
                columns.add(t);
            }
        } else {
            columns.addAll(saved);
        }
        tag.put("columns", columns);
        for (Truce r : truces) {
            CompoundTag t = new CompoundTag();
            t.putLong("at", r.at.asLong());
            t.putLong("until", r.until);
            rests.add(t);
        }
        tag.put("truces", rests);
        return tag;
    }

    private static SkarnWorld load(CompoundTag tag, HolderLookup.Provider registries) {
        SkarnWorld w = new SkarnWorld();
        w.waking.level = Mth.clamp(tag.getDouble("waking"), 0, 1);
        w.hushUntil = tag.getLong("hushUntil");
        ListTag fields = tag.getList("fields", Tag.TAG_COMPOUND), columns = tag.getList("columns", Tag.TAG_COMPOUND), rests = tag.getList("truces", Tag.TAG_COMPOUND);
        for (int i = 0; i < fields.size(); i++) {
            NestField n = NestField.load(fields.getCompound(i));
            if (n.geodes.isEmpty()) continue;
            w.nests.add(n);
            for (BlockPos g : n.geodes) w.byGeode.put(g, n);
        }
        for (int i = 0; i < columns.size(); i++) w.saved.add(columns.getCompound(i));
        for (int i = 0; i < rests.size(); i++) w.truces.add(new Truce(BlockPos.of(rests.getCompound(i).getLong("at")), rests.getCompound(i).getLong("until")));
        return w;
    }
}
