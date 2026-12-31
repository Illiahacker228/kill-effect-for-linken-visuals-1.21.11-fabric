package dev.polygonys.killeffect;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Следы: пролом в стене с осколками и борозда из земли. Блоки мира не меняются. */
public class Marks {
    private static final Identifier CRACK = Identifier.of("killeffect", "textures/crack.png");
    private static final Identifier WHITE = Identifier.of("killeffect", "textures/white.png");
    private static final Identifier DIRT = Identifier.ofVanilla("textures/block/coarse_dirt.png");

    private final boolean craterOn;
    private final boolean furrowOn;
    private final Random random = new Random();
    private final List<double[]> path = new ArrayList<>();  // x, y пола, z
    private final List<double[]> clods = new ArrayList<>(); // x, y, z, размер, поворот
    private final List<double[]> debris = new ArrayList<>(); // x, y, z, vx, vy, vz, размер, пол
    private final List<double[]> rim = new ArrayList<>();   // x, y, z, размер, поворот

    private double[] crater; // x, y, z, nx, nz
    private int stone = 0x808080;
    private long lastDebris;

    public Marks(boolean crater, boolean furrow) {
        this.craterOn = crater;
        this.furrowOn = furrow;
    }

    public boolean any() {
        return crater != null || path.size() > 1;
    }

    /** Вызывается после каждого шага физики. */
    public void track(ClientWorld world, Ragdoll body) {
        if (craterOn && crater == null && body.impact != null && body.impact[5] > 3.0) {
            makeCrater(world, body.impact);
        }
        // борозда только если тело не встретило стену
        if (!furrowOn || body.impact != null) return;
        boolean down = body.touchingFloor(Ragdoll.LH) || body.touchingFloor(Ragdoll.RH)
                || body.touchingFloor(Ragdoll.LS) || body.touchingFloor(Ragdoll.RS);
        if (!down || body.speed(Ragdoll.LS) < 0.5) return;
        double x = (body.p[Ragdoll.LS][0] + body.p[Ragdoll.RS][0]) / 2;
        double z = (body.p[Ragdoll.LS][2] + body.p[Ragdoll.RS][2]) / 2;
        double lowest = Math.min(body.p[Ragdoll.LH][1], body.p[Ragdoll.RH][1]);
        double floor = lowest - 2.2 * Ragdoll.PX; // радиус бедра
        if (path.isEmpty()) {
            double hx = (body.p[Ragdoll.LH][0] + body.p[Ragdoll.RH][0]) / 2;
            double hz = (body.p[Ragdoll.LH][2] + body.p[Ragdoll.RH][2]) / 2;
            path.add(new double[]{hx, floor, hz});
        }
        double[] last = path.get(path.size() - 1);
        double dx = x - last[0], dz = z - last[2];
        double step = Math.sqrt(dx * dx + dz * dz);
        if (step < 0.15) return;
        path.add(new double[]{x, last[1], z});
        for (int i = 0; i < 4; i++) {
            double s = (random.nextBoolean() ? 1 : -1) * (0.3 + random.nextDouble() * 0.25);
            clods.add(new double[]{x - dz / step * s, last[1] + 0.04, z + dx / step * s,
                    0.025 + random.nextDouble() * 0.045, random.nextDouble() * 6.28});
        }
    }

