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
import net.minecraft.util.Identifier;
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
    private static final double RELEASE = 1.1; // когда цепи начинают тянуть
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

    private long lastFrame = System.nanoTime();
    private double pending;
    private boolean started;

    private Corpse(MinecraftClient client, Entity original, AbstractClientPlayerEntity look, Vec3d start,
                   float yaw, Vec3d hitDirection) {
        Config cfg = KillEffectClient.config;
        this.original = original;
        this.skin = look.getSkin().body().texturePath();
        this.slim = look.getSkin().model() == PlayerSkinType.SLIM;
        this.effect = cfg.effect;
        this.lieTime = cfg.lieTime;
        this.marksTime = cfg.marksTime;
        this.start = start;

        Vec3d dir = hitDirection.lengthSquared() < 0.001 ? new Vec3d(0, 0, 1) : hitDirection.normalize();
        // при отбросе жертва стоит лицом к тому, кто ударил
        this.startYaw = effect == Config.FLING ? (float) Math.toDegrees(Math.atan2(dir.x, -dir.z)) : yaw;
        this.ragdoll = new Ragdoll(adapter(client.world), start.x, start.y, start.z, startYaw);
        this.marks = new Marks(cfg.crater, cfg.furrow);
        if (effect == Config.FLING) {
            ragdoll.launch(dir.x, dir.z, FLING_SPEED * cfg.power / 100.0);
            started = true;
        }
    }

    public static Corpse of(MinecraftClient client, AbstractClientPlayerEntity victim, Vec3d hitDirection) {
        return new Corpse(client, victim, victim, victim.getLerpedPos(1f), victim.bodyYaw, hitDirection);
    }

    public static Corpse preview(MinecraftClient client) {
        Vec3d look = client.player.getRotationVec(1f);
        Vec3d flat = new Vec3d(look.x, 0, look.z);
        flat = flat.lengthSquared() < 0.001 ? new Vec3d(0, 0, 1) : flat.normalize();
        Vec3d pos = client.player.getLerpedPos(1f).add(flat.multiply(2.5));
        float yaw = (float) Math.toDegrees(Math.atan2(flat.x, -flat.z)); // лицом к тебе
        return new Corpse(client, null, client.player, pos, yaw, flat);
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
        return (effect == Config.CHAINS ? RELEASE + 1.0 : 1.4) + lieTime;
    }

    public boolean finished() {
        return age() > Math.max(bodyTime(), marks.any() ? marksTime : 0);
    }

    public boolean hides(Entity entity) {
        return original != null && entity == original && age() <= bodyTime() && ((LivingEntity) entity).isDead();
    }

    private void simulate(MinecraftClient client, double t) {
        long now = System.nanoTime();
        double dt = Math.min(0.1, (now - lastFrame) / 1e9);
        lastFrame = now;
        if (effect == Config.CHAINS && !started && t >= RELEASE) {
            ragdoll.bindArms();
            ragdoll.yank();
            started = true;
            pending = 0;
        }
        if (!started || client.isPaused() || t > bodyTime()) return;
        pending += dt;
        while (pending >= Ragdoll.STEP) {
            pending -= Ragdoll.STEP;
            if (effect == Config.CHAINS) ragdoll.pull(14);
            ragdoll.step();
            if (effect == Config.FLING) marks.track(client.world, ragdoll);
        }
    }

    public void render(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.world == null || finished()) return;
        double t = age();
        simulate(client, t);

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
        float squeeze = effect == Config.CHAINS ? 1f - 0.12f * (float) ease((t - 0.6) / 0.35) : 1f;
        // дрожь, пока пытается вырваться
        if (effect == Config.CHAINS && !started && t > 0.55) {
            float shake = (float) (Math.sin(t * 55) * 0.018);
            for (int i = 0; i < Ragdoll.RF; i++) p[i].add(shake, 0, shake * 0.6f);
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
        mesh.skinBox(head, -4, 0, -4, 8, 8, 8, 0, 0, 0);
        mesh.skinBox(head, -4, 0, -4, 8, 8, 8, 32, 0, 0.5f);

        // руки: от плеча до локтя и от локтя до кисти
        int arm = slim ? 3 : 4;
        Vector3f shift = new Vector3f(side).normalize().mul(PX);
        arm(mesh, new Vector3f(p[Ragdoll.RS]).sub(shift), p[Ragdoll.RE], p[Ragdoll.RW], side, arm, 40, 16, 40, 32);
        arm(mesh, new Vector3f(p[Ragdoll.LS]).add(shift), p[Ragdoll.LE], p[Ragdoll.LW], side, arm, 32, 48, 48, 48);
        leg(mesh, p[Ragdoll.RH], p[Ragdoll.RK], p[Ragdoll.RF], side, 0, 16, 0, 32);
        leg(mesh, p[Ragdoll.LH], p[Ragdoll.LK], p[Ragdoll.LF], side, 16, 48, 0, 48);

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
