package io.github.pirut.survey;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DiscrepancyTest {
    private static JsonElement json(String s) {
        return JsonParser.parseString(s);
    }

    @Test
    void readsConditions() {
        Discrepancy d = Discrepancy.parse(json("""
                {"id": "c1", "lat": 1, "lon": 2, "kind": "sign", "payload": {"text": ["x"]},
                 "conditions": {"after": "2026-12-18", "time": "night", "weather": "rain"}}"""));
        assertFalse(d.conditions().released(java.time.Instant.parse("2026-12-17T23:59:59Z")));
        assertTrue(d.conditions().released(java.time.Instant.parse("2026-12-18T00:00:00Z")));
        assertEquals("night", d.conditions().time());
        assertEquals("rain", d.conditions().weather());
        assertTrue(Discrepancy.parse(json("""
                {"id": "c2", "lat": 1, "lon": 2, "kind": "sign", "payload": {"text": ["x"]}}""")).conditions().released(java.time.Instant.EPOCH));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "c3", "lat": 1, "lon": 2, "kind": "sign", "payload": {"text": ["x"]}, "conditions": {"moon": "full"}}""")));
        Discrepancy chained = Discrepancy.parse(json("""
                {"id": "c4", "lat": 1, "lon": 2, "kind": "sign", "payload": {"text": ["x"]}, "conditions": {"found": ["001", "a_2"]}}"""));
        assertEquals(List.of("001", "a_2"), chained.conditions().found());
        assertFalse(chained.conditions().unlocked(java.util.Set.of("001")));
        assertTrue(chained.conditions().unlocked(java.util.Set.of("001", "A_2", "009")));
        assertTrue(d.conditions().unlocked(java.util.Set.of()));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "c5", "lat": 1, "lon": 2, "kind": "sign", "payload": {"text": ["x"]}, "conditions": {"found": "001"}}""")));
    }

    @Test
    void readsSounds() {
        Discrepancy d = Discrepancy.parse(json("""
                {"id": "s1", "lat": 1, "lon": 2, "kind": "sound",
                 "sound": {"id": "minecraft:block.bell.resonate", "every": 20, "radius": 96, "volume": 4, "pitch": 0.6}}"""));
        assertEquals(Discrepancy.Kind.SOUND, d.kind());
        assertEquals(ResourceLocation.withDefaultNamespace("block.bell.resonate"), d.sound().id());
        assertEquals(20, d.sound().every());
        assertEquals(96, d.sound().radius());
        assertTrue(d.sound().untilFound());
        assertTrue(d.compass());
        assertFalse(Discrepancy.parse(json("""
                {"id": "s7", "lat": 1, "lon": 2, "kind": "sign", "payload": {"text": ["x"]}, "compass": false}""")).compass());
        int beats = 0;
        for (int second = 0; second < 200; second++) if (d.sound().due("s1", second)) beats++;
        assertEquals(10, beats);
        Discrepancy sign = Discrepancy.parse(json("""
                {"id": "s2", "lat": 1, "lon": 2, "kind": "sign", "payload": {"text": ["x"]},
                 "sound": {"id": "pack:hum", "until_found": false}}"""));
        assertEquals(30, sign.sound().every());
        assertFalse(sign.sound().untilFound());
        assertNull(Discrepancy.parse(json("""
                {"id": "s3", "lat": 1, "lon": 2, "kind": "sign", "payload": {"text": ["x"]}}""")).sound());
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "s4", "lat": 1, "lon": 2, "kind": "sound"}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "s5", "lat": 1, "lon": 2, "kind": "sound", "sound": {"id": "x:y", "every": 1}}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "s6", "lat": 1, "lon": 2, "kind": "sound", "sound": {"id": "x:y", "loud": true}}""")));
    }

    @Test
    void readsASign() {
        Discrepancy d = Discrepancy.parse(json("""
                {"id": "001", "season": 1, "lat": 48.8584, "lon": 2.2945, "kind": "sign",
                 "payload": {"text": ["one", "two"]}, "code": "ABC"}"""));
        assertEquals("001", d.id());
        assertEquals(1, d.season());
        assertEquals(Discrepancy.Kind.SIGN, d.kind());
        assertEquals(List.of("one", "two"), d.text());
        assertTrue(d.elevation().isEmpty());
        assertEquals(Discrepancy.DEFAULT_FIND_RADIUS, d.findRadius());
        assertEquals("ABC", d.code());
    }

    @Test
    void readsAStructureWithElevation() {
        Discrepancy d = Discrepancy.parse(json("""
                {"id": "002", "lat": -10, "lon": 170, "elevation_m": 12.5, "kind": "structure",
                 "payload": {"structure": "pack:thing"}, "find_radius": 10, "code": "X"}"""));
        assertEquals(ResourceLocation.fromNamespaceAndPath("pack", "thing"), d.structure());
        assertEquals(12.5, d.elevation().getAsDouble());
        assertEquals(10, d.findRadius());
    }

    @Test
    void codesMatchTheWebsitesTestVectors() {
        assertEquals("001-XP2R-QM3A", Codes.code("test-key", "001", "Steve"));
        assertEquals("alpha_2-90H9-C9X0", Codes.code("test-key", "alpha_2", "Notch"));
        assertEquals(Codes.code("test-key", "001", "steve"), Codes.code("test-key", "001", "STEVE"));
    }

    @Test
    void codeIsOptional() {
        Discrepancy d = Discrepancy.parse(json("""
                {"id": "004", "lat": 0, "lon": 0, "kind": "sign", "payload": {"text": ["a"]}}"""));
        assertNull(d.code());
    }

    @Test
    void remoteListNeedsFormatOne() {
        assertEquals(1, RemoteList.parse("{\"format\": 1, \"season\": 1, \"discrepancies\": [{}]}").size());
        assertEquals(0, RemoteList.parse("{\"format\": 1, \"discrepancies\": []}").size());
        assertNull(RemoteList.parse("{\"format\": 2, \"discrepancies\": []}"));
        assertNull(RemoteList.parse("[]"));
    }

    @Test
    void rejectsBadEntries() {
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "003", "lat": 91, "lon": 0, "kind": "sign", "payload": {"text": ["a"]}, "code": "X"}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "003", "lat": 0, "lon": 0, "kind": "far", "code": "X"}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "003", "lat": 0, "lon": 0, "kind": "sign", "payload": {"text": ["a","b","c","d","e"]}, "code": "X"}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "bad id", "lat": 0, "lon": 0, "kind": "sign", "payload": {"text": ["a"]}, "code": "X"}""")));
    }

    @Test
    void loadSkipsBadAndDuplicateEntries() {
        String sign = """
                {"id": "%s", "lat": 0, "lon": 0, "kind": "sign", "payload": {"text": ["a"]}, "code": "X"}""";
        Discrepancies.loadDatapacks(Map.of(
                ResourceLocation.fromNamespaceAndPath("a", "discrepancy/one"), json(sign.formatted("001")),
                ResourceLocation.fromNamespaceAndPath("a", "discrepancy/two"), json(sign.formatted("002")),
                ResourceLocation.fromNamespaceAndPath("a", "discrepancy/two_again"), json(sign.formatted("001")),
                ResourceLocation.fromNamespaceAndPath("a", "discrepancy/bad"), json("{\"id\": \"003\"}"),
                ResourceLocation.fromNamespaceAndPath("a", "code_key"), json("{\"key\": \"test-key-long-enough\"}")));
        assertEquals(2, Discrepancies.all().size());
        assertNotNull(Discrepancies.get("002"));
        assertNull(Discrepancies.get("003"));
        assertTrue(Codes.hasKey());

        // Remote points join, but never replace a datapack point (ids compared ignoring case).
        Discrepancies.loadRemote(List.of(json(sign.formatted("002").replace("\"002\"", "\"remote-1\"")),
                json(sign.formatted("x").replace("\"x\"", "\"REMOTE-1\"")), json(sign.formatted("x").replace("\"x\"", "\"001\""))));
        assertEquals(3, Discrepancies.all().size());
        assertNotNull(Discrepancies.get("remote-1"));
        Discrepancies.loadRemote(List.of());
        assertEquals(2, Discrepancies.all().size());
        Codes.setKey(null);
    }
}
