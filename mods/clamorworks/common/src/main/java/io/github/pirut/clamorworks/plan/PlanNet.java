package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.lib.Net;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Messages about plans. Everything a client asks for is about the plan or marker in that player's main hand, and about places near them;
 * what doesn't fit is dropped.
 */
public final class PlanNet {
    /** To clients, by chunk: states of ghosts, and marks. */
    static final ResourceLocation GHOSTS = Clamorworks.id("ghosts"), MARKS = Clamorworks.id("plan_marks");
    /** To a client: {id, plan} a packed plan it asked for; plan missing if it is lost. */
    private static final ResourceLocation PLAN = Clamorworks.id("plan");
    /** To the server: {do, ...}. */
    private static final ResourceLocation ASK = Clamorworks.id("plan_ask");

    /** Blocks from a player to either corner of a box, and to where they paste. */
    private static final int REACH = 160;
    /** Bytes of an imported plan in one message: the game takes no more than 32 KB at once from a client. */
    private static final int PART = 24_000, MOST_PARTS = 32;
    /** Ticks between two of the dearer requests. */
    private static final int REST = 4;

    /** Set by the client. */
    public static Consumer<CompoundTag> clientGhosts = tag -> {}, clientMarks = tag -> {}, clientPlan = tag -> {};

    private static final class Import {
        int next;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    }

    private static final Map<ServerPlayer, Import> IMPORTS = new WeakHashMap<>();
    private static final Map<ServerPlayer, Long> LAST = new WeakHashMap<>();

    static void init() {
        Net.toClient(GHOSTS, tag -> clientGhosts.accept(tag));
        Net.toClient(MARKS, tag -> clientMarks.accept(tag));
        Net.toClient(PLAN, tag -> clientPlan.accept(tag));
        Net.toServer(ASK, PlanNet::asked);
    }

    /** For the client's start-up code. */
    public static void clientGhost(Function<BlockPos, BlockState> ghost) {
        HandWork.clientGhost = ghost;
    }

    private static void asked(ServerPlayer p, CompoundTag tag) {
        String what = tag.getString("do");
        if (what.equals("get")) {
            CompoundTag out = new CompoundTag();
            out.putLong("id", tag.getLong("id"));
            byte[] packed = PlanStore.get(p.server).packed(tag.getLong("id"));
            if (packed != null) out.putByteArray("plan", packed);
            Net.send(p, PLAN, out);
            return;
        }
        if (p.isSpectator() || !p.isAlive() || !p.mayBuild()) return;
        ItemStack hand = p.getMainHandItem();
        switch (what) {
            case "copy" -> {
                if (hand.is(PlanContent.PLAN.get()) && !tired(p)) copy(p, hand, BlockPos.of(tag.getLong("a")), BlockPos.of(tag.getLong("b")));
            }
            case "paste" -> {
                if (!tired(p)) paste(p, hand, BlockPos.of(tag.getLong("at")), Turn.of(tag.getInt("turn")));
            }
            case "mark" -> {
                if (!tired(p)) mark(p, hand, BlockPos.of(tag.getLong("a")), BlockPos.of(tag.getLong("b")), tag.getInt("how"));
            }
            case "undo" -> {
                int n = Ghosts.of(p.serverLevel()).undo(p);
                say(p, n == 0 ? Txt.of("plan.no_undo", "Nothing to take back") : Txt.of("plan.undone", "Took back the last paste: %s blocks", n));
            }
            case "name" -> {
                PlanRef ref = PlanRef.of(hand);
                if (ref != null) PlanRef.write(hand, ref.named(tag.getString("name"), tag.getString("icon")).clearing(tag.getBoolean("clear")));
            }
            case "ground" -> {
                if (hand.is(PlanContent.PLAN.get()) && PlanRef.of(hand) == null) PlanRef.ground(hand, tag.getBoolean("on"));
            }
            case "erase" -> PlanRef.write(hand, null);
            case "import" -> take(p, hand, tag);
            case "book" -> book(p, hand, tag.getString("page"), tag.getInt("i"));
            default -> {
            }
        }
    }

