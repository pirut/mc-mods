package io.github.pirut.microcosm.client;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import io.github.pirut.chunks3.CubeWorld;
import io.github.pirut.chunks3.CubicLevel;
import io.github.pirut.chunks3.client.LevelPasses;
import io.github.pirut.chunks3.platform.Loader;
import io.github.pirut.microcosm.Extras;
import io.github.pirut.microcosm.MicroSpace;
import io.github.pirut.microcosm.Microcosm;
import io.github.pirut.microcosm.Shrinking;
import io.github.pirut.microcosm.Slots;
import io.github.pirut.microcosm.mixin.client.DispatcherAccess;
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
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.AABB;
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
        int steps, drawnPass = -1;
        final Footfalls feet = new Footfalls();
        Ghost(Entity entity) { this.entity = entity; }
    }

    private static final Int2ObjectOpenHashMap<Ghost> GHOSTS = new Int2ObjectOpenHashMap<>();
    /** Kinds of thing that could not be drawn this way: tried once, then left out. */
    private static final Set<EntityType<?>> BROKEN = new HashSet<>();
    private static ClientLevel world;
    private static int localLight;
    private static Slots.Slot lastSlot, listSlot;
    private static int freshTicks;
    /** Whether dropped things are ticked so that they turn: given up on the first failure. */
    private static boolean turning = true;
    /** Whether the stand-ins are the micro-world's players seen from the normal world, drawn 128 times smaller, rather than giants. */
    private static boolean tiny;

    /** A list from the server. Client thread. */
    public static void handle(GiantsPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        if (level != world) {
            BROKEN.clear();
            turning = true;
        }
        if (level != world || payload.tiny() != tiny) {
            GHOSTS.clear();
            localLight = LightTexture.pack(0, 8);
            world = level;
            tiny = payload.tiny();
        }
        listSlot = tiny || mc.player == null ? null : Slots.CLIENT.atReal(mc.player.getBlockX(), mc.player.getBlockZ());
        freshTicks = 20; // Lists normally arrive every two ticks. Allow for batching on a slow client.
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
            double dx = giant.x() - ghost.toX, dy = giant.y() - ghost.toY, dz = giant.z() - ghost.toZ;
            if (!fresh && Footfalls.discontinuity(dx, dy, dz)) fresh = true;
            if (fresh || tiny || !Extras.GIANT_STEPS.on() || !(ghost.entity instanceof LivingEntity living) || !Ambience.walks(living)) {
                ghost.feet.reset();
            } else {
                ghost.feet.target(giant.y(), dy, Math.hypot(dx, dz), 2);
            }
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
        SmallLife.tick();
        boolean inside = mc.player != null && Shrinking.inside(mc.player);
        Slots.Slot slot = inside ? Slots.CLIENT.atReal(mc.player.getBlockX(), mc.player.getBlockZ()) : null;
        if (!java.util.Objects.equals(lastSlot, slot)) {
            for (Ghost ghost : GHOSTS.values()) ghost.feet.reset();
            lastSlot = slot;
        }
        Ambience.tick(slot);
        Weather.tick(slot);
        // A dimension change or the other side of a hand-off invalidates every stand-in.
        if (mc.level == null || mc.level != world || mc.player == null || inside == tiny || inside && slot == null) {
            GHOSTS.clear();
            world = null;
            return;
        }
        if (GHOSTS.isEmpty() || mc.isPaused()) return;
        if (freshTicks > 0) freshTicks--;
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
            if (ghost.entity instanceof LivingEntity living) {
                double dx = ghost.x - ghost.oldX, dz = ghost.z - ghost.oldZ;
                double walked = Math.sqrt(dx * dx + dz * dz);
                living.walkAnimation.update(Math.min((float) walked * 4.0F, 1.0F), 0.4F);
                if (!tiny && Extras.GIANT_STEPS.on() && !BROKEN.contains(living.getType())) {
                    Ambience.step(living, ghost.feet.advance(walked, ghost.toY - ghost.y, living.getBbWidth()));
                }
            }
        }
        Ambience.finish();
    }

    private static boolean clearView(Minecraft mc, Camera camera) {
        return camera.getFluidInCamera() == FogType.NONE
                && !mc.player.hasEffect(MobEffects.BLINDNESS) && !mc.player.hasEffect(MobEffects.DARKNESS);
    }

    /** Transform the ray once, keeping each stand-in's actual posed bounds in normal blocks. */
    record FocusRay(Vec3 from, Vec3 to) {
        static FocusRay inSlot(Slots.Slot slot, Vec3 eye, Vec3 look, double limit) {
            Vec3 start = new Vec3(slot.toNormalX(eye.x), slot.toNormalY(eye.y), slot.toNormalZ(eye.z));
            return new FocusRay(start, start.add(look.scale(limit / MicroSpace.SCALE)));
        }

        double nearer(AABB bounds, double best) {
            var hit = bounds.clip(from, to);
            return hit.isEmpty() ? best : Math.min(best, from.distanceTo(hit.get()) * MicroSpace.SCALE);
        }
    }

    /** Both loaders call the lens immediately after tick. place() has already moved the box to the
     * renderer's partialTick=1 endpoint, matching the eye and look vector, even between packets. */
    static double focus(Minecraft mc, LivingEntity eye, Vec3 from, Vec3 look, double limit) {
        Slots.Slot slot = lastSlot;
        if (tiny || GHOSTS.isEmpty() || freshTicks == 0 || mc.level != world || eye != mc.player
                || slot == null || !slot.equals(listSlot) || mc.options.getCameraType().isMirrored()
                || !clearView(mc, mc.gameRenderer.getMainCamera())) return Double.NaN;
        int x = eye.getBlockX(), y = eye.getBlockY(), z = eye.getBlockZ();
        if (!CubeWorld.inRange(y) || !slot.equals(Slots.CLIENT.atReal(x, z))
                || !MicroSpace.covers(slot.normalX(x), slot.normalY(y), slot.normalZ(z))) return Double.NaN;
        FocusRay ray = FocusRay.inSlot(slot, from, look, limit);
        double best = Double.POSITIVE_INFINITY;
        for (Ghost ghost : GHOSTS.values()) {
            Entity entity = ghost.entity;
            if (BROKEN.contains(entity.getType()) || !entity.isAlive() || entity.isInvisible() || entity.isSpectator()) continue;
            best = ray.nearer(entity.getBoundingBox(), best);
        }
        return Double.isFinite(best) ? best : Double.NaN;
    }

    /** Use raw sky and block light. Minecraft's light map already accounts for night and storms. */
    private static int light(ClientLevel level, BlockPos probe, int fallback) {
        CubeWorld cubes = CubicLevel.at(level, probe.getX(), probe.getZ());
        if (cubes == null || !cubes.isLoaded(probe) || cubes.getBlockState(probe).isSolidRender(level, probe)) return fallback;
        return LevelRenderer.getLightColor(level, probe);
    }

    private static GiantBatch early;

    /** Give the far terrain and water the giants' depth too. Only the plain, clear-air pass needs it. */
    public static void beforeCutout(Matrix4f view, Camera camera, float partialTick) {
        // A cancelled render can skip RETURN. Reclaim its buffers even if this view has no giants.
        if (early != null) {
            if (early.pass == LevelPasses.current() || LevelPasses.inFrame() != 0) return;
            early.close();
            early = null;
        }
        Minecraft mc = Minecraft.getInstance();
        if (tiny || GHOSTS.isEmpty() || mc.level == null || mc.level != world || mc.player == null
                || !Shrinking.inside(mc.player) || !clearView(mc, camera) || camera != mc.gameRenderer.getMainCamera()
                || Minecraft.useShaderTransparency() || Loader.INSTANCE.isModLoaded("iris")
                || CubicLevel.at(mc.level, mc.player.getBlockX(), mc.player.getBlockZ()) == null) return;
        Slots.Slot slot = Slots.CLIENT.atReal(mc.player.getBlockX(), mc.player.getBlockZ());
        if (slot == null) return;
        // Match LevelRenderer's entity lighting and camera transform, normally applied just after cutout.
        if (mc.level.effects().constantAmbientLight()) Lighting.setupNetherLevel();
        else Lighting.setupLevel();
        var matrices = RenderSystem.getModelViewStack();
        matrices.pushMatrix();
        try {
            matrices.mul(view);
            RenderSystem.applyModelViewMatrix();
            early = new GiantBatch();
            ghosts(mc, new PoseStack(), camera, partialTick, slot, early.bodies, true);
        } catch (RuntimeException | Error failure) {
            endPass();
            throw failure;
        } finally {
            matrices.popMatrix();
            RenderSystem.applyModelViewMatrix();
        }
    }

    /** Release this view's buffers even if a renderer omitted AFTER_ENTITIES. The near slice has its own projection. */
    public static void endPass() {
        if (early != null && early.pass == LevelPasses.current()) {
            early.close();
            early = null;
        }
    }

    /** Both loaders call this after entities. Also used for the near slice. */
    public static void render(Matrix4f view, Camera camera, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        PoseStack pose = new PoseStack();
        // Depending on the loader the camera's rotation is already in the model-view matrix, or still to be applied.
        if (RenderSystem.getModelViewMatrix().equals(new Matrix4f(), 1e-5F)) pose.mulPose(view);
        Vec3 eye = camera.getPosition();
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        SmallLife.render(pose, eye, buffers, dispatcher, partialTick);
        SmallCubes.render(pose, eye);
        MiniWorlds.render(pose, eye);
        boolean drew = false;
        if (!MicroSpace.inZone(mc.player.getX(), mc.player.getZ()) && TinyBuilds.count() > 0) {
            TinyBuilds.render(pose, eye, buffers);
            drew = true;
        }
        if (TinyReach.render(pose, eye, buffers)) drew = true;
        if (SmallBits.render(pose, eye, buffers, partialTick)) drew = true;
        if (Weather.render(pose, eye, buffers, partialTick)) drew = true;
        if (drew) buffers.endBatch();
        if (GHOSTS.isEmpty() || mc.level != world || Shrinking.inside(mc.player) == tiny) return;
        // Giants and specks are told of in the normal world's places: a small player sees them through their slot.
        Slots.Slot slot = tiny ? null : Slots.CLIENT.atReal(mc.player.getBlockX(), mc.player.getBlockZ());
        if (!tiny && slot == null) return;
        if (!tiny && clearView(mc, camera) && !drew) buffers.endBatch();
        ghosts(mc, pose, camera, partialTick, slot, buffers, false);
    }

    private static void ghosts(Minecraft mc, PoseStack pose, Camera camera, float partialTick, Slots.Slot slot,
            MultiBufferSource.BufferSource buffers, boolean beforeCutout) {
        Vec3 eye = camera.getPosition();
        EntityRenderDispatcher dispatcher = mc.getEntityRenderDispatcher();
        GiantBatch batch = early != null && early.pass == LevelPasses.current() ? early : null;
        // A giant's eyes can be hundreds of blocks away, beyond the loaded cubes or inside a wall.
        // Keep the last local sample if the listener's cube is briefly missing too.
        if (!tiny && (beforeCutout || batch == null))
            localLight = light(mc.level, BlockPos.containing(mc.player.getEyePosition()), localLight);
        // A change of render type may flush midway through the herd. Extend the fog for the whole
        // batch, leaving water, blindness and darkness alone. The lens adds its own distant haze.
        boolean clear = !tiny && clearView(mc, camera);
        boolean shadows = ((DispatcherAccess) dispatcher).microcosm$renderShadow();
        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        dispatcher.setRenderShadow(false);
        try {
            if (clear) {
                RenderSystem.setShaderFogStart(1.0e7F);
                RenderSystem.setShaderFogEnd(2.0e7F);
            }
            if (!beforeCutout && batch != null) batch.drawLayers(batch.layers::endBatch);
            for (var entry : GHOSTS.int2ObjectEntrySet()) {
                Ghost ghost = entry.getValue();
                if (BROKEN.contains(ghost.entity.getType())) continue;
                if (beforeCutout) {
                    if (!GiantBatch.eligible(ghost.entity)) continue;
                } else if (batch != null && ghost.drawnPass == batch.pass) continue;
                double gx = Mth.lerp(partialTick, ghost.oldX, ghost.x), gy = Mth.lerp(partialTick, ghost.oldY, ghost.y), gz = Mth.lerp(partialTick, ghost.oldZ, ghost.z);
                double x = tiny ? gx : slot.toRealX(gx), y = tiny ? TinySurface.displayY(gx, gy, gz) : slot.toRealY(gy), z = tiny ? gz : slot.toRealZ(gz);
                float size = tiny ? 1.0F / MicroSpace.SCALE : MicroSpace.SCALE;
                int lit = tiny ? SmallLight.at(mc.level, x, y + 0.01, z)
                        : light(mc.level, BlockPos.containing(x, y + ghost.entity.getEyeHeight() * size, z), localLight);
                pose.pushPose();
                pose.translate(x - eye.x, y - eye.y, z - eye.z);
                pose.scale(size, size, size);
                try {
                    dispatcher.render(ghost.entity, 0, 0, 0, Mth.rotLerp(partialTick, ghost.oldYRot, ghost.yRot), partialTick, pose,
                            beforeCutout ? batch.forEntity(ghost.entity) : buffers, lit);
                    if (beforeCutout) ghost.drawnPass = batch.pass;
                } catch (RuntimeException failure) {
                    BROKEN.add(ghost.entity.getType());
                    Microcosm.LOGGER.warn("Giant {} could not be drawn; leaving them out", ghost.entity.getType(), failure);
                    // Whatever it left half drawn is not built on: the rest are drawn next frame.
                    break;
                } finally {
                    pose.popPose();
                }
            }
            buffers.endBatch();
        } finally {
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            dispatcher.setRenderShadow(shadows);
        }
    }

    /** How many giants there are to draw, for tests. */
    public static int count() { return GHOSTS.size(); }
}
