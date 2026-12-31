package dev.polygonys.killeffect;

import java.util.List;

/** Физика тела: точки-суставы, связи между ними, гравитация и столкновения с блоками. Без классов Minecraft. */
public class Ragdoll {
    /** Коробки коллизии блока {minX, minY, minZ, maxX, maxY, maxZ} в координатах мира. */
    public interface World {
        List<double[]> boxes(int x, int y, int z);
    }

    public static final int LS = 0, RS = 1, LH = 2, RH = 3, FRONT = 4, HEAD = 5,
            RE = 6, LE = 7, RW = 8, LW = 9, RK = 10, LK = 11, RF = 12, LF = 13, COUNT = 14;
    public static final double PX = 0.9375 / 16.0; // пиксель модели в блоках
    public static final double STEP = 1.0 / 120.0;

    // стойка в пикселях модели: x влево от игрока, y вверх, z вперёд
    private static final double[][] POSE = {
            {5, 22, 0}, {-5, 22, 0}, {2, 12, 0}, {-2, 12, 0}, {0, 18, 3}, {0, 28, 0},
            {-6, 18, 0}, {6, 18, 0}, {-6, 12, 0}, {6, 12, 0}, {-2, 6, 0.3}, {2, 6, 0.3}, {-2, 0, 0}, {2, 0, 0}};
    private static final double[] RADIUS = {2.2, 2.2, 2.2, 2.2, 0.8, 4, 1.8, 1.8, 1.8, 1.8, 2, 2, 2, 2};

    public final double[][] p = new double[COUNT][3];
    private final double[][] old = new double[COUNT][3];
    private final World world;
    private final java.util.ArrayList<double[]> links = new java.util.ArrayList<>(); // {a, b, длина, жёсткость}
    private final boolean[] onFloor = new boolean[COUNT];

    /** Первый сильный удар о стену: точка {x,y,z}, нормаль {x,z}, скорость. */
    public double[] impact;

    public Ragdoll(World world, double x, double y, double z, double yawDegrees) {
        this.world = world;
        double yaw = Math.toRadians(yawDegrees);
        double fx = -Math.sin(yaw), fz = Math.cos(yaw); // вперёд
        double lx = fz, lz = -fx;                       // влево от игрока
        for (int i = 0; i < COUNT; i++) {
            double[] m = POSE[i];
            p[i][0] = x + (lx * m[0] + fx * m[2]) * PX;
            p[i][1] = y + m[1] * PX + (i >= RF ? RADIUS[i] * PX : 0);
            p[i][2] = z + (lz * m[0] + fz * m[2]) * PX;
            old[i] = p[i].clone();
        }
        // туловище жёсткое
        int[] torso = {LS, RS, LH, RH, FRONT};
        for (int a = 0; a < torso.length; a++)
            for (int b = a + 1; b < torso.length; b++) link(torso[a], torso[b], 1.0);
        link(HEAD, LS, 0.9);
        link(HEAD, RS, 0.9);
        link(HEAD, FRONT, 0.12); // шея чуть болтается
        link(HEAD, LH, 0.25);
        link(HEAD, RH, 0.25);
        link(RS, RE, 1);
        link(RE, RW, 1);
        link(LS, LE, 1);
        link(LE, LW, 1);
        link(RH, RK, 1);
        link(RK, RF, 1);
        link(LH, LK, 1);
        link(LK, LF, 1);
    }

    private void link(int a, int b, double stiffness) {
        links.add(new double[]{a, b, distance(p[a], p[b]), stiffness});
    }

