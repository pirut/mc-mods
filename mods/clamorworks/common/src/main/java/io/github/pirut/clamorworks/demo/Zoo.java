package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.skarn.GeodeBlock;
import io.github.pirut.clamorworks.skarn.SkarnEntity;
import io.github.pirut.clamorworks.skarn.SkarnKind;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** All the Skarn side by side: kinds from left to right, grades from front to back and the Cinder Skarn behind them, a geode at the right of each row. They stand still. */
public final class Zoo extends Part {
    /** Where the geodes stand, from the middle to the right. */
    public static final int GEODES_X = 26;

    private Zoo(Site site) {
        super(site);
    }

    /** Builds it in front of a spot and says where it stands. */
    public static Site build(ServerLevel level, BlockPos at, Direction ahead) {
        Zoo zoo = new Zoo(new Site(level, at.relative(ahead, 4).immutable(), ahead));
        zoo.raise();
        return zoo.site;
    }

    /** How far away the row of a grade is. */
    public static int row(int grade) {
        return 12 + 16 * grade;
    }

    @Override
    public String id() {
        return "zoo";
    }

    @Override
    protected void build() {
        floor(-18, 30, -2, 116, 15);
        choir();
        SkarnKind[] kinds = SkarnKind.values();
        for (int grade = 0; grade <= SkarnEntity.CINDERS; grade++) {
            for (int k = 0; k < kinds.length; k++) {
                // There is only ever one of him: see below
                if (kinds[k] == SkarnKind.COLOSSUS) continue;
                Vec3 p = site.point(-14 + 8 * k, 0, row(grade));
                SkarnEntity e = SkarnEntity.create(level, kinds[k], grade, grade == SkarnEntity.CINDERS, p.x, p.y, p.z, site.ahead().getOpposite().toYRot());
                if (e == null) continue;
                e.setNoAi(true);
                e.setSilent(true);
                e.setPersistenceRequired();
                level.addFreshEntity(e);
            }
            level.setBlock(site.at(GEODES_X, 0, row(grade)), face(block("geode"), BACK).setValue(GeodeBlock.GRADE, grade), Block.UPDATE_ALL);
        }
    }

    /** Behind all the others, in a row of its own: two Stone Guards, the Colossus, a Mother Seam. */
    private void choir() {
        still(SkarnKind.RAM, -14, row(5) + 6, true);
        still(SkarnKind.MONOLITH, -7, row(5) + 6, true);
        still(SkarnKind.COLOSSUS, 5, row(5) + 10, false);
        level.setBlock(site.at(20, 0, row(5) + 8), face(block("mother_seam"), BACK), Block.UPDATE_ALL);
    }

    private void still(SkarnKind kind, int x, int z, boolean tuned) {
        Vec3 p = site.point(x, 0, z);
        SkarnEntity e = SkarnEntity.create(level, kind, 3, p.x, p.y, p.z, site.ahead().getOpposite().toYRot());
        if (e == null) return;
        e.tune(tuned);
        e.setNoAi(true);
        e.setSilent(true);
        e.setPersistenceRequired();
        level.addFreshEntity(e);
    }

    @Override
    protected void facts(Facts f) {}
}