    private static boolean tired(ServerPlayer p) {
        long now = p.serverLevel().getGameTime();
        Long last = LAST.get(p);
        if (last != null && now - last >= 0 && now - last < REST) return true;
        LAST.put(p, now);
        return false;
    }

    private static boolean near(ServerPlayer p, BlockPos at) {
        return p.blockPosition().distSqr(at) < REACH * REACH;
    }

    private static void say(ServerPlayer p, Component text) {
        p.displayClientMessage(text, true);
    }

    private static void sound(ServerPlayer p, float pitch) {
        p.serverLevel().playSound(null, p.blockPosition(), SoundEvents.BOOK_PAGE_TURN, SoundSource.PLAYERS, 0.8f, pitch);
    }

    private static void copy(ServerPlayer p, ItemStack hand, BlockPos a, BlockPos b) {
        if (!near(p, a) || !near(p, b) || PlanRef.of(hand) != null) return;
        PlanShape shape = PlanShapes.copy(p.serverLevel(), a, b, PlanRef.ground(hand));
        long id = shape == null ? 0 : PlanStore.get(p.server).put(shape);
        if (id == 0) {
            say(p, Txt.of("plan.nothing", "Nothing to copy in there, or too much of it").withStyle(ChatFormatting.YELLOW));
            return;
        }
        write(p, hand, PlanRef.of(id, "", most(shape), shape));
        say(p, Txt.of("plan.copied", "Copied %s blocks. Use to paste, sneak and use to name it", shape.size()));
        sound(p, 1);
    }

    /** What there is most of, as a picture. */
    private static String most(PlanShape shape) {
        var all = PlanShapes.materials(shape);
        return all.isEmpty() ? "" : io.github.pirut.clamorworks.ModItems.id(all.get(0).getKey().item());
    }

    /** Onto one sheet of a stack of blank ones. */
    private static void write(ServerPlayer p, ItemStack blank, PlanRef ref) {
        if (blank.getCount() == 1) {
            PlanRef.ground(blank, false);
            PlanRef.write(blank, ref);
            return;
        }
        ItemStack one = blank.split(1);
        PlanRef.ground(one, false);
        PlanRef.write(one, ref);
        // The written one in hand, the rest back into the pockets
        ItemStack rest = blank.copy();
        p.getInventory().setItem(p.getInventory().selected, one);
        p.getInventory().placeItemBackInInventory(rest);
    }

    private static void paste(ServerPlayer p, ItemStack hand, BlockPos at, Turn turn) {
        PlanRef ref = PlanRef.of(hand);
        if (ref == null || !near(p, at)) return;
        PlanShape shape = PlanStore.get(p.server).shape(ref.id());
        if (shape == null) {
            say(p, Txt.of("plan.lost", "This plan has faded: nobody used it for too long").withStyle(ChatFormatting.YELLOW));
            return;
        }
        Ghosts.Count n = Ghosts.of(p.serverLevel()).paste(p, shape, at, turn, ref.clear());
        MutableComponent text = Txt.of("plan.pasted", "Planned %s blocks", n.done());
        if (n.there() > 0) text.append(Txt.of("plan.there", ", %s there already", n.there()));
        if (n.blocked() > 0) text.append(Txt.of("plan.blocked", ", %s have no room", n.blocked()));
        if (n.outside() > 0) text.append(Txt.of("plan.outside", ", %s out of bounds", n.outside()));
        say(p, text);
        sound(p, 1.3f);
    }

