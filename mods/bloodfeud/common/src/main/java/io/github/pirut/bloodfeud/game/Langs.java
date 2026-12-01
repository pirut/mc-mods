package io.github.pirut.bloodfeud.game;

import io.github.pirut.bloodfeud.BloodFeud;
import io.github.pirut.bloodfeud.feud.Lang;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

/**
 * The language Blood Feud speaks to someone (TRANSLATING.md): the {@code language} setting when it names one, else the
 * player's own game language (Portuguese for any Portuguese, English otherwise). The console gets the setting, or
 * English.
 */
public final class Langs {
    private Langs() {
    }

    public static Lang of(ServerPlayer p) {
        String set = BloodFeud.config().language;
        if (!"auto".equals(set)) return Lang.of(set);
        return Lang.of(p == null ? null : p.clientInformation().language());
    }

    public static Lang of(CommandSourceStack source) {
        return source != null && source.getEntity() instanceof ServerPlayer p ? of(p) : of((ServerPlayer) null);
    }

    /** Marks where a component (an item's name) goes in a text: see {@link #with}. */
    public static final String MARK = "\u0007";

    /** A text with a component put where {@link #MARK} is: an item's name the player's own game shows in its language. */
    public static net.minecraft.network.chat.MutableComponent with(String text, net.minecraft.network.chat.Component insert) {
        net.minecraft.network.chat.MutableComponent out = net.minecraft.network.chat.Component.empty();
        String[] parts = text.split(MARK, -1);
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].isEmpty()) out.append(parts[i]);
            if (i < parts.length - 1) out.append(insert);
        }
        return out;
    }

    /**
     * For what every player sees alike (a Brute's name over its head, a boss bar, a weapon's name): the setting's
     * language, or, with auto, the one most players online speak (English on a tie or with nobody on).
     */
    public static Lang shared(net.minecraft.server.MinecraftServer server) {
        String set = BloodFeud.config().language;
        if (!"auto".equals(set)) return Lang.of(set);
        int pt = 0, other = 0;
        if (server != null && server.getPlayerList() != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (Lang.of(p.clientInformation().language()).portuguese()) pt++;
                else other++;
            }
        }
        return pt > other ? Lang.of(Lang.PORTUGUESE) : Lang.english();
    }
}
