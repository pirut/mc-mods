package io.github.pirut.bloodfeud.feud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SiegeRulesTest {
    private static final float PLANKS = 2.0f, STONE = 1.5f, DEEPSLATE = 3.0f, IRON_DOOR = 5.0f, OBSIDIAN = 50f, BEDROCK = -1f;

    @Test
    void strongerPacksBreakHarderBlocks() {
        assertTrue(SiegeRules.breakable(PLANKS, false, false, 1));
        assertTrue(SiegeRules.breakable(STONE, false, false, 1));
        assertFalse(SiegeRules.breakable(DEEPSLATE, false, false, 1));
        assertTrue(SiegeRules.breakable(DEEPSLATE, false, false, 2));
        assertFalse(SiegeRules.breakable(IRON_DOOR, false, false, 2));
        assertTrue(SiegeRules.breakable(IRON_DOOR, false, false, 3));
        for (int tier = 0; tier <= 6; tier++) {
            assertFalse(SiegeRules.breakable(OBSIDIAN, false, false, tier), "obsidian always holds");
            assertFalse(SiegeRules.breakable(BEDROCK, false, false, tier), "bedrock always holds");
        }
    }

    @Test
    void neverWhatHoldsSomethingAndNeverLiquids() {
        for (int tier = 1; tier <= 4; tier++) {
            assertFalse(SiegeRules.breakable(2.5f, true, false, tier), "a chest is never broken");
            assertFalse(SiegeRules.breakable(0.2f, true, false, tier), "nor a bed");
            assertFalse(SiegeRules.breakable(100f, false, true, tier), "nor water");
        }
    }

    @Test
    void breakingTakesSecondsAndStrongPacksAreFaster() {
        assertEquals(60, SiegeRules.ticksToBreak(PLANKS, 1));
        assertTrue(SiegeRules.ticksToBreak(PLANKS, 4) < SiegeRules.ticksToBreak(PLANKS, 1));
        assertEquals(20, SiegeRules.ticksToBreak(0f, 1), "even glass panes take a second");
        assertTrue(SiegeRules.ticksToBreak(IRON_DOOR, 3) > SiegeRules.ticksToBreak(PLANKS, 3));
    }

    @Test
    void stepsAlongTheLongerWayToTheTarget() {
        assertArrayEquals(new int[]{1, 0}, SiegeRules.step(5, 2, false));
        assertArrayEquals(new int[]{0, -1}, SiegeRules.step(1, -6, false));
        assertArrayEquals(new int[]{0, 1}, SiegeRules.step(5, 2, true), "the other way round the corner");
        assertArrayEquals(new int[]{0, 0}, SiegeRules.step(0.2, -0.3, false), "right above or below");
        assertArrayEquals(new int[]{-1, 0}, SiegeRules.step(-3, 0, false));
        assertArrayEquals(new int[]{0, 0}, SiegeRules.step(-3, 0, true), "no other way when it is dead ahead");
    }

    @Test
    void clearsADoorwayStepsOrAShaft() {
        assertArrayEquals(new int[][]{{1, 1, 0}, {1, 0, 0}}, SiegeRules.wayThrough(1, 0, 0), "a doorway on the level");
        assertArrayEquals(new int[][]{{0, 2, 0}, {1, 2, 0}, {1, 1, 0}}, SiegeRules.wayThrough(1, 0, 4), "steps up keep the block to stand on");
        assertArrayEquals(new int[][]{{0, 1, -1}, {0, 0, -1}, {0, -1, -1}}, SiegeRules.wayThrough(0, -1, -4), "steps down");
        assertArrayEquals(new int[][]{{0, -1, 0}}, SiegeRules.wayThrough(0, 0, -4), "straight down to a player underneath");
        assertEquals(0, SiegeRules.wayThrough(0, 0, 4).length, "nothing to do about a player straight overhead");
    }
}
