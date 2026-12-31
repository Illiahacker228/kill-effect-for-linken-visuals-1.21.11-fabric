package dev.polygonys.killeffect;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerSkinType;
import net.minecraft.entity.player.SkinTextures;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.HitResult;
import net.minecraft.world.RaycastContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Копия убитого игрока с физикой и следы от неё. */
public class Corpse {
    private static final float PX = (float) Ragdoll.PX;
    private static final double LIFT = 2.3; // до этого цепи сжимают; бросают на 1.4 с позже
    private static final double FLING_SPEED = 6.6; // блоков в секунду при силе 100%

    private final Entity original; // null для предпросмотра
    private final Identifier skin;
    private final boolean slim;
    private final int effect;
    private final double lieTime;
    private final double marksTime;
    private final Ragdoll ragdoll;
    private final Marks marks;
    private final Vec3d start;
    private final float startYaw;
    private final long born = System.nanoTime();

    private double lastSoundTime = -1;
    private double lastSlide;
    private boolean wallHeard;
    private boolean floorHeard;

    private long lastFrame = System.nanoTime();
    private double pending;
    private boolean started;

    private Corpse(MinecraftClient client, Entity original, SkinTextures look, Vec3d start,
                   float yaw, Vec3d hitDirection) {
        Config cfg = KillEffectClient.config;
        this.original = original;
        this.skin = look.body().texturePath();
        this.slim = look.model() == PlayerSkinType.SLIM;
        this.effect = cfg.effect;
        this.lieTime = cfg.lieTime;
        this.marksTime = cfg.marksTime;
        // подарок всегда стоит на полу, даже если жертву убили в прыжке
        this.start = effect == Config.GIFT ? new Vec3d(start.x, floorUnder(client, start), start.z) : start;

        Vec3d dir = hitDirection.lengthSquared() < 0.001 ? new Vec3d(0, 0, 1) : hitDirection.normalize();
        // при отбросе жертва стоит лицом к тому, кто ударил
        this.startYaw = effect == Config.FLING ? (float) Math.toDegrees(Math.atan2(dir.x, -dir.z)) : yaw;
        this.ragdoll = new Ragdoll(adapter(client.world), this.start.x, this.start.y, this.start.z, startYaw);
        this.marks = new Marks(cfg.crater, cfg.furrow);
        if (effect == Config.FLING) {
            ragdoll.launch(dir.x, dir.z, FLING_SPEED * cfg.power / 100.0);
            started = true;
        } else if (effect == Config.GIFT) {
            ragdoll.gift();
            started = true;
        }
    }

    private static double floorUnder(MinecraftClient client, Vec3d pos) {
        HitResult hit = client.world.raycast(new RaycastContext(pos.add(0, 0.5, 0), pos.add(0, -10, 0),
                RaycastContext.ShapeType.COLLIDER, RaycastContext.FluidHandling.NONE, client.player));
        return hit.getType() == HitResult.Type.MISS ? pos.y : hit.getPos().y;
    }

    private double sinkStart() {
        return Gift.CLOSED + lieTime;
    }

    public static Corpse of(MinecraftClient client, AbstractClientPlayerEntity victim, SkinTextures skin,
                            Vec3d pos, float yaw, Vec3d hitDirection) {
        return new Corpse(client, victim, skin, pos, yaw, hitDirection);
    }

    public static Corpse preview(MinecraftClient client) {
        Vec3d look = client.player.getRotationVec(1f);
        Vec3d flat = new Vec3d(look.x, 0, look.z);
        flat = flat.lengthSquared() < 0.001 ? new Vec3d(0, 0, 1) : flat.normalize();
        Vec3d pos = client.player.getLerpedPos(1f).add(flat.multiply(2.5));
        float yaw = (float) Math.toDegrees(Math.atan2(flat.x, -flat.z)); // лицом к тебе
        return new Corpse(client, null, client.player.getSkin(), pos, yaw, flat);
    }

    private static Ragdoll.World adapter(ClientWorld world) {
        return (x, y, z) -> {
            BlockPos pos = new BlockPos(x, y, z);
            BlockState state = world.getBlockState(pos);
            VoxelShape shape = state.getCollisionShape(world, pos);
            if (shape.isEmpty()) return List.of();
            List<double[]> boxes = new ArrayList<>();
            for (Box b : shape.getBoundingBoxes()) {
                boxes.add(new double[]{b.minX + x, b.minY + y, b.minZ + z, b.maxX + x, b.maxY + y, b.maxZ + z});
            }
            return boxes;
        };
    }

