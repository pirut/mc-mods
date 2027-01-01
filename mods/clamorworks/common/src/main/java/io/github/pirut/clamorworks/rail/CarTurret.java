package io.github.pirut.clamorworks.rail;

import io.github.pirut.clamorworks.core.rail.Car;
import io.github.pirut.clamorworks.core.rail.CarKind;
import io.github.pirut.clamorworks.core.rail.Train;
import io.github.pirut.clamorworks.gear.WagonGun;
import io.github.pirut.clamorworks.machine.TechState;
import io.github.pirut.clamorworks.team.Teams;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** What the gun of a gun wagon stands on, on the server: where it is and how fast it goes, and the clips that wait in the car's box. */
final class CarTurret implements WagonGun.Mount {
    /** From the top of the rails to what the bow turns on, in blocks. */
    static final double PIVOT = 20 / 16.0;
    /** Clips to a slot of the box: only on their way into the gun, which holds 120. */
    static final int STACK = 16;

    final WagonGun gun = new WagonGun(this);
    private final CarBox box;
    private Vec3 at = Vec3.ZERO, speed = Vec3.ZERO;
    private Train train;
    private boolean placed, stale = true;
    /** Counts volleys, so that two alike are still news. */
    private int volleys;

    CarTurret(CarBox box) {
        this.box = box;
    }

    /** One tick, with its car in the world. */
    void tick(Train t) {
        if (!(box.entity instanceof WagonEntity e) || e.isRemoved() || !(e.level() instanceof ServerLevel level)) {
            placed = false;
            return;
        }
        train = t;
        Vec3 now = e.position();
        // A car that was only now put there has not gone that way
        speed = placed && now.distanceToSqr(at) < 16 ? now.subtract(at) : Vec3.ZERO;
        at = now;
        placed = true;
        feed();
        if (e.getFirstPassenger() instanceof ServerPlayer p) gun.hand(p, p.getYRot(), p.getXRot(), false);
        gun.serve(level);
        if (!stale) return;
        stale = false;
        CompoundTag tag = new CompoundTag();
        gun.writeShown(tag);
        e.show(tag);
    }

    /** From the box into the gun, as much as it takes. */
    private void feed() {
        for (int i = 0; i < box.items.getContainerSize(); i++) {
            ItemStack s = box.items.getItem(i);
            if (s.isEmpty()) continue;
            ItemStack left = gun.insert(s.copy(), false);
            if (left.getCount() < s.getCount()) box.items.setItem(i, left);
        }
    }

    double load() {
        return gun.fill();
    }

    // ------------------------------------------------------------------ what the gun stands on

    @Override
    public Vec3 pivot() {
        return at.add(0, PIVOT, 0);
    }

    @Override
    public Vec3 speed() {
        return speed;
    }

    @Override
    public float heading() {
        return box.entity == null ? 0 : 180 - box.entity.getYRot();
    }

    @Override
    public TechState research(ServerLevel level) {
        return Teams.research(level.getServer(), train == null ? box.owner : Railway.owner(train));
    }

    @Override
    public void ownCars(List<AABB> out) {
        if (train == null) return;
        for (Car c : train.cars()) {
            CarEntity e = CarBox.of(c).entity;
            if (e != null && e != box.entity && !e.isRemoved() && e.level() == box.entity.level() && e.distanceToSqr(at) < 30 * 30) out.add(e.getBoundingBox());
        }
    }

    @Override
    public BlockPos home() {
        return BlockPos.containing(at);
    }

    @Override
    public Component name() {
        return CarEntity.item(CarKind.WAGON).getHoverName();
    }

    @Override
    public void changed() {
        box.changed = true;
    }

    @Override
    public void stale() {
        stale = true;
    }

    @Override
    public void fired(int distanceTimes4) {
        if (box.entity instanceof WagonEntity e) e.fired(++volleys, distanceTimes4);
    }
}
