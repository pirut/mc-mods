package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Step;
import io.github.pirut.lib.Net;
import io.github.pirut.lib.Stores;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * What one team has researched: one of these for "Everyone" and one for each team that was founded. Ask {@link Teams} for the right one:
 * <ul>
 * <li>{@code Teams.research(level, pos)} or {@code Teams.research(blockEntity)} for anything built: machines, arms, turrets, towers
 * <li>{@code Teams.research(player)} for a player's own guns, hands and screens
 * </ul>
 * {@link #get} is only what Everyone has.
 *
 * <p>Saved with the overworld; sent to the team's players when they join and whenever it changes. Change it only through the methods here, so it is
 * saved and sent.
 */
public final class TechState extends SavedData {
    private static final String NAME = "clamorworks_tech";
    /** Progress alone is sent at most this often, in ticks. */
    private static final int PROGRESS_EVERY = 10;

    private final Research research = new Research();
    /** Counts up when a tech is finished, picked or forgotten. */
    private int version = 1;
    private boolean progressed;
    private final int team;

    /** What each connection has seen: of which team, and its version. Keyed by connection, so a player who rejoins is sent everything again. */
    private record Seen(TechState of, int version, TeamBook.Team team, String name, int color) {
        boolean still(TechState s, TeamBook.Team t) {
            return of == s && version == s.version && team == t && (t == null || name.equals(t.name()) && color == t.color());
        }
    }

    private static final Map<Object, Seen> SEEN = new WeakHashMap<>();

    private TechState(int team) {
        this.team = team;
    }

    /** The last answers, by the team's number: every machine with a recipe asks every tick. */
    private static MinecraftServer cachedFor;
    private static TechState[] cached = new TechState[4];

    /** Everyone's. Server thread only. */
    public static TechState get(MinecraftServer server) {
        return of(server, TeamBook.EVERYONE);
    }

    /** That of a team. Server thread only. */
    public static TechState of(MinecraftServer server, int team) {
        if (cachedFor != server) {
            cached = new TechState[4];
            cachedFor = server;
        }
        if (team >= cached.length) cached = Arrays.copyOf(cached, team * 2);
        TechState s = cached[team];
        if (s == null) {
            // Everyone's is the file that was there before there were teams
            s = cached[team] = Stores.get(server, team == TeamBook.EVERYONE ? NAME : NAME + "_" + team, () -> new TechState(team), (tag, registries) -> load(tag, team));
        }
        return s;
    }

    /** The number of the team this is of. */
    public int team() {
        return team;
    }

    static void stopped(MinecraftServer server) {
        cachedFor = null;
        cached = new TechState[4];
        SEEN.clear();
        Furnaces.stopped();
        Crafts.stopped();
    }

    /** {@link Research#bonus}, remembered until something is finished: every machine asks. */
    private final Map<String, Double> bonuses = new HashMap<>();

    public double bonus(String key) {
        return bonuses.computeIfAbsent(key, research::bonus);
    }

    /** For reading. To change it, call {@link #start}, {@link #work} or {@link #finish}. */
    public Research research() {
        return research;
    }

    public boolean has(String tech) {
        return tech == null || research.has(tech);
    }

    public boolean unlocked(Recipe recipe) {
        return recipe != null && has(recipe.tech());
    }

    /** Picks the tech to research next. False if it is done, unknown, or something it needs is missing. */
    public boolean start(String id) {
        if (!research.start(id)) return false;
        changed();
        return true;
    }

    /** Adds research progress, in units of the current tech. Tells everyone when it finishes. */
    public void work(MinecraftServer server, double units) {
        String current = research.current;
        if (current == null) return;
        boolean done = research.work(units);
        setDirty();
        if (done) {
            changed();
            announce(server, TechTree.byId(current));
            for (ServerPlayer p : Teams.online(server, team)) Step.RESEARCH.to(p);
        } else {
            progressed = true;
        }
    }

    /** A great bell was rung. Returns how often that has happened in this world. */
    int rang() {
        research.rings++;
        changed();
        return research.rings;
    }

    /** Somebody has done what a step asks for instead of cards ({@link TechTree#deed}): it counts, whatever else is missing. Tells everyone, the first time. */
    public void deed(MinecraftServer server, String id) {
        if (TechTree.deed(id) == null || research.done.contains(id)) return;
        finish(id);
        announce(server, TechTree.byId(id));
    }

    /** Marks a tech as done at once (demo world, operators). */
    public void finish(String id) {
        if (TechTree.byId(id) == null || !research.done.add(id)) return;
        research.aside.remove(id);
        if (id.equals(research.current)) {
            research.current = null;
            research.progress = 0;
        }
        changed();
    }

    /** Marks everything as done. */
    public void finishAll() {
        for (Tech t : TechTree.all()) research.done.add(t.id());
        research.aside.clear();
        research.current = null;
        research.progress = 0;
        changed();
    }

    /** Forgets all research. */
    public void reset() {
        research.done.clear();
        research.aside.clear();
        research.levels.clear();
        research.rings = 0;
        research.current = null;
        research.progress = 0;
        changed();
    }

    private void changed() {
        bonuses.clear();
        version++;
        setDirty();
    }

    private void announce(MinecraftServer server, Tech tech) {
        if (tech == null) return;
        Component line = Txt.of("tech.finished", "The reckoners have worked it out: %s",
                Component.literal(TechTree.endless(tech.id()) ? tech.name() + " " + research.level(tech.id()) : tech.name()).withStyle(ChatFormatting.GOLD));
        Clamorworks.LOG.info("{}: {}", Teams.name(server, team).getString(), line.getString());
        for (ServerPlayer p : Teams.online(server, team)) {
            p.sendSystemMessage(line);
            Sounds.NOTICE_RESEARCH.to(p);
        }
    }

    // ------------------------------------------------------------------ sending

    /** Every server tick: each player is told of their own team's. */
    static void tick(MinecraftServer server) {
        if (server.getPlayerList().getPlayerCount() == 0) return;
        boolean again = server.getTickCount() % PROGRESS_EVERY == 0;
        Map<TechState, CompoundTag> written = new IdentityHashMap<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            TechState s = Teams.research(p);
            Seen seen = SEEN.get(p.connection);
            TeamBook.Team t = Teams.book(server).team(s.team);
            if (seen != null && seen.still(s, t) && !(again && s.progressed)) continue;
            if (!Net.canSend(p, MachineNet.TECH)) continue;
            CompoundTag tag = written.computeIfAbsent(s, k -> {
                CompoundTag x = k.write(new CompoundTag());
                x.putInt("team", k.team);
                if (t != null) x.putString("teamName", t.name());
                if (t != null) x.putByte("teamColor", (byte) t.color());
                return x;
            });
            Net.send(p, MachineNet.TECH, tag);
            SEEN.put(p.connection, new Seen(s, s.version, t, t == null ? "" : t.name(), t == null ? 0 : t.color()));
            // Somebody who was away when it happened, or has just joined the team
            if (seen == null || seen.of != s) {
                if (!s.research.done.isEmpty()) Step.RESEARCH.to(p);
                if (s.research.rings > 0) Step.BELL.to(p);
            }
        }
        if (again) for (TechState s : cached) if (s != null) s.progressed = false;
    }

    // ------------------------------------------------------------------ saving

    private CompoundTag write(CompoundTag tag) {
        ListTag done = new ListTag();
        for (String id : research.done) done.add(StringTag.valueOf(id));
        tag.put("done", done);
        if (research.current != null) tag.putString("current", research.current);
        tag.putDouble("progress", research.progress);
        CompoundTag aside = new CompoundTag();
        research.aside.forEach(aside::putDouble);
        tag.put("aside", aside);
        CompoundTag levels = new CompoundTag();
        research.levels.forEach(levels::putInt);
        tag.put("levels", levels);
        tag.putInt("rings", research.rings);
        return tag;
    }

    /** Fills a Research from a tag made by {@link #write}: the saved file, and the client's copy. */
    public static void read(CompoundTag tag, Research into) {
        into.done.clear();
        ListTag done = tag.getList("done", Tag.TAG_STRING);
        for (int i = 0; i < done.size(); i++) into.done.add(done.getString(i));
        into.current = tag.contains("current") ? tag.getString("current") : null;
        into.progress = tag.getDouble("progress");
        into.aside.clear();
        CompoundTag aside = tag.getCompound("aside");
        for (String id : aside.getAllKeys()) into.aside.put(id, aside.getDouble(id));
        into.levels.clear();
        CompoundTag levels = tag.getCompound("levels");
        for (String id : levels.getAllKeys()) into.levels.put(id, levels.getInt(id));
        into.rings = tag.getInt("rings");
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        return write(tag);
    }

    private static TechState load(CompoundTag tag, int team) {
        TechState s = new TechState(team);
        read(tag, s.research);
        return s;
    }

    /** The icon of a tech as a stack. */
    public static net.minecraft.world.item.ItemStack icon(Tech tech) {
        return ModItems.stack(tech.icon(), 1);
    }
}
