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
}
