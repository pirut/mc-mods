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
    void rejectsBadEntries() {
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "003", "lat": 91, "lon": 0, "kind": "sign", "payload": {"text": ["a"]}, "code": "X"}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "003", "lat": 0, "lon": 0, "kind": "far", "code": "X"}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "003", "lat": 0, "lon": 0, "kind": "sign", "payload": {"text": ["a","b","c","d","e"]}, "code": "X"}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "bad id", "lat": 0, "lon": 0, "kind": "sign", "payload": {"text": ["a"]}, "code": "X"}""")));
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(json("""
                {"id": "003", "lat": 0, "lon": 0, "kind": "sign", "payload": {"text": ["a"]}}""")));
    }

    @Test
    void loadSkipsBadAndDuplicateEntries() {
        String sign = """
                {"id": "%s", "lat": 0, "lon": 0, "kind": "sign", "payload": {"text": ["a"]}, "code": "X"}""";
        Discrepancies.load(Map.of(
                ResourceLocation.fromNamespaceAndPath("a", "one"), json(sign.formatted("001")),
                ResourceLocation.fromNamespaceAndPath("a", "two"), json(sign.formatted("002")),
                ResourceLocation.fromNamespaceAndPath("a", "bad"), json("{\"id\": \"003\"}")));
        assertEquals(2, Discrepancies.all().size());
        assertNotNull(Discrepancies.get("002"));
        assertNull(Discrepancies.get("003"));
    }
}