    private double age() {
        return (System.nanoTime() - born) / 1e9;
    }

    private double bodyTime() {
        if (effect == Config.GIFT) return sinkStart() + Gift.SINK + 0.6;
        return (effect == Config.CHAINS ? LIFT + 2.8 : 1.6) + lieTime;
    }

    public boolean finished() {
        return age() > Math.max(bodyTime(), marks.any() ? marksTime : 0);
    }

    public boolean hides(Entity entity) {
        if (original == null || entity != original || age() > bodyTime()) return false;
        LivingEntity living = (LivingEntity) entity;
        // телепортированного живого игрока не прячем: это уже другое место
        return living.isDead() || living.isSpectator() || living.isInvisible();
    }

    private void sound(MinecraftClient client, SoundEvent event, float volume, float pitch) {
        if (!KillEffectClient.config.sounds) return;
        double[] at = ragdoll.p[Ragdoll.FRONT];
        client.world.playSoundClient(at[0], at[1], at[2], event, SoundCategory.PLAYERS, volume, pitch, false);
    }

    /** true один раз, когда анимация проходит эту секунду. */
    private boolean passed(double moment, double t) {
        return lastSoundTime < moment && t >= moment;
    }

    private void sounds(MinecraftClient client, double t) {
        if (effect == Config.FLING) {
            if (passed(0, t)) {
                sound(client, SoundEvents.ENTITY_PLAYER_ATTACK_KNOCKBACK, 1f, 0.8f);
                sound(client, SoundEvents.ENTITY_PLAYER_ATTACK_SWEEP, 0.8f, 0.6f); // свист полёта
            }
            if (ragdoll.impact != null && !wallHeard) {
                wallHeard = true;
                sound(client, SoundEvents.ITEM_MACE_SMASH_GROUND_HEAVY, 1f, 0.8f);
                sound(client, SoundEvents.BLOCK_STONE_BREAK, 1f, 0.6f);
            }
            if (ragdoll.touchingFloor(0) || ragdoll.seated()) {
                if (!floorHeard) {
                    floorHeard = true;
                    sound(client, SoundEvents.ENTITY_GENERIC_BIG_FALL, 1f, 0.8f);
                    sound(client, SoundEvents.BLOCK_GRAVEL_BREAK, 1f, 0.7f);
                } else if (ragdoll.speed(0) > 0.6 && t - lastSlide > 0.09) {
                    lastSlide = t;
                    sound(client, SoundEvents.BLOCK_GRAVEL_BREAK, 0.6f, 0.9f); // тащится по полу
                }
            }
        } else if (effect == Config.GIFT) {
            if (passed(1.35, t)) sound(client, SoundEvents.BLOCK_WOOL_PLACE, 1f, 0.7f);   // стенки
            if (passed(1.55, t)) sound(client, SoundEvents.BLOCK_WOOL_PLACE, 1f, 0.9f);
            if (passed(2.34, t)) sound(client, SoundEvents.ENTITY_GENERIC_BIG_FALL, 0.8f, 1.1f);
            if (passed(Gift.LID_DOWN, t)) sound(client, SoundEvents.BLOCK_WOOD_PLACE, 1f, 0.7f);
            if (passed(Gift.LID_DOWN + 0.25, t)) sound(client, SoundEvents.ENTITY_PLAYER_LEVELUP, 0.6f, 1.6f); // бантик
            for (double moment = sinkStart(); moment < sinkStart() + Gift.SINK; moment += 0.18) {
                if (passed(moment, t)) sound(client, SoundEvents.BLOCK_GRAVEL_BREAK, 0.8f, 0.6f);
            }
        } else {
            for (double moment : new double[]{0.01, 0.18, 0.36}) {
                if (passed(moment, t)) sound(client, SoundEvents.BLOCK_CHAIN_PLACE, 1f, 0.8f);
            }
            for (double moment = 0.7; moment < LIFT; moment += 0.4) { // скрип, пока сжимают
                if (passed(moment, t)) sound(client, SoundEvents.BLOCK_CHAIN_PLACE, 0.8f, 0.5f);
            }
            if (passed(LIFT, t)) sound(client, SoundEvents.BLOCK_CHAIN_BREAK, 0.7f, 0.6f);
            if (passed(Chains.DROP, t)) sound(client, SoundEvents.BLOCK_CHAIN_BREAK, 1f, 0.8f);
            if (passed(Chains.DROP + 0.32, t)) sound(client, SoundEvents.ENTITY_GENERIC_BIG_FALL, 1f, 0.9f);
        }
        lastSoundTime = t;
    }

