package io.github.pirut.microcosm.client;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.net.GiantsPayload;
import io.github.pirut.microcosm.net.GiantsPayload.Giant;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/**
 * The giants: the normal world's players, mobs and things, drawn 128 times their size round a player in the
 * micro-world. The server sends where each is a few times a second ({@link GiantsPayload}); here each is a stand-in
 * entity that is in no world, moved smoothly between what the server last said, and drawn by the game's own
 * renderers at the matching spot of the micro-world.
 */
public final class GiantsClient {
    private GiantsClient() {}

    /** Ticks a stand-in takes to reach where the server last put it: the lists come every other tick. */
    private static final int STEPS = 3;
    private static final Pose[] POSES = Pose.values();

    private static final class Ghost {
        final Entity entity;
        double x, y, z, oldX, oldY, oldZ, toX, toY, toZ;
        float yRot, oldYRot, toYRot, xRot, oldXRot, toXRot, head, oldHead, toHead;
        int steps;
        /** How far it has walked since its last footfall, in normal blocks. */
        double stride;
        Ghost(Entity entity) { this.entity = entity; }
    }

    private static final Int2ObjectOpenHashMap<Ghost> GHOSTS = new Int2ObjectOpenHashMap<>();
    /** Kinds of thing that could not be drawn this way: tried once, then left out. */
    private static final Set<EntityType<?>> BROKEN = new HashSet<>();
    private static ClientLevel world;
    /** Whether dropped things are ticked so that they turn: given up on the first failure. */
    private static boolean turning = true;
    /** Whether the stand-ins are the micro-world's players seen from the normal world, drawn 128 times smaller, rather than giants. */
    private static boolean tiny;

    /** A list from the server. Client thread. */
    public static void handle(GiantsPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        if (level != world || payload.tiny() != tiny) {
            GHOSTS.clear();
            world = level;
            tiny = payload.tiny();
        }
        IntOpenHashSet listed = new IntOpenHashSet();
        for (Giant giant : payload.giants()) {
            if (BROKEN.contains(giant.type())) continue;
            listed.add(giant.id());
            Ghost ghost = GHOSTS.get(giant.id());
            if (ghost != null && ghost.entity.getType() != giant.type()) ghost = null;
            boolean fresh = ghost == null;
            if (fresh) {
                Entity entity = make(level, giant);
                if (entity == null) continue;
                ghost = new Ghost(entity);
                GHOSTS.put(giant.id(), ghost);
            }
            if (giant.data() != null && giant.playerId() == null) {
                try {
                    ghost.entity.load(giant.data());
                } catch (RuntimeException failure) {
                    Microcosm.LOGGER.debug("Could not give a giant {} its looks", giant.type(), failure);
                }
                // Its saved data says where it was; where it is drawn is the ghost's to say.
                if (!fresh) place(ghost);
            }
            if (giant.pose() >= 0 && giant.pose() < POSES.length) ghost.entity.setPose(POSES[giant.pose()]);
            ghost.toX = giant.x();
            ghost.toY = giant.y();
            ghost.toZ = giant.z();
            ghost.toYRot = giant.yRot();
            ghost.toXRot = giant.xRot();
            ghost.toHead = giant.headYRot();
            ghost.steps = STEPS;
            if (fresh) {
                ghost.x = ghost.oldX = ghost.toX;
                ghost.y = ghost.oldY = ghost.toY;
                ghost.z = ghost.oldZ = ghost.toZ;
                ghost.yRot = ghost.oldYRot = ghost.toYRot;
                ghost.xRot = ghost.oldXRot = ghost.toXRot;
                ghost.head = ghost.oldHead = ghost.toHead;
                place(ghost);
            }
        }
        GHOSTS.keySet().removeIf(id -> !listed.contains(id));
    }

