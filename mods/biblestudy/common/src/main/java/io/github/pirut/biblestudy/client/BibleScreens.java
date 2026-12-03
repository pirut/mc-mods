package io.github.pirut.biblestudy.client;

import io.github.pirut.biblestudy.core.Plans;
import io.github.pirut.biblestudy.core.Ref;
import io.github.pirut.biblestudy.core.Studies;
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

    public static Screen study(Screen parent, String id) {
        return new StudyScreen(parent, Studies.get(id));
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
