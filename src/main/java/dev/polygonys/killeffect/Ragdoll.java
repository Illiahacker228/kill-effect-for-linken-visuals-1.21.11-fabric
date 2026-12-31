package dev.polygonys.killeffect;

import java.util.List;

/**
 * Постановочная анимация тела: позы по ключевым кадрам, а физика только двигает тело
 * целиком (полёт, пол, стена). Без классов Minecraft.
 */
public class Ragdoll {
    /** Коробки коллизии блока {minX, minY, minZ, maxX, maxY, maxZ} в координатах мира. */
    public interface World {
        List<double[]> boxes(int x, int y, int z);
    }

    public static final int LS = 0, RS = 1, LH = 2, RH = 3, FRONT = 4, HEAD = 5,
            RE = 6, LE = 7, RW = 8, LW = 9, RK = 10, LK = 11, RF = 12, LF = 13, COUNT = 14;
    public static final double PX = 0.9375 / 16.0; // пиксель модели в блоках
    public static final double STEP = 1.0 / 120.0;

    private static final double FLAT = Math.PI / 2;
    private static final double GRAVITY = 18;

    // поза: {время, высота таза (пикс), наклон туловища, голова, плечо, предплечье, бедро, голень, руки в стороны}
    // наклон и голова: плюс = вперёд. Руки и ноги: 0 = вниз, плюс = вперёд, FLAT = горизонтально
    private static final double[] STAND = {0, 12, 0, 0, 0, 0.1, 0, 0, 0};

    private static final double[][] FLIGHT = {
            STAND,
            {0.09, 12, 0.55, 0.60, 1.10, 1.45, 0.60, 0.20, 0.5},  // удар: согнуло пополам
            {0.28, 12, -0.20, 0.45, 1.65, 1.80, 1.20, 0.90, 1.2}, // руки и ноги вперёд
            {0.55, 10, -1.05, 0.55, 1.90, 2.05, 1.75, 1.45, 1.5}, // ложится в воздухе
            {0.80, 9, -1.35, 0.40, 2.00, 2.15, 1.85, 1.55, 1.5}};

    private static final double[][] LAND = {
            {0.08, 2.3, -FLAT, 0.55, 2.35, 2.55, 2.20, 1.95, 2.0}, // спина коснулась, ноги и руки взлетели
            {0.22, 2.9, -1.45, 0.20, 1.90, 1.95, 1.85, 1.75, 2.4}, // отскок
            {0.38, 2.3, -FLAT, -0.10, FLAT, FLAT, FLAT, FLAT, 2.8},
            {0.60, 2.3, -FLAT, 0.00, FLAT, FLAT, FLAT, FLAT, 3.0}};

    private static final double[][] WALL = {
            {0.06, 12, -0.05, -0.35, 1.90, 2.10, 1.35, 0.90, 1.5}, // впечатало: конечности по инерции вперёд
            {0.22, 12, 0.10, 0.70, 0.90, 1.10, 0.55, 0.20, 1.0},
            {0.45, 11, -0.08, 0.75, 0.15, 0.30, 0.35, -0.10, 0.8}};

    private static final double[][] SLUMP = { // сполз по стене и сел
            {0.16, 2.6, -0.16, 0.45, 0.45, 0.55, 1.80, 1.20, 1.0},
            {0.34, 2.3, -0.10, 0.75, 0.20, 0.45, 1.65, 1.50, 1.0},
            {0.65, 2.3, -0.12, 0.95, 0.15, 0.50, FLAT, FLAT, 1.0}};

    private static final double[][] SIT = { // цепи подняли, подержали и отпустили на попу
            STAND,
            {0.45, 25, -0.08, 0.15, 0.05, 0.10, 0.10, -0.20, 0},  // подняли над полом
            {0.70, 27, -0.12, -0.45, 0.05, 0.20, 0.55, -0.45, 0}, // вырывается: голова вверх, ноги брыкаются
            {0.95, 26, -0.02, 0.10, 0.05, 0.10, -0.20, -0.50, 0},
            {1.20, 27, -0.08, -0.30, 0.05, 0.20, 0.45, -0.20, 0},
            {1.40, 26, 0.02, 0.35, 0.05, 0.10, 0.05, -0.10, 0},   // обмяк
            {1.72, 2.3, -0.22, -0.25, 0.30, 0.60, 1.95, 1.05, 0}, // упал на попу
            {1.88, 3.2, 0.05, 0.20, 0.10, 0.40, 1.85, 1.15, 0},   // отскок
            {2.10, 2.3, 0.18, 0.60, 0.08, 0.45, 1.90, 1.10, 0},
            {2.60, 2.3, 0.28, 1.15, 0.08, 0.50, 1.90, 1.10, 0}};  // голова вниз

