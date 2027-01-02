package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.DinField;
import io.github.pirut.clamorworks.core.Growth;
import io.github.pirut.clamorworks.core.HomeLodes;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.swarm.Columns;
import io.github.pirut.clamorworks.world.Awake;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ObjDoubleConsumer;
import java.util.function.ObjIntConsumer;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/**
 * The Skarn of one level, or those of the nether land in it, which are a people of their own: they hear only what is loud there, and wake and attack for
 * themselves. {@link #at} finds those of a place. How awake they are, the fields of nests that are known, and when they attack. Din that reaches a field fills it;
 * once it is full, and the works have had their pause, an attack sets out in columns from several sides. Who hurts a nest is paid back
 * at once. The bodies themselves are the {@link Swarm}'s.
 */
public final class SkarnWorld extends SavedData {
    private static final String NAME = "clamorworks_skarn", CINDER = "clamorworks_cinder";

    /** From so much noise in its chunk on the guards of a nest come as well. */
    private static final double ROUSES = 30;
    /** How much of the Din in a chunk its geodes swallow each second. */
    private static final double SWALLOWS = 0.25;
    /** How far an attack will walk. */
    private static final int REACH = 480;
    /** What each geode can send at most, and what it sends when one of its field is hit. */
    private static final int EACH = 45;
    /** Ticks from the word that they have heard somebody, the first in a world, to the first attack: time for a few turrets. */
    private static final int NOTICE = 6000;
    /** Ticks between two acts of revenge of a field. */
    private static final int ANGER = 2400;
    /** Spreading: fields within this many blocks of a player count against the cap. */
    private static final int AREA = 420, AREA_CAP = 4;
    /** Geodes this close to each other are one field. */
    private static final int ONE_FIELD = 26;
    /** A field of so many geodes has a hoard; and after it is broken nothing spreads to within so many blocks of it, for ten days. */
    private static final int WORTH_IT = 4, RUIN = 160, PEACE = 240_000;

    /** Works that were attacked, or have only just been heard, and until when they are left alone. */
    private record Truce(BlockPos at, long until) {}

    /** The Cinder Skarn: those of nether land, whatever level it is in. */
    private final boolean cinder;
    private final Waking waking = new Waking();
    private final List<NestField> nests = new ArrayList<>();
    private final Map<BlockPos, NestField> byGeode = new HashMap<>();
    private final List<Truce> truces = new ArrayList<>();
    /** Squares of {@link NestFields} whose field is known, or was: each is planned once. */
    private final LongOpenHashSet surveyed = new LongOpenHashSet();
    /**
     * The Nether: squares whose lode has been looked after, see {@link CaveLodeFeature#mend}. Once for each place and never again, whatever nest may grow
     * there later, or a lode would be back after it was dug out.
     */
    private final LongOpenHashSet mended = new LongOpenHashSet();
    /** Fields that were broken, and until when nothing spreads there. */
    private final List<Truce> ruins = new ArrayList<>();
    /** What has been said once in this world: that they were heard, and what an attack is. */
    private boolean saidHeard, saidFirst;
    private long hushUntil;
    /** Both set the first time somebody asks for this; the saved file knows nothing of levels. */
    private ServerLevel level;
    private Swarm swarm;
    /** Columns from the saved file, for the swarm to take on. */
    private final List<CompoundTag> saved = new ArrayList<>();

    private SkarnWorld(boolean cinder) {
        this.cinder = cinder;
    }

    /** The Skarn of the land a place lies in. */
    public static SkarnWorld at(ServerLevel level, BlockPos pos) {
        return of(level, Nether.at(level, pos));
    }

    /** Those of a level's nether land, or those of all the rest of it. */
    public static SkarnWorld of(ServerLevel level, boolean cinder) {
        SkarnWorld w = level.getDataStorage().computeIfAbsent(factory(cinder), cinder ? CINDER : NAME);
        if (w.swarm == null) w.wake(level);
        return w;
    }

    private static SavedData.Factory<SkarnWorld> factory(boolean cinder) {
        return new SavedData.Factory<>(() -> new SkarnWorld(cinder), (tag, registries) -> load(tag, cinder), DataFixTypes.LEVEL);
    }

    /** All there are in a level: one, two, or none as long as nothing has ever asked for them. */
    public static void each(ServerLevel level, Consumer<SkarnWorld> what) {
        for (int i = 0; i < 2; i++) {
            // Looks into the files once, and remembers that there is nothing
            SkarnWorld w = level.getDataStorage().get(factory(i == 1), i == 1 ? CINDER : NAME);
            if (w == null) continue;
            if (w.swarm == null) w.wake(level);
            what.accept(w);
        }
    }