    private void makeCrater(ClientWorld world, double[] hit) {
        crater = new double[]{hit[0], hit[1], hit[2], hit[3], hit[4]};
        BlockPos pos = BlockPos.ofFloored(hit[0] - hit[3] * 0.1, hit[1], hit[2] - hit[4] * 0.1);
        int color = world.getBlockState(pos).getMapColor(world, pos).color;
        if (color != 0) stone = color;
        double tx = -hit[4], tz = hit[3]; // вдоль стены
        for (int i = 0; i < 22; i++) {
            double a = random.nextDouble() * Math.PI * 2;
            double r = 0.3 + random.nextDouble() * 0.2;
            rim.add(new double[]{hit[0] + tx * Math.cos(a) * r + hit[3] * 0.02, hit[1] + Math.sin(a) * r,
                    hit[2] + tz * Math.cos(a) * r + hit[4] * 0.02,
                    0.03 + random.nextDouble() * 0.05, random.nextDouble() * 6.28});
        }
        for (int i = 0; i < 36; i++) {
            double side = random.nextGaussian() * 1.3;
            double out = 0.8 + random.nextDouble() * 2.5;
            debris.add(new double[]{hit[0] + hit[3] * 0.1, hit[1] + random.nextGaussian() * 0.15,
                    hit[2] + hit[4] * 0.1, hit[3] * out + tx * side, random.nextDouble() * 3.5 - 0.5,
                    hit[4] * out + tz * side, 0.02 + random.nextDouble() * 0.05, floorBelow(world, hit)});
        }
        lastDebris = System.nanoTime();
    }

    private static double floorBelow(ClientWorld world, double[] hit) {
        double x = hit[0] + hit[3] * 0.4, z = hit[2] + hit[4] * 0.4;
        for (int y = (int) Math.floor(hit[1]); y > hit[1] - 8; y--) {
            BlockPos pos = BlockPos.ofFloored(x, y, z);
            var shape = world.getBlockState(pos).getCollisionShape(world, pos);
            if (!shape.isEmpty()) return pos.getY() + shape.getBoundingBox().maxY;
        }
        return hit[1] - 8;
    }

    private void moveDebris() {
        long now = System.nanoTime();
        double dt = Math.min(0.05, (now - lastDebris) / 1e9);
        lastDebris = now;
        for (double[] d : debris) {
            d[4] -= 18 * dt;
            for (int k = 0; k < 3; k++) d[k] += d[k + 3] * dt;
            if (d[1] < d[7] + d[6]) {
                d[1] = d[7] + d[6];
                d[3] *= 0.5;
                d[4] = d[4] < -1.5 ? -d[4] * 0.3 : 0;
                d[5] *= 0.5;
            }
        }
    }

    public void render(WorldRenderContext context, MatrixStack.Entry entry, Vec3d camera, float fade) {
        if (!any() || fade <= 0) return;
        ClientWorld world = net.minecraft.client.MinecraftClient.getInstance().world;
        int alpha = (int) (255 * fade);
        if (crater != null) renderCrater(context, entry, camera, world, alpha);
        if (path.size() > 1) renderFurrow(context, entry, camera, world, alpha);
    }

    private static Vector3f rel(Vec3d camera, double x, double y, double z) {
        return new Vector3f((float) (x - camera.x), (float) (y - camera.y), (float) (z - camera.z));
    }

    private void renderCrater(WorldRenderContext context, MatrixStack.Entry entry, Vec3d camera,
                              ClientWorld world, int alpha) {
        moveDebris();
        double nx = crater[3], nz = crater[4], tx = -nz, tz = nx;
        int light = WorldRenderer.getLightmapCoordinates(world,
                BlockPos.ofFloored(crater[0] + nx * 0.3, crater[1], crater[2] + nz * 0.3));

        Mesh decal = new Mesh(context.consumers().getBuffer(RenderLayers.entityTranslucent(CRACK)), entry, light, alpha);
        double h = 0.85, off = 0.006;
        double cx = crater[0] + nx * off, cy = crater[1], cz = crater[2] + nz * off;
        Vector3f[] quad = {
                rel(camera, cx - tx * h, cy + h, cz - tz * h), rel(camera, cx + tx * h, cy + h, cz + tz * h),
                rel(camera, cx + tx * h, cy - h, cz + tz * h), rel(camera, cx - tx * h, cy - h, cz - tz * h)};
        decal.quad(quad, new Vector3f((float) nx, 0, (float) nz), new float[]{0, 0, 1, 0, 1, 1, 0, 1},
                new int[]{0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF});

        Mesh chunks = new Mesh(context.consumers().getBuffer(RenderLayers.entityTranslucent(WHITE)), entry, light, alpha);
        for (double[] c : rim) {
            chunks.cube(rel(camera, c[0], c[1], c[2]), (float) c[3], (float) c[4], shade(stone, c[4] > 3 ? 0.95 : 0.7));
        }
        for (double[] d : debris) {
            chunks.cube(rel(camera, d[0], d[1], d[2]), (float) d[6], (float) (d[6] * 90), shade(stone, 0.85));
        }
    }

