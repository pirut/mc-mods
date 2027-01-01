package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.Clamorworks;
import io.github.pirut.lib.ServerEvents;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;

/**
 * The parts of {@code /clamorworks demo}, each a small working piece of one system. They know nothing of each other: every
 * one can be built alone, and one that fails is reported and doesn't keep the others from being built.
 */
public final class Demos {
    public static final String FACTORY = "factory";

    /** How to make a part, and where it stands beside the factory when all are built. {@code all}: whether it is one of those. */
    private record Kind(Function<Site, Part> make, int x, int z, boolean all) {
        Kind(Function<Site, Part> make, int x, int z) {
            this(make, x, z, true);
        }
    }

    private static final Map<String, Kind> KINDS = new LinkedHashMap<>();

    static {
        KINDS.put(FACTORY, new Kind(FactoryPart::new, 0, 0));
        KINDS.put("logic", new Kind(LogicPart::new, -70, 0));
        KINDS.put("heat", new Kind(HeatPart::new, -88, 24));
        KINDS.put("trains", new Kind(TrainPart::new, 0, 92));
        KINDS.put("drones", new Kind(DronePart::new, -76, 80));
        KINDS.put("gear", new Kind(GearPart::new, 0, 148));
        KINDS.put("express", new Kind(ExpressPart::new, -69, 147));
        // Not right beside the factory: that is where attacks come from, and where the zoo goes
        KINDS.put("nether", new Kind(NetherPart::new, 88, 100));
        KINDS.put("gates", new Kind(site -> new GatePart(site, false), 88, 140));
        KINDS.put("gates_nether", new Kind(site -> new GatePart(site, true), 0, 0, false));
        KINDS.put("trains_nether", new Kind(site -> new CrossingPart(site, false), 0, 0, false));
        KINDS.put("trains_between", new Kind(site -> new CrossingPart(site, true), 0, 0, false));
        KINDS.put("choir", new Kind(ChoirPart::new, 0, 0, false));
        KINDS.put("seam", new Kind(SeamPart::new, 0, 0, false));
        KINDS.put("recipes", new Kind(RecipePart::new, 0, 0, false));
        KINDS.put("others", new Kind(OthersPart::new, 0, 0, false));
        KINDS.put("vault", new Kind(VaultPart::new, 0, 0, false));
        KINDS.put("teams", new Kind(TeamPart::new, 0, 0, false));
        KINDS.put("crack", new Kind(CrackPart::new, 0, 0, false));
    }

    /** What came of building: null for a part that stands, else why it doesn't. */
    public record Built(String id, @Nullable Part part, @Nullable String trouble) {}

    private record Later(int tick, Runnable run) {}

    private static final List<Later> LATER = new ArrayList<>();
    private static final Map<String, Part> STANDING = new LinkedHashMap<>();

    public static void init() {
        ServerEvents.onTick(Demos::tick);
        ServerEvents.onDeath(Demos::died);
        ServerEvents.onStopped(server -> {
            LATER.clear();
            STANDING.clear();
        });
    }

    public static List<String> ids() {
        return List.copyOf(KINDS.keySet());
    }

    /** The part that was built last, or null. */
    @Nullable
    public static Part standing(String id) {
        return STANDING.get(id);
    }

    /** Builds one part in front of a spot. Everything in the way is removed. */
    public static Built build(String id, ServerLevel level, BlockPos at, Direction ahead) {
        return build(id, new Site(level, at.relative(ahead, 4).immutable(), ahead));
    }

    /** Builds every part but those that are only tests, the factory in front of the spot and the others to its left and behind it. */
    public static List<Built> buildAll(ServerLevel level, BlockPos at, Direction ahead) {
        List<Built> out = new ArrayList<>();
        for (String id : KINDS.keySet()) if (KINDS.get(id).all) out.add(buildBeside(id, level, at, ahead));
        return out;
    }

    /** Builds one part in its place beside a factory in front of a spot, whether that is there or not. */
    public static Built buildBeside(String id, ServerLevel level, BlockPos at, Direction ahead) {
        Site middle = new Site(level, at.relative(ahead, 4).immutable(), ahead);
        Kind kind = KINDS.get(id);
        return build(id, kind == null ? middle : middle.shifted(kind.x, kind.z));
    }

    private static Built build(String id, Site site) {
        Kind kind = KINDS.get(id);
        if (kind == null) return new Built(id, null, "there is no such part");
        STANDING.remove(id);
        try {
            Part part = kind.make.apply(site);
            part.raise();
            STANDING.put(id, part);
            return new Built(id, part, null);
        } catch (RuntimeException | LinkageError e) {
            Clamorworks.LOG.error("The {} part of the demo could not be built", id, e);
            return new Built(id, null, String.valueOf(e.getMessage()));
        }
    }

    /** Finds a part again that was built from the same spot before the game was closed. Null if that kind can't be. */
    @Nullable
    public static Part find(String id, ServerLevel level, BlockPos at, Direction ahead) {
        Kind kind = KINDS.get(id);
        Part part = kind == null ? null : kind.make.apply(new Site(level, at.relative(ahead, 4).immutable(), ahead));
        return part != null && part.lasting() ? part : null;
    }

    /** How a part is doing. Trouble while looking is a failed condition, not a crash. */
    public static Facts check(Part part) {
        Facts facts = new Facts();
        try {
            part.facts(facts);
            facts.need("no_trouble", part.trouble() == null);
        } catch (RuntimeException | LinkageError e) {
            Clamorworks.LOG.error("The {} part of the demo could not be checked", part.id(), e);
            facts.need("checkable", false);
        }
        if (part.trouble() != null) facts.put("trouble", part.trouble().replace(' ', '_'));
        return facts;
    }

    /** Once the blocks have settled. */
    static void later(MinecraftServer server, int ticks, Runnable run) {
        LATER.add(new Later(server.getTickCount() + ticks, run));
    }

    private static void tick(MinecraftServer server) {
        if (!LATER.isEmpty()) {
            List<Later> due = LATER.stream().filter(l -> server.getTickCount() >= l.tick).toList();
            LATER.removeAll(due);
            due.forEach(l -> l.run.run());
        }
        for (Part p : List.copyOf(STANDING.values())) p.watchSafely();
    }

    private static void died(LivingEntity entity, DamageSource source) {
        for (Part p : List.copyOf(STANDING.values())) p.died(entity, source);
    }

    private Demos() {}
}