    private static void mark(ServerPlayer p, ItemStack hand, BlockPos a, BlockPos b, int how) {
        Ghosts.Marker[] all = Ghosts.Marker.values();
        if (how < 0 || how >= all.length || !near(p, a) || !near(p, b)) return;
        Ghosts.Marker m = all[how];
        boolean down = hand.is(PlanContent.TAKE_DOWN.get());
        if (!down && !hand.is(PlanContent.UPGRADE.get()) || m != Ghosts.Marker.ERASE && down != (m == Ghosts.Marker.TAKE_DOWN)) return;
        long volume = (Math.abs(a.getX() - b.getX()) + 1L) * (Math.abs(a.getY() - b.getY()) + 1) * (Math.abs(a.getZ() - b.getZ()) + 1);
        if (volume > 400_000) {
            say(p, Txt.of("plan.too_big", "That box is too big").withStyle(ChatFormatting.YELLOW));
            return;
        }
        int n = Ghosts.of(p.serverLevel()).mark(p, a, b, m).done();
        say(p, switch (m) {
            case TAKE_DOWN -> Txt.of("plan.marked_down", "%s blocks to take down", n);
            case ERASE -> Txt.of("plan.erased", "Forgot %s planned blocks and marks", n);
            default -> n == 0 ? Txt.of("plan.no_upgrade", "Nothing in there comes in another tier") : Txt.of("plan.marked_up", "%s blocks to change", n);
        });
        sound(p, 0.8f);
    }

    // ------------------------------------------------------------------ text from elsewhere

    private static void take(ServerPlayer p, ItemStack hand, CompoundTag tag) {
        int part = tag.getInt("part"), parts = tag.getInt("parts");
        byte[] bytes = tag.getByteArray("bytes");
        if (part == 0) IMPORTS.put(p, new Import());
        Import in = IMPORTS.get(p);
        if (in == null || part != in.next || parts < 1 || parts > MOST_PARTS || bytes.length > PART) {
            IMPORTS.remove(p);
            return;
        }
        in.bytes.writeBytes(bytes);
        if (++in.next < parts) return;
        IMPORTS.remove(p);
        if (tired(p)) return;
        List<PlanText.Named> plans;
        try {
            plans = PlanText.unpack(in.bytes.toByteArray());
        } catch (PlanText.Bad e) {
            say(p, Txt.of("plan.bad_text", "That is no plan").withStyle(ChatFormatting.YELLOW));
            return;
        }
        PlanStore store = PlanStore.get(p.server);
        if (hand.is(PlanContent.BOOK.get())) {
            List<PlanRef> pages = PlanRef.pages(hand);
            int before = pages.size();
            for (PlanText.Named n : plans) {
                long id = pages.size() < PlanRef.BOOK_PAGES ? store.put(n.shape()) : 0;
                if (id != 0) pages.add(PlanRef.of(id, n.name(), n.icon(), n.shape()));
            }
            PlanRef.pages(hand, pages, pages.size() > before ? before : PlanRef.page(hand));
            say(p, Txt.of("plan.book_got", "%s new plans in the book", pages.size() - before));
        } else if (hand.is(PlanContent.PLAN.get()) && PlanRef.of(hand) == null) {
            PlanText.Named n = plans.get(0);
            long id = store.put(n.shape());
            if (id == 0) return;
            write(p, hand, PlanRef.of(id, n.name(), n.icon(), n.shape()));
            say(p, plans.size() == 1 ? Txt.of("plan.got", "Plan read: %s blocks", n.shape().size())
                    : Txt.of("plan.got_first", "Read the first of %s plans. A Plan Book takes them all", plans.size()));
        } else {
            return;
        }
        sound(p, 1);
    }