    private static double distance(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** Добавить скорость точке (блоков в секунду). */
    public void push(int i, double vx, double vy, double vz) {
        old[i][0] -= vx * STEP;
        old[i][1] -= vy * STEP;
        old[i][2] -= vz * STEP;
    }

    public boolean touchingFloor(int i) {
        return onFloor[i];
    }

    public double speed(int i) {
        return distance(p[i], old[i]) / STEP;
    }

    public void step() {
        for (int i = 0; i < COUNT; i++) {
            for (int k = 0; k < 3; k++) {
                double v = (p[i][k] - old[i][k]) * 0.998;
                old[i][k] = p[i][k];
                p[i][k] += v;
            }
            p[i][1] -= 20.0 * STEP * STEP;
            onFloor[i] = false;
        }
        for (int it = 0; it < 8; it++) {
            for (double[] l : links) solve((int) l[0], (int) l[1], l[2], l[3], false);
            // суставы не складываются внутрь себя
            solve(RH, RF, 7 * PX, 0.5, true);
            solve(LH, LF, 7 * PX, 0.5, true);
            solve(RS, RW, 6 * PX, 0.3, true);
            solve(LS, LW, 6 * PX, 0.3, true);
            solve(RK, LK, 3.5 * PX, 0.5, true);
            solve(RF, LF, 3.5 * PX, 0.5, true);
            solve(RW, RH, 4 * PX, 0.2, true);
            solve(LW, LH, 4 * PX, 0.2, true);
        }
        // колени гнутся только назад (колено впереди), локти наоборот
        hinge(RH, RK, RF, 1);
        hinge(LH, LK, LF, 1);
        hinge(RS, RE, RW, -1);
        hinge(LS, LE, LW, -1);
        boolean hitBefore = impact != null;
        for (int i = 0; i < COUNT; i++) collide(i);
        if (!hitBefore && impact != null) crash();
    }

    /** Удар о стену: тело гасит скорость, ноги отъезжают, и оно сползает на спину. */
    private void crash() {
        for (int i = 0; i < COUNT; i++)
            for (int k = 0; k < 3; k++) old[i][k] = p[i][k] - (p[i][k] - old[i][k]) * 0.2;
        if (impact[1] > p[RF][1] - 0.5 && Math.abs(impact[5]) > 3.5) {
            for (int i = RK; i <= LF; i++) push(i, impact[3] * 2.2, 0, impact[4] * 2.2);
        }
    }

    private void hinge(int top, int mid, int end, int side) {
        double fx = p[FRONT][0] - (p[LS][0] + p[RS][0] + p[LH][0] + p[RH][0]) / 4;
        double fy = p[FRONT][1] - (p[LS][1] + p[RS][1] + p[LH][1] + p[RH][1]) / 4;
        double fz = p[FRONT][2] - (p[LS][2] + p[RS][2] + p[LH][2] + p[RH][2]) / 4;
        double len = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (len < 1.0e-6) return;
        fx /= len;
        fy /= len;
        fz /= len;
        double bend = ((p[mid][0] - (p[top][0] + p[end][0]) / 2) * fx
                + (p[mid][1] - (p[top][1] + p[end][1]) / 2) * fy
                + (p[mid][2] - (p[top][2] + p[end][2]) / 2) * fz) * side;
        if (bend >= 0) return;
        double fix = -bend * 0.25 * side;
        p[mid][0] += fx * fix;
        p[mid][1] += fy * fix;
        p[mid][2] += fz * fix;
    }

    private void solve(int a, int b, double length, double stiffness, boolean onlyPush) {
        double dx = p[b][0] - p[a][0], dy = p[b][1] - p[a][1], dz = p[b][2] - p[a][2];
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d < 1.0e-6 || (onlyPush && d >= length)) return;
        double k = (d - length) / d * 0.5 * stiffness;
        p[a][0] += dx * k;
        p[a][1] += dy * k;
        p[a][2] += dz * k;
        p[b][0] -= dx * k;
        p[b][1] -= dy * k;
        p[b][2] -= dz * k;
    }

