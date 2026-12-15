package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.pirut.microcosm.gen.Profile;
import io.github.pirut.microcosm.net.JournalPayload;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.SharedConstants;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.AdvancementRequirements;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FieldJournalTest {
    private static final List<String> KEYS = List.of(
            "meadow", "field", "desert", "plain", "taiga", "jungle", "woody", "canopy",
            "badlands", "canyon", "red_canyon", "mesa", "mountains", "rocky", "tundra", "glacier",
            "water", "swamp", "clay", "gravel", "savanna", "roots", "mushrooms", "terraces",
            "nether", "souls", "crimson", "warped", "deep", "sculk", "end", "lava");

    @BeforeAll static void registries() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static void withLandscapeTags(Runnable check) {
        // Standalone bootstrap has no data pack tags.
        var blocks = BuiltInRegistries.BLOCK;
        var previous = blocks.getTags().collect(Collectors.toMap(p -> p.getFirst(), p -> p.getSecond().stream().toList()));
        previous.putIfAbsent(BlockTags.LOGS, List.of());
        previous.putIfAbsent(BlockTags.TERRACOTTA, List.of());
        var tags = new HashMap<>(previous);
        tags.put(BlockTags.LOGS, List.of(blocks.wrapAsHolder(Blocks.OAK_LOG)));
        tags.put(BlockTags.TERRACOTTA, List.of(blocks.wrapAsHolder(Blocks.TERRACOTTA)));
        try {
            blocks.bindTags(tags);
            check.run();
        } finally {
            blocks.bindTags(previous);
        }
    }

    private static void checkStandIn(Block source, Block bulk) {
        assertSame(bulk, DiscoveryTerrainTest.check(source, "plain").bulk().getBlock());
    }

    @Test void standInsClassifiedFirstDoNotFlattenTheirSourceLandscapes() {
        withLandscapeTags(() -> {
            checkStandIn(Blocks.FURNACE, Blocks.COBBLESTONE);
            checkStandIn(Blocks.RAW_IRON_BLOCK, Blocks.TERRACOTTA);
            assertAll(
                    () -> DiscoveryTerrainTest.check(Blocks.COBBLESTONE, "rocky"),
                    () -> DiscoveryTerrainTest.check(Blocks.TERRACOTTA, "mesa"));
        });
    }

    @Test void sourceLandscapesClassifiedFirstDoNotSpreadToStandIns() {
        withLandscapeTags(() -> {
            DiscoveryTerrainTest.check(Blocks.COBBLESTONE, "rocky");
            DiscoveryTerrainTest.check(Blocks.TERRACOTTA, "mesa");
            assertAll(
                    () -> checkStandIn(Blocks.FURNACE, Blocks.COBBLESTONE),
                    () -> checkStandIn(Blocks.RAW_IRON_BLOCK, Blocks.TERRACOTTA));
        });
    }

    @Test void oakLogsGainAndLoseTheirForestWithTheLogTag() {
        DiscoveryTerrainTest.check(Blocks.OAK_LOG, "plain");
        withLandscapeTags(() -> DiscoveryTerrainTest.check(Blocks.OAK_LOG, "woody"));
        DiscoveryTerrainTest.check(Blocks.OAK_LOG, "plain");
    }

    @Test void plainGroundKeepsTheExactBulkState() {
        var upright = Blocks.HAY_BLOCK.defaultBlockState();
        var sideways = upright.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
        assertSame(upright, Profile.plain(upright).top());
        assertSame(sideways, Profile.plain(sideways).top());
    }

    @Test void eachIconLeadsToItsListedLandscape() {
        withLandscapeTags(() -> {
            for (int i = 0; i < KEYS.size(); i++) {
                String key = KEYS.get(i);
                assertEquals(key, FieldJournal.key(i));
                assertEquals(i, FieldJournal.index(key));
                var icon = FieldJournal.icon(i);
                Block source = icon == Items.WATER_BUCKET ? Blocks.WATER
                        : icon == Items.LAVA_BUCKET ? Blocks.LAVA : Block.byItem(icon);
                assertNotSame(Blocks.AIR, source, key);
                DiscoveryTerrainTest.check(source, key);
            }
            assertSame(Items.TERRACOTTA, FieldJournal.icon(11));
            assertSame(Items.COBBLESTONE, FieldJournal.icon(13));
            assertSame(Items.PACKED_MUD, FieldJournal.icon(17));
            assertSame(Items.SOUL_SOIL, FieldJournal.icon(25));
            assertEquals(-1, FieldJournal.index("beach"));
            assertEquals(-1, FieldJournal.index(null));
        });
    }

    private static JsonObject advancement(String path) throws IOException {
        var stream = FieldJournalTest.class.getResourceAsStream("/data/microcosm/advancement/" + path + ".json");
        assertNotNull(stream, path);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    @Test void allFourImpossibleCriteriaAreRequiredAndEveryStampHasItsOwnBit() throws IOException {
        var ops = RegistryOps.create(JsonOps.INSTANCE, RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
        var progress = new HashMap<String, AdvancementProgress>();
        for (int i = 0; i < 8; i++) {
            String path = "journal/" + i;
            var chapter = Advancement.CODEC.parse(ops, advancement(path)).getOrThrow();
            assertEquals(Microcosm.id("root"), chapter.parent().orElseThrow());
            var expected = KEYS.subList(4 * i, 4 * i + 4);
            assertEquals(Set.copyOf(expected), chapter.criteria().keySet());
            assertEquals(AdvancementRequirements.allOf(expected), chapter.requirements());
            chapter.criteria().values().forEach(c -> assertSame(CriteriaTriggers.IMPOSSIBLE, c.trigger()));
            var page = new AdvancementProgress();
            page.update(chapter.requirements());
            progress.put(path, page);
            for (int j = 0; j < 4; j++) {
                int bit = 4 * i + j;
                assertTrue(page.grantProgress(KEYS.get(bit)));
                assertEquals(j == 3, page.isDone());
                assertEquals((1L << (bit + 1)) - 1, FieldJournal.seen(progress::get));
                assertFalse(page.grantProgress(KEYS.get(bit)));
            }
        }
        progress.remove("journal/0");
        progress.get("journal/7").update(AdvancementRequirements.allOf(List.of("deep", "end", "other")));
        assertEquals(0x5ffffff0L, FieldJournal.seen(progress::get));
    }

    @Test void legacySaveKeepsAllFiveGoalsWithoutInventingSurveyProgress() throws IOException {
        // Same progress format as the 1.21.1 survival save. No player data is needed.
        var saved = JsonParser.parseString("""
                {"criteria":{"discovered":"2026-12-15 16:46:43 -0500"},"done":true}
                """);
        var progress = new HashMap<String, AdvancementProgress>();
        for (String path : List.of("root", "landscapes", "build", "return", "revisit")) {
            var goal = AdvancementProgress.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
            var criteria = advancement(path).getAsJsonObject("criteria");
            assertEquals(Set.of("discovered"), criteria.keySet());
            goal.update(AdvancementRequirements.allOf(criteria.keySet()));
            progress.put(path, goal);
        }
        assertEquals(0L, FieldJournal.seen(progress::get));
        progress.forEach((path, goal) -> assertTrue(goal.isDone(), path));
    }

    @Test void snapshotHasFixedWidthAndRoundTripsTheHighestBitAndUnknownLocation() {
        assertEquals(Microcosm.id("journal_v1"), JournalPayload.TYPE.id());
        var buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            for (int current : new int[]{-1, 0, 31}) {
                var payload = new JournalPayload(0x80000001L, current);
                JournalPayload.CODEC.encode(buf, payload);
                assertEquals(12, buf.readableBytes());
                assertEquals(payload, JournalPayload.CODEC.decode(buf));
                assertFalse(buf.isReadable());
            }
        } finally {
            buf.release();
        }
    }
}
