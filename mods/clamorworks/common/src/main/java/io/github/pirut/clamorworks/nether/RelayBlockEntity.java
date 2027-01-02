package io.github.pirut.clamorworks.nether;

import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.logic.SignalWorld;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Sounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Tells {@link Relays} what the cable here says, and the cable what the twin's says. */
public final class RelayBlockEntity extends BlockEntity implements SignalPort {
    /** Ticks between two looks at what its twin has heard, and at whether there still is one. */
    private static final int TELL_EVERY = 2, LOOK_EVERY = 10;

    public RelayBlockEntity(BlockPos pos, BlockState state) {
        super(NetherContent.ECHO_RELAY_ENTITY.get(), pos, state);
    }

    private GlobalPos here() {
        return GlobalPos.of(level.dimension(), worldPosition);
    }

    void tick(ServerLevel level) {
        if ((level.getGameTime() + worldPosition.hashCode()) % LOOK_EVERY != 0) return;
        Relays relays = Relays.of(level.getServer());
        RelayBlock.Link link = relays.link(here());
        BlockState state = getBlockState();
        if (state.getValue(RelayBlock.LINK) != link) {
            level.setBlock(worldPosition, state.setValue(RelayBlock.LINK, link), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            if (link == RelayBlock.Link.ON && state.getValue(RelayBlock.LINK) == RelayBlock.Link.AWAY) Sounds.ECHO_SEND.at(level, worldPosition);
        }
        // Nobody tells it when the last cable is cut
        relays.hears(here(), SignalWorld.others(level, worldPosition));
    }

    @Override
    public void writeSignals(Out out) {
        if (level instanceof ServerLevel server) Relays.of(server.getServer()).from(here()).forEach(out::add);
    }

    @Override
    public int signalsEvery() {
        return TELL_EVERY;
    }

    @Override
    public boolean hearsAll() {
        return true;
    }

    @Override
    public void readSignals(Signals all) {
        if (level instanceof ServerLevel server) Relays.of(server.getServer()).hears(here(), SignalWorld.others(server, worldPosition));
    }

    /** How it is doing, for the label at the crosshair and for a click. Server only. */
    public Component describe() {
        if (!(level instanceof ServerLevel server)) return Component.empty();
        Relays relays = Relays.of(server.getServer());
        GlobalPos twin = relays.twin(here());
        if (twin == null) return Txt.of("relay.alone", "Has no twin yet. Use another relay on it, then put that one somewhere else");
        int n = relays.from(here()).size();
        return relays.link(here()) == RelayBlock.Link.AWAY
                ? Txt.of("relay.away", "Nobody is at its twin (%s): passes on the last %s signals it heard", RelayItem.place(twin), n)
                : Txt.of("relay.on", "Passes on %s signals from its twin (%s)", n, RelayItem.place(twin));
    }

    /** What it tells its cable right now: the numbers from its twin. Server only. */
    public Signals passes() {
        return level instanceof ServerLevel server ? Relays.of(server.getServer()).from(here()) : Signals.NONE;
    }

    /** Makes two that stand each other's twins, as if one had been used on the other. False if one of them isn't there. */
    public static boolean tie(ServerLevel a, BlockPos one, ServerLevel b, BlockPos two) {
        return stands(a, one) && Relays.of(a.getServer()).tie(GlobalPos.of(a.dimension(), one.immutable()), GlobalPos.of(b.dimension(), two.immutable()));
    }

    /** For levels that have it loaded. */
    static boolean stands(Level level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof RelayBlock;
    }
}