    private static Entity make(ClientLevel level, Giant giant) {
        try {
            if (giant.playerId() != null) {
                return new RemotePlayer(level, new GameProfile(giant.playerId(), giant.playerName())) {
                    // Every layer of the skin: what the player chose is not sent.
                    { getEntityData().set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7F); }
                };
            }
            Entity made = giant.type().create(level);
            if (made == null) BROKEN.add(giant.type());
            return made;
        } catch (RuntimeException failure) {
            BROKEN.add(giant.type());
            Microcosm.LOGGER.debug("No giant {} can be made", giant.type(), failure);
            return null;
        }
    }

    /** Puts a stand-in where its ghost is, with where it was a tick ago for the frames between. */
    private static void place(Ghost ghost) {
        Entity entity = ghost.entity;
        entity.setPos(ghost.x, ghost.y, ghost.z);
        entity.xo = entity.xOld = ghost.oldX;
        entity.yo = entity.yOld = ghost.oldY;
        entity.zo = entity.zOld = ghost.oldZ;
        entity.setYRot(ghost.yRot);
        entity.setXRot(ghost.xRot);
        entity.yRotO = ghost.oldYRot;
        entity.xRotO = ghost.oldXRot;
        if (entity instanceof LivingEntity living) {
            // The body follows where it is going, as a walking mob's does.
            living.yBodyRotO = ghost.oldYRot;
            living.yBodyRot = ghost.yRot;
            living.yHeadRotO = ghost.oldHead;
            living.yHeadRot = ghost.head;
        }
    }

    /** Run once a client tick. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        TinyBuilds.tick();
        MiniWorlds.tick();
        SmallCubes.tick();
        TinyReach.tick();
        SmallBits.tick();
        Ambience.tick();
        if (GHOSTS.isEmpty()) return;
        // Giants are seen from the micro-world, specks from the normal one.
        if (mc.level == null || mc.level != world || mc.player == null || MicroSpace.inZone(mc.player.getX()) == tiny) {
            GHOSTS.clear();
            return;
        }
        if (mc.isPaused()) return;
        for (Ghost ghost : GHOSTS.values()) {
            ghost.oldX = ghost.x;
            ghost.oldY = ghost.y;
            ghost.oldZ = ghost.z;
            ghost.oldYRot = ghost.yRot;
            ghost.oldXRot = ghost.xRot;
            ghost.oldHead = ghost.head;
            if (ghost.steps > 0) {
                float share = 1.0F / ghost.steps--;
                ghost.x += (ghost.toX - ghost.x) * share;
                ghost.y += (ghost.toY - ghost.y) * share;
                ghost.z += (ghost.toZ - ghost.z) * share;
                ghost.yRot += Mth.wrapDegrees(ghost.toYRot - ghost.yRot) * share;
                ghost.xRot += (ghost.toXRot - ghost.xRot) * share;
                ghost.head += Mth.wrapDegrees(ghost.toHead - ghost.head) * share;
            }
            ghost.entity.tickCount++;
            if (turning && ghost.entity instanceof ItemEntity item) {
                // A dropped thing turns and bobs by its own count of ticks, which only its own tick moves on.
                try {
                    item.setDeltaMovement(Vec3.ZERO);
                    item.tick();
                } catch (RuntimeException failure) {
                    turning = false;
                }
            }
            place(ghost);
            // A speck is a centimetre tall: a glint now and then says someone is there.
            if (tiny && ghost.entity.tickCount % 30 == 0) {
                mc.level.addParticle(net.minecraft.core.particles.ParticleTypes.END_ROD, MicroSpace.toNormalX(ghost.x),
                        MicroSpace.toNormalY(ghost.y) + 0.05, MicroSpace.toNormalZ(ghost.z), 0, 0.004, 0);
            }
            if (ghost.entity instanceof LivingEntity living) {
                double dx = ghost.x - ghost.oldX, dz = ghost.z - ghost.oldZ;
                double walked = Math.sqrt(dx * dx + dz * dz);
                living.walkAnimation.update(Math.min((float) walked * 4.0F, 1.0F), 0.4F);
                // A footfall each block or so walked: heard and felt from below.
                ghost.stride += walked;
                if (!tiny && ghost.stride >= 0.9) {
                    ghost.stride = 0;
                    Ambience.step(MicroSpace.toMicroX(ghost.x), MicroSpace.toMicroY(ghost.y), MicroSpace.toMicroZ(ghost.z));
                }
            }
        }
    }

    /** Seen from the small world, the normal one lies as far under its true place as the small ground is cut into the blocks. */
    private static final int SUNK = io.github.pirut.microcosm.gen.Profile.DEEPEST;

    /**
     * Draws the giants. Call once a frame while the world is drawn, after its own entities.
     *
     * @param view the camera's rotation, for where the game has not already applied it
     */
    public static void render(Matrix4f view, Camera camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        PoseStack pose = new PoseStack();
        // Depending on the loader the camera's rotation is already in the model-view matrix, or still to be applied.
        if (RenderSystem.getModelViewMatrix().equals(new Matrix4f(), 1e-5F)) pose.mulPose(view);
        Vec3 eye = camera.getPosition();
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        SmallCubes.render(pose, eye);
        MiniWorlds.render(pose, eye);
        boolean drew = false;
        if (!MicroSpace.inZone(mc.player.getX()) && TinyBuilds.count() > 0) {
            TinyBuilds.render(pose, eye, buffers);
            drew = true;
        }
        if (TinyReach.render(pose, eye, buffers)) drew = true;
        if (SmallBits.render(pose, eye, buffers, partialTick)) drew = true;
        if (drew) buffers.endBatch();
        if (GHOSTS.isEmpty() || mc.level != world || MicroSpace.inZone(mc.player.getX()) == tiny) return;
        // Daylight: a giant stands in the open sky of the micro-world, far above what is loaded round the player.
        int light = LightTexture.pack(0, 15);
        dispatcher.setRenderShadow(false);
        // No fog: the game's fog ends at the edge of the loaded world, and a giant stands far beyond it.
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        try {
            for (var entry : GHOSTS.int2ObjectEntrySet()) {
                Ghost ghost = entry.getValue();
                if (BROKEN.contains(ghost.entity.getType())) continue;
                double gx = Mth.lerp(partialTick, ghost.oldX, ghost.x), gy = Mth.lerp(partialTick, ghost.oldY, ghost.y), gz = Mth.lerp(partialTick, ghost.oldZ, ghost.z);
                double x = tiny ? MicroSpace.toNormalX(gx) : MicroSpace.toMicroX(gx), y = tiny ? MicroSpace.toNormalY(gy) + MiniWorlds.rise() : MicroSpace.toMicroY(gy) - SUNK,
                        z = tiny ? MicroSpace.toNormalZ(gz) : MicroSpace.toMicroZ(gz);
                float size = tiny ? 1.0F / MicroSpace.SCALE : MicroSpace.SCALE;
                // A speck is lit by where it stands; a giant by the open sky.
                int lit = tiny ? LevelRenderer.getLightColor(mc.level, BlockPos.containing(x, y + 0.01, z)) : light;
                pose.pushPose();
                pose.translate(x - eye.x, y - eye.y, z - eye.z);
                pose.scale(size, size, size);
                try {
                    dispatcher.render(ghost.entity, 0, 0, 0, Mth.rotLerp(partialTick, ghost.oldYRot, ghost.yRot), partialTick, pose, buffers, lit);
                } catch (RuntimeException failure) {
                    BROKEN.add(ghost.entity.getType());
                    Microcosm.LOGGER.warn("Giant {} could not be drawn; leaving them out", ghost.entity.getType(), failure);
                    // Whatever it left half drawn is not built on: the rest are drawn next frame.
                    break;
                }
                pose.popPose();
            }
            if (!tiny) {
                RenderSystem.setShaderFogStart(1.0e7F);
                RenderSystem.setShaderFogEnd(2.0e7F);
            }
            buffers.endBatch();
        } finally {
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            dispatcher.setRenderShadow(true);
        }
    }

    /** How many giants there are to draw, for tests. */
    public static int count() { return GHOSTS.size(); }
}
