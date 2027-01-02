package io.github.pirut.clamorworks.skarn;

import io.github.pirut.clamorworks.gear.DefenceBlockEntity;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.machine.TuningForkItem;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.Sounds;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * What players are told of the Skarn: that they have been heard, that an attack is on its way and from where, and how it went. In the chat, where
 * it can be read again, with a low hum from the side they come from. Exact numbers and a longer warning are what the Listening Post is for.
 */
final class Warnings {
    /** Blocks round the works within which somebody is told. */
    private static final int NEAR = 200;

    /**
     * The first nest that is half full of a world's noise. Said once in a world, and once in its Nether.
     *
     * @param minutes until the first attack, in the Nether; else 0
     * @return whether there was anybody to hear it
     */
    static boolean heard(ServerLevel level, BlockPos works, BlockPos nest, int minutes) {
        List<ServerPlayer> near = near(level, works);
        for (ServerPlayer p : near) {
            if (minutes > 0) {
                say(p, Txt.of("skarn.heard_below", "Something in the rock to the %s has heard your works. In %s minutes the Cinder Skarn come, and not just a few.", way(works, nest), minutes), ChatFormatting.GOLD);
                say(p, Txt.of("skarn.below", "Fire and lava do nothing to them. Beam turrets hurt them double. They climb, and come from every floor of the cave."), ChatFormatting.YELLOW);
            } else {
                say(p, Txt.of("skarn.heard", "Something in the ground to the %s has heard your works. Skarn will come for whatever is loud.", way(works, nest)), ChatFormatting.GOLD);
            }
            if (!defended(level, works)) say(p, need(), ChatFormatting.YELLOW);
            hum(p, nest, Sounds.SKARN_HEARD, 1, 1);
        }
        return !near.isEmpty();
    }

    /** The first attack in the Nether, once more, a few minutes before it can come. */
    static void soon(ServerLevel level, BlockPos works, int minutes) {
        boolean bare = !defended(level, works);
        for (ServerPlayer p : near(level, works)) {
            say(p, Txt.of("skarn.soon", "The rock is stirring. %s minutes until the Cinder Skarn come for your works.", minutes), ChatFormatting.GOLD);
            if (bare) say(p, need(), ChatFormatting.YELLOW);
        }
    }

    /**
     * An attack sets out.
     *
     * @param starts where its columns gather
     * @param ticks  until the first of them is there
     * @param first  the first in this world: then it is said what they are after
     */
    static void coming(ServerLevel level, BlockPos works, List<BlockPos> starts, int size, int ticks, boolean first) {
        List<ServerPlayer> near = near(level, works);
        if (near.isEmpty() || starts.isEmpty()) return;
        List<Component> ways = new ArrayList<>();
        for (BlockPos s : starts) {
            Component w = way(works, s);
            if (!ways.contains(w)) ways.add(w);
        }
        Component from = ways.size() == 1 ? Txt.of("skarn.from_one", "the %s", ways.get(0))
                : ways.size() == 2 ? Txt.of("skarn.from_two", "the %s and the %s", ways.get(0), ways.get(1)) : Txt.of("skarn.from_all", "all sides");
        Component many = size < 40 ? Txt.of("skarn.band", "A band of Skarn") : size < 150 ? Txt.of("skarn.crowd", "A crowd of Skarn") : Txt.of("skarn.horde", "A horde of Skarn");
        int seconds = Math.max(10, Math.round(ticks / 200f) * 10);
        boolean bare = !defended(level, works);
        for (ServerPlayer p : near) {
            say(p, Txt.of("skarn.coming", "%s is coming from %s. The first are here in about %s seconds.", many, from, seconds), ChatFormatting.GOLD);
            if (first) say(p, Txt.of("skarn.first", "They break machines, and walls that stand in the way. Hard stone holds them up; turrets with clips stop them."), ChatFormatting.YELLOW);
            if (bare) say(p, need(), ChatFormatting.YELLOW);
            // A horn from each side, the first of them the loudest and no two at the same pitch
            for (int i = 0; i < Math.min(4, starts.size()); i++) hum(p, starts.get(i), Sounds.SKARN_HORN, i == 0 ? 1 : 0.55f, 1 - 0.07f * i);
        }
    }

    /** How an attack can end. */
    enum End { HELD, WON, GAVE_UP }

    /** It is over. {@code lost}: blocks of the works they broke. */
    static void over(ServerLevel level, BlockPos works, int fell, int lost, End end) {
        MutableComponent what = end == End.WON ? Txt.of("skarn.lost", "The Skarn have lain down. Nothing of yours is left standing here.")
                : end == End.GAVE_UP ? Txt.of("skarn.gave_up", "The Skarn got nowhere and have lain down. %s fell.", fell)
                : lost == 0 ? Txt.of("skarn.held", "The attack is over: %s Skarn fell, and nothing of yours.", fell)
                : Txt.of("skarn.over", "The attack is over: %s Skarn fell. They broke %s of your blocks.", fell, lost);
        for (ServerPlayer p : near(level, works)) say(p, what, ChatFormatting.GRAY);
    }

    /** The last nest of a field is broken. */
    static void beaten(ServerLevel level, BlockPos at, int nests) {
        for (ServerPlayer p : near(level, at)) {
            say(p, Txt.of("skarn.beaten", "That was the last of %s nests. The Skarn leave this land alone for a while, and what they had gathered is yours.", nests), ChatFormatting.GOLD);
        }
    }

    private static MutableComponent need() {
        return Txt.of("skarn.need", "Nothing here shoots back yet. Build a %s and put a %s in it.", SkarnContent.BOLT_TURRET.get().getName(), Clip.STONE.item().getDescription());
    }

    private static void say(ServerPlayer p, MutableComponent line, ChatFormatting color) {
        p.displayClientMessage(line.withStyle(color), false);
    }

    private static List<ServerPlayer> near(ServerLevel level, BlockPos at) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) if (Math.hypot(p.getX() - at.getX(), p.getZ() - at.getZ()) < NEAR) out.add(p);
        return out;
    }

    /** The side of {@code from} on which something lies. */
    private static Component way(BlockPos from, BlockPos to) {
        return TuningForkItem.way(to.getX() - from.getX(), to.getZ() - from.getZ());
    }

    /** Whether anything that shoots stands round a place. */
    private static boolean defended(ServerLevel level, BlockPos at) {
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                for (BlockEntity be : Chunks.things(level, (at.getX() >> 4) + x, (at.getZ() >> 4) + z, at.getY(), Chunks.ALL)) if (be instanceof TurretBlockEntity || be instanceof DefenceBlockEntity) return true;
            }
        }
        return false;
    }

    /** A call out of the ground, heard by one player from the side on which something is. */
    private static void hum(ServerPlayer p, BlockPos from, Sounds.Sound call, float loud, float pitch) {
        double dx = from.getX() + 0.5 - p.getX(), dz = from.getZ() + 0.5 - p.getZ(), d = Math.max(1, Math.hypot(dx, dz)), far = Math.min(d, 14);
        p.connection.send(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.wrapAsHolder(call.get()), call.source, p.getX() + dx / d * far, p.getY(), p.getZ() + dz / d * far,
                loud, pitch, p.getRandom().nextLong()));
    }

    private Warnings() {}
}
