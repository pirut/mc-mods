package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.core.Ing;
import io.github.pirut.clamorworks.core.Recipe;
import io.github.pirut.clamorworks.core.drone.Role;
import io.github.pirut.clamorworks.core.logic.Calculator;
import io.github.pirut.clamorworks.core.logic.Comparer;
import io.github.pirut.clamorworks.core.logic.Condition;
import io.github.pirut.clamorworks.core.logic.Constant;
import io.github.pirut.clamorworks.core.logic.Ration;
import io.github.pirut.clamorworks.core.logic.Sense;
import io.github.pirut.clamorworks.core.logic.SignalGraph;
import io.github.pirut.clamorworks.core.logic.Tie;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.drone.DroneContent;
import io.github.pirut.clamorworks.drone.DroneLevel;
import io.github.pirut.clamorworks.drone.TagUse;
import io.github.pirut.clamorworks.gear.LongGunCore;
import io.github.pirut.clamorworks.logistics.ArmBlock;
import io.github.pirut.clamorworks.logistics.ArmBlockEntity;
import io.github.pirut.clamorworks.logistics.BeltBlockEntity;
import io.github.pirut.clamorworks.logistics.DividerBlock;
import io.github.pirut.clamorworks.logistics.PostBlockEntity;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.machine.Crafts;
import io.github.pirut.clamorworks.machine.MachineBlock;
import io.github.pirut.clamorworks.machine.MachineBlockEntity;
import io.github.pirut.clamorworks.machine.Status;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.plan.Settings;
import io.github.pirut.clamorworks.world.Builder;
import io.github.pirut.clamorworks.world.Chunks;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Stacks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Copying the settings of one block to others with two keys. What is copied stays on the server, for each player until they leave or the
 * game ends: a client only says which block it means. Between blocks of one kind everything goes over; between others what makes sense.
 */
public final class Stamp {
    public static final String COPY_KEY = "key.clamorworks.copy_settings", PASTE_KEY = "key.clamorworks.paste_settings";
    /** Blocks further off than a player can reach that still count: big machines are clicked at their edge. */
    private static final double BEYOND = 2;
    /** Words in one message. */
    private static final int MOST_WORDS = 4;

    /**
     * @param tag  as a plan keeps it, with the tag of a chest
     * @param kind what it is on a signal cable, and how it is set there; null if it isn't on one
     */
    private record Clip(BlockState from, CompoundTag tag, @Nullable Ties.Sort sort, @Nullable KnotKind kind, String set, ServerLevel level, BlockPos at) {
        CompoundTag own() {
            return tag.getCompound(Settings.OWN);
        }
    }

    private static final Map<UUID, Clip> CLIPS = new HashMap<>();
    private static final Map<UUID, Long> LAST = new HashMap<>();

    static void clear() {
        CLIPS.clear();
        LAST.clear();
    }

    /** Players who left take their copy along. */
    static void tidy(MinecraftServer server) {
        if (CLIPS.isEmpty() && LAST.isEmpty() || server.getTickCount() % 200 != 0) return;
        CLIPS.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        LAST.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
    }

    static void asked(ServerPlayer player, CompoundTag ask) {
        ServerLevel level = player.serverLevel();
        BlockPos at = BlockPos.of(ask.getLong("pos"));
        Long last = LAST.put(player.getUUID(), level.getGameTime());
        if (last != null && last == level.getGameTime()) return;
        if (player.isSpectator() || !player.isAlive() || !Chunks.there(level, at) || !player.canInteractWithBlock(at, BEYOND)) return;
        BlockPos pos = BigBlock.resolve(level, at).immutable();
        if (!Chunks.there(level, pos, SignalWorld.NEAR)) return;
        if (!ask.getBoolean("paste")) copy(player, level, pos);
        else if (player.mayBuild() && level.mayInteract(player, pos)) paste(player, level, pos);
        else no(player, Txt.of("paste.not_allowed", "You can't change anything here"));
    }

    // ------------------------------------------------------------------ copying

    private static void copy(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Clip c = read(level, pos);
        if (c == null) {
            no(player, Txt.of("paste.nothing", "Nothing to copy on this: %s", level.getBlockState(pos).getBlock().getName()));
            return;
        }
        CLIPS.put(player.getUUID(), c);
        List<Component> words = new ArrayList<>();
        words.add(c.from.getBlock().getName());
        int names = words.size();
        own(level, c.from, c.own(), words);
        if (c.tag.contains(DroneLevel.TAG)) words.add(wishes(level, c.tag.getCompound(DroneLevel.TAG)));
        if (c.tag.contains(Settings.FRONT) || c.tag.contains(Settings.BACK)) words.add(Txt.of("paste.writing", "its writing"));
        if (c.kind != null) knot(c.kind, c.set, words);
        if (words.size() == names) words.add(Txt.of("paste.as_new", "nothing set"));
        say(player, Txt.of("paste.copied", "Copied: %s. %s puts it on another block", list(words), Component.keybind(PASTE_KEY)));
        player.playNotifySound(SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.8f, 1.2f);
    }

