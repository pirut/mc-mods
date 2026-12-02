package io.github.pirut.bloodfeud.game;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** A mob earns its rise only from its own fight with a player (issue #73). */
class ScufflesTest {
    static final UUID MOB = new UUID(2, 2);
    static final UUID OTHER_MOB = new UUID(3, 3);
    static final UUID PLAYER = new UUID(1, 1);
    static final UUID OTHER_PLAYER = new UUID(4, 4);

    @Test
    void aMobRisesOnlyAfterLandingHitsAndTakingOne() {
        Scuffles s = new Scuffles();
        assertFalse(s.mobHit(MOB, PLAYER, 0, 3));
        assertFalse(s.mobHit(MOB, PLAYER, 10, 3));
        assertFalse(s.mobHit(MOB, PLAYER, 20, 3), "three hits, but the player never hit it back");
        assertTrue(s.playerHit(MOB, PLAYER, 30, 3), "it took a hit and is still standing");
    }

    @Test
    void beingHitAloneEarnsNothing() {
        Scuffles s = new Scuffles();
        for (int i = 0; i < 10; i++) assertFalse(s.playerHit(MOB, PLAYER, i * 10, 3));
    }

    @Test
    void anotherMobsFightNeverCounts() {
        Scuffles s = new Scuffles();
        s.mobHit(OTHER_MOB, PLAYER, 0, 2);
        s.mobHit(OTHER_MOB, PLAYER, 5, 2);
        assertTrue(s.playerHit(OTHER_MOB, PLAYER, 10, 2));
        assertNull(s.get(MOB), "a mob nearby learns nothing from it");
        assertFalse(s.playerHit(MOB, PLAYER, 15, 2));
    }

    @Test
    void aNewPlayerStartsTheCountOver() {
        Scuffles s = new Scuffles();
        s.mobHit(MOB, PLAYER, 0, 2);
        s.mobHit(MOB, PLAYER, 5, 2);
        assertFalse(s.playerHit(MOB, OTHER_PLAYER, 10, 2));
        assertEquals(OTHER_PLAYER, s.get(MOB).player);
        assertEquals(0, s.get(MOB).hitsLanded);
    }

    @Test
    void aFightLeftAloneIsForgotten() {
        Scuffles s = new Scuffles();
        s.mobHit(MOB, PLAYER, 0, 2);
        s.mobHit(MOB, PLAYER, 5, 2);
        assertFalse(s.playerHit(MOB, PLAYER, 5 + Scuffles.FORGET + 1, 2), "too long apart: a new fight");
        s.tick(5 + 2 * Scuffles.FORGET + 2);
        assertEquals(0, s.size());
    }

    @Test
    void aSettledFightIsGone() {
        Scuffles s = new Scuffles();
        s.mobHit(MOB, PLAYER, 0, 1);
        s.forget(MOB);
        assertNull(s.get(MOB));
    }
}
