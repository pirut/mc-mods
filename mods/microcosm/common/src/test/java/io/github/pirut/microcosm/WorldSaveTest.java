package io.github.pirut.microcosm;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.pirut.microcosm.gen.Edits;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WorldSaveTest {
    @BeforeAll static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test void failedReplacementsLeaveChangesDirtyForTheNextSave(@TempDir Path folder) throws Exception {
        Edits edits = Edits.load(folder);
        Builds builds = Builds.load(folder);
        long pos = Builds.at(-1, -64, 2048);
        int local = Builds.local(127, 0, 0);
        edits.put(-1, -64, 2048, Blocks.DIRT.defaultBlockState());
        builds.set(pos, local, Blocks.GLASS.defaultBlockState());
        edits.save();
        builds.save();

        edits.put(-1, -64, 2048, Blocks.AIR.defaultBlockState());
        builds.set(pos, local, Blocks.CHEST.defaultBlockState());
        List<Path> files = List.of(folder.resolve("microcosm-edits.nbt"), folder.resolve("microcosm-builds.nbt"));
        // Force a failed rename on any filesystem, even when the test runner can write read-only files.
        for (Path file : files) {
            Path held = Files.move(file, folder.resolve(file.getFileName() + ".held"));
            Files.createDirectory(file);
            Files.move(held, file.resolve("original"));
        }
        edits.save();
        builds.save();
        for (Path file : files) {
            Path held = Files.move(file.resolve("original"), folder.resolve(file.getFileName() + ".held"));
            Files.delete(file);
            Files.move(held, file);
        }
        assertEquals(Blocks.DIRT.defaultBlockState(), Edits.load(folder).get(-1, -64, 2048));
        assertEquals(Blocks.GLASS.defaultBlockState(), Builds.load(folder).space(pos).blocks.get(local));
        edits.save();
        builds.save();
        assertTrue(Edits.load(folder).get(-1, -64, 2048).isAir());
        assertEquals(Blocks.CHEST.defaultBlockState(), Builds.load(folder).space(pos).blocks.get(local));
        try (var entries = Files.list(folder)) {
            assertEquals(2, entries.count());
        }
    }

    @Test void autosavingAfterAReadFailureKeepsTheOriginalFiles(@TempDir Path folder) throws Exception {
        byte[] truncated = {31, (byte) 139, 8};
        Path editsFile = Files.write(folder.resolve("microcosm-edits.nbt"), truncated);
        Path buildsFile = Files.write(folder.resolve("microcosm-builds.nbt"), truncated);
        Edits edits = Edits.load(folder);
        Builds builds = Builds.load(folder);
        edits.put(0, 0, 0, Blocks.STONE.defaultBlockState());
        builds.set(0, 0, Blocks.STONE.defaultBlockState());
        edits.save();
        builds.save();
        assertArrayEquals(truncated, Files.readAllBytes(editsFile));
        assertArrayEquals(truncated, Files.readAllBytes(buildsFile));
    }
}
