package io.github.pirut.clamorworks.gear;

import io.github.pirut.clamorworks.core.gear.Blips;
import io.github.pirut.clamorworks.machine.Txt;
import io.github.pirut.clamorworks.machine.TuningForkItem;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnSpire;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.Lands;
import io.github.pirut.clamorworks.world.PowerNode;
import io.github.pirut.clamorworks.world.Sounds;
import io.github.pirut.clamorworks.world.Works;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.Vec3;

/**
 * Hears stone walk. It knows every Skarn and every nest within its range, makes columns of them, warns of those that come closer, and puts
 * all of it on the works map. Long guns use what it hears. Its comparator signal rises with how many are about.
 */
public final class ListeningPostBlockEntity extends DefenceBlockEntity implements PowerNode {
    public static final double POWER = 14;
    /** How far it hears, in blocks. */
    public static final int RANGE = 192;
    /** Ticks between two looks. */
    public static final int LOOK = 20;
    /** From how many on a column is worth a warning. */
    private static final int WARN = 8;

    private static final Map<ServerLevel, Set<ListeningPostBlockEntity>> POSTS = new IdentityHashMap<>();

    private final Blips blips = new Blips();
    private final Set<Integer> told = new HashSet<>();
    private double power;
    private boolean working;
    private int heard, nests, signal;
    private double turn;
    private float horn, hornO;

    public ListeningPostBlockEntity(BlockPos pos, BlockState state) {
        super(GearContent.LISTENING_POST_ENTITY.get(), pos, state);
    }

    // ------------------------------------------------------------------ for the map and the guns

    private static List<ListeningPostBlockEntity> at(ServerLevel level) {
        Set<ListeningPostBlockEntity> all = POSTS.get(level);
        if (all == null) return List.of();
        all.removeIf(p -> p.isRemoved() || p.getLevel() != level);
        List<ListeningPostBlockEntity> out = new ArrayList<>();
        for (ListeningPostBlockEntity p : all) if (p.working) out.add(p);
        return out;
    }

    /** Whether a working post hears what happens at a place. */
    public static boolean hears(ServerLevel level, double x, double z) {
        for (ListeningPostBlockEntity p : at(level)) if (p.near(x, z)) return true;
        return false;
    }

    /** The same for something so loud that they hear it from {@code far} blocks off. */
    public static boolean hears(ServerLevel level, double x, double z, double far) {
        for (ListeningPostBlockEntity p : at(level)) if (Math.hypot(x - p.worldPosition.getX(), z - p.worldPosition.getZ()) <= far) return true;
        return false;
    }

    /** All columns that working posts hear, the largest first; each once, although several posts may hear it. */
    public static List<Blips.Column> heard(ServerLevel level) {
        return heard(level, null);
    }

    /** Those of the land a place is in, for a level in which several lie over one another. */
    public static List<Blips.Column> heard(ServerLevel level, @Nullable BlockPos in) {
        List<Blips.Column> out = new ArrayList<>();
        for (ListeningPostBlockEntity p : at(level)) {
            if (in != null && !Lands.same(level, in, p.worldPosition)) continue;
            for (Blips.Column c : p.blips.last()) {
                boolean known = false;
                for (Blips.Column o : out) known |= Math.hypot(o.x - c.x, o.z - c.z) < 20;
                if (!known) out.add(c);
            }
        }
        out.sort((a, b) -> b.size - a.size);
        return out;
    }

    static void clear() {
        POSTS.clear();
    }

    /** The layer on the works map: how far the posts hear, the nests in there, and the columns with the way they go. */
    static void map(ServerLevel level, Works.MapSink out) {
        for (ListeningPostBlockEntity p : at(level)) {
            double x = p.worldPosition.getX() + 0.5, z = p.worldPosition.getZ() + 0.5;
            for (int i = 0; i < 48; i++) {
                double a = i / 48.0 * Math.PI * 2, b = (i + 1) / 48.0 * Math.PI * 2;
                out.line(x + Math.cos(a) * RANGE, z + Math.sin(a) * RANGE, x + Math.cos(b) * RANGE, z + Math.sin(b) * RANGE, 0x80E9A17C);
            }
        }
        SkarnWorld.each(level, skarn -> skarn.forEachGeode((pos, fill) -> {
            if (out.sees(pos.getX(), pos.getZ()) && hears(level, pos.getX(), pos.getZ())) {
                out.mark(pos.getX() + 0.5, pos.getZ() + 0.5, Float.NaN, 0xFF9A7BFF, Txt.of("radar.nest", "Skarn nest"));
            }
        }));
        SkarnWorld.each(level, skarn -> skarn.forEachSpire((pos, grade) -> {
            if (out.sees(pos.getX(), pos.getZ()) && hears(level, pos.getX(), pos.getZ())) {
                out.mark(pos.getX() + 0.5, pos.getZ() + 0.5, Float.NaN, 0xFFD05CFF, Txt.of("radar.spire", "Skarn Spire"));
            }
        }));
        for (Blips.Column c : heard(level)) {
            boolean moves = Math.hypot(c.goX, c.goZ) > 0.6;
            out.mark(c.x, c.z, moves ? (float) (Mth.atan2(c.goZ, c.goX) * Mth.RAD_TO_DEG) - 90 : Float.NaN, moves ? 0xFFF0602A : 0xFFB98A5A, Txt.of("radar.column", "%s Skarn", c.size));
        }
    }

