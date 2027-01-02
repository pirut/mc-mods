package io.github.pirut.clamorworks.plan;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.clamorworks.core.plan.PlanShape;
import io.github.pirut.clamorworks.core.plan.PlanText;
import io.github.pirut.clamorworks.core.plan.Turn;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Spot;
import io.github.pirut.lib.Net;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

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
    /** Ticks between two of the dearer requests, and one more for so many blocks that were looked at or planned. Ticks between two imports. */
    private static final int REST = 4, WORK = 2_000, IMPORT_REST = 100;
    /** Bytes of plans that somebody is sent in a tick, on average and at most; and plans they may be waiting for. */
    private static final int MAIL = 60_000, MOST_MAIL = 1_000_000, MOST_WANTED = 64;

    /** Set by the client. */
    public static Consumer<CompoundTag> clientGhosts = tag -> {}, clientMarks = tag -> {}, clientPlan = tag -> {};

    private static final class Import {
        int next;
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    }

    private static final Map<ServerPlayer, Import> IMPORTS = new WeakHashMap<>();
    /** When somebody may ask for the next of the dearer things, and import the next plans. */
    private static final Map<ServerPlayer, Long> READY = new WeakHashMap<>(), IMPORT_READY = new WeakHashMap<>();

    /** Plans that somebody's client asked for and wasn't sent yet, and how many bytes may go out to it. */
    private static final class Mail {
        final LinkedHashSet<Long> wanted = new LinkedHashSet<>();
        int credit = MOST_MAIL;
    }

    private static final Map<ServerPlayer, Mail> MAILS = new WeakHashMap<>();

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
            Mail m = MAILS.computeIfAbsent(p, k -> new Mail());
            if (m.wanted.size() < MOST_WANTED) m.wanted.add(tag.getLong("id"));
            return;
        }
        if (p.isSpectator() || !p.isAlive() || !p.mayBuild()) return;
        ItemStack hand = p.getMainHandItem();
        switch (what) {
            case "copy" -> {
                if (hand.is(PlanContent.PLAN.get()) && !tired(p)) copy(p, hand, Spot.get(tag, "a"), Spot.get(tag, "b"));
            }
            case "paste" -> {
                if (!tired(p)) paste(p, hand, Spot.get(tag, "at"), Turn.of(tag.getInt("turn")));
            }
            case "mark" -> {
                if (!tired(p)) mark(p, hand, Spot.get(tag, "a"), Spot.get(tag, "b"), tag.getInt("how"));
            }
            case "undo" -> {
                // By way of the map, since what was ordered last may be far away, or in another world
                if (!tired(p)) Remote.hands.undo(p, text -> {
                    if (!p.hasDisconnected()) say(p, text);
                });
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

    /** Sends the plans that were asked for, a few at a time. */
    static void tick(MinecraftServer server) {
        if (MAILS.isEmpty()) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Mail m = MAILS.get(p);
            if (m == null) continue;
            m.credit = Math.min(MOST_MAIL, m.credit + MAIL);
            for (Iterator<Long> i = m.wanted.iterator(); i.hasNext() && m.credit > 0; ) {
                long id = i.next();
                i.remove();
                CompoundTag out = new CompoundTag();
                out.putLong("id", id);
                byte[] packed = PlanStore.get(server).packed(id);
                if (packed != null) out.putByteArray("plan", packed);
                m.credit -= 1_000 + (packed == null ? 0 : packed.length);
                Net.send(p, PLAN, out);
            }
        }
    }

    private static boolean tired(ServerPlayer p) {
        long now = p.server.getTickCount();
        if (now < READY.getOrDefault(p, Long.MIN_VALUE)) return true;
        READY.put(p, now + REST);
        return false;
    }

    /** After something big it takes longer until the next. */
    private static void worked(ServerPlayer p, long blocks) {
        READY.put(p, p.server.getTickCount() + REST + blocks / WORK);
    }

    private static long volume(BlockPos a, BlockPos b) {
        return (Math.abs(a.getX() - b.getX()) + 1L) * (Math.abs(a.getY() - b.getY()) + 1) * (Math.abs(a.getZ() - b.getZ()) + 1);
    }

    private static boolean near(ServerPlayer p, BlockPos at) {
        return p.blockPosition().distSqr(at) < REACH * REACH;
    }

    private static void say(ServerPlayer p, Component text) {
        p.displayClientMessage(text, true);
    }

    private static void sound(ServerPlayer p, float pitch) {
        Sounds.PLAN_RUSTLE.at(p.serverLevel(), p.blockPosition(), 1, pitch);
    }

    private static void copy(ServerPlayer p, ItemStack hand, BlockPos a, BlockPos b) {
        if (!near(p, a) || !near(p, b) || PlanRef.of(hand) != null) return;
        PlanShape shape = PlanShapes.copy(p.serverLevel(), a, b, PlanRef.ground(hand));
        // A box that is too big isn't even looked at
        worked(p, Math.min(PlanShapes.MOST_LOOKED_AT, volume(a, b)));
        long id = shape == null ? 0 : PlanStore.get(p.server).put(shape, p.getUUID());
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
        Ghosts.Count n = Ghosts.of(p.serverLevel()).paste(p, shape, at, turn, ref.clear(), ref.name(), false);
        worked(p, 4L * shape.size());
        say(p, pasted(n));
        sound(p, 1.3f);
    }

    static Component pasted(Ghosts.Count n) {
        MutableComponent text = Txt.of("plan.pasted", "Planned %s blocks", n.done());
        if (n.there() > 0) text.append(Txt.of("plan.there", ", %s there already", n.there()));
        if (n.blocked() > 0) text.append(Txt.of("plan.blocked", ", %s have no room", n.blocked()));
        if (n.outside() > 0) text.append(Txt.of("plan.outside", ", %s out of bounds", n.outside()));
        return text;
    }

    static Component undone(int n) {
        return n == 0 ? Txt.of("plan.no_undo", "Nothing to take back") : Txt.of("plan.undone_last", "Took back what you did last: %s blocks", n);
    }

    static Component marked(Ghosts.Marker m, int n) {
        return switch (m) {
            case TAKE_DOWN -> Txt.of("plan.marked_down", "%s blocks to take down", n);
            case ERASE -> Txt.of("plan.erased", "Forgot %s planned blocks and marks", n);
            default -> n == 0 ? Txt.of("plan.no_upgrade", "Nothing in there comes in another tier") : Txt.of("plan.marked_up", "%s blocks to change", n);
        };
    }

    private static void mark(ServerPlayer p, ItemStack hand, BlockPos a, BlockPos b, int how) {
        Ghosts.Marker[] all = Ghosts.Marker.values();
        if (how < 0 || how >= all.length || !near(p, a) || !near(p, b)) return;
        Ghosts.Marker m = all[how];
        boolean down = hand.is(PlanContent.TAKE_DOWN.get());
        if (!down && !hand.is(PlanContent.UPGRADE.get()) || m != Ghosts.Marker.ERASE && down != (m == Ghosts.Marker.TAKE_DOWN)) return;
        long volume = volume(a, b);
        if (volume > 400_000) {
            say(p, Txt.of("plan.too_big", "That box is too big").withStyle(ChatFormatting.YELLOW));
            return;
        }
        int n = Ghosts.of(p.serverLevel()).mark(p, a, b, m, true, false).done();
        worked(p, volume);
        say(p, marked(m, n));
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
        boolean book = hand.is(PlanContent.BOOK.get());
        if (!book && !hand.is(PlanContent.PLAN.get())) return;
        long now = p.server.getTickCount();
        if (now < IMPORT_READY.getOrDefault(p, Long.MIN_VALUE)) {
            say(p, Txt.of("plan.import_wait", "One at a time. Try again in a few seconds").withStyle(ChatFormatting.YELLOW));
            return;
        }
        IMPORT_READY.put(p, now + IMPORT_REST);
        // Plans from others can be big: they are unpacked beside the game, not in its way
        byte[] all = in.bytes.toByteArray();
        CompletableFuture.supplyAsync(() -> Read.of(all, book ? PlanRef.BOOK_PAGES : 1), Util.backgroundExecutor()).whenCompleteAsync((read, e) -> {
            if (!p.hasDisconnected() && p.isAlive()) taken(p, read);
        }, p.server);
    }

    /** One of the plans in a text, and all of them: as far as they are wanted. */
    private record Got(PlanText.Named plan, PlanStore.Packed packed) {}

    private record Read(List<Got> plans, int all) {
        /** Null if it is no plan. On any thread. */
        @Nullable
        static Read of(byte[] bytes, int most) {
            try {
                List<PlanText.Named> in = PlanText.unpack(bytes);
                List<Got> out = new ArrayList<>();
                for (PlanText.Named n : in) {
                    PlanStore.Packed packed = out.size() < most ? PlanStore.pack(n.shape()) : null;
                    if (packed != null) out.add(new Got(n, packed));
                }
                return new Read(out, in.size());
            } catch (PlanText.Bad e) {
                return null;
            }
        }
    }

    /** Into what is in the hand by now. */
    private static void taken(ServerPlayer p, @Nullable Read read) {
        if (read == null || read.plans.isEmpty()) {
            say(p, Txt.of("plan.bad_text", "That is no plan").withStyle(ChatFormatting.YELLOW));
            return;
        }
        ItemStack hand = p.getMainHandItem();
        PlanStore store = PlanStore.get(p.server);
        if (hand.is(PlanContent.BOOK.get())) {
            List<PlanRef> pages = PlanRef.pages(hand);
            int before = pages.size();
            for (Got g : read.plans) {
                if (pages.size() < PlanRef.BOOK_PAGES) pages.add(PlanRef.of(store.put(g.packed, p.getUUID()), g.plan.name(), g.plan.icon(), g.plan.shape()));
            }
            PlanRef.pages(hand, pages, pages.size() > before ? before : PlanRef.page(hand));
            say(p, Txt.of("plan.book_got", "%s new plans in the book", pages.size() - before));
        } else if (hand.is(PlanContent.PLAN.get()) && PlanRef.of(hand) == null) {
            PlanText.Named n = read.plans.get(0).plan;
            write(p, hand, PlanRef.of(store.put(read.plans.get(0).packed, p.getUUID()), n.name(), n.icon(), n.shape()));
            say(p, read.all == 1 ? Txt.of("plan.got", "Plan read: %s blocks", n.shape().size())
                    : Txt.of("plan.got_first", "Read the first of %s plans. A Plan Book takes them all", read.all));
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
        Spot.put(tag, "a", a);
        Spot.put(tag, "b", b);
        Net.sendToServer(ASK, tag);
    }

    public static void paste(BlockPos at, Turn turn) {
        CompoundTag tag = ask("paste");
        Spot.put(tag, "at", at);
        tag.putInt("turn", turn.code());
        Net.sendToServer(ASK, tag);
    }

    /** What a marker does with a box, by number: take down, one tier up, to the best, one down, forget all plans and marks. */
    public static final int MARK_DOWN = 0, MARK_UP = 1, MARK_TOP = 2, MARK_LOWER = 3, MARK_ERASE = 4;

    public static void mark(BlockPos a, BlockPos b, int how) {
        CompoundTag tag = ask("mark");
        Spot.put(tag, "a", a);
        Spot.put(tag, "b", b);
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
