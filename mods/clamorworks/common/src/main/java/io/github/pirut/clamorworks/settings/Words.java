package io.github.pirut.clamorworks.settings;

import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.machine.Txt;
import net.minecraft.network.chat.Component;

/** The texts of {@link AllSettings} in the player's language. Their keys are made by tools/gen/data.py from the same table. */
public final class Words {
    public static Component name(Setting s) {
        return Txt.of("setting." + s.id, s.name);
    }

    public static Component line(Setting s) {
        return Txt.of("setting." + s.id + ".line", s.line);
    }

    public static Component name(AllSettings.Preset p) {
        return Txt.of("preset." + p.id(), p.name());
    }

    public static Component line(AllSettings.Preset p) {
        return Txt.of("preset." + p.id() + ".line", p.line());
    }

    /** A value as a player reads it. */
    public static Component value(Setting s, String value) {
        return switch (s.kind) {
            case SWITCH -> value.equals("true") ? Txt.of("settings.on", "On") : Txt.of("settings.off", "Off");
            case CHOICE -> {
                Setting.Choice c = s.choices.get((int) s.toNumber(value));
                yield Txt.of("setting." + s.id + "." + c.id(), c.name());
            }
            default -> Component.literal(value);
        };
    }

    private Words() {}
}
