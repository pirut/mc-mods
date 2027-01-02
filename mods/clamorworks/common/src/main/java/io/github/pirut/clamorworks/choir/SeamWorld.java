package io.github.pirut.clamorworks.choir;

import io.github.pirut.clamorworks.core.book.NetherBook;
import io.github.pirut.clamorworks.core.choir.Dig;
import io.github.pirut.clamorworks.core.choir.Giant;
import io.github.pirut.clamorworks.core.choir.Hide;
import io.github.pirut.clamorworks.core.choir.Seams;
import io.github.pirut.clamorworks.core.gear.Blast;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.gear.ListeningPostBlockEntity;
import io.github.pirut.clamorworks.machine.TuningForkItem;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Awake;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.Nether;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/**
 * The Mother Seams of one level: where they are, or will be, and how each one's Colossus is doing. A seam grows when somebody comes within a few
 * hundred blocks of its place for the first time, out of sight; so there are some in worlds that are older than this mod, too. The Colossus has a body
 * only while somebody is near. Apart from that he is the few numbers here, and mends slowly: unloading the land, or the server, gets nobody anywhere.
 */
public final class SeamWorld extends SavedData {
    private static final String NAME = "clamorworks_seams";
    /** Blocks: within which somebody has to be for the Colossus to have a body. */
    private static final int NEAR = 80;
    private static final int DAY = 24_000;

    enum Stage {
        /** Nobody has been near. */
        PLANNED,
        /** Its hall is being dug; it stands and sleeps; its Colossus is up; it is broken, and the region rests. */
        DUG, ASLEEP, AWAKE, BROKEN
    }

    /** What somebody did in a fight. */
    static final class Part {
        /** Share of its health, and seconds within reach of it. */
        double dealt;
        int seconds;

        /** Took part: did some harm, or stood there long enough to have been in danger. */
        boolean counts() {
            return dealt >= 0.01 || seconds >= 30;
        }
    }

    static final class Seam {
        /** Null for one that somebody has put down. */
        @Nullable
        Seams.Place place;
        /** The middle of its floor, where the block is; null as long as there is none. */
        @Nullable
        BlockPos at;
        Stage stage = Stage.PLANNED;
        /** When it was broken. */
        long since;
        /** Somebody has heard it beat: from then on it is on the map. */
        boolean heard;

        // The Colossus
        double health = 1;
        int phase = 1, people = 1;
        double x, y, z;
        /** When it was last hurt, and up to when it has mended. */
        long hurtAt, seen;
        final Map<UUID, Part> parts = new HashMap<>();
        @Nullable
        Colossus body;
        @Nullable
        HallWork work;
        /** Places that wouldn't do, and ticks for which somebody was too near to begin. */
        private int tries, waits;

        void remember(Colossus c) {
            health = c.hide.health();
            phase = c.phase();
            people = c.hide.people();
            x = c.getX();
            y = c.getY();
            z = c.getZ();
            hurtAt = Math.max(hurtAt, c.hurtAt());
            parts.putAll(c.parts);
        }

        void forget() {
            health = 1;
            phase = people = 1;
            parts.clear();
            body = null;
        }

        int x() {
            return at != null ? at.getX() : place == null ? 0 : place.x();
        }

        int z() {
            return at != null ? at.getZ() : place == null ? 0 : place.z();
        }

        double flat(double x, double z) {
            return Math.hypot(x() - x, z() - z);
        }
    }

    private final List<Seam> seams = new ArrayList<>();
    /** Hearts of players who weren't there any more when they could be given. */
    private final Map<UUID, Integer> owed = new HashMap<>();
    /** Who has been told that something is near. */
    private final Set<UUID> told = new HashSet<>();