    private void simulate(MinecraftClient client, double t) {
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        if (effect == Config.CHAINS && !started && t >= LIFT) {
            ragdoll.sit();
            started = true;
            pending = 0;
        }
        if (!started || client.isPaused() || t > bodyTime()) return;
        pending += dt;
        while (pending >= Ragdoll.STEP) {
            pending -= Ragdoll.STEP;
            ragdoll.step();
            if (effect == Config.FLING) marks.track(client.world, ragdoll);
        }
    }

    public void render(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || finished()) return;
        double t = age();
        simulate(client, t);
        if (t <= bodyTime() && !client.isPaused()) sounds(client, t);

        Vec3d camera = context.worldState().cameraRenderState.pos;
        MatrixStack.Entry entry = context.matrices().peek();

        marks.render(context, entry, camera, (float) Corpse.clamp((marksTime - t) / 1.5));
        if (t > bodyTime()) return;

        int alpha = (int) (255 * clamp((bodyTime() - t) / 0.6));
        Vector3f[] p = new Vector3f[Ragdoll.COUNT];
        for (int i = 0; i < p.length; i++) {
            p[i] = new Vector3f((float) (ragdoll.p[i][0] - camera.x), (float) (ragdoll.p[i][1] - camera.y),
                    (float) (ragdoll.p[i][2] - camera.z));
        }
        float squeeze = effect == Config.CHAINS ? 1f - 0.16f * (float) ease((t - 0.6) / 1.5) : 1f;
        // сжимают рывками
        if (effect == Config.CHAINS && t > 0.6 && t < LIFT) squeeze -= 0.025f * (float) Math.abs(Math.sin(t * 6));
        // дрожь, пока пытается вырваться
        if (effect == Config.CHAINS && t > 0.55 && t < Chains.DROP) {
            float shake = (float) (Math.sin(t * 55) * 0.018);
            for (int i = 0; i < Ragdoll.RK; i++) p[i].add(shake, 0, shake * 0.6f);
        }

        float sink = 0;
        if (effect == Config.GIFT) {
            sink = (float) (Gift.DEPTH * ease((t - sinkStart()) / Gift.SINK));
            for (Vector3f point : p) point.y -= sink;
        }

        BlockPos lightPos = BlockPos.ofFloored(ragdoll.p[Ragdoll.FRONT][0], ragdoll.p[Ragdoll.FRONT][1] + 0.3,
                ragdoll.p[Ragdoll.FRONT][2]);
        int light = WorldRenderer.getLightmapCoordinates(client.world, lightPos);

        // туловище: оси строим по плечам и бёдрам
        Vector3f hips = mid(p[Ragdoll.LH], p[Ragdoll.RH]);
        Vector3f shoulders = mid(p[Ragdoll.LS], p[Ragdoll.RS]);
        Vector3f up = new Vector3f(shoulders).sub(hips).normalize();
        Vector3f side = new Vector3f(p[Ragdoll.LS]).sub(p[Ragdoll.RS]);
        Matrix4f torso = basis(hips, side, up).translate(0, -12, 0);

        Mesh mesh = new Mesh(context.consumers().getBuffer(RenderLayers.entityTranslucent(skin)), entry, light, alpha);

        Matrix4f chest = new Matrix4f(torso).translate(0, 12, 0).scale(squeeze, 1, squeeze).translate(0, -12, 0);
        mesh.skinBox(chest, -4, 12, -2, 8, 12, 4, 16, 16, 0);
        mesh.skinBox(chest, -4, 12, -2, 8, 12, 4, 16, 32, 0.25f);

        Vector3f neck = new Vector3f(up).mul(2 * PX).add(shoulders);
        Matrix4f head = basis(neck, side, new Vector3f(p[Ragdoll.HEAD]).sub(neck));
        if (effect == Config.GIFT) head.rotateY(Gift.headTurn(t)); // оглядывается
        mesh.skinBox(head, -4, 0, -4, 8, 8, 8, 0, 0, 0);
        mesh.skinBox(head, -4, 0, -4, 8, 8, 8, 32, 0, 0.5f);

