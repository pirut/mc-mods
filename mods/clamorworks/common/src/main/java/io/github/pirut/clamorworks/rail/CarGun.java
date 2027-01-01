package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.gear.LongGunCore;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.team.Teams;
import io.github.pirut.clamorworks.world.ItemPort;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** The long gun on a long gun wagon, on the server. It loads with the steam of its train's engine, and aims and fires only while the train stands. */
final class CarGun implements LongGunCore.Mount, ItemPort {
    /** From the top of the rails to what the barrel turns on, and from there to its mouth, in blocks. */
    static final double PIVOT = 26 / 16.0, BARREL = 2.1;
    /** What it takes from the engine's fire, of a tick of full work, each tick it loads or aims. */
    private static final double STEAM = 0.4;

    final LongGunCore core = new LongGunCore(this);
    private final CarBox box;
    private Vec3 at = Vec3.ZERO;
    private boolean faced, stale = true, cold;
    private String said = "";
    @Nullable
    private UUID owner;

    CarGun(CarBox box) {
        this.box = box;
    }

    /** One tick, with its car in the world. */
    void tick(Train t, Railway rails) {
        if (!(box.entity instanceof GunCarEntity e) || e.isRemoved() || !(e.level() instanceof ServerLevel level)) return;
        owner = Railway.owner(t);
        at = e.position();
        if (!faced) {
            faced = true;
            core.face(180 - e.getYRot(), 35);
        }
        cold = core.wants() && !steam(t, rails);
        core.serve(level, cold ? 0 : 1, t.speed() == 0);
        if (!stale && (level.getGameTime() + box.car.id) % 10 != 0) return;
        String now = Component.Serializer.toJson(status(), RegistryAccess.EMPTY);
        if (!stale && now.equals(said)) return;
        said = now;
        stale = false;
        CompoundTag tag = new CompoundTag();
        core.writeShown(tag);
        tag.putString("status", now);
        e.show(tag);
    }

    private static boolean steam(Train t, Railway rails) {
        for (Car c : t.cars()) {
            if (c.kind != CarKind.ENGINE) continue;
            if (c.heat <= 0) c.heat += rails.fuel(t, c);
            if (c.heat <= 0) continue;
            c.heat -= STEAM;
            return true;
        }
        return false;
    }

    Component status() {
        return cold ? Txt.of("gun_car.cold", "Loads with the steam of its engine. Put fuel in").withStyle(ChatFormatting.YELLOW) : core.status();
    }

    @Override
    public TechState research(ServerLevel level) {
        return Teams.research(level.getServer(), owner);
    }

    void faced() {
        faced = true;
    }

    // ------------------------------------------------------------------ what the gun stands on

    @Override
    public Vec3 pivot() {
        return at.add(0, PIVOT, 0);
    }

    @Override
    public double barrel() {
        return BARREL;
    }

    @Override
    public BlockPos home() {
        return BlockPos.containing(at);
    }

    @Override
    public Component name() {
        return CarEntity.item(CarKind.GUN).getHoverName();
    }

    @Override
    public void changed() {
        box.changed = true;
        stale = true;
    }

    @Override
    public void stale() {
        stale = true;
    }

    @Override
    public void fired() {
        if (box.entity instanceof GunCarEntity e) e.level().broadcastEntityEvent(e, GunCarEntity.FIRED);
    }

    // ------------------------------------------------------------------ for arms: shells go in and stay in

    @Override
    public ItemStack extract(Predicate<ItemStack> want, int max, boolean simulate) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack insert(ItemStack stack, int stepX, int stepZ, boolean simulate) {
        return core.insert(stack, simulate);
    }
}
