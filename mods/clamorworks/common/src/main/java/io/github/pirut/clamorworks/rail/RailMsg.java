package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.rail.RailGraph;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.lib.Net;
import java.util.Collection;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Messages about trains and stations. What comes from a client is about the train menu that player has open, or about a station post they stand at, and is
 * dropped if that isn't so.
 */
public final class RailMsg {
    /** To clients: a train rolls; a train menu's contents; a station post's (and "open": show it); the list of all trains. */
    private static final ResourceLocation VIEW = Clamorworks.id("train_view"), INFO = Clamorworks.id("train_info"), STATION = Clamorworks.id("station"),
            LIST = Clamorworks.id("train_list");
    /** To the server: {menu, edit, name?, stops?, go?, send?}; {pos, name?, color, limit, pipes}; {pos, train?, go?, open?}. */
    private static final ResourceLocation EDIT = Clamorworks.id("train_edit"), POST = Clamorworks.id("station_edit"), ASK = Clamorworks.id("train_ask");

    /** Set by the client, so nothing here names a client class: the open container menu, a station, the list. */
    public static BiConsumer<Integer, Consumer<TrainMenu>> menu = (id, use) -> {};
    public static Consumer<CompoundTag> station = tag -> {}, list = tag -> {};

    static void init() {
        Net.toClient(VIEW, TrainView::read);
        Net.toClient(INFO, tag -> menu.accept(tag.getInt("menu"), m -> m.read(tag)));
        Net.toClient(STATION, tag -> station.accept(tag));
        Net.toClient(LIST, tag -> list.accept(tag));
        Net.toServer(EDIT, (player, tag) -> {
            if (player.containerMenu instanceof TrainMenu m && m.containerId == tag.getInt("menu") && m.stillValid(player)) m.edit(tag, m.mayEdit(player));
        });
        Net.toServer(POST, (player, tag) -> {
            StationPostBlockEntity post = post(player, tag);
            if (post == null) return;
            if (tag.contains("name") && RailWorld.may(player, post.getBlockPos())) post.set(tag.getString("name"), tag.getInt("color"), tag.getInt("limit"), tag.getInt("pipes"));
            sendStation(player, post, false);
        });
        Net.toServer(ASK, (player, tag) -> {
            StationPostBlockEntity post = post(player, tag);
            if (post == null) return;
            RailWorld w = RailWorld.of(player.serverLevel());
            Train t = tag.contains("train") ? w.net.train(tag.getInt("train")) : null;
            if (t != null && tag.getBoolean("open")) {
                TrainMenu.open(player, t);
                return;
            }
            if (t != null && tag.contains("go") && RailWorld.may(player, post.getBlockPos())) {
                if (tag.getBoolean("go")) w.net.start(t);
                else w.net.stop(t);
            }
            CompoundTag out = new CompoundTag();
            Spot.put(out, "pos", post.getBlockPos());
            out.put("trains", trains(w, w.net.trains()));
            Net.send(player, LIST, out);
        });
    }

    /** The post a message is about, if the player stands at it. */
    @Nullable
    private static StationPostBlockEntity post(ServerPlayer player, CompoundTag tag) {
        ServerLevel level = player.serverLevel();
        BlockPos pos = Spot.get(tag, "pos");
        if (player.isSpectator() || !player.canInteractWithBlock(pos, 4) || !Chunks.there(level, pos)) return null;
        return level.getBlockEntity(pos) instanceof StationPostBlockEntity post ? post : null;
    }

    // ------------------------------------------------------------------ to clients

    static void view(ServerPlayer player, CompoundTag tag) {
        Net.send(player, VIEW, tag);
    }

    static void info(ServerPlayer player, CompoundTag tag) {
        Net.send(player, INFO, tag);
    }

    static void openStation(ServerPlayer player, StationPostBlockEntity post) {
        sendStation(player, post, true);
    }

    private static void sendStation(ServerPlayer player, StationPostBlockEntity post, boolean open) {
        RailWorld w = RailWorld.of(player.serverLevel());
        RailGraph.Station s = w.stationAt(post.getBlockPos());
        CompoundTag tag = new CompoundTag();
        Spot.put(tag, "pos", post.getBlockPos());
        tag.putBoolean("open", open);
        tag.putString("name", post.name());
        tag.putInt("color", post.color().getId());
        tag.putInt("limit", post.limit());
        tag.putInt("pipes", post.pipes());
        tag.putString("status", json(RailWords.station(s)));
        if (s != null) tag.put("trains", trains(w, s.booked()));
        Net.send(player, STATION, tag);
    }

    private static ListTag trains(RailWorld w, Collection<Train> trains) {
        ListTag out = new ListTag();
        for (Train t : trains) {
            if (out.size() >= 200) break;
            CompoundTag c = new CompoundTag();
            RailGraph.Cell at = t.stepCell(t.noseStep());
            c.putInt("id", t.id);
            c.putString("name", t.name);
            RailWorld there = w.rails.world(at.w);
            Component status = RailWords.status(t);
            c.putString("status", json(there == w ? status : RailWords.in(there).append(". ").append(status)));
            c.putBoolean("auto", t.auto());
            c.putBoolean("trouble", t.mood().trouble());
            c.putInt("cars", t.cars().size());
            c.putInt("x", at.x);
            c.putInt("y", at.y);
            c.putInt("z", at.z);
            StringBuilder route = new StringBuilder();
            for (Stop s : t.stops()) route.append(route.isEmpty() ? "" : ", ").append(s.station);
            c.putString("route", route.toString());
            out.add(c);
        }
        return out;
    }

    private static String json(Component text) {
        return Component.Serializer.toJson(text, RegistryAccess.EMPTY);
    }

    // ------------------------------------------------------------------ from the client

    public static void edit(CompoundTag tag) {
        Net.sendToServer(EDIT, tag);
    }

    /** Sets a post, or with nothing but its position in the tag asks how it is. */
    public static void post(CompoundTag tag) {
        Net.sendToServer(POST, tag);
    }

    public static void ask(BlockPos post, @Nullable Integer train, @Nullable Boolean go, boolean open) {
        CompoundTag tag = new CompoundTag();
        Spot.put(tag, "pos", post);
        if (train != null) tag.putInt("train", train);
        if (go != null) tag.putBoolean("go", go);
        if (open) tag.putBoolean("open", true);
        Net.sendToServer(ASK, tag);
    }

    private RailMsg() {}
}
