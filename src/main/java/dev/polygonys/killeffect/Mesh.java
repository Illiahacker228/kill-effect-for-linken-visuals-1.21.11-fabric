package dev.polygonys.killeffect;

import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Рисование коробок: со скином игрока или одним цветом. */
public class Mesh {
    private final VertexConsumer buffer;
    private final MatrixStack.Entry entry;
    private final int light;
    private final int alpha;

    public Mesh(VertexConsumer buffer, MatrixStack.Entry entry, int light, int alpha) {
        this.buffer = buffer;
        this.entry = entry;
        this.light = light;
        this.alpha = alpha;
    }

    /** Коробка с развёрткой скина 64x64, как у модели игрока. Лицо смотрит в +z. */
    public void skinBox(Matrix4f m, float x, float y, float z, int w, int h, int d, int u, int v, float inflate) {
        float x0 = x - inflate, y0 = y - inflate, z0 = z - inflate;
        float x1 = x + w + inflate, y1 = y + h + inflate, z1 = z + d + inflate;
        // углы: левый верхний, правый верхний, правый нижний, левый нижний (если смотреть снаружи)
        face(m, 0, 0, 1, new float[]{x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1}, u + d, v + d, w, h);
        face(m, 0, 0, -1, new float[]{x1, y1, z0, x0, y1, z0, x0, y0, z0, x1, y0, z0}, u + d + w + d, v + d, w, h);
        face(m, -1, 0, 0, new float[]{x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0}, u, v + d, d, h);
        face(m, 1, 0, 0, new float[]{x1, y1, z1, x1, y1, z0, x1, y0, z0, x1, y0, z1}, u + d + w, v + d, d, h);
        face(m, 0, 1, 0, new float[]{x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1}, u + d, v, w, d);
        face(m, 0, -1, 0, new float[]{x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1}, u + d + w, v, w, d);
    }

    private void face(Matrix4f m, float nx, float ny, float nz, float[] p, int u, int v, int w, int h) {
        float[] us = {u, u + w, u + w, u};
        float[] vs = {v, v, v + h, v + h};
        Vector3f normal = m.transformDirection(new Vector3f(nx, ny, nz)).normalize();
        for (int i = 0; i < 4; i++) {
            Vector3f pos = m.transformPosition(new Vector3f(p[i * 3], p[i * 3 + 1], p[i * 3 + 2]));
            vertex(pos, normal, us[i] / 64f, vs[i] / 64f, 255, 255, 255);
        }
    }

    /** Половина руки или ноги: боковые грани берут строки скина [from, from + 6). */
    public void limb(Matrix4f m, float x, float top, float z, int w, int u, int v, float inflate, int from) {
        int h = 6, d = 4;
        float x0 = x - inflate, y1 = top + inflate, z0 = z - inflate;
        float x1 = x + w + inflate, y0 = top - h - inflate, z1 = z + d + inflate;
        face(m, 0, 0, 1, new float[]{x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1}, u + d, v + d + from, w, h);
        face(m, 0, 0, -1, new float[]{x1, y1, z0, x0, y1, z0, x0, y0, z0, x1, y0, z0}, u + d + w + d, v + d + from, w, h);
        face(m, -1, 0, 0, new float[]{x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0}, u, v + d + from, d, h);
        face(m, 1, 0, 0, new float[]{x1, y1, z1, x1, y1, z0, x1, y0, z0, x1, y0, z1}, u + d + w, v + d + from, d, h);
        face(m, 0, 1, 0, new float[]{x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1}, u + d, v, w, d);
        face(m, 0, -1, 0, new float[]{x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1}, u + d + w, v, w, d);
    }

    /** Произвольный четырёхугольник одного цвета или с текстурой. Точки уже относительно камеры. */
    public void quad(Vector3f[] p, Vector3f normal, float[] uv, int[] rgb) {
        for (int i = 0; i < 4; i++) {
            int c = rgb[i];
            vertex(p[i], normal, uv[i * 2], uv[i * 2 + 1], (c >> 16) & 255, (c >> 8) & 255, c & 255);
        }
    }

    /** Коробка одного цвета (осколки, комья земли). */
    public void cube(Vector3f c, float half, float turn, int rgb) {
        Vector3f a = new Vector3f((float) Math.cos(turn), 0.3f, (float) Math.sin(turn)).normalize();
        Vector3f b = new Vector3f(a).cross(0, 1, 0).normalize();
        Vector3f d = new Vector3f(a).cross(b).normalize();
        tinted(c, a.mul(half), b.mul(half * 0.8f), d.mul(half * 0.9f), (rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255);
    }

    /** Брусок по центру и трём полуосям (для звеньев цепи). */
    public void bar(Vector3f c, Vector3f a, Vector3f b, Vector3f d, int shade) {
        tinted(c, a, b, d, shade, shade, Math.min(255, shade + 10));
    }

    private void tinted(Vector3f c, Vector3f a, Vector3f b, Vector3f d, int r, int g, int bl) {
        Vector3f[][] axes = {{a, b, d}, {b, d, a}, {d, a, b}};
        for (Vector3f[] axis : axes) {
            for (int sign = -1; sign <= 1; sign += 2) {
                Vector3f normal = new Vector3f(axis[0]).mul(sign).normalize();
                Vector3f center = new Vector3f(axis[0]).mul(sign).add(c);
                int[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
                for (int[] k : corners) {
                    Vector3f pos = new Vector3f(axis[1]).mul(k[0]).add(center).add(new Vector3f(axis[2]).mul(k[1]));
                    vertex(pos, normal, 0.5f, 0.5f, r, g, bl);
                }
            }
        }
    }

    private void vertex(Vector3f pos, Vector3f normal, float u, float v, int r, int g, int b) {
        buffer.vertex(entry, pos.x, pos.y, pos.z)
                .color(r, g, b, alpha)
                .texture(u, v)
                .overlay(OverlayTexture.DEFAULT_UV)
                .light(light)
                .normal(entry, normal.x, normal.y, normal.z);
    }
}