    private static final double[][] GIFT = { // подарок: стоит, проваливается в коробку, смотрит вверх, пригибается
            STAND,
            {2.00, 12, 0, 0, 0, 0.1, 0, 0, 0},
            {2.18, 7, 0.15, 0.20, 1.60, 2.20, 1.40, -0.30, 1.0}, // провалился, руки взлетели
            {2.34, 2.3, 0.00, -0.10, 0.50, 1.10, 2.50, 0.30, 0.4},
            {2.70, 2.3, 0.00, -0.65, 0.20, 0.80, 2.50, 0.30, 0.3}, // увидел крышку
            {2.98, 2.3, 0.00, -0.65, 0.20, 0.80, 2.50, 0.30, 0.3},
            {3.16, 2.3, 0.28, 0.90, 0.30, 1.00, 2.50, 0.30, 0.2}}; // пригнулся

    private enum State { STAND, FLY, LANDED, WALL_HIT, SLUMPED, SIT, GIFT }

    public final double[][] p = new double[COUNT][3];
    private final World world;
    private State state = State.STAND;
    private double[] pose = STAND.clone();
    private double[] from = STAND.clone(); // поза в начале текущей фазы
    private double time;                   // время в текущей фазе

    private double x, y, z;       // точка под тазом
    private double vx, vy, vz;
    private double yaw;           // радианы

    /** Удар о стену: точка {x,y,z}, нормаль {x,z}, скорость. */
    public double[] impact;

    public Ragdoll(World world, double x, double y, double z, double yawDegrees) {
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.yaw = Math.toRadians(yawDegrees);
        build();
    }

    /** Отброс: лицом тело должно смотреть против направления полёта. */
    public void launch(double dirX, double dirZ, double power) {
        vx = dirX * power;
        vz = dirZ * power;
        vy = 5.2;
        start(State.FLY);
    }

    public void sit() {
        start(State.SIT);
    }

    public void gift() {
        start(State.GIFT);
    }

    private void start(State next) {
        state = next;
        from = pose.clone();
        time = 0;
    }

    public boolean touchingFloor(int i) {
        return state == State.LANDED;
    }

    /** Сел у стены после удара. */
    public boolean seated() {
        return state == State.SLUMPED;
    }

    /** Высота пола под телом (когда оно на нём лежит). */
    public double floorY() {
        return y;
    }

    public double speed(int i) {
        return Math.sqrt(vx * vx + vz * vz);
    }

    public void step() {
        time += STEP;
        if (state == State.STAND) return;
        if (state == State.SIT || state == State.GIFT) {
            sample(state == State.SIT ? SIT : GIFT);
            build();
            return;
        }

        boolean airborne = state == State.FLY || state == State.WALL_HIT;
        sample(state == State.FLY ? FLIGHT : state == State.LANDED ? LAND : state == State.WALL_HIT ? WALL : SLUMP);

        // горизонтальное движение и стены
        if (vx != 0 || vz != 0) {
            double nx = x + vx * STEP, nz = z + vz * STEP;
            if (blocked(nx, nz)) {
                hitWall(nx, nz);
            } else {
                x = nx;
                z = nz;
            }
        }
        // вертикаль
        if (airborne || y > ground(x, z) + 0.01) {
            vy -= GRAVITY * STEP;
            if (state == State.WALL_HIT) {
                vy = time < 0.16 ? 0 : Math.max(vy, -3.2); // на миг застыл в стене, потом сползает
            }
            double floor = ground(x, z);
            y += vy * STEP;
            if (y <= floor) {
                y = floor;
                vy = 0;
                if (state == State.FLY) {
                    double speed = speed(0);
                    if (speed > 4.6) {
                        vx *= 4.6 / speed;
                        vz *= 4.6 / speed;
                    }
                    start(State.LANDED);
                } else if (state == State.WALL_HIT) {
                    start(State.SLUMPED);
                }
            }
        }
        if (state == State.LANDED) { // трение при скольжении
            double speed = speed(0);
            double k = speed > 0 ? Math.max(0, speed - 7 * STEP) / speed : 0;
            vx *= k;
            vz *= k;
        }
        build();
    }

    /** Плавно ведём позу по кадрам; первый отрезок начинается с того, что было. */
    private void sample(double[][] keys) {
        double[] a = from;
        double start = 0;
        for (double[] b : keys) {
            if (b[0] <= 0) continue;
            if (time < b[0]) {
                double t = (time - start) / (b[0] - start);
                // большое падение разгоняется, остальное плавно
                t = b[1] < a[1] - 10 ? t * t : t * t * (3 - 2 * t);
                for (int i = 1; i < pose.length; i++) pose[i] = a[i] + (b[i] - a[i]) * t;
                return;
            }
            a = b;
            start = b[0];
        }
        System.arraycopy(a, 1, pose, 1, pose.length - 1);
    }

