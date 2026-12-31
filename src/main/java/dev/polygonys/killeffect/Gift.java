package dev.polygonys.killeffect;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Подарочная коробка: стенки, крышка, бантик и уход под землю. Размеры в пикселях модели. */
public class Gift {
    public static final double LID_DOWN = 3.2;  // крышка легла
    public static final double CLOSED = 3.8;    // бантик завязан
    public static final double SINK = 1.5;      // сколько уходит под землю
    public static final double DEPTH = 2.0;     // на сколько блоков

    private static final Identifier SIDE = Identifier.of("killeffect", "textures/gift_side.png");
    private static final Identifier TOP = Identifier.of("killeffect", "textures/gift_top.png");
    private static final Identifier WHITE = Identifier.of("killeffect", "textures/white.png");

    private static final float HALF = 12;   // половина ширины коробки
    private static final float HEIGHT = 15; // стенки ниже головы
    private static final float CAP = 5;     // высота крышки
    private static final int GOLD = 0xFFC832;

    /** Поворот головы, пока жертва оглядывается (радианы). */
    public static float headTurn(double t) {
        double[][] keys = {{0, 0}, {0.35, 1.1}, {0.60, 1.1}, {1.00, -1.1}, {1.30, -1.1}, {1.60, 0.5}, {1.95, 0}};
        for (int i = 1; i < keys.length; i++) {
            if (t < keys[i][0]) {
                double k = Corpse.ease((t - keys[i - 1][0]) / (keys[i][0] - keys[i - 1][0]));
                return (float) (keys[i - 1][1] + (keys[i][1] - keys[i - 1][1]) * k);
            }
        }
        return 0;
    }

    public static void render(WorldRenderContext context, MatrixStack.Entry entry, int light, int alpha, double t,
                              Matrix4f floor, double sinkStart) {
        float sink = (float) (DEPTH * Corpse.ease((t - sinkStart) / SINK) / Ragdoll.PX);
        Matrix4f box = new Matrix4f(floor).translate(0, -sink, 0);

        // четыре стенки выезжают из пола и смыкаются, с лёгким перелётом
        double grow = Corpse.clamp((t - 1.3) / 0.55);
        if (grow > 0) {
            float rise = (float) (grow + Math.sin(grow * Math.PI) * 0.18);
            float away = (float) (10 * (1 - Corpse.ease((t - 1.45) / 0.45)));
            Mesh sides = mesh(context, SIDE, entry, light, alpha);
            for (int i = 0; i < 4; i++) {
                Matrix4f wall = new Matrix4f(box).rotateY((float) (Math.PI / 2 * i)).translate(0, 0, HALF + away);
                panel(sides, wall, new float[]{-HALF, HEIGHT * rise, 0, HALF, HEIGHT * rise, 0, HALF, 0, 0, -HALF, 0, 0},
                        0, 0, 1);
            }
        }

        // крышка падает сверху и чуть подпрыгивает
        if (t > 2.6) {
            double fall = Corpse.clamp((t - 2.6) / (LID_DOWN - 2.6));
            double bounce = t > LID_DOWN && t < LID_DOWN + 0.25 ? 3 * Math.sin((t - LID_DOWN) / 0.25 * Math.PI) : 0;
            float y = (float) (HEIGHT + 42 * (1 - fall * fall) + bounce);
            Matrix4f lid = new Matrix4f(box).translate(0, y, 0)
                    .rotateZ((float) (0.25 * (1 - fall))); // чуть наискосок в полёте
            float h = HALF + 1;
            Mesh top = mesh(context, TOP, entry, light, alpha);
            panel(top, lid, new float[]{-h, CAP, -h, h, CAP, -h, h, CAP, h, -h, CAP, h}, 0, 1, 0);
            Mesh rim = mesh(context, SIDE, entry, light, alpha);
            for (int i = 0; i < 4; i++) {
                Matrix4f side = new Matrix4f(lid).rotateY((float) (Math.PI / 2 * i)).translate(0, 0, h);
                panel(rim, side, new float[]{-h, CAP, 0, h, CAP, 0, h, 0, 0, -h, 0, 0}, 0, 0, 1);
            }
        }

        // бантик выскакивает
        double pop = Corpse.clamp((t - LID_DOWN - 0.2) / 0.35);
        if (pop > 0) {
            float scale = (float) (pop + Math.sin(pop * Math.PI) * 0.35);
            Matrix4f bow = new Matrix4f(box).translate(0, HEIGHT + CAP, 0).rotateY(0.6f).scale(scale);
            Mesh gold = mesh(context, WHITE, entry, light, alpha);
            for (int side = -1; side <= 1; side += 2) {
                loop(gold, bow, side);
                // хвостики лежат на крышке
                flat(gold, bow, new float[]{0, 0.4f, -1.5f, 0, 0.4f, 1.5f,
                        side * 7, 0.3f, side * 3 + 6, side * 9, 0.3f, side * 3 + 3}, 0xE0A820);
            }
            gold.cube(bow.transformPosition(new Vector3f(0, 2, 0)), 2.2f * scale * (float) Ragdoll.PX, 0.6f, GOLD);
        }

        // комья земли вокруг, пока уходит вниз
        if (t > sinkStart) {
            double k = Corpse.clamp((t - sinkStart) / 0.6);
            Mesh dirt = mesh(context, WHITE, entry, light, alpha);
            for (int i = 0; i < 28; i++) {
                double a = i * 2.39996;
                double r = HALF * (1.15 + (i % 4) * 0.12);
                float size = (float) ((0.7 + (i % 3) * 0.45) * k);
                // квадратом по краю коробки
                double max = Math.max(Math.abs(Math.cos(a)), Math.abs(Math.sin(a)));
                Vector3f at = floor.transformPosition(new Vector3f((float) (Math.cos(a) / max * r), size * 0.2f,
                        (float) (Math.sin(a) / max * r)));
                dirt.cube(at, size * (float) Ragdoll.PX, (float) a, i % 2 == 0 ? 0x79553A : 0x5A3F2B);
            }
        }
    }