        // руки: от плеча до локтя и от локтя до кисти
        int arm = slim ? 3 : 4;
        Vector3f shift = new Vector3f(side).normalize().mul(PX);
        arm(mesh, new Vector3f(p[Ragdoll.RS]).sub(shift), p[Ragdoll.RE], p[Ragdoll.RW], side, arm, 40, 16, 40, 32);
        arm(mesh, new Vector3f(p[Ragdoll.LS]).add(shift), p[Ragdoll.LE], p[Ragdoll.LW], side, arm, 32, 48, 48, 48);
        leg(mesh, p[Ragdoll.RH], p[Ragdoll.RK], p[Ragdoll.RF], side, 0, 16, 0, 32);
        leg(mesh, p[Ragdoll.LH], p[Ragdoll.LK], p[Ragdoll.LF], side, 16, 48, 0, 48);

        if (effect == Config.GIFT) {
            Matrix4f floor = new Matrix4f()
                    .translate((float) (start.x - camera.x), (float) (start.y - camera.y), (float) (start.z - camera.z))
                    .rotateY((float) Math.toRadians(-startYaw))
                    .scale(PX);
            Gift.render(context, entry, light, alpha, t, floor, sinkStart());
        }

        if (effect == Config.CHAINS) {
            Matrix4f ground = new Matrix4f()
                    .translate((float) (start.x - camera.x), (float) (start.y - camera.y), (float) (start.z - camera.z))
                    .rotateY((float) Math.toRadians(-startYaw));
            Matrix4f thighs = basis(mid(mid(p[Ragdoll.LK], p[Ragdoll.RK]), hips), side,
                    new Vector3f(hips).sub(mid(p[Ragdoll.LK], p[Ragdoll.RK])));
            Chains.render(context, entry, light, alpha, t, torso, thighs, ground, squeeze);
        }
    }

    private static void arm(Mesh mesh, Vector3f shoulder, Vector3f elbow, Vector3f hand, Vector3f side,
                            int w, int u, int v, int overU, int overV) {
        Matrix4f upper = basis(shoulder, side, new Vector3f(shoulder).sub(elbow));
        mesh.limb(upper, -w / 2f, 2, -2, w, u, v, 0, 0);
        mesh.limb(upper, -w / 2f, 2, -2, w, overU, overV, 0.25f, 0);
        Matrix4f lower = basis(elbow, side, new Vector3f(elbow).sub(hand));
        mesh.limb(lower, -w / 2f, 0, -2, w, u, v, -0.02f, 6);
        mesh.limb(lower, -w / 2f, 0, -2, w, overU, overV, 0.23f, 6);
    }

    private static void leg(Mesh mesh, Vector3f hip, Vector3f knee, Vector3f foot, Vector3f side,
                            int u, int v, int overU, int overV) {
        Matrix4f upper = basis(hip, side, new Vector3f(hip).sub(knee));
        mesh.limb(upper, -2, 0, -2, 4, u, v, 0, 0);
        mesh.limb(upper, -2, 0, -2, 4, overU, overV, 0.25f, 0);
        Matrix4f lower = basis(knee, side, new Vector3f(knee).sub(foot));
        mesh.limb(lower, -2, 0, -2, 4, u, v, -0.02f, 6);
        mesh.limb(lower, -2, 0, -2, 4, overU, overV, 0.23f, 6);
    }

    /** Матрица в пикселях модели: начало в точке, Y вдоль кости, X ближе всего к "влево". */
    private static Matrix4f basis(Vector3f origin, Vector3f side, Vector3f upHint) {
        Vector3f y = new Vector3f(upHint).normalize();
        Vector3f x = new Vector3f(side).sub(new Vector3f(y).mul(side.dot(y)));
        if (x.lengthSquared() < 1.0e-6f) x.set(1, 0, 0).sub(new Vector3f(y).mul(y.x));
        x.normalize();
        Vector3f z = new Vector3f(x).cross(y);
        return new Matrix4f(
                x.x, x.y, x.z, 0,
                y.x, y.y, y.z, 0,
                z.x, z.y, z.z, 0,
                origin.x, origin.y, origin.z, 1).scale(PX);
    }

    private static Vector3f mid(Vector3f a, Vector3f b) {
        return new Vector3f(a).add(b).mul(0.5f);
    }

    static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    static double ease(double v) {
        double x = clamp(v);
        return x * x * (3 - 2 * x);
    }
}
