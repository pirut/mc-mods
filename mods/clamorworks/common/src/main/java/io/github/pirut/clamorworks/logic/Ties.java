package io.github.pirut.clamorworks.logic;

import io.github.pirut.clamorworks.core.logic.Signals;
import io.github.pirut.clamorworks.core.logic.Tie;
import io.github.pirut.clamorworks.machine.BigBlock;
import io.github.pirut.clamorworks.world.SignalPort;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CopperBulbBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

/** Which blocks take a cable, and what the game's own ones do with it: lamps light up, signs show numbers, note blocks ring. */
public final class Ties {
    /** What a tied block is, for its screen. */
    public enum Sort { PORT, LAMP, SIGN, NOTE }

    /** The block to tie to at a clicked position: the controller of a big one. Null if nothing here takes a cable. Both sides agree on it. */
    @Nullable
    public static BlockPos target(Level level, BlockPos clicked) {
        BlockPos pos = BigBlock.resolve(level, clicked).immutable();
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof Knotted || sort(level, pos, state) != null ? pos : null;
    }

    @Nullable
    public static Sort sort(BlockGetter level, BlockPos pos, BlockState state) {
        Block b = state.getBlock();
        if (b instanceof Knotted) return null;
        if (b instanceof RedstoneLampBlock || b instanceof CopperBulbBlock) return Sort.LAMP;
        if (b instanceof NoteBlock) return Sort.NOTE;
        if (b instanceof SignBlock) return Sort.SIGN;
        return b instanceof SignalPort.Holder || state.hasBlockEntity() && level.getBlockEntity(pos) instanceof SignalPort ? Sort.PORT : null;
    }

    /** What is at a position, as a port. Null if it is none (any more). */
    @Nullable
    static SignalPort port(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Sort sort = sort(level, pos, state);
        if (sort == null) return null;
        return switch (sort) {
            case PORT -> state.getBlock() instanceof SignalPort.Holder h ? h.signalPort(level, pos, state)
                    : level.getBlockEntity(pos) instanceof SignalPort p ? p : null;
            case LAMP, NOTE -> SWITCH;
            case SIGN -> SIGN;
        };
    }

    private static final SignalPort SWITCH = new SignalPort() {
        @Override
        public boolean takesCondition() {
            return true;
        }
    };
    private static final SignalPort SIGN = new SignalPort() {
        @Override
        public boolean hearsAll() {
            return true;
        }
    };

    /** The game's own blocks don't know of cables, so this is done for them, a few times a second: whatever else happened to them is put right. */
    static void drive(ServerLevel level, BlockPos pos, Sort sort, Tie tie, Signals heard, long time) {
        BlockState state = level.getBlockState(pos);
        switch (sort) {
            case LAMP -> {
                if (tie.set().when() != null && state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT) != tie.met()) {
                    level.setBlock(pos, state.setValue(BlockStateProperties.LIT, tie.met()), Block.UPDATE_CLIENTS);
                }
            }
            case NOTE -> {
                if (tie.set().when() == null || !tie.met() || time % 10 >= LOOK_EVERY) return;
                level.blockEvent(pos, state.getBlock(), 0, 0);
                if (tie.set().alarm()) {
                    Works.alert(level, pos, Works.Alert.ALARM, state.getBlock().getName());
                }
            }
            case SIGN -> {
                if (time % 10 < LOOK_EVERY && level.getBlockEntity(pos) instanceof SignBlockEntity sign) show(sign, tie.set().show(), heard);
            }
            case PORT -> {
            }
        }
    }

    /** Ticks between two looks at the game's own blocks. */
    static final int LOOK_EVERY = 5;

    private static final int LINES = 4;

    /** The picked signals, or the largest numbers there are. One or two lines stand in the middle. */
    private static void show(SignBlockEntity sign, List<String> picked, Signals heard) {
        List<String> lines = new ArrayList<>(picked);
        if (lines.isEmpty()) {
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < heard.size(); i++) order.add(i);
            order.sort((a, b) -> heard.count(a) != heard.count(b) ? Integer.compare(heard.count(b), heard.count(a)) : heard.signal(a).compareTo(heard.signal(b)));
            for (int i = 0; i < Math.min(LINES, order.size()); i++) lines.add(heard.signal(order.get(i)));
        }
        int first = lines.size() <= 2 ? 1 : 0;
        for (boolean front : new boolean[] {true, false}) {
            SignText text = sign.getText(front);
            boolean changed = false;
            for (int i = 0; i < LINES; i++) {
                int k = i - first;
                MutableComponent line = k < 0 || k >= lines.size() ? Component.empty() : line(lines.get(k), heard);
                if (text.getMessage(i, false).getString().equals(line.getString())) continue;
                text = text.setMessage(i, line);
                changed = true;
            }
            if (changed) sign.setText(text, front);
        }
    }

    private static MutableComponent line(String signal, Signals heard) {
        return Component.literal(Num.brief(heard.get(signal)) + " ").append(Names.of(signal));
    }

    private Ties() {}
}