    private static Mesh mesh(WorldRenderContext context, Identifier texture, MatrixStack.Entry entry,
                             int light, int alpha) {
        return new Mesh(context.consumers().getBuffer(RenderLayers.entityTranslucent(texture)), entry, light, alpha);
    }

    /** Плоскость с текстурой целиком. */
    private static void panel(Mesh mesh, Matrix4f m, float[] c, float nx, float ny, float nz) {
        Vector3f normal = m.transformDirection(new Vector3f(nx, ny, nz)).normalize();
        mesh.quad(corners(m, c), normal, new float[]{0, 0, 1, 0, 1, 1, 0, 1},
                new int[]{0xFFFFFF, 0xFFFFFF, 0xFFFFFF, 0xFFFFFF});
    }

    private static void flat(Mesh mesh, Matrix4f m, float[] c, int color) {
        mesh.quad(corners(m, c), new Vector3f(0, 1, 0), new float[]{0, 0, 1, 0, 1, 1, 0, 1},
                new int[]{color, color, color, color});
    }

    private static Vector3f[] corners(Matrix4f m, float[] c) {
        Vector3f[] out = new Vector3f[4];
        for (int i = 0; i < 4; i++) out[i] = m.transformPosition(new Vector3f(c[i * 3], c[i * 3 + 1], c[i * 3 + 2]));
        return out;
    }

    /** Петля банта: лента по каплевидной кривой. */
    private static void loop(Mesh mesh, Matrix4f m, int side) {
        int segments = 16;
        for (int i = 0; i < segments; i++) {
            double a = Math.PI * 2 * i / segments, b = Math.PI * 2 * (i + 1) / segments;
            float[] p = loopPoint(a, side), q = loopPoint(b, side);
            flat(mesh, m, new float[]{p[0], p[1], -p[2], p[0], p[1], p[2], q[0], q[1], q[2], q[0], q[1], -q[2]},
                    a < Math.PI ? GOLD : 0xD99A18);
        }
    }

    private static float[] loopPoint(double a, int side) {
        double out = (1 - Math.cos(a)) / 2; // 0 у узла, 1 на конце петли
        return new float[]{(float) (side * out * 9), (float) (1.5 + out * 4 + Math.sin(a) * 3 * Math.sqrt(out)),
                (float) (1.2 + out * 1.8)};
    }
}