    private void collide(int i) {
        double r = RADIUS[i] * PX;
        double[] q = p[i];
        // границы считаем заранее: точка двигается во время перебора
        int x0 = floor(q[0] - r), x1 = floor(q[0] + r);
        int y0 = floor(q[1] - r) - 1, y1 = floor(q[1] + r); // -1: заборы выше блока
        int z0 = floor(q[2] - r), z1 = floor(q[2] + r);
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++)
                    for (double[] box : world.boxes(x, y, z)) collide(i, r, box);
    }

    private void collide(int i, double r, double[] box) {
        double[] q = p[i];
        for (int k = 0; k < 3; k++) if (q[k] <= box[k] - r || q[k] >= box[k + 3] + r) return;
        // выталкиваем в ту сторону, откуда точка пришла
        int axis = -1, sign = 0;
        // чуть ниже верха блока: это пол, а не боковая стенка (иначе цепляется за стыки блоков)
        if (box[4] + r - q[1] < 0.12) {
            axis = 1;
            sign = 1;
        }
        double best = Double.MAX_VALUE;
        for (int k = 0; k < 3 && sign == 0; k++) {
            double low = old[i][k] <= box[k] - r + 1.0e-4 ? q[k] - (box[k] - r) : Double.MAX_VALUE;
            double high = old[i][k] >= box[k + 3] + r - 1.0e-4 ? box[k + 3] + r - q[k] : Double.MAX_VALUE;
            if (low < best) {
                best = low;
                axis = k;
            }
            if (high < best) {
                best = high;
                axis = k;
            }
        }
        if (axis >= 0 && sign == 0) sign = old[i][axis] <= box[axis] - r + 1.0e-4 ? -1 : 1;
        if (axis < 0) { // уже внутри блока
            if (box[4] - q[1] < 0.4) {
                q[1] = box[4] + r; // неглубоко: наверх
                old[i][1] = q[1];
            } else {
                System.arraycopy(old[i], 0, q, 0, 3);
            }
            return;
        }
        double velocity = (q[axis] - old[i][axis]) / STEP;
        q[axis] = sign < 0 ? box[axis] - r : box[axis + 3] + r;
        if (axis == 1) {
            old[i][1] = q[1] + (velocity < -3 ? velocity * 0.18 * STEP : 0); // лёгкий отскок
            if (sign > 0) {
                onFloor[i] = true;
                friction(i, 0, 2);
            }
        } else {
            if (impact == null && Math.abs(velocity) > 2.5) {
                double nx = axis == 0 ? sign : 0, nz = axis == 2 ? sign : 0;
                impact = new double[]{q[0] - nx * r, q[1], q[2] - nz * r, nx, nz, Math.abs(velocity)};
            }
            old[i][axis] = q[axis] + velocity * 0.05 * STEP;
            friction(i, 1, axis == 0 ? 2 : 0);
        }
    }

    /** Трение о поверхность: постоянное торможение по двум осям вдоль неё. */
    private void friction(int i, int a, int b) {
        double va = p[i][a] - old[i][a], vb = p[i][b] - old[i][b];
        double speed = Math.sqrt(va * va + vb * vb);
        if (speed < 1.0e-9) return;
        double k = Math.max(0, speed - 7.0 * STEP * STEP) / speed;
        old[i][a] = p[i][a] - va * k;
        old[i][b] = p[i][b] - vb * k;
    }

    private static int floor(double v) {
        return (int) Math.floor(v);
    }

    /** Руки прижаты к телу (цепи). */
    public void bindArms() {
        link(RW, RH, 0.8);
        link(LW, LH, 0.8);
        link(RE, FRONT, 0.5);
        link(LE, FRONT, 0.5);
    }

    /** Цепи сдёргивают вперёд и вниз: ноги подкашиваются. */
    public void yank() {
        double fx = p[FRONT][0] - (p[LS][0] + p[RS][0] + p[LH][0] + p[RH][0]) / 4;
        double fz = p[FRONT][2] - (p[LS][2] + p[RS][2] + p[LH][2] + p[RH][2]) / 4;
        double len = Math.max(1.0e-6, Math.sqrt(fx * fx + fz * fz));
        fx /= len;
        fz /= len;
        push(RK, fx * 2.0, 0, fz * 2.0);
        push(LK, fx * 1.6, 0, fz * 1.6);
        push(LS, fx * 1.2, -1.5, fz * 1.2);
        push(RS, fx * 1.2, -1.5, fz * 1.2);
        push(HEAD, fx * 1.5, -1.0, fz * 1.5);
    }

    /** Натяжение цепей: постоянное ускорение вниз, вызывать перед каждым шагом. */
    public void pull(double strength) {
        for (int i : new int[]{LS, RS, LH, RH}) p[i][1] -= strength * STEP * STEP;
    }

    /** Бросок по направлению удара: верх летит быстрее низа, поэтому тело падает на спину. */
    public void launch(double dirX, double dirZ, double power) {
        double base = p[RF][1];
        for (int i = 0; i < COUNT; i++) {
            double h = Math.max(0, Math.min(1.2, (p[i][1] - base) / 1.6));
            double speed = power * (0.55 + 0.75 * h);
            push(i, dirX * speed, 5.2 - 0.9 * h, dirZ * speed);
        }
    }
}
