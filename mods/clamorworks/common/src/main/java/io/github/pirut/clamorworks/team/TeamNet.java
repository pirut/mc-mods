package io.github.pirut.clamorworks.team;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.team.TeamBook;
import io.github.pirut.clamorworks.core.team.TeamBook.Team;
import io.github.pirut.lib.Net;
import io.github.pirut.lib.ServerEvents;
import java.util.Collection;
import java.util.function.Consumer;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/** The Team page's messages, and what the teams do every tick. */
public final class TeamNet {
    /** To clients: what there is to see on the page, and what came of what somebody did. To the server: show me, and do this. */
    private static final ResourceLocation PAGE = Clamorworks.id("team_page"), SAID = Clamorworks.id("team_said"), ASK = Clamorworks.id("team_ask"), DO = Clamorworks.id("team_do");

    /** Set by the client at its start, so nothing here names a client class. */
    public static Consumer<CompoundTag> onPage = t -> {};
    public static Consumer<Component> onSaid = t -> {};

    public static void init() {
        Net.toClient(PAGE, t -> onPage.accept(t));
        Net.toClient(SAID, t -> {
            Component said = Component.Serializer.fromJson(t.getString("text"), RegistryAccess.EMPTY);
            if (said != null) onSaid.accept(said);
        });
        Net.toServer(ASK, (player, t) -> {
            // The page asks again every second by itself
            if (TeamWork.Limits.of(player).page.take(player.server.getTickCount())) page(player);
        });
        Net.toServer(DO, (player, t) -> {
            TeamWork.Act[] all = TeamWork.Act.values();
            int act = t.getByte("act");
            if (act < 0 || act >= all.length || !TeamWork.Limits.of(player).act.take(player.server.getTickCount())) return;
            String arg = t.getString("arg");
            TeamWork.Answer a = TeamWork.act(player, all[act], arg.length() > 64 ? arg.substring(0, 64) : arg);
            CompoundTag out = new CompoundTag();
            out.putString("text", Component.Serializer.toJson(a.text(), RegistryAccess.EMPTY));
            Net.send(player, SAID, out);
            page(player);
        });
        ServerEvents.onRegisterCommands((dispatcher, context, selection) -> TeamCommand.register(dispatcher));
        ServerEvents.onTick(TeamNet::tick);
        ServerEvents.onTick(Owners::tick);
        ServerEvents.onStopped(server -> {
            TeamData.stopped();
            TeamWork.Limits.clear();
            Owners.stopped();
        });
    }

    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) return;
        TeamData data = TeamData.of(server);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) data.meet(p);
        data.keep();
        if (server.getTickCount() % 1200 == 0) TeamWork.Limits.tidy(server.getTickCount());
    }

    /** {teams: [{name, color, n, leader, invited, asked}], and of one's own team: name, color, leads, members, invited, asking; free: who could be invited}. */
    private static void page(ServerPlayer player) {
        MinecraftServer server = player.server;
        TeamData data = TeamData.of(server);
        data.meet(player);
        TeamBook book = data.book;
        int me = book.number(player.getUUID());
        CompoundTag out = new CompoundTag();
        ListTag teams = new ListTag();
        for (Team t : book.teams()) {
            CompoundTag x = new CompoundTag();
            x.putString("name", t.name());
            x.putByte("color", (byte) t.color());
            x.putInt("n", t.members().size());
            x.putString("leader", book.name(t.leader()));
            x.putInt("done", Teams.research(server, t.id).research().done.size());
            if (t.invited().contains(me)) x.putBoolean("invited", true);
            if (t.asking().contains(me)) x.putBoolean("asked", true);
            if (t.members().contains(me)) x.putBoolean("mine", true);
            teams.add(x);
        }
        out.put("teams", teams);
        Team mine = book.team(book.teamOf(me));
        if (mine != null) {
            CompoundTag x = new CompoundTag();
            x.putString("name", mine.name());
            x.putByte("color", (byte) mine.color());
            x.putBoolean("leads", mine.leader() == me);
            x.put("members", people(server, book, mine.members(), mine.leader()));
            x.put("invited", people(server, book, mine.invited(), 0));
            x.put("asking", people(server, book, mine.asking(), 0));
            ListTag free = new ListTag();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                int n = book.number(p.getUUID());
                if (n == 0 || book.teamOf(n) != TeamBook.EVERYONE || mine.invited().contains(n) || mine.asking().contains(n)) continue;
                free.add(net.minecraft.nbt.StringTag.valueOf(book.name(n)));
            }
            x.put("free", free);
            out.put("mine", x);
        }
        Net.send(player, PAGE, out);
    }

    private static ListTag people(MinecraftServer server, TeamBook book, Collection<Integer> of, int leader) {
        ListTag out = new ListTag();
        for (int n : of) {
            CompoundTag x = new CompoundTag();
            x.putString("name", book.name(n));
            if (n == leader) x.putBoolean("leads", true);
            if (book.id(n) != null && server.getPlayerList().getPlayer(book.id(n)) != null) x.putBoolean("here", true);
            out.add(x);
        }
        return out;
    }

    // ------------------------------------------------------------------ from the client

    public static void ask() {
        Net.sendToServer(ASK, new CompoundTag());
    }

    private static void act(TeamWork.Act act, String arg) {
        CompoundTag t = new CompoundTag();
        t.putByte("act", (byte) act.ordinal());
        t.putString("arg", arg);
        Net.sendToServer(DO, t);
    }

    public static void found(String name) { act(TeamWork.Act.FOUND, name); }
    public static void rename(String name) { act(TeamWork.Act.RENAME, name); }
    public static void paint(int dye) { act(TeamWork.Act.PAINT, String.valueOf(dye)); }
    public static void invite(String player) { act(TeamWork.Act.INVITE, player); }
    public static void refuse(String player) { act(TeamWork.Act.REFUSE, player); }
    public static void admit(String player) { act(TeamWork.Act.ADMIT, player); }
    public static void askIn(String team) { act(TeamWork.Act.ASK, team); }
    public static void join(String team) { act(TeamWork.Act.JOIN, team); }
    public static void decline(String team) { act(TeamWork.Act.DECLINE, team); }
    public static void leave() { act(TeamWork.Act.LEAVE, ""); }
    public static void dismiss(String player) { act(TeamWork.Act.DISMISS, player); }
    public static void lead(String player) { act(TeamWork.Act.LEAD, player); }
    public static void disband() { act(TeamWork.Act.DISBAND, ""); }

    private TeamNet() {}
}
