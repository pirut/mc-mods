package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.screen.TechToast;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.TechState;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;

/** The client's copy of the world's research, kept up to date by the server. Read only. */
public final class ClientTech {
    private static final Research RESEARCH = new Research();
    /** False until the server has sent anything for this connection. */
    private static boolean known;
    private static int version;

    public static Research research() {
        return RESEARCH;
    }

    public static boolean has(String tech) {
        return tech == null || RESEARCH.has(tech);
    }

    public static boolean unlocked(Recipe recipe) {
        return recipe != null && has(recipe.tech());
    }

    /** Counts up with every message, so screens know when to lay themselves out again. */
    public static int version() {
        return version;
    }

    /** A message from the server. */
    static void accept(CompoundTag tag) {
        Set<String> before = new HashSet<>(RESEARCH.done);
        TechState.read(tag, RESEARCH);
        version++;
        if (known) {
            for (String id : RESEARCH.done) {
                Tech t = before.contains(id) ? null : TechTree.byId(id);
                // A handful at most: a command that grants everything shouldn't bury the screen
                if (t != null && RESEARCH.done.size() - before.size() <= 3) Minecraft.getInstance().getToasts().addToast(new TechToast(t));
            }
        }
        known = true;
    }

    /** Back at the title screen: the next world's research has nothing to do with this one's. */
    static void forget() {
        RESEARCH.done.clear();
        RESEARCH.aside.clear();
        RESEARCH.levels.clear();
        RESEARCH.rings = 0;
        RESEARCH.current = null;
        RESEARCH.progress = 0;
        known = false;
        version++;
    }

    private ClientTech() {}
}
