package io.github.pirut.chunks3.far;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.chunks3.CubeKey;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Feature summaries and coverage: kept by height, in small pages, dropped from memory when clean, and wiped when saves are lost. */
class FarFeatureStoreTest {
    @BeforeAll static void registries() { net.minecraft.SharedConstants.tryDetectVersion(); net.minecraft.server.Bootstrap.bootStrap(); }

    private static FarBuilds.Summary leaves() {
        byte[] tops = new byte[256];
        java.util.Arrays.fill(tops, (byte) -1);
        tops[0] = 5;
        return new FarBuilds.Summary(tops, 2, Blocks.OAK_LEAVES.defaultBlockState());
    }

    @Test void coverageIsByHeightAndSurvivesReopening(@TempDir Path folder) {
        FarFeatureStore store = new FarFeatureStore(folder);
        assertTrue(store.cover(300, 4, -5));
        assertTrue(store.cover(300, 5, -5));
        assertFalse(store.cover(300, 5, -5), "already covered");
        assertTrue(store.covered(300, -5, 4, 5));
        assertFalse(store.covered(300, -5, 4, 6), "cube 6 was never summarized");
        assertFalse(store.covered(301, -5, 4, 4), "another cube column");
        store.flush();
        FarFeatureStore again = new FarFeatureStore(folder);
        assertTrue(again.covered(300, -5, 4, 5));
        assertFalse(again.covered(300 + 32, -5, 4, 5), "another page");
    }

    @Test void aPageHoldingNothingHasNoFile(@TempDir Path folder) throws Exception {
        FarFeatureStore store = new FarFeatureStore(folder);
        long cube = CubeKey.pack(3, 4, 3);
        store.put(cube, leaves());
        store.flush();
        try (var files = Files.list(folder)) { assertEquals(1, files.filter(f -> f.getFileName().toString().startsWith("f.")).count()); }
        store.put(cube, null);
        store.flush();
        try (var files = Files.list(folder)) { assertEquals(0, files.filter(f -> f.getFileName().toString().startsWith("f.")).count(), "the empty page's file is gone"); }
    }

    @Test void cleanPagesAreDroppedAndReadBack(@TempDir Path folder) {
        FarFeatureStore store = new FarFeatureStore(folder);
        int pages = FarFeatureStore.PAGES + 40;
        for (int i = 0; i < pages; i++) store.cover(i * FarFeatureStore.PAGE, 4, 0);
        store.flush();
        assertTrue(store.held() <= FarFeatureStore.PAGES, "held " + store.held() + " of a budget of " + FarFeatureStore.PAGES);
        for (int i = 0; i < pages; i++) assertTrue(store.covered(i * FarFeatureStore.PAGE, 0, 4, 4), "page " + i + " read back");
        store.shed();
        assertTrue(store.held() <= FarFeatureStore.PAGES / 4 + 1);
    }

    @Test void wipingForgetsEverythingOnDisk(@TempDir Path folder) {
        FarFeatureStore store = new FarFeatureStore(folder);
        store.cover(0, 4, 0);
        store.put(CubeKey.pack(0, 4, 0), leaves());
        store.flush();
        store.wipe();
        assertFalse(store.covered(0, 0, 4, 4));
        assertTrue(store.in(0, 0, 0, 0).isEmpty());
        assertFalse(new FarFeatureStore(folder).covered(0, 0, 4, 4), "nothing comes back from disk");
    }
}