    private void renderFurrow(WorldRenderContext context, MatrixStack.Entry entry, Vec3d camera,
                              ClientWorld world, int alpha) {
        // поперечное сечение: вал, склон, тёмное дно, склон, вал
        double[] offset = {-0.48, -0.33, -0.18, 0, 0.18, 0.33, 0.48};
        double[] height = {0.004, 0.11, 0.015, 0.008, 0.015, 0.11, 0.004};
        double[] tone = {0.95, 1.0, 0.45, 0.28, 0.45, 1.0, 0.95};

        double[] mid = path.get(path.size() / 2);
        int light = WorldRenderer.getLightmapCoordinates(world, BlockPos.ofFloored(mid[0], mid[1] + 0.3, mid[2]));
        Mesh mesh = new Mesh(context.consumers().getBuffer(RenderLayers.entityTranslucent(DIRT)), entry, light, alpha);

        Vector3f up = new Vector3f(0, 1, 0);
        for (int i = 0; i + 1 < path.size(); i++) {
            double[] a = path.get(i), b = path.get(i + 1);
            float v0 = (i % 4) / 4f, v1 = v0 + 0.25f;
            double[] sa = sideAt(i), sb = sideAt(i + 1);
            for (int k = 0; k + 1 < offset.length; k++) {
                Vector3f[] quad = {
                        point(camera, a, sa, offset[k], height[k]), point(camera, a, sa, offset[k + 1], height[k + 1]),
                        point(camera, b, sb, offset[k + 1], height[k + 1]), point(camera, b, sb, offset[k], height[k])};
                float u0 = (float) (offset[k] + 0.5), u1 = (float) (offset[k + 1] + 0.5);
                int c0 = shade(0xFFFFFF, tone[k]), c1 = shade(0xFFFFFF, tone[k + 1]);
                mesh.quad(quad, up, new float[]{u0, v0, u1, v0, u1, v1, u0, v1}, new int[]{c0, c1, c1, c0});
            }
        }
        Mesh lumps = new Mesh(context.consumers().getBuffer(RenderLayers.entityTranslucent(WHITE)), entry, light, alpha);
        for (double[] c : clods) {
            lumps.cube(rel(camera, c[0], c[1], c[2]), (float) c[3], (float) c[4], c[4] > 3 ? 0x79553A : 0x5A3F2B);
        }
    }

    /** Направление поперёк борозды и ширина (на концах уже). */
    private double[] sideAt(int i) {
        double[] a = path.get(Math.max(0, i - 1)), b = path.get(Math.min(path.size() - 1, i + 1));
        double dx = b[0] - a[0], dz = b[2] - a[2];
        double length = Math.max(1.0e-6, Math.sqrt(dx * dx + dz * dz));
        double width = i == 0 || i == path.size() - 1 ? 0.45 : 1.0;
        return new double[]{-dz / length * width, dx / length * width};
    }

    private static Vector3f point(Vec3d camera, double[] p, double[] side, double offset, double height) {
        return rel(camera, p[0] + side[0] * offset, p[1] + height, p[2] + side[1] * offset);
    }

    private static int shade(int color, double k) {
        int r = Math.min(255, (int) (((color >> 16) & 255) * k));
        int g = Math.min(255, (int) (((color >> 8) & 255) * k));
        int b = Math.min(255, (int) ((color & 255) * k));
        return r << 16 | g << 8 | b;
    }
}
