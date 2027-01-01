package io.github.pirut.clamorworks.demo;

import io.github.pirut.clamorworks.choir.ChoirContent;
import io.github.pirut.clamorworks.choir.SeamWorld;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** A test: has the nearest Mother Seam of the Nether grow, hall and all, as if somebody were on the way there, and looks at what has become of it. */
final class SeamPart extends Part {
    private ServerLevel nether;
    private BlockPos at, forced;
    private String state = "planned";
    private int[] hall;
    private long began, took;
    private boolean empty, noticed;

    SeamPart(Site site) {
        super(site);
    }

    @Override
    public String id() {
        return "seam";
    }

    @Override
    protected void build() {
        nether = level.getServer().getLevel(Level.NETHER);
        if (nether == null) throw new IllegalStateException("there is no Nether");
        began = level.getGameTime();
    }

    @Override
    protected void watch() {
        if (hall != null || level.getGameTime() % 20 != 0) return;
        BlockPos now = SeamWorld.grow(nether, new BlockPos(0, 64, 0));
        if (now == null) return;
        // It may move on to another place if this one won't do
        if (forced == null || forced.getX() >> 4 != now.getX() >> 4 || forced.getZ() >> 4 != now.getZ() >> 4) {
            if (forced != null) nether.setChunkForced(forced.getX() >> 4, forced.getZ() >> 4, false);
            forced = now;
            nether.setChunkForced(now.getX() >> 4, now.getZ() >> 4, true);
        }
        at = now;
        String s = SeamWorld.state(nether, now);
        state = s == null ? "planned" : s;
        if (!state.equals("asleep")) return;
        hall = SeamWorld.survey(nether, at);
        // Nobody lives there, whatever the land is made of; and with a torch somebody does
        empty = !SeamWorld.lived(nether, at);
        BlockPos p = at.offset(5, 0, 5);
        nether.setBlock(p, Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_ALL);
        nether.setBlock(p.above(), Blocks.TORCH.defaultBlockState(), Block.UPDATE_ALL);
        noticed = SeamWorld.lived(nether, at);
        nether.removeBlock(p.above(), false);
        nether.removeBlock(p, false);
        took = level.getGameTime() - began;
        nether.setChunkForced(forced.getX() >> 4, forced.getZ() >> 4, false);
    }

    private static int percent(int part, int of) {
        return of == 0 ? 0 : Math.round(100f * part / of);
    }

    @Override
    protected void facts(Facts f) {
        f.put("state", state).put("at", at == null ? "nowhere" : at.getX() + "," + at.getY() + "," + at.getZ()).put("seconds", took / 20);
        f.put("places_before", SeamWorld.turn(nether, new BlockPos(0, 64, 0)));
        f.need("hall_dug", hall != null);
        if (hall == null) return;
        f.put("open", percent(hall[0], hall[1]) + "%").put("fluid", hall[2]).put("floor", percent(hall[3], hall[4]) + "%").put("geodes", hall[5] + "/" + hall[6]);
        f.need("open", percent(hall[0], hall[1]) >= 97).need("dry", hall[2] * 200 < hall[1]).need("floor", percent(hall[3], hall[4]) >= 97).need("geodes", hall[5] == hall[6] && hall[6] >= 27)
                .need("nobody_there", empty).need("torch_noticed", noticed).need("seam", nether.getBlockState(at).is(ChoirContent.MOTHER_SEAM.get()));
    }
}