    /** Точки суставов из текущей позы. */
    private void build() {
        double hip = pose[1], lean = pose[2], head = pose[3];
        double arm = pose[4], fore = pose[5], thigh = pose[6], shin = pose[7], spread = pose[8];
        double uy = Math.cos(lean), uz = Math.sin(lean);

        set(LH, 2, hip, 0);
        set(RH, -2, hip, 0);
        double sy = hip + 10 * uy, sz = 10 * uz;
        set(LS, 5, sy, sz);
        set(RS, -5, sy, sz);
        set(FRONT, 0, hip + 6 * uy - 3 * uz, 6 * uz + 3 * uy);
        set(HEAD, 0, sy + 2 * uy + 4 * Math.cos(lean + head), sz + 2 * uz + 4 * Math.sin(lean + head));

        // правая и левая стороны чуть различаются, чтобы не было "манекена"
        double asym = Math.min(1, Math.abs(arm) + Math.abs(thigh)) * 0.16;
        limb(RE, RW, -1, sy, sz, arm + asym, fore + asym, 4, 6, 5, spread);
        limb(LE, LW, 1, sy, sz, arm - asym, fore - asym, 4, 6, 5, spread);
        boolean lying = hip < 5;
        double legAsym = lying ? asym * 0.4 : asym;
        limb(RK, RF, -1, hip, 0, thigh - legAsym, shin - legAsym, 6, 6, 2, spread * 0.4);
        limb(LK, LF, 1, hip, 0, thigh + legAsym, shin + legAsym, 6, 6, 2, spread * 0.4);
    }

    private void limb(int mid, int end, int side, double rootY, double rootZ, double a, double b,
                      double upper, double lower, double width, double spread) {
        double my = rootY - upper * Math.cos(a), mz = rootZ + upper * Math.sin(a);
        double ey = my - lower * Math.cos(b), ez = mz + lower * Math.sin(b);
        // под пол конечности не уходят
        set(mid, side * (width + spread * 0.7), Math.max(1.6, my), mz);
        set(end, side * (width + spread * 1.4), Math.max(1.6, ey), ez);
    }

    /** Из координат модели (пиксели: влево, вверх, вперёд) в мир. */
    private void set(int i, double left, double up, double forward) {
        double sin = Math.sin(yaw), cos = Math.cos(yaw);
        p[i][0] = x + (cos * left - sin * forward) * PX;
        p[i][1] = y + up * PX;
        p[i][2] = z + (sin * left + cos * forward) * PX;
    }

    /** Насколько тело выступает за таз по направлению полёта (голова или спина). */
    private double reach(double dx, double dz) {
        double reach = 0;
        for (int i = 0; i < COUNT; i++) {
            double d = (p[i][0] - x) * dx + (p[i][2] - z) * dz;
            double r = (i == HEAD ? 4 : 2.2) * PX;
            reach = Math.max(reach, d + r);
        }
        return reach;
    }

    private boolean blocked(double nx, double nz) {
        double speed = Math.sqrt(vx * vx + vz * vz);
        double dx = vx / speed, dz = vz / speed, reach = reach(dx, dz);
        double px = nx + dx * reach, pz = nz + dz * reach;
        double height = y + Math.max(3, pose[1]) * PX;
        return solid(px, height, pz) || solid(px, height + (state == State.LANDED ? 0 : 0.35), pz);
    }

    private void hitWall(double nx, double nz) {
        double speed = speed(0);
        double dx = vx / speed, dz = vz / speed, reach = reach(dx, dz);
        double height = y + Math.max(3, pose[1]) * PX;
        // с какой стороны блока врезались
        boolean alongX = solid(nx + dx * reach, height, z + dz * reach) && Math.abs(vx) > 0.01;
        double normalX = alongX ? -Math.signum(vx) : 0, normalZ = alongX ? 0 : -Math.signum(vz);
        double hitX = x + dx * reach, hitZ = z + dz * reach;
        if (alongX) {
            hitX = vx > 0 ? Math.floor(nx + dx * reach) : Math.floor(nx + dx * reach) + 1;
        } else {
            hitZ = vz > 0 ? Math.floor(nz + dz * reach) : Math.floor(nz + dz * reach) + 1;
        }
        vx = 0;
        vz = 0;
        if (state != State.FLY || speed < 2.5) return; // на полу просто упёрся
        impact = new double[]{hitX, height + 0.25, hitZ, normalX, normalZ, speed};
        // спиной к стене
        yaw = Math.atan2(-normalX, normalZ);
        if (alongX) x = hitX + normalX * 4.2 * PX;
        else z = hitZ + normalZ * 4.2 * PX;
        vy = 0;
        pose[2] = -0.12; // спина сразу плашмя по стене, иначе голова уходит в блок
        pose[3] = -0.10;
        start(State.WALL_HIT);
        build();
    }

    private boolean solid(double px, double py, double pz) {
        int bx = (int) Math.floor(px), by = (int) Math.floor(py), bz = (int) Math.floor(pz);
        for (int k = by - 1; k <= by; k++) // блок ниже: заборы выше одного блока
            for (double[] b : world.boxes(bx, k, bz))
                if (px >= b[0] && px <= b[3] && py > b[1] && py < b[4] && pz >= b[2] && pz <= b[5]) return true;
        return false;
    }

    /** Верх ближайшей опоры под точкой. */
    private double ground(double px, double pz) {
        int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
        for (int by = (int) Math.floor(y + 0.5); by > y - 12; by--) {
            double top = -Double.MAX_VALUE;
            for (double[] b : world.boxes(bx, by, bz))
                if (px >= b[0] && px <= b[3] && pz >= b[2] && pz <= b[5] && b[4] <= y + 0.6) top = Math.max(top, b[4]);
            if (top > -Double.MAX_VALUE) return top;
        }
        return y - 12;
    }
}
