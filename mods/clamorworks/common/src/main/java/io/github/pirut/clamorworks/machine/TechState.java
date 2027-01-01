package io.github.pirut.clamorworks.machine;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.world.Step;
import io.github.pirut.lib.Net;
import io.github.pirut.lib.Stores;
import java.util.HashMap;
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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * What the world has researched, shared by everyone on it. Saved with the overworld; sent to every player when they
 * join and whenever it changes. Change it only through the methods here, so it is saved and sent.
 */
public final class TechState extends SavedData {
    private static final String NAME = "clamorworks_tech";
    /** Progress alone is sent at most this often, in ticks. */
    private static final int PROGRESS_EVERY = 10;

    private final Research research = new Research();
    /** Counts up when a tech is finished, picked or forgotten. */
    private int version = 1;
    private boolean progressed;
    /** The version each connection has seen. Keyed by connection, so a player who rejoins is sent everything again. */
    private final Map<Object, Integer> sent = new WeakHashMap<>();

    public TechState() {}

    /** The last answer: every machine with a recipe asks every tick. */
    private static MinecraftServer cachedFor;
    private static TechState cached;

    /** Server thread only. */
    public static TechState get(MinecraftServer server) {
        if (cachedFor != server) {
            cached = Stores.get(server, NAME, TechState::new, TechState::load);
            cachedFor = server;
        }
        return cached;
    }

    static void stopped(MinecraftServer server) {
        cachedFor = null;
        cached = null;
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
            Step.RESEARCH.all(server);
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

    private static void announce(MinecraftServer server, Tech tech) {
        if (tech == null) return;
        Component line = Txt.of("tech.finished", "The reckoners have worked it out: %s",
                Component.literal(TechTree.endless(tech.id()) ? tech.name() + " " + get(server).research.level(tech.id()) : tech.name()).withStyle(ChatFormatting.GOLD));
        server.getPlayerList().broadcastSystemMessage(line, false);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.playNotifySound(SoundEvents.BELL_RESONATE, SoundSource.BLOCKS, 0.5f, 1.4f);
        }
    }

    // ------------------------------------------------------------------ sending

    /** Every server tick. */
    static void tick(MinecraftServer server) {
        if (server.getPlayerList().getPlayerCount() == 0) return;
        TechState s = get(server);
        boolean progress = s.progressed && server.getTickCount() % PROGRESS_EVERY == 0;
        CompoundTag tag = null;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Integer seen = s.sent.get(p.connection);
            if (seen != null && seen == s.version && !progress) continue;
            if (!Net.canSend(p, MachineNet.TECH)) continue;
            if (tag == null) tag = s.write(new CompoundTag());
            Net.send(p, MachineNet.TECH, tag);
            s.sent.put(p.connection, s.version);
        }
        if (progress) s.progressed = false;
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

    static TechState load(CompoundTag tag, HolderLookup.Provider registries) {
        TechState s = new TechState();
        read(tag, s.research);
        return s;
    }

    /** The icon of a tech as a stack. */
    public static net.minecraft.world.item.ItemStack icon(Tech tech) {
        return ModItems.stack(tech.icon(), 1);
    }
}
