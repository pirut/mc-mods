package io.github.pirut.chunks3.util;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Resilient file replacement helpers that tolerate transient antivirus / indexer file locks on Windows
 * (brief {@link FileSystemException} / {@link java.nio.file.AccessDeniedException} on rename).
 */
public final class SafeFiles {
    private static final long[] BACKOFF_MS = {15L, 25L, 35L, 50L};

    private SafeFiles() {}

    /**
     * Moves {@code source} over {@code target}, preferring {@link StandardCopyOption#ATOMIC_MOVE} when requested and
     * retrying briefly on transient Windows AV/indexer locks, falling back to non-atomic {@code REPLACE_EXISTING} if needed.
     */
    public static void replace(Path source, Path target, boolean preferAtomic) throws IOException {
        boolean atomic = preferAtomic;
        IOException last = null;
        boolean interrupted = false;
        try {
            for (int attempt = 0; attempt <= BACKOFF_MS.length; attempt++) {
                try {
                    if (atomic) {
                        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    } else {
                        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                    return;
                } catch (NoSuchFileException missing) {
                    throw missing;
                } catch (AtomicMoveNotSupportedException unsupported) {
                    atomic = false;
                    last = unsupported;
                    try {
                        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
                        return;
                    } catch (NoSuchFileException missing) {
                        throw missing;
                    } catch (FileSystemException locked) {
                        last = locked;
                    }
                } catch (FileSystemException locked) {
                    last = locked;
                    // Fall back to non-atomic replace after initial atomic attempts in case Windows AV blocks atomic rename.
                    if (attempt >= 2) atomic = false;
                }
                if (attempt < BACKOFF_MS.length) {
                    try { Thread.sleep(BACKOFF_MS[attempt]); }
                    catch (InterruptedException e) { interrupted = true; }
                }
            }
            throw last;
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
