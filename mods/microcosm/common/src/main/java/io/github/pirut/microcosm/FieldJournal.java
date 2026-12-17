package io.github.pirut.microcosm;

import io.github.pirut.microcosm.net.JournalPayload;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.CriterionProgress;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** The slot in this list is the journal_v1 bit. The literal key is the saved advancement criterion. */
public final class FieldJournal {
    private static final int PER_CHAPTER = 4;
    private record Entry(String key, Item icon) {}
    private static final List<Entry> ENTRIES = List.of(
            new Entry("meadow", Items.GRASS_BLOCK), new Entry("field", Items.DIRT),
            new Entry("desert", Items.SAND), new Entry("plain", Items.OAK_PLANKS),
            new Entry("taiga", Items.PODZOL), new Entry("jungle", Items.MOSS_BLOCK),
            new Entry("woody", Items.OAK_LOG), new Entry("canopy", Items.OAK_LEAVES),
            new Entry("badlands", Items.RED_SAND), new Entry("canyon", Items.SANDSTONE),
            new Entry("red_canyon", Items.RED_SANDSTONE), new Entry("mesa", Items.TERRACOTTA),
            new Entry("mountains", Items.STONE), new Entry("rocky", Items.COBBLESTONE),
            new Entry("tundra", Items.SNOW_BLOCK), new Entry("glacier", Items.ICE),
            new Entry("water", Items.WATER_BUCKET), new Entry("swamp", Items.PACKED_MUD),
            new Entry("clay", Items.CLAY), new Entry("gravel", Items.GRAVEL),
            new Entry("savanna", Items.COARSE_DIRT), new Entry("roots", Items.ROOTED_DIRT),
            new Entry("mushrooms", Items.MYCELIUM), new Entry("terraces", Items.OAK_SLAB),
            new Entry("nether", Items.NETHERRACK), new Entry("souls", Items.SOUL_SOIL),
            new Entry("crimson", Items.CRIMSON_NYLIUM), new Entry("warped", Items.WARPED_NYLIUM),
            new Entry("deep", Items.COBBLED_DEEPSLATE), new Entry("sculk", Items.SCULK),
            new Entry("end", Items.END_STONE), new Entry("lava", Items.LAVA_BUCKET));

    public static BiConsumer<ServerPlayer, JournalPayload> sender = (player, payload) -> {};

    private FieldJournal() {}

    public static String key(int index) { return ENTRIES.get(index).key(); }
    public static Item icon(int index) { return ENTRIES.get(index).icon(); }

    static int index(@Nullable String name) {
        for (int i = 0; i < ENTRIES.size(); i++) if (key(i).equals(name)) return i;
        return -1;
    }

    private static String chapterPath(int index) { return "journal/" + index / PER_CHAPTER; }

    static void record(ServerPlayer player, String name, DiscoveryTrail trail) {
        record(name, trail, path -> {
            AdvancementHolder chapter = player.server.getAdvancements().get(Microcosm.id(path));
            return chapter != null && chapter.value().criteria().containsKey(name)
                    && player.getAdvancements().award(chapter, name);
        }, () -> seen(player));
    }

    static void record(String name, DiscoveryTrail trail, Predicate<String> award, LongSupplier progress) {
        int index = index(name);
        if (index >= 0 && award.test(chapterPath(index))) trail.stamped(index, progress.getAsLong());
    }

    /** Read the player's vanilla progress on demand, including partial chapters and changes since a pack reload. */
    public static long seen(ServerPlayer player) {
        return seen(path -> {
            AdvancementHolder chapter = player.server.getAdvancements().get(Microcosm.id(path));
            return chapter == null ? null : player.getAdvancements().getOrStartProgress(chapter);
        });
    }

    static long seen(Function<String, AdvancementProgress> progress) {
        long seen = 0;
        for (int start = 0; start < ENTRIES.size(); start += PER_CHAPTER) {
            AdvancementProgress chapter = progress.apply(chapterPath(start));
            if (chapter == null) continue;
            for (int i = start; i < start + PER_CHAPTER; i++) {
                CriterionProgress criterion = chapter.getCriterion(key(i));
                if (criterion != null && criterion.isDone()) seen |= 1L << i;
            }
        }
        return seen;
    }

    public static void open(ServerPlayer player) {
        Discovery.journalOpened(player);
        sender.accept(player, new JournalPayload(seen(player), index(Discovery.current(player))));
    }
}
