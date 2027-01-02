package io.github.pirut.clamorworks.team;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.core.team.TeamBook.Said;
import io.github.pirut.clamorworks.core.team.TeamBook.Team;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.team.TeamWork.Act;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.scores.PlayerTeam;

/**
 * {@code /clamorworks team}: all that the board's Team page does, for everybody, and under {@code team admin} what only operators may: put people into
 * teams, rename and end any of them, and take over the teams of the game's own {@code /team}.
 */
final class TeamCommand {
    private static final SuggestionProvider<CommandSourceStack> TEAMS = (c, b) -> SharedSuggestionProvider.suggest(book(c).teams().stream().map(Team::name), b);
    private static final SuggestionProvider<CommandSourceStack> OR_EVERYONE = (c, b) -> {
        List<String> names = new ArrayList<>(List.of("everyone"));
        for (Team t : book(c).teams()) names.add(t.name());
        return SharedSuggestionProvider.suggest(names, b);
    };
    private static final SuggestionProvider<CommandSourceStack> PEOPLE = (c, b) ->
            SharedSuggestionProvider.suggest(IntStream.rangeClosed(1, book(c).players()).mapToObj(book(c)::name).filter(n -> !n.isEmpty()), b);
    private static final SuggestionProvider<CommandSourceStack> DYES = (c, b) -> SharedSuggestionProvider.suggest(Arrays.stream(DyeColor.values()).map(DyeColor::getName), b);

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("clamorworks").then(Commands.literal("team")
                .executes(TeamCommand::mine)
                .then(Commands.literal("list").executes(TeamCommand::list))
                .then(does("found", Act.FOUND, null))
                .then(does("rename", Act.RENAME, null))
                .then(does("color", Act.PAINT, DYES))
                .then(does("invite", Act.INVITE, PEOPLE))
                .then(does("accept", Act.ADMIT, PEOPLE))
                .then(does("refuse", Act.REFUSE, PEOPLE))
                .then(does("ask", Act.ASK, TEAMS))
                .then(does("join", Act.JOIN, TEAMS))
                .then(does("decline", Act.DECLINE, TEAMS))
                .then(does("dismiss", Act.DISMISS, PEOPLE))
                .then(does("lead", Act.LEAD, PEOPLE))
                .then(Commands.literal("leave").executes(c -> act(c, Act.LEAVE, "")))
                .then(Commands.literal("disband").executes(c -> act(c, Act.DISBAND, "")))
                .then(Commands.literal("admin").requires(s -> s.hasPermission(2))
                        .then(Commands.literal("new").then(Commands.argument("team", StringArgumentType.greedyString()).executes(TeamCommand::open)))
                        .then(Commands.literal("put").then(Commands.argument("player", StringArgumentType.word()).suggests(PEOPLE)
                                .then(Commands.argument("team", StringArgumentType.greedyString()).suggests(OR_EVERYONE).executes(TeamCommand::put))))
                        .then(Commands.literal("lead").then(Commands.argument("player", StringArgumentType.word()).suggests(PEOPLE).executes(TeamCommand::lead)))
                        .then(Commands.literal("rename").then(Commands.argument("team", StringArgumentType.string()).suggests(quoted())
                                .then(Commands.argument("name", StringArgumentType.greedyString()).executes(TeamCommand::rename))))
                        .then(Commands.literal("end").then(Commands.argument("team", StringArgumentType.greedyString()).suggests(TEAMS).executes(TeamCommand::end)))
                        .then(Commands.literal("adopt").executes(TeamCommand::adopt)))));
    }

    private static SuggestionProvider<CommandSourceStack> quoted() {
        return (c, b) -> SharedSuggestionProvider.suggest(book(c).teams().stream().map(t -> StringArgumentType.escapeIfRequired(t.name())), b);
    }

    private static TeamBook book(CommandContext<CommandSourceStack> c) {
        return Teams.book(c.getSource().getServer());
    }

    /** A subcommand with one word, or several, behind it. */
    private static LiteralArgumentBuilder<CommandSourceStack> does(String name, Act act, @Nullable SuggestionProvider<CommandSourceStack> known) {
        var arg = Commands.argument("name", StringArgumentType.greedyString());
        if (known != null) arg = arg.suggests(known);
        return Commands.literal(name).then(arg.executes(c -> {
            String s = StringArgumentType.getString(c, "name");
            return act(c, act, act == Act.PAINT ? String.valueOf(DyeColor.byName(s.toLowerCase(Locale.ROOT), DyeColor.WHITE).getId()) : s);
        }));
    }

    private static int act(CommandContext<CommandSourceStack> c, Act act, String arg) throws CommandSyntaxException {
        TeamWork.Answer a = TeamWork.act(c.getSource().getPlayerOrException(), act, arg);
        // Members have been told already, this one among them
        if (!a.ok()) c.getSource().sendFailure(a.text());
        else if (act != Act.JOIN) c.getSource().sendSuccess(a::text, false);
        return a.ok() ? 1 : 0;
    }

    private static Component people(TeamBook book, Team t) {
        MutableComponent out = Component.empty();
        int n = 0;
        for (int p : t.members()) {
            if (n++ > 0) out.append(", ");
            out.append(book.name(p));
        }
        return out;
    }

    private static int mine(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        TeamBook book = book(c);
        Team t = book.team(Teams.team(p));
        c.getSource().sendSuccess(() -> t == null ? Txt.of("team.with_everyone", "You work with everyone. The research board has a page for teams")
                : Txt.of("team.with", "%s, led by %s: %s", Teams.name(t), book.name(t.leader()), people(book, t)), false);
        return t == null ? 0 : t.members().size();
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        TeamBook book = book(c);
        if (book.none()) c.getSource().sendSuccess(() -> Txt.of("team.none", "There are no teams yet"), false);
        for (Team t : book.teams()) c.getSource().sendSuccess(() -> Txt.of("team.with", "%s, led by %s: %s", Teams.name(t), book.name(t.leader()), people(book, t)), false);
        return book.teams().size();
    }

    // ------------------------------------------------------------------ for operators

    private static int done(CommandContext<CommandSourceStack> c, Said said, String arg, Component text) {
        TeamData.of(c.getSource().getServer()).keep();
        if (said == Said.OK) c.getSource().sendSuccess(() -> text, true);
        else c.getSource().sendFailure(TeamWork.why(said, arg, null));
        return said == Said.OK ? 1 : 0;
    }

    private static int open(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "team");
        Team t = book(c).open(name, book(c).teams().size());
        return done(c, t != null ? Said.OK : book(c).byName(name) != null ? Said.NAME_TAKEN : Said.BAD_NAME, name, Txt.of("team.opened", "There is a team called %s now. It is led by the first to be put into it", Teams.name(t)));
    }

    private static int put(CommandContext<CommandSourceStack> c) {
        String player = StringArgumentType.getString(c, "player"), name = StringArgumentType.getString(c, "team");
        TeamBook book = book(c);
        Team t = name.equalsIgnoreCase("everyone") ? null : book.byName(name);
        if (t == null && !name.equalsIgnoreCase("everyone")) return done(c, Said.NO_TEAM, name, Component.empty());
        return done(c, book.put(book.named(player), t == null ? TeamBook.EVERYONE : t.id), player, Txt.of("team.put", "%s is with %s now", player, Teams.name(t)));
    }

    private static int lead(CommandContext<CommandSourceStack> c) {
        String player = StringArgumentType.getString(c, "player");
        TeamBook book = book(c);
        int who = book.named(player);
        Team t = book.team(book.teamOf(who));
        return done(c, who == 0 ? Said.NO_PLAYER : t == null ? Said.NOT_A_MEMBER : book.lead(t, who), player, Txt.of("team.leads", "%s leads %s now", player, Teams.name(t)));
    }

    private static int rename(CommandContext<CommandSourceStack> c) {
        String old = StringArgumentType.getString(c, "team"), name = StringArgumentType.getString(c, "name");
        Team t = book(c).byName(old);
        Said said = t == null ? Said.NO_TEAM : book(c).rename(t, name);
        return done(c, said, old, Txt.of("team.renamed", "The team is called %s now", Teams.name(t)));
    }

    private static int end(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "team");
        Team t = book(c).byName(name);
        return done(c, t == null ? Said.NO_TEAM : book(c).disband(t), name, Txt.of("team.ended", "%s is no more", Teams.name(t)));
    }

    /**
     * Makes a team of every team of the game's own {@code /team} that has people in it, with its name, its colour and its people. Whoever hasn't been here yet
     * goes in when they come. Run again, it only adds who is missing.
     */
    private static int adopt(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = c.getSource().getServer();
        TeamData data = TeamData.of(server);
        TeamBook book = data.book;
        int teams = 0, people = 0, later = 0;
        for (PlayerTeam from : server.getScoreboard().getPlayerTeams()) {
            // Creatures are in there too, by their ids
            List<String> names = from.getPlayers().stream().filter(n -> n.length() <= 16).toList();
            if (names.isEmpty()) continue;
            String name = TeamBook.tidy(from.getDisplayName().getString());
            if (name.length() > TeamBook.LONGEST_NAME) name = name.substring(0, TeamBook.LONGEST_NAME).strip();
            Team t = book.byName(name);
            if (t == null) t = book.open(name, dye(from.getColor().getColor()));
            if (t == null) t = book.open(from.getName(), dye(from.getColor().getColor()));
            if (t == null) continue;
            teams++;
            for (String n : names) {
                int who = book.named(n);
                if (who == 0) {
                    data.awaited.put(n.toLowerCase(Locale.ROOT), t.id);
                    data.setDirty();
                    later++;
                } else if (book.teamOf(who) == TeamBook.EVERYONE && book.put(who, t.id) == Said.OK) {
                    people++;
                }
            }
        }
        data.keep();
        int a = teams, b = people, d = later;
        c.getSource().sendSuccess(() -> Txt.of("team.adopted", "%s teams taken over, with %s people; %s more will be put in when they first come", a, b, d), true);
        return teams;
    }

    /** The dye nearest to a colour of the chat; white for none. */
    private static int dye(@Nullable Integer rgb) {
        if (rgb == null) return DyeColor.WHITE.getId();
        int best = 0;
        double least = Double.MAX_VALUE;
        for (DyeColor d : DyeColor.values()) {
            int t = d.getTextColor();
            double r = (t >> 16 & 255) - (rgb >> 16 & 255), g = (t >> 8 & 255) - (rgb >> 8 & 255), b = (t & 255) - (rgb & 255), far = r * r + g * g + b * b;
            if (far >= least) continue;
            least = far;
            best = d.getId();
        }
        return best;
    }

    private TeamCommand() {}
}
