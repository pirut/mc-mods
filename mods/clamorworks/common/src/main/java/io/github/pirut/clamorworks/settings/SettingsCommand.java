package io.github.pirut.clamorworks.settings;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.pirut.clamorworks.core.settings.AllSettings;
import io.github.pirut.clamorworks.core.settings.Setting;
import io.github.pirut.clamorworks.core.settings.Setting.Side;
import io.github.pirut.clamorworks.machine.Txt;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * {@code /clamorworks settings}: opens the screen, or lists them where there is none. {@code settings preset <name>} and
 * {@code settings <id> <value>} change them without one.
 */
public final class SettingsCommand {
    /** Puts the command under {@code root}, which has to ask for the rights of an operator. */
    public static LiteralArgumentBuilder<CommandSourceStack> under(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.executes(c -> show(c.getSource()))
                .then(Commands.literal("list").executes(c -> list(c.getSource())))
                .then(Commands.literal("preset").then(Commands.argument("name", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(AllSettings.PRESETS.stream().map(AllSettings.Preset::id).toList(), b))
                        .executes(c -> preset(c.getSource(), StringArgumentType.getString(c, "name")))));
        for (Setting s : AllSettings.of(Side.WORLD)) {
            root.then(Commands.literal(s.id).executes(c -> say(c.getSource(), s))
                    .then(Commands.argument("value", StringArgumentType.word())
                            .suggests((c, b) -> SharedSuggestionProvider.suggest(examples(s), b))
                            .executes(c -> set(c.getSource(), s, StringArgumentType.getString(c, "value")))));
        }
        return root;
    }

    private static List<String> examples(Setting s) {
        return switch (s.kind) {
            case SWITCH -> List.of("true", "false");
            case CHOICE -> s.choices.stream().map(Setting.Choice::id).toList();
            default -> List.of(s.normal);
        };
    }

    private static int show(CommandSourceStack source) {
        if (!(source.getEntity() instanceof ServerPlayer player) || !SettingsNet.canShow(player)) return list(source);
        SettingsNet.tell(player, true);
        return 1;
    }

    private static int list(CommandSourceStack source) {
        List<Setting> all = AllSettings.of(Side.WORLD);
        for (Setting s : all) say(source, s);
        return all.size();
    }

    private static int say(CommandSourceStack source, Setting s) {
        source.sendSuccess(() -> Component.literal(s.id + "=" + s.value()), false);
        return 1;
    }

    private static int set(CommandSourceStack source, Setting s, String value) {
        if (s.read(value) == null) {
            source.sendFailure(Txt.of("settings.cant", "%s can't be %s", s.id, value));
            return 0;
        }
        SettingsNet.change(source.getServer(), Map.of(s.id, value), source.getTextName());
        source.sendSuccess(() -> Component.literal(s.id + "=" + s.value()), true);
        return 1;
    }

    private static int preset(CommandSourceStack source, String id) {
        AllSettings.Preset p = AllSettings.preset(id);
        if (p == null) {
            source.sendFailure(Txt.of("settings.no_preset", "There is no preset called %s", id));
            return 0;
        }
        SettingsNet.change(source.getServer(), p.values(), source.getTextName());
        source.sendSuccess(() -> Txt.of("settings.preset_set", "Clamorworks is now set to: %s", Words.name(p)), true);
        return 1;
    }

    private SettingsCommand() {}
}
