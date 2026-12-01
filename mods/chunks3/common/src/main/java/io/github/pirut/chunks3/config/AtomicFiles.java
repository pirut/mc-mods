package io.github.pirut.chunks3.config;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

/** Writes a settings file whole or not at all: a temporary file beside it, moved over it. */
final class AtomicFiles {
    private AtomicFiles() {}

    static void write(Path target, List<String> lines) throws IOException {
        Files.createDirectories(target.getParent());
        Path staged = Files.createTempFile(target.getParent(), target.getFileName().toString(), ".tmp");
        try {
            try (Writer out = Files.newBufferedWriter(staged, StandardCharsets.UTF_8)) {
                for (String line : lines) out.write(line + "\n");
            }
            try { Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally {
            Files.deleteIfExists(staged);
        }
    }
}
