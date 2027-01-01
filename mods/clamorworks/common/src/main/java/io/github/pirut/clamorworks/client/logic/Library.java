package io.github.pirut.clamorworks.client.logic;

import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.core.plan.Shelf;
import io.github.pirut.lib.Loader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

/**
 * The player's own plans, kept with the game and not with a world: one text file each in {@code config/clamorworks/plans}, in the same
 * words as a plan that is copied as text, so files can be handed on and put in there by hand. The disk is only touched beside the game, one
 * thing after the other; answers come on the render thread.
 */
final class Library {
    private static final String ENDING = ".txt";
    private static final int MOST = 3000;
    /** Bytes of a file that is looked into at all. */
    private static final long LARGEST = PlanText.MAX_TEXT + 1000L;

    /** A file as it was when it was last looked into; no book if there was no plan in it. */
    private record Seen(long when, long size, @Nullable Shelf.Book book) {}

    private static Map<String, Seen> seen = Map.of();
    private static List<Shelf.Book> books = List.of();
    private static boolean known;
    private static CompletableFuture<?> last = CompletableFuture.completedFuture(null);

    static Path folder() {
        return Loader.get().configDir().resolve("clamorworks").resolve("plans");
    }

    /** As far as it has been looked through. */
    static List<Shelf.Book> books() {
        return books;
    }

    /** It has been looked through at least once. */
    static boolean known() {
        return known;
    }

    private static <T> void later(Supplier<T> work, Consumer<T> then) {
        CompletableFuture<T> f = last.handleAsync((x, e) -> work.get(), Util.ioPool());
        last = f;
        f.whenCompleteAsync((got, e) -> then.accept(e == null ? got : null), Minecraft.getInstance());
    }

    /** Looks through the folder again; only files that changed are read. */
    static void refresh() {
        Map<String, Seen> old = seen;
        later(() -> scan(old), now -> {
            known = true;
            if (now == null) return;
            seen = now;
            List<Shelf.Book> all = new ArrayList<>();
            for (Seen s : now.values()) if (s.book != null) all.add(s.book);
            books = all;
        });
    }

    private static Map<String, Seen> scan(Map<String, Seen> old) {
        Map<String, Seen> out = new HashMap<>();
        if (!Files.isDirectory(folder())) return out;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder(), "*" + ENDING)) {
            for (Path p : files) {
                if (out.size() >= MOST) break;
                String file = p.getFileName().toString();
                file = file.substring(0, file.length() - ENDING.length());
                try {
                    BasicFileAttributes a = Files.readAttributes(p, BasicFileAttributes.class);
                    if (!a.isRegularFile()) continue;
                    Seen before = old.get(file);
                    long when = a.lastModifiedTime().toMillis();
                    if (before == null || before.when != when || before.size != a.size()) {
                        PlanText.Named n = open(file);
                        before = new Seen(when, a.size(), n == null ? null
                                : new Shelf.Book(file, n.name().isBlank() ? file : n.name(), n.icon(), n.shape().size(), n.shape().sx, n.shape().sy, n.shape().sz, when));
                    }
                    out.put(file, before);
                } catch (IOException | RuntimeException e) {
                    // Gone, not ours to read, or odd in a way nobody thought of: as if it weren't there, and the others still are
                }
            }
        } catch (IOException | RuntimeException e) {
            return out;
        }
        return out;
    }

    private static Path path(String file) {
        return folder().resolve(file + ENDING);
    }

    /** What is in a file; the first, if somebody put a whole book there. Null if there is no plan in it. */
    @Nullable
    private static PlanText.Named open(String file) {
        try {
            if (Files.size(path(file)) > LARGEST) return null;
            return PlanText.read(new String(Files.readAllBytes(path(file)), StandardCharsets.UTF_8)).get(0);
        } catch (IOException | PlanText.Bad e) {
            return null;
        }
    }

    /** In one go: a game that is closed in the middle of it leaves the old file as it was. */
    private static boolean write(String file, PlanText.Named plan) {
        String text = PlanText.write(List.of(plan));
        if (text.length() > PlanText.MAX_TEXT) return false;
        Path part = folder().resolve(file + ".part");
        try {
            Files.createDirectories(folder());
            Files.write(part, text.getBytes(StandardCharsets.UTF_8));
            Files.move(part, path(file), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            try {
                Files.deleteIfExists(part);
            } catch (IOException again) {
                // Then it stays; it isn't taken for a plan
            }
            return false;
        }
    }

    static void read(String file, Consumer<PlanText.Named> then) {
        later(() -> open(file), then);
    }

    /** What came of putting plans in: how many are new, how many were there already, how many could not be written. */
    record Put(int added, int there, int failed) {}

    static void put(List<PlanText.Named> plans, Consumer<Put> then) {
        List<Shelf.Book> now = books;
        later(() -> {
            int added = 0, there = 0, failed = 0;
            for (PlanText.Named n : plans) {
                if (has(now, n)) there++;
                else if (write(Shelf.file(n.name(), f -> Files.exists(path(f))), n)) added++;
                else failed++;
            }
            return new Put(added, there, failed);
        }, got -> {
            refresh();
            then.accept(got == null ? new Put(0, 0, plans.size()) : got);
        });
    }

    private static boolean has(List<Shelf.Book> now, PlanText.Named n) {
        for (Shelf.Book b : now) {
            if (b.blocks() != n.shape().size() || b.sx() != n.shape().sx || b.sy() != n.shape().sy || b.sz() != n.shape().sz || !b.name().equals(n.name())) continue;
            PlanText.Named there = open(b.file());
            if (there != null && there.shape().equals(n.shape())) return true;
        }
        return false;
    }

    /** Gives a plan another name, and its file too. {@code then} gets the file's new name, or null if that failed. */
    static void rename(String file, String name, Consumer<String> then) {
        later(() -> {
            PlanText.Named n = open(file);
            if (n == null) return null;
            String to = Shelf.file(name, f -> !f.equalsIgnoreCase(file) && Files.exists(path(f)));
            // Where "Mine" and "mine" are one file, the old one must not be thrown away after the new one was written over it
            if (to.equalsIgnoreCase(file)) to = file;
            if (!write(to, new PlanText.Named(name, n.icon(), n.shape()))) return null;
            return to.equals(file) || delete(file) ? to : null;
        }, got -> {
            refresh();
            then.accept(got);
        });
    }

    static void delete(String file, Consumer<Boolean> then) {
        later(() -> delete(file), got -> {
            refresh();
            then.accept(Boolean.TRUE.equals(got));
        });
    }

    private static boolean delete(String file) {
        try {
            Files.delete(path(file));
            return true;
        } catch (NoSuchFileException e) {
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /** Shows the folder in the computer's own file window. */
    static void show() {
        later(() -> {
            try {
                Files.createDirectories(folder());
                return true;
            } catch (IOException e) {
                return false;
            }
        }, there -> {
            if (Boolean.TRUE.equals(there)) Util.getPlatform().openFile(folder().toFile());
        });
    }

    private Library() {}
}