    /** What is set on a block; null if there is nothing that could be. */
    @Nullable
    private static Clip read(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        CompoundTag tag = Settings.copy(level, pos), chest = DroneLevel.of(level).copyTagAt(pos);
        if (tag == null) tag = new CompoundTag();
        // Kept apart, with more about it
        tag.remove(Settings.MORE);
        // The wires somebody cut lead to places round this one pole: that is for plans
        if (level.getBlockEntity(pos) instanceof PostBlockEntity) tag.remove(Settings.OWN);
        if (chest != null) tag.put(DroneLevel.TAG, chest);
        SignalWorld.Knot k = SignalWorld.of(level).knot(pos);
        KnotKind kind = k != null ? k.kind : state.getBlock() instanceof Knotted n ? n.kind() : null;
        if (tag.isEmpty() && kind == null && !settable(level.getBlockEntity(pos), state)) return null;
        return new Clip(state, tag, Ties.sort(level, pos, state), kind, k != null ? k.set : kind != null ? kind.fresh() : "", level, pos);
    }

    /** Whether a block of ours has anything to set, cables aside. */
    private static boolean settable(@Nullable BlockEntity be, BlockState state) {
        if (be instanceof MachineBlockEntity m) return MachineBlockEntity.settable(m.spec());
        if (be instanceof BeltBlockEntity) return state.getBlock() instanceof DividerBlock;
        return be instanceof Builder && !(be instanceof PostBlockEntity);
    }

    // ------------------------------------------------------------------ pasting

    /** What went over, and what didn't and why. */
    private static final class Result {
        final List<Component> done = new ArrayList<>();
        Component why;

        void not(Component reason) {
            if (why == null) why = reason;
        }
    }

