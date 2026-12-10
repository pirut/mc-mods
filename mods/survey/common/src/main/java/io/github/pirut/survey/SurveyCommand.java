package io.github.pirut.survey;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Locale;
import java.util.Set;

/**
 * {@code /survey log}: anyone, your own finds and their codes.
 * {@code /survey admin ...}: operators (and pack functions), for building and testing content and handing out
 * Survey compasses.
 */
public final class SurveyCommand {
    private static final SuggestionProvider<CommandSourceStack> IDS =
            (c, b) -> SharedSuggestionProvider.suggest(Discrepancies.all().stream().map(Discrepancy::id), b);

    private SurveyCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("survey")
                .then(Commands.literal("log").executes(SurveyCommand::log))
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("list").executes(SurveyCommand::list))
                        .then(Commands.literal("compass").then(Commands.argument("players", EntityArgument.players())
                                .executes(c -> compass(c, null))
                                .then(Commands.argument("id", StringArgumentType.word()).suggests(IDS)
                                        .executes(c -> compass(c, StringArgumentType.getString(c, "id"))))))
                        .then(Commands.literal("where").then(Commands.argument("id", StringArgumentType.word()).suggests(IDS)
                                .executes(SurveyCommand::where)))
                        .then(Commands.literal("build").then(Commands.argument("id", StringArgumentType.word()).suggests(IDS)
                                .executes(SurveyCommand::build)))
                        .then(Commands.literal("unplace").then(Commands.argument("id", StringArgumentType.word()).suggests(IDS)
                                .executes(SurveyCommand::unplace)))
                        .then(Commands.literal("forget").then(Commands.argument("player", EntityArgument.player())
                                .then(Commands.argument("id", StringArgumentType.word()).suggests(IDS)
                                        .executes(SurveyCommand::forget))))));
    }

    private static int log(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = c.getSource().getPlayerOrException();
        Set<String> finds = SurveyData.of(c.getSource().getServer()).finds(player.getUUID());
        if (finds.isEmpty()) {
            c.getSource().sendSuccess(() -> Component.translatableWithFallback("survey.log.none", "You have not logged anything yet."), false);
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.translatableWithFallback("survey.log.header", "Your log (%s):", finds.size()), false);
        for (String id : finds) {
            Discrepancy d = Discrepancies.get(id);
            if (d != null) c.getSource().sendSuccess(() -> Placer.codeLine(d, Codes.forPlayer(d, player.getGameProfile().getName())), false);
        }
        return finds.size();
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        SurveyData data = SurveyData.of(c.getSource().getServer());
        if (!Earth.present()) c.getSource().sendFailure(Component.literal("Earth Platform's place API is missing: nothing will be placed."));
        c.getSource().sendSuccess(() -> Component.literal(Codes.hasKey() ? "Codes: per player (code key loaded)" : "Codes: fixed per point (no code key)"), false);
        c.getSource().sendSuccess(() -> Component.literal(Discrepancies.all().size() + " loaded"), false);
        for (Discrepancy d : Discrepancies.all()) {
            SurveyData.Placed at = data.placed(d.id());
            SurveyData.Building b = data.building(d.id());
            String state = at == null ? (b == null ? "not placed" : "building at " + b.base().toShortString() + ", step "
                    + b.stepsDone() + " of " + d.steps().size()) : "placed at " + at.pos().toShortString() + " in " + at.dimension();
            if (at != null && b != null) state += " (" + b.debts().size() + " cubes still to fill in)";
            String where = d.anchor() != null ? "in " + d.anchor() + " at " + d.anchorOffset().toShortString()
                    : String.format(Locale.ROOT, "%.5f, %.5f", d.latitude(), d.longitude());
            String line = String.format(Locale.ROOT, "%s  s%d  %s  %s  %s", d.id(), d.season(), d.kind().name().toLowerCase(Locale.ROOT), where, state);
            c.getSource().sendSuccess(() -> Component.literal(line), false);
        }
        return Discrepancies.all().size();
    }

    private static Discrepancy byId(CommandContext<CommandSourceStack> c) {
        String id = StringArgumentType.getString(c, "id");
        Discrepancy d = Discrepancies.get(id);
        if (d == null) c.getSource().sendFailure(Component.literal("No discrepancy " + id));
        return d;
    }

    private static int where(CommandContext<CommandSourceStack> c) {
        Discrepancy d = byId(c);
        if (d == null) return 0;
        if (d.anchor() != null) {
            SurveyData.Placed a = SurveyData.of(c.getSource().getServer()).placed(d.anchor());
            String text = d.id() + ": inside " + d.anchor() + ", offset " + d.anchorOffset().toShortString()
                    + (a == null ? " (" + d.anchor() + " is not placed yet)" : ", at " + a.pos().offset(d.anchorOffset()).toShortString());
            c.getSource().sendSuccess(() -> Component.literal(text), false);
            return 1;
        }
        String go = String.format(Locale.ROOT, "/earth goto %.5f %.5f", d.latitude(), d.longitude());
        double[] xz = Placer.xz(c.getSource().getLevel(), d);
        String blocks = xz == null ? "not an Earth world" : String.format(Locale.ROOT, "x %d, z %d", (long) Math.floor(xz[0]), (long) Math.floor(xz[1]));
        c.getSource().sendSuccess(() -> Component.literal(d.id() + ": " + blocks + ". ")
                .append(Component.literal(go).withStyle(s -> s.withColor(ChatFormatting.AQUA)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, go)))), false);
        return 1;
    }

    /** Builds a point where the command runs, in any world, without recording it: for checking content. */
    private static int build(CommandContext<CommandSourceStack> c) {
        Discrepancy d = byId(c);
        if (d == null) return 0;
        c.getSource().sendSuccess(() -> Component.literal("Building " + d.id() + " here (a preview; nothing is recorded)"), true);
        Placer.preview(c.getSource().getLevel(), d, net.minecraft.core.BlockPos.containing(c.getSource().getPosition()), c.getSource());
        return 1;
    }

    /** Gives each player a Survey compass, aimed at {@code id} or at the nearest point they have not logged. */
    private static int compass(CommandContext<CommandSourceStack> c, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (id != null && Discrepancies.get(id) == null) {
            c.getSource().sendFailure(Component.literal("No discrepancy " + id));
            return 0;
        }
        int n = 0;
        for (ServerPlayer player : EntityArgument.getPlayers(c, "players")) {
            net.minecraft.world.item.ItemStack stack = Compass.make(player, id);
            if (!player.getInventory().add(stack)) player.drop(stack, false);
            n++;
        }
        int given = n;
        c.getSource().sendSuccess(() -> Component.literal("Gave " + given + " Survey compass" + (given == 1 ? "" : "es")), true);
        return n;
    }

    private static int unplace(CommandContext<CommandSourceStack> c) {
        String id = StringArgumentType.getString(c, "id");
        boolean had = SurveyData.of(c.getSource().getServer()).unplace(id);
        c.getSource().sendSuccess(() -> Component.literal(had ? id + " will be placed again (its old blocks stay)" : id + " was not placed"), true);
        return had ? 1 : 0;
    }

    private static int forget(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = EntityArgument.getPlayer(c, "player");
        String id = StringArgumentType.getString(c, "id");
        boolean had = SurveyData.of(c.getSource().getServer()).forget(player.getUUID(), id);
        c.getSource().sendSuccess(() -> Component.literal(had ? "Forgot " + id + " for " + player.getScoreboardName() : player.getScoreboardName() + " had not logged " + id), true);
        return had ? 1 : 0;
    }
}
