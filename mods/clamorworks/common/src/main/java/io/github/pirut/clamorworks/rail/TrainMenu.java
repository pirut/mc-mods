package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Stop;
import io.github.pirut.clamorworks.core.rail.Train;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * Behind the train's screen: the fuel of its first engine, and its route. Slots: 3 for fuel, the player's 27, the hotbar. Everything else the screen shows
 * comes in messages ({@link RailMsg}). It can also be opened from a station, far from the train: then the fuel is out of reach.
 */
public final class TrainMenu extends AbstractContainerMenu {
    public static final int WIDTH = 248, HEIGHT = 234, FUEL_X = 182, FUEL_Y = 162, INVENTORY_Y = 151, FUEL = 3, MOST_STOPS = 24;

    /** Server only. */
    @Nullable
    private final RailWorld world;
    private final int trainId;
    /** The engine whose fire box the slots are; null if the train has none, and the slots lead nowhere. Only while that is so the menu stays open. */
    @Nullable
    private final Car engine;
    private final Player player;
    private int age;
    /** The last change from the client that was taken in. */
    private int heard;

    /** Client: what the server told last. */
    public Info info = new Info();

    /** What the screen shows of a train. */
    public static final class Info {
        public boolean known, auto, near, trouble, engine;
        public int id, stop, cars, edit;
        public String name = "";
        public List<Stop> stops = new ArrayList<>();
        public List<String> stations = List.of();
        public Component status = Component.empty();
        /** 0..1, or below 0 if it has no such cars. */
        public float cargo = -1, tanks = -1, heat;
        /** How whole the car is that is hurt most, 0..1. */
        public float health = 1;
    }

    /** Client. */
    public TrainMenu(int id, Inventory inventory) {
        this(id, inventory, null, null, 0);
    }

