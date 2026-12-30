package io.github.pirut.chunks3.client;

import static org.junit.jupiter.api.Assertions.assertFalse;

import org.junit.jupiter.api.Test;

class FarBandFadeTest {
    /** A pack's screen-space effects darken a ring drawn as two stippled surfaces, so no pack gets one by default. */
    @Test void noShaderPackGetsTheRingUnlessAskedFor() {
        assertFalse(FarRenderer.bandFades(true, true), "a pack jittered for its TAA");
        assertFalse(FarRenderer.bandFades(true, false), "a pack without");
        assertFalse(FarRenderer.bandFades(false, false), "no pack");
    }
}
