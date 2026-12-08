package io.github.pirut.survey;

import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SiteTest {
    private static Discrepancy site(String steps) {
        return Discrepancy.parse(JsonParser.parseString("""
                {"id": "S1", "lat": 21.124, "lon": -11.402, "kind": "site", "payload": {"steps": %s}}""".formatted(steps)));
    }

    @Test
    void readsEveryKindOfStep() {
        Discrepancy d = site("""
                [{"shape": "ring", "radius": 40, "inner": 36, "height": 2, "block": ["minecraft:sandstone", {"block": "minecraft:smooth_sandstone", "weight": 3}], "decay": 0.2},
                 {"shape": "dome", "radius": 12, "inner": 11, "offset": [0, 4, 0], "block": "minecraft:cut_sandstone"},
                 {"shape": "cylinder", "radius": 10, "height": 20, "offset": [0, -20, 0], "mode": "carve"},
                 {"shape": "cone", "radius": 30, "height": -15, "block": "minecraft:sand", "mode": "replace_solid"},
                 {"shape": "box", "size": [3, 4, 5], "offset": [-1, 0, -2], "block": "minecraft:ladder[facing=north]"},
                 {"structure": "pack:library/wing", "offset": [5, -10, 5], "rotation": "clockwise_90"},
                 {"lectern": [0, -19, 0], "facing": "east", "book": {"title": "Survey", "author": "?", "pages": ["one", "two"]}},
                 {"shelf": [2, -19, 0], "facing": "west", "books": ["pack:catalogue", {"title": "B", "pages": ["x"]}]}]""");
        assertEquals(Discrepancy.Kind.SITE, d.kind());
        assertEquals(8, d.steps().size());
        Site.Shape ring = (Site.Shape) d.steps().get(0);
        assertEquals(4, ring.palette().size());
        assertTrue(ring.contains(38, 0, 0));
        assertFalse(ring.contains(30, 0, 0));
        assertFalse(ring.contains(41, 0, 0));
        Site.Shape dome = (Site.Shape) d.steps().get(1);
        assertTrue(dome.contains(0, 4 + 12, 0));
        assertFalse(dome.contains(0, 4 - 1, 0));
        assertFalse(dome.contains(0, 4 + 5, 0)); // hollow inside
        Site.Shape cone = (Site.Shape) d.steps().get(3);
        assertTrue(cone.contains(0, -14, 0));
        assertTrue(cone.contains(29, 0, 0));
        assertFalse(cone.contains(29, -10, 0));
        assertEquals(new BlockPos(-30, -15, -30), cone.min());
    }

    @Test
    void rejectsBadSteps() {
        assertThrows(IllegalArgumentException.class, () -> site("[]"));
        assertThrows(IllegalArgumentException.class, () -> site("[{\"shape\": \"ring\", \"radius\": 5, \"block\": \"minecraft:stone\"}]"));
        assertThrows(IllegalArgumentException.class, () -> site("[{\"shape\": \"cylinder\", \"radius\": 5, \"block\": \"minecraft:not_a_block\"}]"));
        assertThrows(IllegalArgumentException.class, () -> site("[{\"shape\": \"box\", \"size\": [1024, 1024, 1024], \"block\": \"minecraft:stone\"}]"));
        assertThrows(IllegalArgumentException.class, () -> site("[{\"shelf\": [0,0,0], \"books\": [\"a:1\",\"a:2\",\"a:3\",\"a:4\",\"a:5\",\"a:6\",\"a:7\"]}]"));
        assertThrows(IllegalArgumentException.class, () -> site("[{\"shape\": \"sphere\", \"radius\": 5, \"block\": \"minecraft:stone\", \"decay\": 1}]"));
    }

    @Test
    void noiseIsSteady() {
        assertEquals(Site.noise(10, 20, 30, 1), Site.noise(10, 20, 30, 1));
        assertNotEquals(Site.noise(10, 20, 30, 1), Site.noise(10, 20, 31, 1));
        double v = Site.noise(-5, 0, 7, 2);
        assertTrue(v >= 0 && v < 1);
    }

    @Test
    void anchoredPointsNeedNoPlace() {
        Discrepancy d = Discrepancy.parse(JsonParser.parseString("""
                {"id": "002", "anchor": "001", "anchor_offset": [4, -12, 0], "kind": "sign", "payload": {"text": ["a"]}}"""));
        assertEquals("001", d.anchor());
        assertEquals(new BlockPos(4, -12, 0), d.anchorOffset());
        assertThrows(IllegalArgumentException.class, () -> Discrepancy.parse(JsonParser.parseString("""
                {"id": "002", "anchor": "002", "kind": "sign", "payload": {"text": ["a"]}}""")));
    }
}
