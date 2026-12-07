package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LevelPassesTest {
    @Test void portalReturnsToCallerBeforeItsTranslucentPass() {
        LevelPasses.beginFrame();
        int framePass = LevelPasses.current();
        LevelPasses.begin();
        try {
            assertEquals(framePass, LevelPasses.current());
            LevelPasses.active().opaque = true;
            LevelPasses.begin();
            try {
                assertNotEquals(framePass, LevelPasses.current());
                assertFalse(LevelPasses.active().opaque);
                LevelPasses.active().translucent = true;
            } finally {
                LevelPasses.end();
            }
            assertEquals(framePass, LevelPasses.current());
            assertEquals(0, LevelPasses.inFrame());
            assertTrue(LevelPasses.active().opaque);
            assertFalse(LevelPasses.active().translucent);
        } finally {
            LevelPasses.end();
        }
        // A sequential view (such as a second eye) still gets a fresh pass.
        LevelPasses.begin();
        try {
            assertEquals(2, LevelPasses.inFrame());
            assertFalse(LevelPasses.active().opaque);
            assertFalse(LevelPasses.active().translucent);
        } finally {
            LevelPasses.end();
        }
    }
}