    private static void paste(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Clip c = CLIPS.get(player.getUUID());
        if (c == null) {
            no(player, Txt.of("paste.none", "Nothing copied yet. Look at a block and press %s", Component.keybind(COPY_KEY)));
            return;
        }
        BlockState state = level.getBlockState(pos);
        Result r = new Result();
        BlockEntity be = level.getBlockEntity(pos);
        if (settable(be, state)) pasteOwn(player, level, c, be, state, r);
        if (be instanceof SignBlockEntity sign && (c.tag.contains(Settings.FRONT) || c.tag.contains(Settings.BACK))) {
            if (sign.isWaxed()) {
                r.not(Txt.of("paste.waxed", "This sign is waxed"));
            } else {
                CompoundTag words = new CompoundTag();
                for (String side : new String[] {Settings.FRONT, Settings.BACK}) if (c.tag.contains(side)) words.put(side, c.tag.get(side).copy());
                Settings.paste(level, pos, words, Turn.NONE);
                r.done.add(Txt.of("paste.writing", "its writing"));
            }
        }
        if (c.kind != null) pasteKnot(player, level, c, pos, state, r);
        pasteTag(level, c, pos, be, r);
        Component name = state.getBlock().getName();
        if (r.done.isEmpty()) {
            no(player, r.why != null ? r.why : Txt.of("paste.no_use", "%s has no use for the settings of this: %s", name, c.from.getBlock().getName()));
            return;
        }
        MutableComponent text = Txt.of("paste.pasted", "%s: %s", name, list(r.done));
        if (r.why != null) text.append(". ").append(r.why.copy().withStyle(ChatFormatting.YELLOW));
        say(player, text);
        level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.8f, 1.3f);
    }

    private static void pasteOwn(ServerPlayer player, ServerLevel level, Clip c, BlockEntity be, BlockState state, Result r) {
        CompoundTag own = c.own();
        boolean same = c.from.getBlock() == state.getBlock();
        if (be instanceof MachineBlockEntity m) {
            if (own.contains("recipe")) {
                Component why = m.take(own.getString("recipe"), player);
                if (why != null) r.not(why);
                else own(level, state, only(own, "recipe"), r.done);
            } else if (MachineBlockEntity.picks(m.spec()) && c.from.getBlock() instanceof MachineBlock from && MachineBlockEntity.picks(from.spec())) {
                r.not(Txt.of("paste.no_recipe", "No recipe was chosen there"));
            }
            if (!same || MachineBlockEntity.picks(m.spec())) return;
            CompoundTag rest = own.copy();
            rest.remove("recipe");
            m.pasteSettings(rest, Mirror.NONE, Rotation.NONE);
            // The player's own hand may push it as far as it goes; a plan may not
            if (rest.contains("drive")) m.turn(rest.getByte("drive"));
            own(level, state, rest, r.done);
            if (rest.isEmpty()) r.done.add(Txt.of("paste.as_new", "nothing set"));
            return;
        }
        if (!(be instanceof Builder b)) return;
        if (be instanceof ArmBlockEntity arm && !arm.kind().filtered()) {
            // Nothing else can be set on an arm
            if (own.contains("filter")) r.not(Txt.of("paste.no_filter", "%s has no filter", state.getBlock().getName()));
            return;
        }
        if (same || isArm(c.from) && be instanceof ArmBlockEntity || c.from.getBlock() instanceof DividerBlock && state.getBlock() instanceof DividerBlock) {
            b.pasteSettings(own.copy(), Mirror.NONE, Rotation.NONE);
            int before = r.done.size();
            own(level, state, own, r.done);
            if (r.done.size() == before) r.done.add(Txt.of("paste.as_new", "nothing set"));
        } else if (own.contains("filter") && (be instanceof ArmBlockEntity || state.getBlock() instanceof DividerBlock)) {
            // Only the item: what else is set here stays
            CompoundTag now = new CompoundTag();
            b.copySettings(now);
            now.put("filter", own.getCompound("filter").copy());
            b.pasteSettings(now, Mirror.NONE, Rotation.NONE);
            own(level, state, only(own, "filter"), r.done);
        }
    }

    private static boolean isArm(BlockState state) {
        return state.getBlock() instanceof ArmBlock;
    }

    private static CompoundTag only(CompoundTag from, String key) {
        CompoundTag out = new CompoundTag();
        out.put(key, from.get(key).copy());
        return out;
    }

    // ------------------------------------------------------------------ cables

    private static void pasteKnot(ServerPlayer player, ServerLevel level, Clip c, BlockPos pos, BlockState state, Result r) {
        SignalWorld w = SignalWorld.of(level);
        SignalWorld.Knot k = w.make(pos);
        if (k == null) return;
        int before = r.done.size();
        if (k.kind != KnotKind.TIE) {
            if (k.kind == c.kind) {
                if (w.change(k, c.set)) knot(k.kind, k.set, r.done);
            } else if (k.kind == KnotKind.COMPARER && c.kind == KnotKind.TIE) {
                Tie.Settings from = Tie.Settings.parse(c.set);
                Comparer.Settings now = Comparer.Settings.parse(k.set);
                if (from != null && from.when() != null && now != null && w.change(k, new Comparer.Settings(from.when(), null, now.say(), now.as(), now.red()).text())) {
                    r.done.add(when(from.when()));
                }
            }
        } else {
            Tie.Settings next = merged(c, k, Ties.sort(level, pos, state), Ties.port(level, pos));
            if (next != null && w.change(k, next.text())) knot(k.kind, k.set, r.done);
        }
        if (r.done.size() > before && !c.kind.split() && !k.kind.split()) tie(player, level, c, w, k, state, r);
        w.tidy(k);
    }

    /** What a tied block takes of another one's settings; null if nothing. */
    @Nullable
    private static Tie.Settings merged(Clip c, SignalWorld.Knot k, @Nullable Ties.Sort sort, @Nullable SignalPort port) {
        Tie.Settings now = Tie.Settings.parse(k.set), from = c.kind == KnotKind.TIE ? Tie.Settings.parse(c.set) : null;
        Comparer.Settings comparer = c.kind == KnotKind.COMPARER ? Comparer.Settings.parse(c.set) : null;
        if (now == null || from == null && comparer == null) return null;
        boolean takes = port != null && port.takesCondition(), alike = from != null && sort == c.sort;
        // A lamp can't say what makes a sign write, and the other way round
        if (!takes && !alike || from != null && from.when() == null && !alike) return null;
        Condition when = !takes ? now.when() : from != null ? from.when() : comparer.on();
        return new Tie.Settings(alike && sort == Ties.Sort.PORT ? from.send() : now.send(), when, alike && sort == Ties.Sort.SIGN ? from.show() : now.show(),
                alike && sort == Ties.Sort.NOTE ? from.alarm() : now.alarm());
    }

    /** Hangs a block on the cables of the one that was copied: from the nearest block on them, with a cable out of the player's pockets. */
    private static void tie(ServerPlayer player, ServerLevel level, Clip c, SignalWorld w, SignalWorld.Knot k, BlockState state, Result r) {
        SignalWorld.Knot from = c.level == level ? w.knot(c.at) : null;
        if (from == null || from == k || from.kind != c.kind) return;
        for (int color = 0; color < SignalGraph.COLORS; color++) {
            SignalGraph g = w.graph();
            if (g.spread(from.node, SignalGraph.IN, color) == 0 || g.together(from.node, SignalGraph.IN, k.node, SignalGraph.IN, color)) continue;
            long[] best = {0, 0, Long.MAX_VALUE};
            g.along(from.node, SignalGraph.IN, color, (id, side) -> {
                BlockPos o = BlockPos.of(id);
                long d = (long) o.distSqr(k.pos);
                if (d >= best[2] || !o.closerThan(k.pos, Cables.LONGEST + 0.5) && !Cables.posts(level, o, k.pos)) return;
                best[0] = id;
                best[1] = side;
                best[2] = d;
            });
            ItemStack cable = new ItemStack(LogicContent.cable(color));
            SignalWorld.Knot o = best[2] == Long.MAX_VALUE ? null : w.knot(BlockPos.of(best[0]));
            if (o == null) {
                r.not(Txt.of("paste.cable_far", "Too far from the cable to tie it"));
            } else if (!player.hasInfiniteMaterials() && !pay(player.getInventory(), cable)) {
                r.not(Txt.of("paste.no_cable", "Tie it yourself: you carry no %s", cable.getHoverName()));
            } else {
                if (k.knobs[color] == 0) k.knobs[color] = from.knobs[color] != 0 && c.from == state ? from.knobs[color] : Cables.knob(color == SignalGraph.BLUE ? 5 : 11, 14, 8);
                w.toggle(color, o, (int) best[1], k, SignalGraph.IN);
                r.done.add(Txt.of("paste.tied", "tied with a %s", cable.getHoverName()));
            }
        }
    }

    private static boolean pay(Inventory in, ItemStack what) {
        for (int i = 0; i < in.getContainerSize(); i++) {
            ItemStack s = in.getItem(i);
            if (!ItemStack.isSameItemSameComponents(s, what)) continue;
            in.removeItem(i, 1);
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ tags of chests

    private static void pasteTag(ServerLevel level, Clip c, BlockPos pos, @Nullable BlockEntity be, Result r) {
        boolean tagged = c.tag.contains(DroneLevel.TAG), recipe = c.own().contains("recipe");
        if (!tagged && !recipe) return;
        int code = TagUse.at(level, pos);
        CompoundTag chest = c.tag.getCompound(DroneLevel.TAG);
        Role from = tagged ? Role.byId(chest.getString("role")) : null;
        if (code == 0) {
            // The tag itself is an item, and somebody has to have one
            if (be instanceof Container && !BuiltInRegistries.BLOCK.getKey(be.getBlockState().getBlock()).getNamespace().equals(Clamorworks.MOD_ID)) {
                r.not(Txt.of("paste.no_tag", "Put a tag on it first: %s", new ItemStack(DroneContent.tag(tagged ? from : Role.REQUEST)).getHoverName()));
            }
            return;
        }
        Role to = TagUse.role(code);
        if (!tagged) {
            if (!to.wants()) {
                r.not(Txt.of("paste.wrong_tag", "Only a request or buffer tag can ask for a recipe"));
                return;
            }
            Recipe what = Crafts.recipe(level, c.own().getString("recipe"));
            chest = what == null ? null : wishes(level, what, c.from.getBlock() instanceof MachineBlock m ? m.spec().speed() : 1);
            if (chest == null) {
                r.not(Txt.of("paste.no_items", "That recipe needs no items"));
                return;
            }
        } else if (!(from.wants() && to.wants() || to == Role.STORE && (from == Role.STORE || from.wants()) || from == Role.SUPPLY && to == Role.SUPPLY)) {
            r.not(Txt.of("paste.other_tag", "These two tags have nothing in common"));
            return;
        }
        if (DroneLevel.of(level).rewish(pos, chest)) r.done.add(wishes(level, chest));
    }

    /** What a recipe needs for a while, as a request. */
    @Nullable
    private static CompoundTag wishes(ServerLevel level, Recipe r, double speed) {
        int rounds = Ration.rounds(r.ticks(), speed);
        ListTag items = new ListTag();
        for (Ing i : r.in()) {
            ItemStack s = ModItems.stack(i.item(), 1);
            if (s.isEmpty()) continue;
            CompoundTag t = new CompoundTag();
            t.putByte("at", (byte) items.size());
            t.putInt("n", Ration.amount(i.count(), rounds, s.getMaxStackSize()));
            t.put("item", s.save(level.registryAccess()));
            items.add(t);
        }
        if (items.isEmpty()) return null;
        CompoundTag out = new CompoundTag();
        out.put("items", items);
        return out;
    }

    // ------------------------------------------------------------------ in words

    private static MutableComponent wishes(ServerLevel level, CompoundTag chest) {
        ListTag items = chest.getList("items", Tag.TAG_COMPOUND);
        List<Component> out = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            CompoundTag t = items.getCompound(i);
            ItemStack s = Stacks.quietly(level.registryAccess(), t.getCompound("item"));
            if (!s.isEmpty()) out.add(Component.literal(t.getInt("n") + " ").append(s.getHoverName()));
        }
        if (out.isEmpty()) return Txt.of("paste.asks_nothing", "its tag, nothing chosen");
        return Txt.of("paste.asks", "asks for %s", list(out));
    }

    private static MutableComponent when(Condition c) {
        return Txt.of("paste.while", "while %s", Names.of(c));
    }

    private static void knot(KnotKind kind, String set, List<Component> out) {
        switch (kind) {
            case TIE -> {
                Tie.Settings s = Tie.Settings.parse(set);
                if (s == null) return;
                if (s.when() != null) out.add(when(s.when()));
                if (!s.show().isEmpty()) out.add(Txt.of("paste.shows", "shows %s", Names.of(s.show().get(0))));
                if (s.when() == null && s.show().isEmpty()) out.add(s.send() ? Txt.of("paste.tells", "tells the cable what is in it") : Txt.of("paste.no_rule", "no rule"));
            }
            case SENSOR -> {
                Sense s = Sense.parse(set);
                if (s != null) out.add(s.as() == null ? Names.of(s.mode()) : Txt.of("paste.called", "%s, called %s", Names.of(s.mode()), Names.of(s.as())));
            }
            case CALCULATOR -> {
                Calculator s = Calculator.parse(set);
                if (s != null) out.add(s.out() == null ? Names.of(s) : Names.of(s).append(" = ").append(Names.of(s.out())));
            }
            case COMPARER -> {
                Comparer.Settings s = Comparer.Settings.parse(set);
                if (s != null) out.add(Names.of(s.on()));
            }
            case CONSTANT -> {
                Constant s = Constant.parse(set);
                if (s != null) out.add(Txt.of("paste.numbers", "%s numbers", s.lines().size()));
            }
        }
    }

    /** What is set on a block itself. Never fails: the tag may be older than the recipe in it. */
    private static void own(ServerLevel level, BlockState state, CompoundTag own, List<Component> out) {
        if (own.contains("recipe")) {
            Recipe r = Crafts.recipe(level, own.getString("recipe"));
            if (r != null) out.add(r.out().isEmpty() ? r.fluidOut() == null ? Component.literal(r.id()) : Status.fluidTitle(r.fluidOut().fluid())
                    : ModItems.stack(r.out().get(0).item(), 1).getHoverName());
        }
        if (own.contains("filter")) {
            ItemStack s = Stacks.quietly(level.registryAccess(), own.getCompound("filter"));
            if (!s.isEmpty()) out.add(state.getBlock() instanceof DividerBlock ? Txt.of("paste.sorts", "sorts out %s", s.getHoverName()) : Txt.of("paste.only", "only %s", s.getHoverName()));
        }
        if (own.contains("first_out") || own.contains("first_in")) out.add(Txt.of("paste.ways", "which way comes first"));
        if (own.contains("name")) out.add(Component.literal(own.getString("name")));
        if (own.contains("drive")) out.add(Txt.of("paste.drive", "drive %s", own.getByte("drive")));
        if (own.contains("shut")) out.add(Txt.of("status.shut", "Switched off"));
        if (own.contains("mode")) out.add(LongGunCore.does(own.getByte("mode")));
    }

    private static MutableComponent list(List<Component> words) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < Math.min(MOST_WORDS, words.size()); i++) out.append(i == 0 ? "" : ", ").append(words.get(i));
        return words.size() > MOST_WORDS ? out.append(", ").append(Txt.of("look.now.more", "%s more", words.size() - MOST_WORDS)) : out;
    }

    private static void say(ServerPlayer p, Component text) {
        p.displayClientMessage(text, true);
    }

    private static void no(ServerPlayer p, Component why) {
        say(p, why.copy().withStyle(ChatFormatting.YELLOW));
        p.playNotifySound(SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.5f, 1.2f);
    }

    private Stamp() {}
}
