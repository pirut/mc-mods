package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Plans;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.StudyPacks;
import java.time.LocalDate;
import net.minecraft.client.gui.screens.Screen;

/** The Bible's screens, for other mods (and the CI screenshot run) that want to open one directly. */
public final class BibleScreens {
    public static Screen home() {
        return new HomeScreen();
    }

    /** The reader at a chapter or verse; {@code select} also selects the verse, showing its actions. */
    public static Screen reader(Screen parent, Ref ref, boolean select) {
        ReaderScreen r = new ReaderScreen(parent, ref);
        if (select && ref != null) r.select(ref.verse());
        return r;
    }

    public static Screen translations(Screen parent) {
        return new TranslationsScreen(parent);
    }

    public static Screen books(Screen parent) {
        return new BooksScreen(parent);
    }

    public static Screen plans(Screen parent) {
        return new PlansScreen(parent);
    }

    public static Screen plan(Screen parent, String id) {
        return new PlanScreen(parent, Plans.get(id));
    }

    public static Screen planDay(Screen parent, String id, int day) {
        Plans.Plan plan = Plans.get(id);
        return PlanScreen.dayScreen(parent, plan, day);
    }

    public static Screen studies(Screen parent) {
        return new StudiesScreen(parent);
    }

    /** A devotional study book's reading for a day; the book must be downloaded. */
    public static Screen devotional(Screen parent, String pack, LocalDate date, boolean evening) {
        return new DevotionalScreen(parent, StudyPacks.get(pack), date, evening);
    }

    /** A topical study book's list of topics, with a box to filter them. */
    public static Screen topics(Screen parent, String pack) {
        return new TopicsScreen(parent, StudyPacks.get(pack));
    }

    /** One topic of a downloaded topical study book, by its name, or null if there's no such topic. */
    public static Screen topic(Screen parent, String pack, String name) {
        var t = BibleClient.packs().topical(pack);
        var topic = t == null ? null : t.named(name);
        return topic == null ? null : new TopicScreen(parent, StudyPacks.get(pack), topic);
    }

    public static Screen search(Screen parent, String query) {
        return new SearchScreen(parent, query);
    }

    /** tab: 0 bookmarks, 1 highlights, 2 notes. */
    public static Screen saved(Screen parent, int tab) {
        return new SavedScreen(parent, tab);
    }

    private BibleScreens() {}
}