    /**
     * Those awake in a circle, of every kind of land, for turrets and blasts: see {@link Swarm#near}. Tuned ones ({@link SkarnEntity#tuned}) are left
     * out: nobody should shoot his own.
     */
    public static int near(ServerLevel level, double x, double z, double radius, SkarnEntity[] out) {
        int n = 0;
        for (int i = 0; i < 2; i++) {
            SkarnWorld w = level.getDataStorage().get(factory(i == 1), i == 1 ? CINDER : NAME);
            if (w != null && w.swarm != null) n = w.swarm.near(x, z, radius, out, n);
        }
        return n;
    }

    /** Whether these are the Cinder Skarn. */
    public boolean cinder() {
        return cinder;
    }

    private void wake(ServerLevel level) {
        this.level = level;
        swarm = new Swarm(level, this);
        // Switched off since: then nobody is on the way either
        if (!SkarnConfig.skarn()) saved.clear();
        for (CompoundTag t : saved) {
            int[] n = t.getIntArray("who");
            if (n.length != 4) continue;
            BlockPos to = Spot.get(t, "to");
            swarm.send(to, t.getDouble("x"), t.contains("y") ? t.getDouble("y") : to.getY(), t.getDouble("z"), new Waking.Wave(n[SkarnKind.CHIPPER.ordinal()],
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

    /** How loud it has to be at a nest now for it to stir. */
    public static double wakesAt(ServerLevel level) {
        return Waking.wakesAt(level.getGameTime());
    }

    /** The same for this land. */
    public double stirsAt() {
        return Waking.wakesAt(level.getGameTime(), cinder);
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
        return nearestGeode(pos, g -> true);
    }

    /** The nearest of those that will do. */
    @Nullable
    public BlockPos nearestGeode(BlockPos pos, Predicate<BlockPos> that) {
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos g : byGeode.keySet()) {
            double d = g.distSqr(pos);
            if (d >= bestD || !that.test(g)) continue;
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

    /** Every spire that stands at a known nest, and its grade. Its height is only right while somebody is near. */
    public void forEachSpire(ObjIntConsumer<BlockPos> out) {
        for (NestField n : nests) n.forEachSpire(p -> out.accept(p, waking.grade()));
    }

    /**
     * A shell from far away falls on a place. Spires there that nobody is near to see take their share; those with bodies are hurt by the blast
     * itself. Returns whether there was any.
     */
    public boolean shelled(Vec3 at, double radius, double damage) {
        boolean hit = false;
        for (NestField n : nests) {
            if (n.distance(BlockPos.containing(at)) > NestFields.WIDE + 40) continue;
            hit |= n.shelled(at.x, at.z, radius, damage, waking.level, level.getGameTime());
        }
        if (hit) setDirty();
        return hit;
    }

    /** The lodes that every world has near its start, and the middle of each; where people began in several places, those nearest to one. Whether they are still there is another matter. */
    public static void forEachHomeLode(ServerLevel level, BlockPos near, BiConsumer<Block, BlockPos> out) {
        for (HomeLodes.Spot s : Home.of(level, near.getX(), near.getZ()).spots()) out.accept(Home.block(s.kind()), new BlockPos(s.x(), 64, s.z()));
    }

    /** All who sleep round the nests within so many blocks of a place wake, and go for {@code by} if that isn't null. */
    public void rouse(BlockPos at, double radius, @Nullable LivingEntity by) {
        for (NestField n : nests) if (n.distance(at) < radius + NestFields.WIDE + 16) n.alarm(swarm, at.getX() + 0.5, at.getZ() + 0.5, radius, by);
    }

    /** How many fields of nests are known. */
    public int fields() {
        return nests.size();
    }

    @Nullable
    BlockPos loudest(BlockPos near, int blocks) {
        return din().loudest(near, blocks, cinder);
    }

    /** The loudest place near by where somebody has built something; a forecast makes its works up. */
    @Nullable
    private BlockPos works(BlockPos near) {
        return trial != null ? trial.loudest(near, REACH, cinder) : DinData.of(level).works(level, near, REACH, cinder);
    }

    /** How many are out for an attack in all worlds in which time goes on. In the others they stand still, and cost nothing. */
    private static int out(MinecraftServer server, boolean bodies) {
        int[] n = {0};
        for (ServerLevel l : server.getAllLevels()) if (runs(l)) each(l, w -> n[0] += bodies ? w.swarm.bodies() : w.swarm.marching());
        return n[0];
    }

    /** How many more may set out. What only looks ahead has the land to itself. */
    private int room() {
        return SkarnConfig.cap() - (foreseen != null ? 0 : out(level.getServer(), false));
    }

    /** How many more bodies there may be: when people come back to a world with an attack in it, there may be another one elsewhere by then. */
    int berths() {
        return SkarnConfig.cap() - out(level.getServer(), true);
    }

    /** So many are out already that no more attacks begin. */
    private boolean full() {
        return room() < SkarnConfig.cap() * 0.4;
    }

    /** Whether time goes on in a level: somebody is there, there is work, or something keeps it running. */
    private static boolean runs(ServerLevel level) {
        return Awake.awake(level);
    }

    private DinData din() {
        return trial != null ? trial : DinData.of(level);
    }

    /** Where the world starts: where its first ore lies, whatever spawn point has been set since. */
    public static BlockPos start(ServerLevel level) {
        BlockPos at = Home.start(level);
        return at.atY(Lands.expected(level, at.getX(), at.getZ(), at.getY(), at.getY()));
    }

    /** The same for a place: in tall worlds people may have begun far from each other. */
    public static BlockPos start(ServerLevel level, BlockPos near) {
        return Home.start(level, near);
    }

    /** Where nether land begins for people: under the start of the world, where its first portals lead. {@code near}: where they began in several places, the one nearest to this. */
    public static BlockPos startBelow(ServerLevel level, BlockPos near) {
        ServerLevel nether = Home.nether(level);
        if (nether == null && level.dimension() == Level.NETHER) nether = level;
        return nether != null ? Under.calm(nether) : Home.start(level, near);
    }

    /** The level whose generator makes the nether land of this one: itself, but for those that are put together out of others. */
    public static ServerLevel maker(ServerLevel level) {
        ServerLevel nether = Home.nether(level);
        return nether == null ? level : nether;
    }

    /** For tests: whether nests are planned in a level, how many fields are known, and what has been sown. */
    public static String describe(ServerLevel level) {
        return " nests=" + Home.nests(level) + " fields=" + of(level, false).fields() + (Home.nether(level) == null ? "" : " cinder_fields=" + of(level, true).fields()) + (Home.sown(level) ? Sowing.of(level).describe(level) : "");
    }

    /** Whether the Skarn may do anything at all here. */
    public boolean asleep() {
        return !SkarnConfig.skarn() || level.getDifficulty() == Difficulty.PEACEFUL || level.getGameTime() < hushUntil;
    }

    // ------------------------------------------------------------------ changing

    /** Puts every Skarn in the level to sleep for a while: those about fall to rubble, geodes stop listening. The great bell. */
    public static void hush(ServerLevel level, int ticks) {
        each(level, w -> w.rest(ticks));
    }

    /** The same for the land around a place only: where the Nether and the open land share a level, the other one goes on. */
    public static void hush(ServerLevel level, BlockPos pos, int ticks) {
        at(level, pos).rest(ticks);
    }

    private void rest(int ticks) {
        hushUntil = Math.max(hushUntil, level.getGameTime() + ticks);
        for (NestField n : nests) n.fill = 0;
        waking.unrest = 0;
        swarm.hush();
        setDirty();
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
            NestFields.Plan plan = cinder ? Under.round(level, at.getX(), at.getZ()) : NestFields.round(level.getSeed(), at.getX(), at.getZ(), Home.start(level, at));
            BlockPos centre = plan == null ? at : new BlockPos(plan.x(), cinder ? plan.y() : at.getY(), plan.z());
            if (plan != null) surveyed.add(NestFields.square(plan.x(), plan.z()));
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
        if (n != null && n.geodes.isEmpty() && n.most >= WORTH_IT) beaten(level, n, pos);
        setDirty();
    }

    /** The last geode of a real field: it spills what the Skarn had dug up, and the land has peace from them for some days. */
    private void beaten(ServerLevel level, NestField n, BlockPos pos) {
        ruins.add(new Truce(n.centre, level.getGameTime() + PEACE));
        int g = waking.grade();
        Vec3 at = Vec3.atBottomCenterOf(pos).add(0, 1, 0);
        ItemStack[] hoard = cinder ? new ItemStack[] {new ItemStack(ModItems.SKARN_SHARD.get(), 24 + 12 * g), new ItemStack(Items.QUARTZ, 24 + 8 * g), new ItemStack(Items.GOLD_INGOT, 8 + 8 * g),
                new ItemStack(Items.NETHERITE_SCRAP, 1 + g + n.most / 8), new ItemStack(Items.MAGMA_CREAM, 4 + 2 * g)}
                : new ItemStack[] {new ItemStack(ModItems.SKARN_SHARD.get(), 16 + 12 * g), new ItemStack(Items.RAW_IRON, 24 + 8 * g), new ItemStack(Items.RAW_GOLD, 8 + 8 * g),
                new ItemStack(Items.DIAMOND, 1 + 2 * g + n.most / 6), new ItemStack(Items.EMERALD, 2 + 2 * g)};
        for (ItemStack s : hoard) Block.popResource(level, pos.above(), s);
        ExperienceOrb.award(level, at, 80 + 90 * g + 8 * n.most);
        Sounds.NEST_BEATEN.at(level, pos, 1, 1);
        Warnings.beaten(level, pos, n.most);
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
        Sounds.NEST_STIR.at(level, geode);
        BlockPos target = loudest(n.centre, REACH);
        if (target == null) target = by instanceof Player ? by.blockPosition() : null;
        if (target == null) return;
        Waking.Wave wave = Waking.wave(Math.max(0.05, waking.level), waking.fill(), level.random.nextLong()).times(0.6 * SkarnConfig.swarm());
        attack(target, List.of(n), wave);
    }

    // ------------------------------------------------------------------ attacks

    /** Sends an attack from some fields, in as many columns as its size makes. Returns how many set out. */
    private int attack(BlockPos target, List<NestField> from, Waking.Wave wave) {
        wave = wave.capped(room());
        if (wave.size() == 0 || from.isEmpty()) return 0;
        int n = from.size();
        if (foreseen != null) return Math.min(wave.size(), from.stream().mapToInt(f -> f.size() * EACH).sum());
        double[] x = new double[n], z = new double[n];
        int[] free = new int[n];
        for (int i = 0; i < n; i++) {
            NestField f = from.get(i);
            x[i] = f.centre.getX() + 0.5;
            z[i] = f.centre.getZ() + 0.5;
            free[i] = f.size() * EACH;
        }
        int sent = 0, soonest = Integer.MAX_VALUE;
        List<BlockPos> starts = new ArrayList<>();
        for (Columns.Start s : Columns.plan(target.getX() + 0.5, target.getZ() + 0.5, x, z, free, wave, Swarm.PACE, level.random.nextLong())) {
            double y = height(from, s.x(), s.z(), target);
            swarm.send(target, s.x(), y, s.z(), s.wave(), s.delay());
            BlockPos start = BlockPos.containing(s.x(), y, s.z());
            DinMap.announce(level, start, target, wave.grade());
            sent += s.wave().size();
            starts.add(start);
            soonest = Math.min(soonest, s.delay() + (int) (Math.sqrt(start.distSqr(target)) / Swarm.PACE));
        }
        if (sent > 0) {
            swarm.attackOn(target).told = true;
            Warnings.coming(level, target, starts, sent, soonest, !saidFirst);
            saidFirst = true;
        }
        setDirty();
        return sent;
    }

    /** The height a column sets out at: that of the nearest of its nests in caves, and that of the works where only the ground counts. */
    private double height(List<NestField> from, double x, double z, BlockPos target) {
        double y = target.getY(), best = Double.MAX_VALUE;
        if (cinder) for (NestField f : from) {
            double d = Math.hypot(f.centre.getX() - x, f.centre.getZ() - z);
            if (d >= best) continue;
            best = d;
            y = f.centre.getY();
        }
        return y;
    }

    /**
     * Sends a group of the caller's choice from a nest, as an attack of its own. The nest may be gone by now. Returns how many set out: 0 while
     * the land rests, or where the Skarn are switched off.
     */
    public int begin(ServerLevel level, BlockPos nest, BlockPos target, Waking.Wave wave) {
        if (asleep()) return 0;
        NestField n = byGeode.get(nest);
        if (n != null) return attack(target, List.of(n), wave);
        wave = wave.capped(room());
        if (wave.size() == 0) return 0;
        swarm.send(target, nest.getX() + 0.5, nest.getY(), nest.getZ() + 0.5, wave, 0);
        DinMap.announce(level, nest, target, wave.grade());
        setDirty();
        return wave.size();
    }

    /**
     * Puts a group down at once at a place, without tremors, and sends it to another. Returns how many came. For commands and tests: nothing
     * but the cap limits it.
     */
    public static int spawn(ServerLevel level, BlockPos at, BlockPos target, Waking.Wave wave, double wide) {
        Swarm swarm = at(level, at).swarm;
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
            DinData din = DinData.of(level);
            din.tick(level);
            // Who has never been woken is as soon as somebody is in their land, or something is heard there
            if (level.getGameTime() % 40 == 0) {
                for (ServerPlayer p : level.players()) at(level, p.blockPosition());
                if (din.echo.size() > 0) of(level, true);
            }
            each(level, SkarnWorld::tick);
        }
    }

    private void tick() {
        // With nobody there the game stops turrets, machines and mobs. Then the swarm stands still as well
        if (!runs(level)) return;
        long now = level.getGameTime();
        swarm.tick();
        // Switched off, or peace made, in the middle of an attack: nobody is on the way any more
        if (now % 20 == 0 && (level.getDifficulty() == Difficulty.PEACEFUL || !SkarnConfig.skarn()) && swarm.marching() > 0) swarm.hush();
        if (now % 100 == 0) {
            BlockWounds.fade(level);
            if (swarm.marching() > 0) setDirty();
        }
        // Nobody has built down here yet: they are half as much awake as those above, whenever that will be
        if (cinder && !saidHeard && now % 200 == 30) {
            ServerLevel above = level.dimension() == Level.NETHER ? level.getServer().overworld() : level;
            double than = Growth.AS_ABOVE * of(above, false).waking.level;
            if (waking.level < than) setWaking(than);
        }
        if (now % 200 == 70) {
            for (ServerPlayer p : level.players()) {
                BlockPos works = loudest(p.blockPosition(), cinder ? REACH : 200);
                if (works != null) survey(works, false);
            }
        }
        if (nests.isEmpty()) return;
        // Each field has its turn once a second
        for (int i = (int) (now % 20); i < nests.size(); i += 20) {
            NestField n = nests.get(i);
            if (level.getDifficulty() != Difficulty.PEACEFUL && SkarnConfig.skarn()) n.tick(level, swarm, waking.level, now);
            if (cinder && !n.geodes.isEmpty() && !mended.contains(NestFields.square(n.centre.getX(), n.centre.getZ()))) mend(n);
            if (n.size() > 0) continue;
            // Broken to the last geode: whoever is left has no home
            nests.remove(i);
            n.disband(swarm);
            setDirty();
            break;
        }
        if (now % 20 == 10 && !level.players().isEmpty()) {
            trains(now);
            listen(now, true);
        }
        if (now % 1200 == 610) spread();
    }

    /** A nest of the Nether that was just found: its lode is made whole, as soon as all the land round it is there. */
    private void mend(NestField n) {
        NestFields.Plan plan = Under.round(level, n.centre.getX(), n.centre.getZ());
        if (plan != null) {
            BlockPos middle = new BlockPos(plan.x(), plan.y(), plan.z());
            for (int dy : new int[] {-16, 0, 16}) if (!Chunks.there(level, middle.above(dy), plan.lodeRadius() + 2)) return;
            int laid = CaveLodeFeature.mend(level, plan);
            if (laid > 0) Clamorworks.LOG.debug("{} blocks of the lode at {} were gone and are laid again", laid, middle);
        }
        mended.add(NestFields.square(n.centre.getX(), n.centre.getZ()));
        setDirty();
    }

    /**
     * Takes note of the fields the world has planned within reach of loud works, whether anybody has been there or not. Otherwise who never leaves
     * home would never be found. {@code wait}: also for those that take a moment to work out; else they follow the next time.
     */
    private void survey(BlockPos works, boolean wait) {
        if (asleep() || !(cinder ? Home.nether(level) != null : Home.nests(level))) return;
        for (NestFields.Plan plan : cinder ? Under.around(level, works.getX(), works.getZ(), REACH, wait) : NestFields.around(level.getSeed(), works.getX(), works.getZ(), REACH, Home.start(level, works))) {
            if (!surveyed.add(NestFields.square(plan.x(), plan.z()))) continue;
            NestField n = new NestField(middle(plan, works));
            boolean known = false;
            for (NestField o : nests) known |= o.distance(n.centre) < NestFields.WIDE;
            if (known) continue;
            n.planned = plan.size();
            nests.add(n);
            setDirty();
        }
    }

    /** Where a field that nobody has seen lies. Its height only matters in tall worlds, where land may lie a thousand blocks higher than other land. */
    private BlockPos middle(NestFields.Plan plan, BlockPos works) {
        if (cinder) return new BlockPos(plan.x(), plan.y(), plan.z());
        return new BlockPos(plan.x(), Lands.expected(level, plan.x(), plan.z(), works.getY(), Lands.cubic(level) ? works.getY() : 64), plan.z());
    }

    // ------------------------------------------------------------------ looking ahead

    /** What {@link #forecast} saw: the attacks, in hours from now, and how loud it was at the loudest nest at the end of each hour. */
    public record Forecast(List<Growth.Attack> attacks, double[] loud, int fields) {}

    /** While {@link #forecast} runs: the noise it makes up, and what it has seen. */
    @Nullable
    private DinData trial;
    @Nullable
    private List<Growth.Attack> foreseen;

    /**
     * What would come if works at a place were this loud from now on, hour by hour. Runs the very code that decides it, on noise of its own, in a
     * second or two; nobody is sent, and everything is as before when it is done. For tests and for trying out numbers.
     *
     * @param noise a second, for each hour
     * @param other 0 for the nests of this world; else those that another seed would have put on the same land
     * @param awake how awake they are when it begins; below 0: as they are now
     */
    public Forecast forecast(BlockPos works, double[] noise, int other, double awake) {
        double[] loud = new double[noise.length];
        if (asleep()) return new Forecast(List.of(), loud, 0);
        double level0 = waking.level, unrest0 = waking.unrest;
        boolean heard = saidHeard, first = saidFirst;
        List<Truce> rests = new ArrayList<>(truces);
        if (awake >= 0) {
            waking.level = awake;
            waking.unrest = 0;
        }
        survey(works, true);
        List<NestField> ours = new ArrayList<>(nests);
        if (other != 0) {
            nests.clear();
            BlockPos calm = cinder && Home.nether(level) != null ? Under.calm(Home.nether(level)) : Home.start(level, works);
            for (NestFields.Plan plan : NestFields.around(level.getSeed() + other, works.getX(), works.getZ(), REACH, calm, cinder)) {
                NestField n = new NestField(middle(plan, works));
                n.planned = plan.size();
                nests.add(n);
            }
        }
        double[] fills = new double[nests.size()];
        long[] until = new long[nests.size() * 2];
        for (int i = 0; i < fills.length; i++) {
            fills[i] = nests.get(i).fill;
            until[i * 2] = nests.get(i).restUntil;
            until[i * 2 + 1] = nests.get(i).angryUntil;
        }
        List<Growth.Attack> out = foreseen = new ArrayList<>();
        int fields = nests.size();
        trial = new DinData();
        began = level.getGameTime();
        try {
            for (int s = 0; s < noise.length * 3600; s++) {
                // The noise settles in a few minutes, and then stays what it is for the rest of the hour
                boolean fresh = s % 3600 < 300;
                if (fresh) trial.forward(level, works, noise[s / 3600], cinder);
                listen(began + s * 20L, fresh);
                if (s % 3600 == 3599) for (NestField n : nests) loud[s / 3600] = Math.max(loud[s / 3600], n.rumble);
            }
        } finally {
            foreseen = null;
            trial = null;
            waking.level = level0;
            waking.unrest = unrest0;
            saidHeard = heard;
            saidFirst = first;
            truces.clear();
            truces.addAll(rests);
            for (int i = 0; i < fills.length; i++) {
                nests.get(i).fill = fills[i];
                nests.get(i).restUntil = until[i * 2];
                nests.get(i).angryUntil = until[i * 2 + 1];
            }
            nests.clear();
            nests.addAll(ours);
        }
        return new Forecast(out, loud, fields);
    }

    /** When the forecast that runs began. */
    private long began;

    /**
     * The nests near works at a place have heard enough this moment, and send what they would. Returns how many set out. For tests: this is the same
     * call that noise leads to in the end.
     */
    public int hurry(BlockPos works) {
        if (asleep()) return 0;
        survey(works, true);
        for (int i = 0; i < 20; i++) din().emit(works, 50, cinder);
        NestField first = null;
        for (NestField n : nests) {
            if (n.distance(works) > REACH) continue;
            n.fill = waking.fill();
            if (first == null || n.distance(works) < first.distance(works)) first = n;
        }
        truces.clear();
        int before = swarm.marching();
        if (first != null) call(first, level.getGameTime(), loudest(first.centre, REACH));
        return swarm.marching() - before;
    }

    /**
     * Once a second: nests take in the Din that reaches them, and those that are full send an attack.
     *
     * @param fresh the noise is no longer what it was the last time
     */
    private void listen(long now, boolean fresh) {
        if (asleep()) return;
        DinField field = din().in(cinder);
        waking.timePassed(20);
        truces.removeIf(t -> t.until <= now);
        double full = waking.fill(), stirs = Waking.wakesAt(now, cinder), most = 0;
        NestField ready = null;
        for (NestField n : nests) {
            // Through the ground a nest hears large works from far off, all of them together
            if (fresh) n.rumble = field.rumble(n.centre.getX() >> 4, n.centre.getZ() >> 4);
            double beside = 0;
            for (int i = 0; i < n.ears.length; i += 2) {
                double here = field.at(n.ears[i], n.ears[i + 1]);
                beside = Math.max(beside, here);
                if (here >= stirs) field.absorb(n.ears[i], n.ears[i + 1], here * SWALLOWS);
            }
            double loud = n.rumble + beside;
            // Who only comes through, and be it with a gun or a buggy, is no works: nobody gathers because of that
            BlockPos works = loud < stirs && n.fill < full ? null : works(n.centre);
            double felt = works == null || loud < stirs ? 0 : Waking.feels(loud, cinder);
            most = Math.max(most, felt);
            // In quiet it forgets, slowly
            n.fill = felt > 0 ? Math.min(full * 4, n.fill + Waking.fills(felt)) : Math.max(0, n.fill - 0.05);
            if (!saidHeard && n.fill > full * 0.4) {
                int notice = cinder ? Growth.NOTICE_BELOW : NOTICE;
                // In the Nether the first attack is a real one. So it waits until there is somebody at the works who can be told
                if (works != null && (foreseen != null || Warnings.heard(level, works, n.centre, cinder ? notice / 1200 : 0) || !cinder)) {
                    saidHeard = true;
                    truces.add(new Truce(works, now + notice));
                } else if (cinder) {
                    n.fill = full * 0.4;
                }
            }
            // Works right beside a nest: the guards don't wait for the others
            if (beside >= ROUSES && now >= n.angryUntil && foreseen == null) {
                BlockPos target = loudest(n.centre, 160);
                if (target != null && n.rouse(swarm, target) > 0) n.angryUntil = now + ANGER;
            }
            // One that no works are within reach of must not stand in the way of the others, however full it is from better days
            if (works != null && n.fill >= full && now >= n.restUntil && (ready == null || n.fill > ready.fill)) ready = n;
        }
        waking.stir(most, 1);
        setDirty();
        // Down there the first attack is no small one: a last word when there are five minutes left
        if (cinder && !saidFirst && foreseen == null) for (Truce t : truces) if (t.until - now > SOON - 20 && t.until - now <= SOON) Warnings.soon(level, t.at, SOON / 1200);
        if (ready != null) call(ready, now, works(ready.centre));
    }

    private static final int SOON = 6000;

    /**
     * How near to the middle of a nest a train has to run to be heard there, in blocks; how much of it has to be heard for a party to set out, which
     * is one long train, or a few short ones one after the other, within some 30 blocks; and ticks from one party of a field to the next.
     */
    private static final double EARSHOT = 72, PARTY = 4;
    private static final int PARTIES = 9000;

    /**
     * Trains run past. A nest beside a line hears them whatever else makes noise, and now and then sends a party that takes up rails, breaks signals
     * and is there when the next train comes. A line through land without nests, or some fifty blocks off one, has nothing to fear; one right past a nest
     * has to be guarded, or the nest cleared away.
     */
    private void trains(long now) {
        if (asleep() || swarm.crafted().isEmpty()) return;
        for (NestField n : nests) {
            if (n.size() == 0) continue;
            for (Swarm.Craft c : swarm.crafted()) {
                double pace = c.h.pace(), d = pace < 0.06 || c.body.isRemoved() ? EARSHOT : n.distance(c.body.blockPosition());
                // What flies over is none of their business
                if (d >= EARSHOT || !level.getBlockState(c.body.blockPosition()).is(BlockTags.RAILS) && !level.getBlockState(c.body.blockPosition().below()).is(BlockTags.RAILS)) continue;
                n.hears(c.body.blockPosition(), 0.33 * Math.min(1.2, pace / 0.5) * (1 - d / EARSHOT));
            }
            BlockPos line = n.tracked(PARTY);
            if (line == null || now < n.railsUntil || full()) continue;
            n.railsUntil = now + PARTIES + level.random.nextInt(PARTIES);
            Waking.Wave wave = Waking.wave(Math.max(0.05, waking.level), waking.fill(), level.random.nextLong()).times(0.35 * SkarnConfig.swarm());
            Sounds.NEST_STIR.at(level, n.centre);
            // Next to works that are under attack already they join in there
            boolean alone = !swarm.attacked(line);
            int sent = attack(line, List.of(n), wave);
            if (sent > 0 && alone) swarm.attackOn(line).enough = 8 + sent / 3;
        }
    }

    /** The attack a full field asks for, with its neighbours, unless the works it would go for have just had one. */
    private void call(NestField first, long now, @Nullable BlockPos target) {
        if (target == null) return;
        for (Truce t : truces) {
            if (!t.at.closerThan(target, 128)) continue;
            first.restUntil = Math.min(t.until, now + 600);
            return;
        }
        if (full()) return;
        List<NestField> from = new ArrayList<>();
        double gathered = 0;
        for (NestField n : nests) {
            if (n != first && (n.distance(target) > REACH || n.fill < waking.fill() * 0.3)) continue;
            from.add(n);
            gathered += n.fill;
            n.fill = 0;
            if (foreseen == null) colour(n);
        }
        int sent = attack(target, from, waking.wave(gathered, level.random.nextLong()).times(SkarnConfig.swarm()));
        if (sent > 0 && foreseen != null) foreseen.add(new Growth.Attack((now - began) / 72_000.0, sent, waking.grade()));
        if (sent > 0) truces.add(new Truce(target, now + waking.pause(level.random.nextLong())));
    }

    /** The geodes of a field take on the grade of those they send. */
    private void colour(NestField n) {
        if (cinder) return;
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
            for (NestField n : nests) if (!n.geodes.isEmpty() && n.distance(p.blockPosition()) < AREA) near.add(n);
            if (near.isEmpty()) continue;
            NestField from = near.get(random.nextInt(near.size()));
            boolean grow = from.geodes.size() < 20 && (near.size() >= AREA_CAP + waking.grade() || random.nextBoolean());
            if (!grow && near.size() >= AREA_CAP + waking.grade()) continue;
            double a = random.nextDouble() * Math.PI * 2, r = 110 + random.nextDouble() * 90;
            int x = grow ? from.centre.getX() : from.centre.getX() + (int) (Math.cos(a) * r);
            int z = grow ? from.centre.getZ() : from.centre.getZ() + (int) (Math.sin(a) * r);
            if (!grow && ruined(x, z)) continue;
            int want = grow ? 1 + random.nextInt(3) : 6 + random.nextInt(5);
            int[] at = NestFields.scatter(x, z, want, grow ? 34 : 24, new SplittableRandom(random.nextLong()));
            int made = 0;
            for (int i = 0; i < at.length; i += 2) {
                BlockPos to = new BlockPos(at[i], from.centre.getY(), at[i + 1]);
                if (!Chunks.alive(level, to.getX(), to.getY(), to.getZ()) || calm(to) || crowded(to)) continue;
                BlockPos g = cinder ? GeodeFeature.den(level, to.getX(), to.getY(), to.getZ(), random) : GeodeFeature.put(level, to.getX(), to.getZ(), waking.grade(), random);
                if (g == null) continue;
                geodeFound(g);
                Sounds.NEST_GROW.at(level, g);
                made++;
            }
            if (made > 0) return;
        }
    }

    private boolean calm(BlockPos at) {
        if (!cinder) return GeodeFeature.calm(level, at);
        ServerLevel nether = Home.nether(level);
        // Nor into land of the Nether that isn't theirs
        if (!level.getBiome(at).is(Under.HOME)) return true;
        BlockPos start = nether == null ? null : Under.calm(nether);
        return start != null && Math.hypot(start.getX() - at.getX(), start.getZ() - at.getZ()) < NestFields.CINDER_CALM;
    }

    private boolean ruined(int x, int z) {
        ruins.removeIf(r -> r.until <= level.getGameTime());
        for (Truce r : ruins) if (Math.hypot(r.at.getX() - x, r.at.getZ() - z) < RUIN) return true;
        return false;
    }

    private boolean crowded(BlockPos at) {
        for (BlockPos g : byGeode.keySet()) if (Math.hypot(g.getX() - at.getX(), g.getZ() - at.getZ()) < 7) return true;
        for (ServerPlayer p : level.players()) if (Math.hypot(p.getX() - at.getX(), p.getZ() - at.getZ()) < 48) return true;
        DinData din = DinData.of(level);
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) if (din.works((at.getX() >> 4) + x, (at.getZ() >> 4) + z, cinder)) return true;
        return false;
    }

    // ------------------------------------------------------------------ saving

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putDouble("waking", waking.level);
        tag.putDouble("unrest", waking.unrest);
        tag.putLong("hushUntil", hushUntil);
        tag.putBoolean("saidHeard", saidHeard);
        tag.putBoolean("saidFirst", saidFirst);
        ListTag fields = new ListTag(), columns = new ListTag();
        for (NestField n : nests) fields.add(n.save());
        tag.put("fields", fields);
        if (swarm != null) {
            for (Swarm.Far f : swarm.snapshot()) {
                CompoundTag t = new CompoundTag();
                Spot.put(t, "to", f.attack.target);
                t.putDouble("x", f.x);
                t.putDouble("y", f.y);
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
        tag.putLongArray("surveyed", surveyed.toLongArray());
        tag.putLongArray("mended", mended.toLongArray());
        tag.put("truces", write(truces));
        tag.put("ruins", write(ruins));
        return tag;
    }

    private static ListTag write(List<Truce> list) {
        ListTag out = new ListTag();
        for (Truce r : list) {
            CompoundTag t = new CompoundTag();
            Spot.put(t, "at", r.at);
            t.putLong("until", r.until);
            out.add(t);
        }
        return out;
    }

    private static void read(ListTag list, List<Truce> out) {
        for (int i = 0; i < list.size(); i++) out.add(new Truce(Spot.get(list.getCompound(i), "at"), list.getCompound(i).getLong("until")));
    }

    private static SkarnWorld load(CompoundTag tag, boolean cinder) {
        SkarnWorld w = new SkarnWorld(cinder);
        w.waking.level = Mth.clamp(tag.getDouble("waking"), 0, 1);
        w.waking.unrest = Mth.clamp(tag.getDouble("unrest"), 0, 1000);
        w.hushUntil = tag.getLong("hushUntil");
        ListTag fields = tag.getList("fields", Tag.TAG_COMPOUND), columns = tag.getList("columns", Tag.TAG_COMPOUND);
        for (int i = 0; i < fields.size(); i++) {
            NestField n = NestField.load(fields.getCompound(i));
            if (n.size() == 0) continue;
            w.nests.add(n);
            w.surveyed.add(NestFields.square(n.centre.getX(), n.centre.getZ()));
            for (BlockPos g : n.geodes) w.byGeode.put(g, n);
        }
        for (int i = 0; i < columns.size(); i++) w.saved.add(columns.getCompound(i));
        for (long s : tag.getLongArray("surveyed")) w.surveyed.add(s);
        for (long s : tag.getLongArray("mended")) w.mended.add(s);
        // From a version that knew nothing of this: somebody may have dug where nests were found
        if (!tag.contains("mended")) for (NestField n : w.nests) if (!n.geodes.isEmpty()) w.mended.add(NestFields.square(n.centre.getX(), n.centre.getZ()));
        read(tag.getList("truces", Tag.TAG_COMPOUND), w.truces);
        read(tag.getList("ruins", Tag.TAG_COMPOUND), w.ruins);
        // A world that has seen attacks before this was said needs no lesson
        w.saidHeard = tag.getBoolean("saidHeard") || !tag.contains("saidHeard") && w.waking.level > 0.1;
        w.saidFirst = tag.getBoolean("saidFirst") || !tag.contains("saidFirst") && w.waking.level > 0.1;
        return w;
    }
}