    public static SeamWorld of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(SeamWorld::new, SeamWorld::load, DataFixTypes.LEVEL), NAME);
    }

    // ------------------------------------------------------------------ which there are

    /** The seam of a region, planned if nobody has asked for it before; null if that region has none. */
    @Nullable
    private Seam region(ServerLevel level, int squareX, int squareZ) {
        for (Seam s : seams) if (s.place != null && s.place.squareX() == squareX && s.place.squareZ() == squareZ) return s;
        Seams.Place p = place(level, squareX, squareZ, 0);
        if (p == null) return null;
        Seam s = new Seam();
        s.place = p;
        seams.add(s);
        setDirty();
        return s;
    }

    /**
     * Far from where nether land begins for people, and not where the world has a fortress or a bastion, as far as that can be known from the seed. What is
     * really there shows only once the land is: see {@link HallWork}.
     */
    @Nullable
    private static Seams.Place place(ServerLevel level, int squareX, int squareZ, int turn) {
        BlockPos begins = SkarnWorld.startBelow(level, new BlockPos(squareX * Seams.SQUARE + Seams.SQUARE / 2, 64, squareZ * Seams.SQUARE + Seams.SQUARE / 2));
        Seams.Place first = null;
        for (int i = 0; i < 14; i++) {
            Seams.Place p = Seams.at(level.getSeed(), squareX, squareZ, turn + i, begins.getX(), begins.getZ());
            if (p == null) continue;
            if (!taken(level, p)) return p;
            if (first == null) first = p;
        }
        return first;
    }

    /** Chunks from where a fortress begins to its farthest end, and from how far apart such things are no small ones. */
    private static final int FORTRESS = 5, LARGE = 12;

    private static boolean taken(ServerLevel level, Seams.Place p) {
        ChunkGeneratorStructureState state = SkarnWorld.maker(level).getChunkSource().getGeneratorState();
        int cx = p.x() >> 4, cz = p.z() >> 4, reach = Seams.REACH / 16 + FORTRESS;
        for (Holder<StructureSet> set : state.possibleStructureSets()) {
            if (!(set.value().placement() instanceof RandomSpreadStructurePlacement spread) || spread.spacing() < LARGE) continue;
            for (int i = 0; i < 9; i++) {
                ChunkPos at = spread.getPotentialStructureChunk(state.getLevelSeed(), cx + (i % 3 - 1) * spread.spacing(), cz + (i / 3 - 1) * spread.spacing());
                if (Math.abs(at.x - cx) <= reach && Math.abs(at.z - cz) <= reach && spread.isStructureChunk(state, at.x, at.z)) return true;
            }
        }
        return false;
    }

    /** The nearest one that stands or will stand, in nether land near somebody; null if there is none within two regions. */
    @Nullable
    Seam nearest(ServerLevel level, BlockPos from) {
        Seam best = null;
        int sx = Seams.square(from.getX()), sz = Seams.square(from.getZ());
        for (int x = sx - 1; x <= sx + 1; x++) {
            for (int z = sz - 1; z <= sz + 1; z++) {
                Seam s = region(level, x, z);
                if (s != null && s.stage != Stage.BROKEN && (best == null || s.flat(from.getX(), from.getZ()) < best.flat(from.getX(), from.getZ()))) best = s;
            }
        }
        for (Seam s : seams) if (s.place == null && s.stage != Stage.BROKEN && (best == null || s.flat(from.getX(), from.getZ()) < best.flat(from.getX(), from.getZ()))) best = s;
        return best;
    }

    /** The seam whose block stands at a place. One that somebody has put down themselves is taken on as it is. */
    private Seam with(BlockPos at) {
        for (Seam s : seams) if (at.equals(s.at)) return s;
        Seam s = new Seam();
        s.at = at.immutable();
        s.stage = Stage.ASLEEP;
        seams.add(s);
        setDirty();
        return s;
    }

    /** How the seam whose block stands at a place is doing. */
    Stage stage(BlockPos at) {
        return with(at).stage;
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll(MinecraftServer server) {
        if (!server.tickRateManager().runsNormally()) return;
        for (ServerLevel level : server.getAllLevels()) {
            Deafened.tick(level);
            SeamWorld w = of(level);
            // Whoever earned a heart may be somewhere else by now
            if (!w.owed.isEmpty() && level.getGameTime() % 20 == 11) w.pay(level);
            w.bodies(level);
            if (Awake.awake(level)) w.tick(level);
        }
    }

    /**
     * Also where nobody is any more: a Colossus that is gone, by command, or whose land has gone to sleep under him goes on as numbers. The game doesn't take
     * away those it doesn't save; they would stand there unmoved, hurt as they are, until somebody came back.
     */
    private void bodies(ServerLevel level) {
        for (Seam s : seams) {
            Colossus c = s.body;
            if (c == null || !c.isRemoved() && Terrain.lives(level, c.getX(), c.getY(), c.getZ())) continue;
            s.body = null;
            if (c.isRemoved()) continue;
            if (s.stage == Stage.AWAKE && !c.isDeadOrDying()) s.remember(c);
            c.discard();
            setDirty();
        }
    }

    private void tick(ServerLevel level) {
        long now = level.getGameTime();
        for (Seam s : seams) if (s.stage == Stage.DUG) dig(level, s);
        if (now % 20 != 7) return;
        boolean resting = !AllSettings.SKARN.on() || level.getDifficulty() == Difficulty.PEACEFUL;
        if (!resting) {
            Map<Seam, Double> wanted = new HashMap<>();
            for (ServerPlayer p : level.players()) if (!p.isSpectator() && Nether.at(level, p.blockPosition())) approach(level, p, wanted);
            wanted.forEach((s, y) -> ready(level, s, y));
        }
        for (Seam s : seams) {
            switch (s.stage) {
                case ASLEEP -> beat(level, s, now);
                case AWAKE -> second(level, s, now);
                case BROKEN -> {
                    if (s.place != null && now - s.since > (long) AllSettings.SEAM_DAYS.whole() * DAY) again(level, s);
                }
                default -> {}
            }
        }
        // One that somebody put down is forgotten with its block
        seams.removeIf(s -> s.place == null && s.stage == Stage.BROKEN && s.at != null && Chunks.state(level, s.at) != null && !(Chunks.state(level, s.at).getBlock() instanceof MotherSeamBlock));
    }

    /** Somebody is on the way: the land of a seam has to be ready before they see it. {@code wanted}: those, and the height at which somebody comes. */
    private void approach(ServerLevel level, ServerPlayer p, Map<Seam, Double> wanted) {
        Seam s = nearest(level, p.blockPosition());
        if (s == null || s.place == null) return;
        double d = s.flat(p.getX(), p.getZ());
        if (s.stage == Stage.ASLEEP && d < 110 && told.add(p.getUUID())) {
            s.heard = true;
            setDirty();
            p.displayClientMessage(Txt.of("seam.near", "Something beats in the rock to the %s. Slowly.", TuningForkItem.way(s.x() - p.getX(), s.z() - p.getZ())).withStyle(ChatFormatting.GOLD), false);
        }
        if (d > 300) told.remove(p.getUUID());
        if (s.stage == Stage.PLANNED && d <= (finds(p) ? Dig.COMES_KNOWN : Dig.COMES)) wanted.putIfAbsent(s, p.getY());
    }

    /** Once a second: has the land of a seam loaded and chooses the floor for it. */
    private void ready(ServerLevel level, Seam s, double near) {
        if (nearest(level, s.place.x(), near, s.place.z()) < Dig.BEGINS) {
            // Not before their eyes. If they stay, it is their land
            if ((s.waits += 20) > Dig.PATIENCE) elsewhere(level, s);
            return;
        }
        // Where a level has several lands its floor is looked for all over the height of the lowest one: that has to be there, whatever height they are at
        int y = Mth.floor(near), around = Lands.cubic(level) ? Lands.height(level, Lands.at(level, y)) : y;
        BlockPos mid = new BlockPos(s.place.x(), around, s.place.z());
        int reach = Seams.REACH / 16 + 2;
        level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(mid), reach, mid);
        Chunks.keep(level, "clamorworks:seam " + mid.getX() + " " + mid.getZ(), 300, mid, reach);
        for (int x = -Seams.REACH; x <= Seams.REACH; x += 16) {
            for (int z = -Seams.REACH; z <= Seams.REACH; z += 16) {
                if (!Chunks.there(level, mid.offset(x, 0, z)) || !Chunks.there(level, mid.offset(x, -56, z)) || !Chunks.there(level, mid.offset(x, 60, z))) return;
            }
        }
        BlockPos at = floor(level, mid);
        if (at == null) {
            elsewhere(level, s);
            return;
        }
        s.at = at;
        s.stage = Stage.DUG;
        setDirty();
    }

    /** The best floor for a hall round a column, in nether land near a height; null if there is no nether land. */
    @Nullable
    static BlockPos floor(ServerLevel level, BlockPos mid) {
        int around = Lands.cubic(level) ? Lands.height(level, Lands.at(level, mid)) : (Lands.bottom(level) + Math.min(Lands.top(level), Lands.bottom(level) + 128)) / 2;
        int low = Math.max(Lands.bottom(level) + 8, around - 56), high = Math.min(Lands.top(level) - 4, around + 60);
        BlockPos best = null;
        double bestWorth = -100;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 9; i++) {
            int x = mid.getX() + (i % 3 - 1) * 18, z = mid.getZ() + (i / 3 - 1) * 18, open = 0;
            for (int y = high; y > low; y--) {
                BlockState s = level.getBlockState(p.set(x, y, z));
                if (s.getFluidState().isEmpty() && s.getCollisionShape(level, p).isEmpty()) {
                    open++;
                    continue;
                }
                if (open >= 4 && y + 1 + Seams.HIGH + 3 < high && Nether.at(level, p)) {
                    double worth = Seams.worth(open, !s.getFluidState().isEmpty()) - Math.abs(y - around) * 0.1;
                    if (worth > bestWorth) {
                        bestWorth = worth;
                        best = new BlockPos(x, y + 1, z);
                    }
                }
                open = 0;
            }
        }
        // All rock: then in the middle of it
        if (best == null && Nether.at(level, mid.atY(around - 8)) && around - 8 + Seams.HIGH + 3 < high) best = mid.atY(around - 8);
        return best;
    }

    /** Blocks, flat, from a place to whoever is nearest to it, in the same land. */
    private static double nearest(ServerLevel level, double x, double y, double z) {
        double best = Double.MAX_VALUE;
        for (ServerPlayer p : level.players()) if (!p.isSpectator() && Math.abs(p.getY() - y) < 128) best = Math.min(best, Math.hypot(p.getX() - x, p.getZ() - z));
        return best;
    }

    private void dig(ServerLevel level, Seam s) {
        if (s.at == null) return;
        if (s.work == null) s.work = new HallWork(s.at, hall(level, s.at));
        HallWork.State now = s.work.work(level, nearest(level, s.at.getX(), s.at.getY(), s.at.getZ()));
        switch (now) {
            case LEAVES -> elsewhere(level, s);
            case DONE -> {
                s.work = null;
                s.stage = Stage.ASLEEP;
                s.forget();
                setDirty();
            }
            case WORKS -> {
                if (level.getGameTime() % 100 == 0) {
                    level.getChunkSource().addRegionTicket(TicketType.PORTAL, new ChunkPos(s.at), Seams.REACH / 16 + 2, s.at);
                    Chunks.keep(level, "clamorworks:seam " + s.at.getX() + " " + s.at.getZ(), 300, s.at, Seams.REACH / 16 + 2);
                }
            }
            default -> {}
        }
    }

    /** It can't grow there: no nether land, or somebody's home. Then somewhere else in the region; after some tries there is none for now. */
    private void elsewhere(ServerLevel level, Seam s) {
        Seams.Place next = s.place == null || s.tries++ > 20 ? null : place(level, s.place.squareX(), s.place.squareZ(), s.place.turn() + 1);
        if (next != null) {
            s.place = next;
            s.stage = Stage.PLANNED;
        } else {
            s.stage = Stage.BROKEN;
            s.since = level.getGameTime();
        }
        s.at = null;
        s.work = null;
        s.waits = 0;
        s.heard = false;
        setDirty();
    }

    /** The number the shape of a hall comes from. */
    private static long hall(ServerLevel level, BlockPos at) {
        return level.getSeed() ^ at.hashCode() * 31L;
    }

    /** It can be heard from some way off, the nearer the faster. */
    private void beat(ServerLevel level, Seam s, long now) {
        if (s.at == null) return;
        double near = Double.MAX_VALUE;
        for (ServerPlayer p : level.players()) near = Math.min(near, Math.sqrt(s.at.distToCenterSqr(p.position())));
        if (near > 64 || (now / 20 + s.at.getX()) % (near < 16 ? 2 : near < 32 ? 3 : 4) != 0) return;
        Sounds.SEAM_BEAT.at(level, s.at.above(2));
    }

    // ------------------------------------------------------------------ the fight

    /** Somebody, or something, has hurt a seam that sleeps. */
    void struck(ServerLevel level, BlockPos at, @Nullable LivingEntity by) {
        Seam s = with(at);
        if (s.stage != Stage.ASLEEP || s.at == null || !AllSettings.SKARN.on() || level.getDifficulty() == Difficulty.PEACEFUL) return;
        s.forget();
        Vec3 mid = Vec3.atBottomCenterOf(at), to = by == null ? mid.add(0, 0, 9) : mid.add(by.position().subtract(mid).multiply(1, 0, 1).normalize().scale(9));
        Vec3 stands = Colossus.spot(level, to, 0, 4);
        if (stands == null) stands = Colossus.spot(level, mid, 7, 12);
        if (!body(level, s, stands == null ? to : stands, Giant.Move.RISE)) return;
        s.stage = Stage.AWAKE;
        Sounds.SEAM_SHUT.at(level, at);
        SkarnWorld.at(level, at).rouse(at, 30, by);
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(mid) < 120 * 120) p.displayClientMessage(Txt.of("seam.wakes", "The rock splits. The Colossus stands up.").withStyle(ChatFormatting.RED), false);
        }
        setDirty();
    }

    private boolean body(ServerLevel level, Seam s, Vec3 at, Giant.Move as) {
        Colossus c = Colossus.make(level, at.x, at.y, at.z);
        if (c == null) return false;
        c.seam = s;
        c.parts.putAll(s.parts);
        c.as(s.health, s.phase, s.people);
        if (!level.addFreshEntity(c)) return false;
        c.begin(as);
        s.body = c;
        s.hurtAt = Math.max(s.hurtAt, level.getGameTime());
        s.remember(c);
        return true;
    }

    private void second(ServerLevel level, Seam s, long now) {
        setDirty();
        if (s.body != null) {
            if (!s.body.isDeadOrDying()) s.remember(s.body);
            s.seen = now;
            return;
        }
        if (!AllSettings.SKARN.on() || level.getDifficulty() == Difficulty.PEACEFUL) return;
        Vec3 was = new Vec3(s.x, s.y, s.z), home = s.at == null ? was : Vec3.atBottomCenterOf(s.at);
        for (ServerPlayer p : level.players()) {
            if (!p.isAlive() || p.isSpectator() || p.isCreative()) continue;
            Vec3 at = p.distanceToSqr(was) < NEAR * NEAR ? was : p.distanceToSqr(home) < 40 * 40 ? home : null;
            if (at == null || !Chunks.alive(level, at.x, at.y, at.z)) continue;
            Vec3 stands = Colossus.spot(level, at, 0, 8);
            body(level, s, stands == null ? at : stands, Giant.Move.GATHER);
            return;
        }
        // By the clock, not by the second: a level without anybody in it stands still, and that is no help to them either
        long since = Math.max(s.seen, s.hurtAt + Hide.GRACE * 20L);
        if (now <= since) return;
        s.health = Math.min(1, s.health + (now - since) / 20.0 * Hide.MENDS);
        s.seen = now;
        s.phase = s.health > Hide.PHASES[0] ? 1 : s.health > Hide.PHASES[1] ? 2 : 3;
        if (s.health < 1) return;
        // Whole again, and nobody there: he lies down, and it opens
        s.forget();
        s.stage = Stage.ASLEEP;
    }

    /**
     * He has fallen. Everybody who took part gets a heart of their own. One for all would make friends quarrel over who builds the stand and who the
     * ship, and would make every friend brought along a loss; and each of them has made him tougher by more than half, so each heart is paid for.
     * If nobody was there, because long guns did it alone, one lies where the seam was.
     */
    void fell(ServerLevel level, Colossus c) {
        Seam s = c.seam;
        Set<Integer> teams = new HashSet<>();
        int hearts = 0;
        for (Map.Entry<UUID, Part> e : c.parts.entrySet()) {
            if (!e.getValue().counts()) continue;
            hearts++;
            owed.merge(e.getKey(), 1, Integer::sum);
            teams.add(Teams.team(level.getServer(), e.getKey()));
        }
        if (teams.isEmpty()) {
            List<BlockEntity> guns = Deafened.turrets(level, c.position(), 160);
            teams.add(guns.isEmpty() ? Teams.EVERYONE : Teams.team(guns.get(0)));
        }
        for (int t : teams) Teams.research(level.getServer(), t).deed(level.getServer(), NetherBook.COLOSSUS);
        Vec3 at = s != null && s.at != null ? Vec3.atBottomCenterOf(s.at).add(0, 1, 0) : c.position();
        if (hearts == 0) {
            ItemEntity heart = new ItemEntity(level, at.x, at.y + 1, at.z, new ItemStack(ChoirContent.SEAM_HEART.get()));
            heart.setUnlimitedLifetime();
            heart.setDeltaMovement(0, 0.3, 0);
            level.addFreshEntity(heart);
        }
        ExperienceOrb.award(level, c.position().add(0, 1, 0), 1200);
        Component line = Txt.of("seam.falls", "The Colossus has fallen").withStyle(ChatFormatting.GOLD);
        for (ServerPlayer p : level.players()) if (p.distanceToSqr(c) < 200 * 200) p.displayClientMessage(line, false);
        if (s != null) {
            s.stage = Stage.BROKEN;
            s.since = level.getGameTime();
            s.forget();
            if (s.at != null && level.getBlockEntity(s.at) instanceof MotherSeamBlockEntity seam) seam.burst(level);
        }
        setDirty();
    }

    private void pay(ServerLevel level) {
        for (Iterator<Map.Entry<UUID, Integer>> i = owed.entrySet().iterator(); i.hasNext(); ) {
            Map.Entry<UUID, Integer> e = i.next();
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(e.getKey());
            if (p == null || !p.isAlive() || p.isSpectator()) continue;
            i.remove();
            setDirty();
            ItemStack hearts = new ItemStack(ChoirContent.SEAM_HEART.get(), e.getValue());
            if (!p.getInventory().add(hearts)) p.drop(hearts, false);
            p.displayClientMessage(Txt.of("seam.heart", "What beat in the rock beats in your hand now: a Seam Heart").withStyle(ChatFormatting.AQUA), false);
            Works.made(p.serverLevel(), ChoirContent.SEAM_HEART.get(), e.getValue());
        }
    }

    /** The region has rested long enough. The next one grows somewhere else in it. */
    private void again(ServerLevel level, Seam s) {
        Seams.Place next = place(level, s.place.squareX(), s.place.squareZ(), s.place.turn() + 1);
        if (next == null) return;
        s.place = next;
        s.at = null;
        s.tries = s.waits = 0;
        s.heard = false;
        s.stage = Stage.PLANNED;
        s.forget();
        setDirty();
    }

    /** Its block is gone in some other way: a command, or a hand in creative. */
    void gone(ServerLevel level, BlockPos at) {
        for (Seam s : seams) {
            if (!at.equals(s.at) || s.stage == Stage.BROKEN) continue;
            if (s.body != null) s.body.discard();
            s.forget();
            s.stage = Stage.BROKEN;
            s.since = level.getGameTime();
            setDirty();
        }
    }

    /** Whether a nest is a Mother Seam that is shut: nothing that hits it does any harm until its Colossus has fallen. Also where its land isn't there. */
    public static boolean shut(ServerLevel level, BlockPos nest) {
        for (Seam s : of(level).seams) if (nest.equals(s.at)) return s.stage == Stage.AWAKE || s.stage == Stage.BROKEN;
        return false;
    }

    /** What a long gun should fire at before anything else: a Colossus that is up, where he will be when the shell gets there. Null if none is in reach. */
    @Nullable
    public static Vec3 aim(ServerLevel level, Vec3 from, double near, double far) {
        for (Seam s : of(level).seams) {
            if (s.body == null) continue;
            double d = Math.hypot(s.body.getX() - from.x, s.body.getZ() - from.z);
            if (d < near || d > far) continue;
            Vec3 at = s.body.soon(Blast.flight(d));
            if (at != null) return at;
        }
        return null;
    }

    // ------------------------------------------------------------------ finding it

    /** Blocks within which a listening post hears one, and a fork points to it without any research. */
    private static final int POST_HEARS = 450, FORK_HEARS = 160;

    /** Whether somebody's research lets them know of seams nobody has been to. */
    private static boolean finds(ServerPlayer p) {
        return Teams.research(p).bonus(NetherBook.SEAM_FINDER) > 0;
    }

    /** For the works map: those the land is known for, those a listening post hears, and with the right research all near somebody. */
    static void map(ServerLevel level, Works.MapSink out) {
        SeamWorld w = of(level);
        Set<Seam> known = new HashSet<>();
        for (ServerPlayer p : level.players()) {
            if (!Nether.at(level, p.blockPosition()) || !finds(p)) continue;
            Seam s = w.nearest(level, p.blockPosition());
            if (s != null) known.add(s);
        }
        for (Seam s : w.seams) {
            if (s.stage == Stage.BROKEN || !out.sees(s.x(), s.z())) continue;
            if (!known.contains(s) && !s.heard && !ListeningPostBlockEntity.hears(level, s.x(), s.z(), POST_HEARS)) continue;
            boolean up = s.stage == Stage.AWAKE;
            out.mark(up ? s.x : s.x(), up ? s.z : s.z(), Float.NaN, up ? 0xFFFF5A2A : 0xFF8FF0DF, up ? Txt.of("seam.map_up", "The Colossus") : Txt.of("seam.map", "Mother Seam"));
        }
    }

    /** What a tuning fork says of it, or null. */
    @Nullable
    public static Component fork(ServerPlayer p) {
        ServerLevel level = p.serverLevel();
        if (!Nether.at(level, p.blockPosition())) return null;
        Seam s = of(level).nearest(level, p.blockPosition());
        if (s == null) return null;
        double dx = s.x() - p.getX(), dz = s.z() - p.getZ(), d = Math.hypot(dx, dz);
        if (d > FORK_HEARS && !finds(p)) return null;
        return Txt.of("fork.seam", "Something large beats %s blocks %s", Mth.floor(d / 10) * 10, TuningForkItem.way(dx, dz)).withStyle(ChatFormatting.AQUA);
    }

    // ------------------------------------------------------------------ for the demo and for commands

    /** A seam at a place, block and all, without a hall. */
    public static void plant(ServerLevel level, BlockPos at) {
        level.setBlock(at, ChoirContent.MOTHER_SEAM.get().defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL);
        of(level).with(at);
    }

    /** One line of words and numbers about the nearest one, for operators. */
    public static String describe(ServerLevel level, BlockPos from) {
        if (!Nether.at(level, from)) return "nether=false. Mother Seams lie in nether land: ask there";
        Seam s = of(level).nearest(level, from);
        if (s == null) return "none near";
        return "x=" + s.x() + " z=" + s.z() + (s.at == null ? "" : " y=" + s.at.getY()) + " away=" + Math.round(s.flat(from.getX(), from.getZ())) + " state=" + s.stage.name().toLowerCase(java.util.Locale.ROOT)
                + (s.stage == Stage.AWAKE ? " health=" + Math.round(s.health * 100) + "% phase=" + s.phase + " body=" + (s.body != null) : "");
    }

    /**
     * Makes the nearest seam ready as if somebody were on the way to it; call it now and then until {@link #state} there says "asleep". The level has to
     * tick: with nobody in it, one of its chunks has to be forced. Returns its middle, 0 high as long as it has none; null if there is none near.
     */
    @Nullable
    public static BlockPos grow(ServerLevel level, BlockPos near) {
        SeamWorld w = of(level);
        Seam s = w.nearest(level, near);
        if (s == null) return null;
        if (s.stage == Stage.PLANNED) w.ready(level, s, near.getY());
        return s.at != null ? s.at : new BlockPos(s.x(), 0, s.z());
    }

    /** Whether somebody lives where a hall is, or would be. Looks at all of it in one go: for tests. */
    public static boolean lived(ServerLevel level, BlockPos at) {
        return HallWork.lived(level, at, hall(level, at));
    }

    /** How many places the nearest seam has had: 0 for its first. */
    public static int turn(ServerLevel level, BlockPos near) {
        Seam s = of(level).nearest(level, near);
        return s == null || s.place == null ? 0 : s.place.turn();
    }

    /**
     * Looks at a hall that is done, one column in nine: places that should be open and are; those that should be; fluid in them; floor that holds;
     * floor that should; geodes that stand; geodes that should.
     */
    public static int[] survey(ServerLevel level, BlockPos at) {
        Seams shape = new Seams(hall(level, at));
        int[] n = new int[7];
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        List<int[]> geodes = shape.geodes(hall(level, at));
        for (int x = -Seams.REACH; x <= Seams.REACH; x += 3) {
            for (int z = -Seams.REACH; z <= Seams.REACH; z += 3) {
                double inner = shape.roof(x, z, 0);
                if (inner < 0) continue;
                for (int y = -1; y <= inner; y++) {
                    BlockState s = level.getBlockState(p.setWithOffset(at, x, y, z));
                    if (y < 0) {
                        n[4]++;
                        if (!s.getCollisionShape(level, p).isEmpty()) n[3]++;
                        continue;
                    }
                    n[1]++;
                    if (!s.getFluidState().isEmpty()) n[2]++;
                    // Nests stand in it
                    else if (Terrain.top(level, p, s) <= 0) n[0]++;
                }
            }
        }
        n[6] = geodes.size();
        for (int[] g : geodes) if (level.getBlockState(p.setWithOffset(at, g[0], 0, g[1])).getBlock() instanceof io.github.pirut.clamorworks.skarn.GeodeBlock) n[5]++;
        return n;
    }

    /** "asleep", "awake, 0.53 left" ...; null if there is no seam there. */
    @Nullable
    public static String state(ServerLevel level, BlockPos at) {
        for (Seam s : of(level).seams) if (at.equals(s.at)) return s.stage.name().toLowerCase(java.util.Locale.ROOT) + (s.stage == Stage.AWAKE ? ":" + Math.round(s.health * 100) : "");
        return null;
    }

    // ------------------------------------------------------------------ saving

    private static SeamWorld load(CompoundTag tag, HolderLookup.Provider registries) {
        SeamWorld w = new SeamWorld();
        ListTag list = tag.getList("seams", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            Seam s = new Seam();
            if (t.contains("turn")) s.place = new Seams.Place(t.getInt("sx"), t.getInt("sz"), t.getInt("turn"), t.getInt("px"), t.getInt("pz"));
            if (t.contains("at")) s.at = Spot.get(t, "at");
            s.stage = Stage.values()[Mth.clamp(t.getInt("stage"), 0, Stage.values().length - 1)];
            s.since = t.getLong("since");
            s.heard = t.getBoolean("heard");
            s.health = t.contains("health") ? Mth.clamp(t.getDouble("health"), 0.001, 1) : 1;
            s.phase = Mth.clamp(t.getInt("phase"), 1, 3);
            s.people = Math.max(1, t.getInt("people"));
            s.x = t.getDouble("x");
            s.y = t.getDouble("y");
            s.z = t.getDouble("z");
            s.hurtAt = t.getLong("hurt");
            s.seen = t.getLong("seen");
            ListTag parts = t.getList("parts", Tag.TAG_COMPOUND);
            for (int k = 0; k < parts.size(); k++) {
                CompoundTag p = parts.getCompound(k);
                if (!p.hasUUID("who")) continue;
                Part part = new Part();
                part.dealt = p.getDouble("dealt");
                part.seconds = p.getInt("seconds");
                s.parts.put(p.getUUID("who"), part);
            }
            if (s.place != null || s.at != null) w.seams.add(s);
        }
        ListTag owed = tag.getList("owed", Tag.TAG_COMPOUND);
        for (int i = 0; i < owed.size(); i++) if (owed.getCompound(i).hasUUID("who")) w.owed.put(owed.getCompound(i).getUUID("who"), Math.max(1, owed.getCompound(i).getInt("n")));
        return w;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Seam s : seams) {
            CompoundTag t = new CompoundTag();
            if (s.place != null) {
                t.putInt("sx", s.place.squareX());
                t.putInt("sz", s.place.squareZ());
                t.putInt("turn", s.place.turn());
                t.putInt("px", s.place.x());
                t.putInt("pz", s.place.z());
            }
            if (s.at != null) Spot.put(t, "at", s.at);
            t.putInt("stage", s.stage.ordinal());
            t.putLong("since", s.since);
            if (s.heard) t.putBoolean("heard", true);
            if (s.stage == Stage.AWAKE) {
                t.putDouble("health", s.health);
                t.putInt("phase", s.phase);
                t.putInt("people", s.people);
                t.putDouble("x", s.x);
                t.putDouble("y", s.y);
                t.putDouble("z", s.z);
                t.putLong("hurt", s.hurtAt);
                t.putLong("seen", s.seen);
                ListTag parts = new ListTag();
                s.parts.forEach((who, part) -> {
                    CompoundTag p = new CompoundTag();
                    p.putUUID("who", who);
                    p.putDouble("dealt", part.dealt);
                    p.putInt("seconds", part.seconds);
                    parts.add(p);
                });
                t.put("parts", parts);
            }
            list.add(t);
        }
        tag.put("seams", list);
        ListTag out = new ListTag();
        owed.forEach((who, n) -> {
            CompoundTag t = new CompoundTag();
            t.putUUID("who", who);
            t.putInt("n", n);
            out.add(t);
        });
        tag.put("owed", out);
        return tag;
    }
}