    private TrainMenu(int id, Inventory inventory, @Nullable Car engine, @Nullable RailWorld world, int train) {
        super(RailContent.TRAIN_MENU.get(), id);
        this.world = world;
        this.trainId = train;
        this.engine = engine;
        player = inventory.player;
        Container fuel = engine == null ? new SimpleContainer(FUEL) : CarBox.of(engine).items;
        for (int i = 0; i < FUEL; i++) addSlot(new FuelSlot(fuel, i, FUEL_X + i * 18, FUEL_Y));
        for (int row = 0; row < 3; row++) for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, 9 + row * 9 + c, 8 + c * 18, INVENTORY_Y + row * 18));
        for (int c = 0; c < 9; c++) addSlot(new Slot(inventory, c, 8 + c * 18, INVENTORY_Y + 58));
    }

    static void open(ServerPlayer player, Train t) {
        RailWorld w = RailWorld.of(player.serverLevel());
        Car engine = t.cars().stream().filter(c -> c.kind == CarKind.ENGINE).findFirst().orElse(null);
        player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new TrainMenu(id, inventory, engine, w, t.id), Component.literal(t.name)));
        if (player.containerMenu instanceof TrainMenu m) m.tell(player);
    }

    @Nullable
    private Train train() {
        return world == null ? null : world.net.train(trainId);
    }

    /** Whether a player can reach the train with their hands. */
    private boolean near(Player player) {
        if (world == null) return info.near;
        Train t = train();
        // Without an engine the slots lead nowhere
        if (t == null || !t.hasEngine()) return false;
        for (Car c : t.cars()) {
            CarEntity e = CarBox.of(c).entity;
            if (e != null && !e.isRemoved() && e.level() == player.level() && e.distanceToSqr(player) < 100) return true;
        }
        return false;
    }

    @Override
    public boolean stillValid(Player player) {
        if (world == null) return true;
        Train t = train();
        return t != null && (engine == null ? !t.hasEngine() : t.cars().contains(engine));
    }

    // ------------------------------------------------------------------ messages

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (world == null || ++age % 10 != 0) return;
        // Wherever they are by now
        if (player instanceof ServerPlayer p && p.containerMenu == this) tell(p);
    }

    private void tell(ServerPlayer player) {
        Train t = train();
        if (t == null) return;
        CompoundTag tag = new CompoundTag();
        tag.putInt("menu", containerId);
        tag.putInt("id", t.id);
        tag.putString("name", t.name);
        tag.putBoolean("auto", t.auto());
        tag.putBoolean("near", near(player));
        tag.putBoolean("engine", t.hasEngine());
        tag.putBoolean("trouble", t.mood().trouble());
        tag.putInt("stop", t.stop());
        tag.putInt("cars", t.cars().size());
        tag.putInt("edit", heard);
        tag.put("stops", stops(t.stops()));
        ListTag names = new ListTag();
        for (String s : world.stationNames()) names.add(net.minecraft.nbt.StringTag.valueOf(s));
        tag.put("stations", names);
        tag.putString("status", Component.Serializer.toJson(RailWords.status(t), net.minecraft.core.RegistryAccess.EMPTY));
        double cargo = 0, tanks = 0, heat = 0;
        int boxes = 0, barrels = 0;
        for (Car c : t.cars()) {
            if (c.kind == CarKind.TANK) {
                barrels++;
                tanks += c.load;
            } else if (c.kind.carries()) {
                boxes++;
                cargo += c.load;
            } else if (c.kind == CarKind.ENGINE) {
                heat = Math.max(heat, Math.min(1, c.heat / 1600));
            }
        }
        tag.putFloat("cargo", boxes == 0 ? -1 : (float) (cargo / boxes));
        tag.putFloat("tanks", barrels == 0 ? -1 : (float) (tanks / barrels));
        tag.putFloat("heat", (float) heat);
        float health = 1;
        for (Car c : t.cars()) health = Math.min(health, CarBox.of(c).health);
        tag.putFloat("health", health);
        RailMsg.info(player, tag);
    }

    /** Client: a message about this menu's train. */
    void read(CompoundTag tag) {
        Info i = new Info();
        i.known = true;
        i.id = tag.getInt("id");
        i.name = tag.getString("name");
        i.auto = tag.getBoolean("auto");
        i.near = tag.getBoolean("near");
        i.engine = tag.getBoolean("engine");
        i.trouble = tag.getBoolean("trouble");
        i.stop = tag.getInt("stop");
        i.cars = tag.getInt("cars");
        i.edit = tag.getInt("edit");
        i.stops = stops(tag.getList("stops", Tag.TAG_COMPOUND));
        ListTag names = tag.getList("stations", Tag.TAG_STRING);
        List<String> all = new ArrayList<>();
        for (int n = 0; n < names.size(); n++) all.add(names.getString(n));
        i.stations = all;
        Component status = Component.Serializer.fromJson(tag.getString("status"), net.minecraft.core.RegistryAccess.EMPTY);
        if (status != null) i.status = status;
        i.cargo = tag.getFloat("cargo");
        i.tanks = tag.getFloat("tanks");
        i.heat = tag.getFloat("heat");
        i.health = tag.getFloat("health");
        info = i;
    }

    public static ListTag stops(List<Stop> stops) {
        ListTag list = new ListTag();
        for (Stop s : stops) {
            CompoundTag c = new CompoundTag();
            c.putString("station", s.station);
            c.putByte("leave", (byte) s.leave.ordinal());
            c.putInt("seconds", s.seconds);
            c.putInt("most", s.atMost);
            c.putByte("when", (byte) s.when.ordinal());
            list.add(c);
        }
        return list;
    }

    static List<Stop> stops(ListTag list) {
        List<Stop> out = new ArrayList<>();
        for (int i = 0; i < Math.min(list.size(), MOST_STOPS); i++) {
            CompoundTag c = list.getCompound(i);
            String name = StationPostBlockEntity.clean(c.getString("station"));
            if (!name.isEmpty()) out.add(new Stop(name, Stop.Leave.of(c.getByte("leave")), c.getInt("seconds"), c.getInt("most"), Stop.When.of(c.getByte("when"))));
        }
        return out;
    }

    /** Server: whether a player may change what this train does. */
    boolean mayEdit(ServerPlayer player) {
        Train t = train();
        if (t == null || world == null) return false;
        var c = t.stepCell(t.noseStep());
        RailWorld at = world.rails.world(c.w);
        return at != null && RailWorld.may(player, at.level, new BlockPos(c.x, c.y, c.z));
    }

    /** Server: what a player did on the screen. */
    void edit(CompoundTag tag, boolean may) {
        Train t = train();
        if (t == null || world == null) return;
        // Heard in any case, or the screen would go on showing what was not done
        heard = tag.getInt("edit");
        if (!may) return;
        if (tag.contains("name")) {
            String name = StationPostBlockEntity.clean(tag.getString("name"));
            if (!name.isEmpty()) t.name = name;
        }
        if (tag.contains("stops")) {
            List<Stop> stops = stops(tag.getList("stops", Tag.TAG_COMPOUND));
            // Where it is going stays the same if that stop is still there
            int at = t.stop();
            String now = at < t.stops().size() ? t.stops().get(at).station : "";
            boolean same = at < stops.size() && stops.get(at).station.equals(now);
            if (same) {
                world.net.changeStops(t, stops);
            } else {
                int to = 0;
                for (int i = 0; i < stops.size(); i++) if (stops.get(i).station.equals(now)) to = i;
                world.net.setStops(t, stops, to);
            }
        }
        if (tag.contains("go")) {
            if (tag.getBoolean("go")) world.net.start(t);
            else world.net.stop(t);
        }
        if (tag.contains("send")) world.net.send(t, tag.getInt("send"));
        world.rails.setDirty();
    }

    // ------------------------------------------------------------------ slots

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) return ItemStack.EMPTY;
        ItemStack stack = slot.getItem(), before = stack.copy();
        int hotbar = FUEL + 27, end = hotbar + 9;
        boolean moved;
        if (index < FUEL) moved = moveItemStackTo(stack, FUEL, end, true);
        else moved = CarBox.fuel(stack) > 0 && near(player) && moveItemStackTo(stack, 0, FUEL, false)
                || (index < hotbar ? moveItemStackTo(stack, hotbar, end, false) : moveItemStackTo(stack, FUEL, hotbar, false));
        if (!moved) return ItemStack.EMPTY;
        if (stack.isEmpty()) slot.setByPlayer(ItemStack.EMPTY);
        else slot.setChanged();
        return before;
    }

    private final class FuelSlot extends Slot {
        FuelSlot(Container box, int index, int x, int y) {
            super(box, index, x, y);
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return CarBox.fuel(stack) > 0 && reach();
        }

        @Override
        public boolean mayPickup(Player player) {
            return near(player);
        }

        private boolean reach() {
            if (world == null) return info.near;
            for (ServerPlayer p : world.level.players()) if (p.containerMenu == TrainMenu.this) return near(p);
            return false;
        }
    }
}
