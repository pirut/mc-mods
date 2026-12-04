package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.BibleStudy;
import io.github.pirut.biblestudy.core.Bible;
import io.github.pirut.biblestudy.core.Catalog;
import io.github.pirut.biblestudy.core.Library;
import io.github.pirut.biblestudy.core.StudyPacks;
import io.github.pirut.biblestudy.core.UserData;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;

/**
 * The client half of the mod: the translations on this computer and the player's own reading data, both kept in
 * .minecraft/biblestudy so they follow the player into every world and server.
 */
public final class BibleClient {
    private static Library library;
    private static UserData user;
    private static StudyPacks packs;
    private static CompletableFuture<Bible> loading;
    private static String loadingId;

    /** Called once by each loader's client entry point. */
    public static void init() {
        BibleStudy.openBible = BibleClient::open;
    }

    private static void ensure() {
        if (library != null) return;
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve(BibleStudy.MOD_ID);
        library = new Library(dir.resolve("translations"), Catalog.builtIn());
        user = UserData.load(dir.resolve("my-bible.json"));
        packs = new StudyPacks(dir.resolve("studies"));
        if (user.translation() != null && !library.installed(user.translation())) user.setTranslation(library.anyInstalled());
        else if (user.translation() == null && library.anyInstalled() != null) user.setTranslation(library.anyInstalled());
    }

    public static void open() {
        ensure();
        Minecraft.getInstance().setScreen(new HomeScreen());
    }

    public static Library library() {
        ensure();
        return library;
    }

    /** The study books by real authors that can be downloaded. */
    public static StudyPacks packs() {
        ensure();
        return packs;
    }

    public static UserData user() {
        ensure();
        return user;
    }

    static LocalDate today() {
        return LocalDate.now();
    }

    /** The chosen translation if it's in memory; otherwise starts loading it and returns null. */
    public static Bible bible() {
        ensure();
        String id = user.translation();
        if (id == null) return null;
        if (loading == null || !id.equals(loadingId)) {
            loadingId = id;
            loading = library.load(id);
        }
        return loading.getNow(null);
    }

    static boolean bibleFailed() {
        return loading != null && loading.isDone() && loading.getNow(null) == null;
    }

    static Catalog.Translation translation() {
        String id = user().translation();
        return id == null ? null : library.catalog().get(id);
    }

    public static void useTranslation(String id) {
        user().setTranslation(id);
        loading = null;
        bible();
    }

    private BibleClient() {}
}
