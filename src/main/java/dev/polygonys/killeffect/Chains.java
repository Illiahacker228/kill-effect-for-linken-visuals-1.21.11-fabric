package dev.polygonys.killeffect;

import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.render.RenderLayers;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** Металлические цепи: обматывают тело, сжимают и тянут к полу. */
public class Chains {
    private static final Identifier WHITE = Identifier.of("killeffect", "textures/white.png");
    public static final double DROP = 3.7; // секунда, когда цепи отпускают
    private static final float LINK = 0.13f; // длина звена в блоках

    public static void render(WorldRenderContext context, MatrixStack.Entry entry, int light, int alpha, double t,
                              Matrix4f body, Matrix4f thighs, Matrix4f ground, float squeeze) {
        Mesh mesh = new Mesh(context.consumers().getBuffer(RenderLayers.entityTranslucent(WHITE)), entry, light, alpha);
        double wrap = Corpse.ease(t / 0.55);

        // кольца на ногах, поясе и груди: сначала широкие, потом стягиваются
        float[] heights = {0, 14, 20}; // бёдра, пояс, грудь
        for (int ring = 0; ring < heights.length; ring++) {
            double open = 1.0 - Corpse.ease((t - ring * 0.08) / 0.55);
            float rx = (float) (9.0 + 14 * open) * squeeze;
            float rz = (float) (3.2 + 18 * open) * squeeze;
            List<Vector3f> loop = new ArrayList<>();
            int segments = 48;
            for (int i = 0; i <= (int) (segments * wrap); i++) {
                double a = Math.PI * 2 * i / segments + ring;
                double cos = Math.cos(a), sin = Math.sin(a);
                // скруглённый прямоугольник, чтобы углы тела не торчали
                float x = (float) (rx * Math.signum(cos) * Math.pow(Math.abs(cos), 0.35));
                float z = (float) (rz * Math.signum(sin) * Math.pow(Math.abs(sin), 0.35));
                float y = heights[ring] + (float) (1.2 * Math.sin(a + ring));
                loop.add((ring == 0 ? thighs : body).transformPosition(new Vector3f(x, y, z)));
            }
            chain(mesh, loop);
        }

        // четыре цепи из пола и четыре сверху, которые поднимают
        for (int i = 0; i < 8; i++) {
            boolean top = i >= 4;
            double a = Math.PI / 4 + Math.PI / 2 * i + (top ? 0.25 : 0);
            float radius = top ? 1.7f : 1.4f;
            Vector3f anchor = ground.transformPosition(new Vector3f((float) Math.cos(a) * radius, top ? 3.4f : 0.02f,
                    (float) Math.sin(a) * radius));
            Vector3f hold = body.transformPosition(new Vector3f((float) Math.signum(Math.cos(a)) * 8.5f * squeeze,
                    top ? 22 : 14, (float) Math.signum(Math.sin(a)) * 3f * squeeze));
            double grow = top ? Corpse.ease((t - DROP + 1.85) / 0.4) : wrap;
            if (grow <= 0 || t > DROP + 0.7) continue;
            Vector3f tip = new Vector3f(anchor).lerp(hold, (float) grow);
            double falling = Math.max(0, t - DROP);
            if (falling > 0) {
                // отпустили: конец цепи отлетает к своему креплению
                tip.lerp(anchor, (float) Corpse.ease(falling / 0.7));
            }
            // свободная цепь провисает, натянутая прямая
            float sag = falling > 0 ? (float) Math.min(1.2, falling * 3)
                    : top ? 0f : 0.3f * (float) (1.0 - Corpse.ease((t - DROP + 1.5) / 0.4));
            float floor = ground.transformPosition(new Vector3f(0, 0.02f, 0)).y;
            List<Vector3f> strand = new ArrayList<>();
            for (int k = 0; k <= 10; k++) {
                float f = k / 10f;
                Vector3f point = new Vector3f(anchor).lerp(tip, f);
                point.y = Math.max(floor, point.y - sag * 4 * f * (1 - f));
                strand.add(point);
            }
            chain(mesh, strand);
        }
    }

    /** Звенья вдоль ломаной, соседние повёрнуты на 90 градусов. */
    private static void chain(Mesh mesh, List<Vector3f> points) {
        float step = LINK * 0.72f;
        float next = step / 2;
        int index = 0;
        for (int i = 0; i + 1 < points.size(); i++) {
            Vector3f from = points.get(i);
            Vector3f dir = new Vector3f(points.get(i + 1)).sub(from);
            float length = dir.length();
            if (length < 1.0e-4f) continue;
            dir.div(length);
            for (; next <= length; next += step) {
                link(mesh, new Vector3f(dir).mul(next).add(from), dir, index++ % 2 == 0);
            }
            next -= length;
        }
    }

    private static void link(Mesh mesh, Vector3f center, Vector3f dir, boolean flat) {
        Vector3f helper = Math.abs(dir.y) > 0.9f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0);
        Vector3f side = new Vector3f(dir).cross(helper).normalize();
        Vector3f other = new Vector3f(dir).cross(side).normalize();
        if (!flat) {
            Vector3f swap = side;
            side = other;
            other = swap;
        }
        float halfLength = LINK / 2, halfWidth = LINK * 0.3f, bar = LINK * 0.11f;
        int shade = flat ? 150 : 115;

        for (int s = -1; s <= 1; s += 2) {
            // длинные бока звена
            mesh.bar(new Vector3f(side).mul(s * halfWidth).add(center),
                    new Vector3f(dir).mul(halfLength), new Vector3f(side).mul(bar), new Vector3f(other).mul(bar), shade);
            // перемычки
            mesh.bar(new Vector3f(dir).mul(s * (halfLength - bar)).add(center),
                    new Vector3f(dir).mul(bar), new Vector3f(side).mul(halfWidth), new Vector3f(other).mul(bar), shade + 30);
        }
    }
}
