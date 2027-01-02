package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.ModItems;
import io.github.pirut.clamorworks.choir.ChoirContent;
import io.github.pirut.clamorworks.choir.Colossus;
import io.github.pirut.clamorworks.choir.Guards;
import io.github.pirut.clamorworks.choir.HowlerBlockEntity;
import io.github.pirut.clamorworks.choir.SeamWorld;
import io.github.pirut.clamorworks.core.Waking;
import io.github.pirut.clamorworks.core.choir.Giant;
import io.github.pirut.clamorworks.gear.GearDamage;
import io.github.pirut.clamorworks.logistics.Ports;
import io.github.pirut.clamorworks.machine.FillerBlock;
import io.github.pirut.clamorworks.skarn.Din;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import io.github.pirut.clamorworks.skarn.SkarnWorld;
import io.github.pirut.clamorworks.world.ItemPort;
import io.github.pirut.clamorworks.world.Nether;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A test of what the Nether is remembered for, on ground that only counts as nether: a Howler in loud works that throws back a pack, three Stone
 * Guards that beat another, and a Mother Seam that is hurt, so that its Colossus stands up, goes through all of his ways and is brought down.
 */
final class ChoirPart extends Part {
    private static final int SEAM_Z = 72, PACK = 24;
    /** Ticks after which the seam is hurt; then what the script does to him: so much, every so many ticks. */
    private static final int WAKES = 160, EVERY = 4;
    private static final float BLOW = 250;

    private BlockPos howler, seam;
    private int packed, howled, guarded, sent, age, shouts;
    private boolean woken, closed;
    private double fullest;
    private final Set<Giant.Move> moves = EnumSet.noneOf(Giant.Move.class);
    private int phase, hearts;
    private long began, fell;

    ChoirPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "choir";
    }

    @Override
    protected void build() {
        floor(-32, 32, -2, 100, 22);
        Nether.pretend(level, BoundingBox.fromCorners(site.at(-32, -3, -2), site.at(32, 40, 100)));
        howl();
        guard();
        seam = site.at(0, 0, SEAM_Z);
        SeamWorld.plant(level, seam);
        later(80, this::again);
    }

    private void howl() {
        for (int i = 0; i < 3; i++) battery("battery_" + (i + 1), -28, 4 + 4 * i);
        pylon(-24, 8);
        howler = put(-20, 0, 8, "howler", AHEAD);
        if (!(level.getBlockEntity(howler) instanceof HowlerBlockEntity)) throw new IllegalStateException("no howler");
    }

    private void guard() {
        Guards.clear(level, site.at(0, 0, 40), 90);
        // Something for the pack to come for
        put(20, 0, 8, "bolt_turret", AHEAD);
        Guards.put(level, site.at(17, 0, 13), false);
        Guards.put(level, site.at(23, 0, 13), false);
        Guards.put(level, site.at(20, 0, 16), true);
    }

    /** Turrets before the seam: he goes for those as long as nobody else is there. Only once he is up: they shoot at nests in sight, and would wake him themselves. */
    private void battery() {
        for (int x = -6; x <= 6; x += 4) {
            BlockPos p = site.at(x, 0, SEAM_Z - 22);
            if (!level.getBlockState(p).isAir()) continue;
            put(x, 0, SEAM_Z - 22, "bolt_turret", AHEAD);
            ItemPort port = Ports.at(level, p);
            if (port != null) port.insert(ModItems.stack("hard_clip", 4), 0, 0, false);
        }
    }

    /** A pack for the Howler, and one for the guards. */
    @Override
    public void again() {
        packed += SkarnWorld.spawn(level, site.at(-20, 0, 30), howler, new Waking.Wave(PACK, 3, 0, 0, 1), 4);
        sent += SkarnWorld.spawn(level, site.at(20, 0, 38), site.at(20, 0, 8), new Waking.Wave(14, 2, 0, 0, 1), 4);
    }

    @Override
    protected void watch() {
        age++;
        // The noise of a works round the Howler: it has to fill itself
        if (age % 20 == 0 && level.getBlockEntity(howler) instanceof HowlerBlockEntity h) {
            Din.emit(level, howler, 260);
            fullest = Math.max(fullest, h.breath());
            shouts = Math.max(shouts, h.shouts());
        }
        if (age < WAKES || fell > 0) return;
        Colossus c = colossus();
        if (!woken && c == null) {
            woken = true;
            began = level.getGameTime();
            // Anything does it: an explosion right beside it, in this case, that tears off some of its cells. It must neither take it away nor leave a hole
            level.explode(null, seam.getX() + 4, seam.getY() + 4.5, seam.getZ() + 0.5, 4, Level.ExplosionInteraction.TNT);
            return;
        }
        if (c == null) return;
        if (moves.isEmpty()) battery();
        if (!closed && level.getBlockState(seam).is(ChoirContent.MOTHER_SEAM.get())) closed = cells() == 124;
        moves.add(c.shown());
        phase = Math.max(phase, c.phase());
        if (c.isDeadOrDying()) {
            fell = level.getGameTime();
            return;
        }
        if (age % 100 == 0) battery();
        if (age % EVERY == 0) c.hurt(GearDamage.of(level, GearDamage.BLAST, null, null), BLOW);
    }

    /** The cells of the seam that are there. */
    private int cells() {
        int n = 0;
        for (BlockPos p : BlockPos.betweenClosed(seam.offset(-2, 0, -2), seam.offset(2, 4, 2))) {
            if (level.getBlockState(p).getBlock() instanceof FillerBlock && FillerBlock.controllerPos(level.getBlockState(p), p).equals(seam)) n++;
        }
        return n;
    }

    private Colossus colossus() {
        for (Colossus c : level.getEntities(ChoirContent.COLOSSUS.get(), new AABB(seam).inflate(140), e -> true)) return c;
        return null;
    }

    @Override
    protected void died(LivingEntity entity, DamageSource source) {
        if (!(entity instanceof SkarnEntity s) || s.tuned() || s.kind() == SkarnKind.COLOSSUS || entity.level() != level) return;
        if (source.getEntity() instanceof SkarnEntity by && by.tuned()) guarded++;
        else if (source.getEntity() == null && entity.distanceToSqr(Vec3.atCenterOf(howler)) < 26 * 26) howled++;
    }

    /** Lying where the seam was, or with whoever watched long enough to have taken part. */
    private int hearts() {
        int n = 0;
        for (ItemEntity i : level.getEntitiesOfClass(ItemEntity.class, new AABB(seam).inflate(60))) if (i.getItem().is(ChoirContent.SEAM_HEART.get())) n += i.getItem().getCount();
        for (ServerPlayer p : level.players()) for (ItemStack s : p.getInventory().items) if (s.is(ChoirContent.SEAM_HEART.get())) n += s.getCount();
        return n;
    }

    @Override
    protected void facts(Facts f) {
        int[] guards = Guards.near(level, site.at(20, 0, 14), 60);
        hearts = Math.max(hearts, hearts());
        long took = woken ? (fell > 0 ? fell : level.getGameTime()) - began : 0;
        f.put("howler_full", Math.round(fullest * 100) + "%").put("howler_shouts", shouts).put("pack", packed).put("howler_kills", howled)
                .put("guards", guards[0] + "/3").put("guards_whole", guards[1] + "%").put("guard_kills", guarded + "/" + sent)
                .put("colossus", fell > 0 ? "fallen" : String.valueOf(SeamWorld.state(level, seam))).put("colossus_phase", phase).put("colossus_seconds", took / 20)
                .put("colossus_did", moves.stream().map(m -> m.name().toLowerCase(java.util.Locale.ROOT)).collect(Collectors.joining(","))).put("seam_hearts", hearts)
                .put("seam", level.getBlockState(seam).isAir() ? "broken" : "stands");
        f.need("blast_closed", closed).need("howler_shouts", shouts >= 1).need("howler_kills", howled >= PACK / 2).need("guards", guards[0] >= 2).need("guard_kills", guarded >= sent / 2)
                .need("colossus_stood_up", moves.contains(Giant.Move.RISE)).need("colossus_phases", phase == 3)
                .need("colossus_ways", moves.containsAll(EnumSet.of(Giant.Move.RAIN, Giant.Move.ROAR, Giant.Move.STAGGER)) && (moves.contains(Giant.Move.STOMP) || moves.contains(Giant.Move.SWEEP)))
                .need("colossus_fell", fell > 0).need("seam_heart", hearts >= 1).need("seam_broken", level.getBlockState(seam).isAir());
    }
}