    /** open: turn to a page (-1 closes it). add: copy the plan in an inventory slot into the book. out: copy the page onto a blank plan. */
    private static void book(ServerPlayer p, ItemStack hand, String what, int i) {
        if (!hand.is(PlanContent.BOOK.get())) return;
        List<PlanRef> pages = PlanRef.pages(hand);
        switch (what) {
            case "open" -> PlanRef.pages(hand, pages, i >= 0 && i < pages.size() ? i : -1);
            case "add" -> {
                Inventory in = p.getInventory();
                ItemStack from = i >= 0 && i < in.getContainerSize() ? in.getItem(i) : ItemStack.EMPTY;
                PlanRef ref = from.is(PlanContent.PLAN.get()) ? PlanRef.of(from) : null;
                if (ref == null || pages.size() >= PlanRef.BOOK_PAGES) return;
                pages.add(ref);
                PlanRef.pages(hand, pages, pages.size() - 1);
            }
            case "out" -> {
                PlanRef ref = PlanRef.of(hand);
                if (ref == null) return;
                Inventory in = p.getInventory();
                for (int k = 0; k < in.getContainerSize(); k++) {
                    ItemStack s = in.getItem(k);
                    if (!s.is(PlanContent.PLAN.get()) || PlanRef.of(s) != null) continue;
                    ItemStack one = s.split(1);
                    PlanRef.ground(one, false);
                    PlanRef.write(one, ref);
                    in.placeItemBackInInventory(one);
                    say(p, Txt.of("plan.page_out", "Copied onto a blank plan"));
                    return;
                }
                say(p, Txt.of("plan.no_blank", "You need a blank plan for that").withStyle(ChatFormatting.YELLOW));
            }
            default -> {
            }
        }
    }

    // ------------------------------------------------------------------ from the client

    private static CompoundTag ask(String what) {
        CompoundTag tag = new CompoundTag();
        tag.putString("do", what);
        return tag;
    }

    /** Asks for a plan's contents; the answer goes to {@link #clientPlan}. */
    public static void get(long id) {
        CompoundTag tag = ask("get");
        tag.putLong("id", id);
        Net.sendToServer(ASK, tag);
    }

    public static void copy(BlockPos a, BlockPos b) {
        CompoundTag tag = ask("copy");
        tag.putLong("a", a.asLong());
        tag.putLong("b", b.asLong());
        Net.sendToServer(ASK, tag);
    }

    public static void paste(BlockPos at, Turn turn) {
        CompoundTag tag = ask("paste");
        tag.putLong("at", at.asLong());
        tag.putInt("turn", turn.code());
        Net.sendToServer(ASK, tag);
    }

    /** What a marker does with a box, by number: take down, one tier up, to the best, one down, forget all plans and marks. */
    public static final int MARK_DOWN = 0, MARK_UP = 1, MARK_TOP = 2, MARK_LOWER = 3, MARK_ERASE = 4;

    public static void mark(BlockPos a, BlockPos b, int how) {
        CompoundTag tag = ask("mark");
        tag.putLong("a", a.asLong());
        tag.putLong("b", b.asLong());
        tag.putInt("how", how);
        Net.sendToServer(ASK, tag);
    }

    /** undo, erase */
    public static void plain(String what) {
        Net.sendToServer(ASK, ask(what));
    }

    public static void name(String name, String icon, boolean clear) {
        CompoundTag tag = ask("name");
        tag.putString("name", name);
        tag.putString("icon", icon);
        tag.putBoolean("clear", clear);
        Net.sendToServer(ASK, tag);
    }

    public static void ground(boolean on) {
        CompoundTag tag = ask("ground");
        tag.putBoolean("on", on);
        Net.sendToServer(ASK, tag);
    }

    public static void book(String what, int i) {
        CompoundTag tag = ask("book");
        tag.putString("page", what);
        tag.putInt("i", i);
        Net.sendToServer(ASK, tag);
    }

    /** False if it is too long to send. */
    public static boolean send(List<PlanText.Named> plans) {
        byte[] all = PlanText.pack(plans);
        int parts = (all.length + PART - 1) / PART;
        if (parts > MOST_PARTS) return false;
        for (int i = 0; i < parts; i++) {
            CompoundTag tag = ask("import");
            tag.putInt("part", i);
            tag.putInt("parts", parts);
            tag.putByteArray("bytes", Arrays.copyOfRange(all, i * PART, Math.min(all.length, (i + 1) * PART)));
            Net.sendToServer(ASK, tag);
        }
        return true;
    }

    private PlanNet() {}
}
