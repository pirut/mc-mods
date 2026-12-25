package io.github.pirut.chunks3.compat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class SableContainerTest {
    @Test void optionalLookupWorksWithoutSableInstalled() {
        assertTrue(SableCompat.findServerContainer().isEmpty());
    }
}