    private boolean near(double x, double z) {
        return Math.hypot(x - worldPosition.getX() - 0.5, z - worldPosition.getZ() - 0.5) <= RANGE;
    }

    // ------------------------------------------------------------------ listening

    @Override
    public double demand() {
        return allowed() ? POWER : 0;
    }

    @Override
    public void powerTick(double satisfaction, double used) {
        power = satisfaction;
    }

    @Override
    protected void serve(ServerLevel level) {
        POSTS.computeIfAbsent(level, k -> Collections.newSetFromMap(new IdentityHashMap<>())).add(this);
        boolean on = power > 0.5 && allowed();
        if (on != working) {
            working = on;
            markStale();
        }
        if (age % LOOK != 0) return;
        if (!working) {
            if (heard > 0) blips.look(new double[0], 0);
            heard = nests = 0;
            signal(level, 0);
            return;
        }
        List<? extends SkarnEntity> all = level.getEntities(EntityTypeTest.forClass(SkarnEntity.class), e -> e.isAlive() && !e.tuned() && !(e instanceof SkarnSpire) && near(e.getX(), e.getZ())
                && Lands.same(level, e.blockPosition(), worldPosition));
        int[] count = {all.size()};
        double[][] dots = {new double[all.size() * 2 + 64]};
        for (int i = 0; i < all.size(); i++) {
            dots[0][i * 2] = all.get(i).getX();
            dots[0][i * 2 + 1] = all.get(i).getZ();
        }
        // And those out where the land sleeps, which are only known as columns
        Targets.skarn(level, worldPosition, skarn -> skarn.swarm().forEachFar((x, z, size) -> {
            if (!near(x, z)) return;
            for (int i = 0; i < size; i++) {
                if (count[0] * 2 + 1 >= dots[0].length) dots[0] = Arrays.copyOf(dots[0], dots[0].length * 2);
                dots[0][count[0] * 2] = x;
                dots[0][count[0]++ * 2 + 1] = z;
            }
        }));
        heard = count[0];
        int[] n = {0};
        Targets.skarn(level, worldPosition, skarn -> skarn.forEachGeode((pos, fill) -> {
            if (near(pos.getX(), pos.getZ())) n[0]++;
        }));
        nests = n[0];
        for (Blips.Column c : blips.look(dots[0], heard)) warn(level, c);
        if (told.size() > 200) told.clear();
        signal(level, heard == 0 ? 0 : Mth.clamp(1 + Mth.ceillog2(heard), 1, 15));
    }

    private void signal(ServerLevel level, int now) {
        if (now == signal) return;
        signal = now;
        level.updateNeighbourForOutputSignal(worldPosition, getBlockState().getBlock());
    }

    /** Once for each column that has made up its mind to come this way. */
    private void warn(ServerLevel level, Blips.Column c) {
        if (c.size < WARN || c.age < 3 || told.contains(c.id)) return;
        double dx = worldPosition.getX() + 0.5 - c.x, dz = worldPosition.getZ() + 0.5 - c.z, d = Math.hypot(dx, dz), go = Math.hypot(c.goX, c.goZ);
        if (go < 0.8 || d < 20 || (c.goX * dx + c.goZ * dz) / (go * d) < 0.75) return;
        told.add(c.id);
        // Nobody counts stones exactly by ear
        int about = c.size < 20 ? c.size : Math.round(c.size / 10f) * 10;
        Component line = Txt.of("radar.warning", "Listening Post: about %s Skarn %s blocks to the %s, coming this way", about, Mth.floor(d / 10) * 10, TuningForkItem.way(-dx, -dz));
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(Vec3.atCenterOf(worldPosition)) > 256 * 256) continue;
            p.displayClientMessage(line, false);
            if (p.distanceToSqr(Vec3.atCenterOf(worldPosition)) > 48 * 48) Sounds.POST_WARN.to(p, 0.6f, 1);
        }
        Sounds.POST_WARN.at(level, worldPosition, 1, 1);
    }

    @Override
    public Component status() {
        if (!working) return todo(Txt.of("radar.dark", "Deaf. Needs power"));
        if (heard == 0) return Txt.of("radar.quiet", "All quiet within %s blocks. Nests: %s", RANGE, nests);
        return Txt.of("radar.hears", "Hears %s Skarn in %s groups. Nests: %s", heard, blips.last().size(), nests);
    }

    public boolean working() {
        return working;
    }

    @Override
    public int comparator() {
        return signal;
    }

    @Override
    public void writeSignals(Out out) {
        out.add("name:Skarn heard", heard);
        out.add("name:Skarn nests", nests);
    }

    // ------------------------------------------------------------------ client

    @Override
    protected void show(Level level) {
        hornO = horn;
        turn = Mth.approach((float) turn, working ? 1 : 0, 0.03f);
        horn += (float) turn;
    }

    /** Client: ticks the horn has been turning. */
    public float horn(float partial) {
        return Mth.lerp(partial, hornO, horn);
    }

    @Override
    protected void writeShown(CompoundTag tag) {
        tag.putBoolean("working", working);
    }

    @Override
    protected void readShown(CompoundTag tag) {
        working = tag.getBoolean("working");
    }
}
