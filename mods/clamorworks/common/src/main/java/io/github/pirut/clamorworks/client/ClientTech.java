package io.github.pirut.clamorworks.client;

import io.github.pirut.clamorworks.client.screen.TechToast;
import io.github.pirut.clamorworks.client.team.TeamScreen;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.Research;
import io.github.pirut.clamorworks.core.Tech;
import io.github.pirut.clamorworks.core.TechTree;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/** The client's copy of what the viewer's own team has researched, kept up to date by the server. Read only. */
public final class ClientTech {
    private static final Research RESEARCH = new Research();
    /** False until the server has sent anything for this connection. */
    private static boolean known;
    private static int version;
    /** The number, name and colour (a dye's number) of the viewer's team; 0, "" and white for Everyone. */
    private static int team, teamColor;
    private static String teamName = "";

    public static Component teamName() {
        return teamName.isEmpty() ? Txt.of("team.everyone", "Everyone") : Component.literal(teamName);
    }

    public static int teamColor() {
        return teamColor;
    }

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
        // What the new team knows is no news
        if (team != tag.getInt("team")) known = false;
        team = tag.getInt("team");
        teamName = tag.getString("teamName");
        teamColor = tag.getByte("teamColor");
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
        team = teamColor = 0;
        teamName = "";
        TeamScreen.forget();
        version++;
    }

    private ClientTech() {}
}
