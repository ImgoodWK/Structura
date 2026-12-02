package structura;

import java.util.ArrayList;
import java.util.List;

/**
 * 构建几何内核。
 * <p>
 * 每个构建形状 = 一个或多个「凸多面体」，凸多面体 = 若干半空间 {@code n·p <= d} 的并（交）。
 * 面由半空间自动提取：在每张平面上铺一个大正方形，再用其余半空间依次裁剪，
 * 结果是严格贴合形状的凸多边形，不存在"手写顶点顺序/法线朝向"的错误。
 * <p>
 * 这么做的关键收益：形状是**解析式**的，于是可以在任意一点问「这里实心吗」。
 * CTM 描边、遮挡、AO 全靠这一个谓词，不需要为每种形状单独写连通规则。
 */
final class ShapeGeom {

    static final int SHAPES = 4;
    static final String[] SHAPE_KEYS = {"ramp45", "ramp26", "ramp14", "stairs"};
    static final String[] SHAPE_ZH = {"45\u00b0\u659c\u5761", "26\u00b0\u659c\u5761", "14\u00b0\u659c\u5761", "\u697c\u68af"};
    static final String[] SHAPE_EN = {"Slope 45", "Slope 26", "Slope 14", "Stairs"};

    // ---------------------------------------------------------------- 基本类型

    /** 半空间 n·p &lt;= d，n 已归一化。 */
    static final class Plane {
        final double nx, ny, nz, d;

        Plane(double nx, double ny, double nz, double d) {
            double m = Math.sqrt(nx * nx + ny * ny + nz * nz);
            this.nx = nx / m;
            this.ny = ny / m;
            this.nz = nz / m;
            this.d = d / m;
        }

        double sd(double x, double y, double z) {
            return nx * x + ny * y + nz * z - d;
        }
    }

    /** 凸多边形，顶点按外法线右手逆时针排列。 */
    static final class Poly {
        final double[][] v;
        final double nx, ny, nz;

        Poly(double[][] v, double nx, double ny, double nz) {
            this.v = v;
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
        }
    }

    static final class Piece {
        final Plane[] planes;

        Piece(List<Plane> ps) {
            planes = ps.toArray(new Plane[ps.size()]);
        }

        boolean has(double x, double y, double z, double tol) {
            for (Plane p : planes) {
                if (p.sd(x, y, z) > tol) {
                    return false;
                }
            }
            return true;
        }
    }

    // ---------------------------------------------------------------- 形状表

    private static final Piece[][] PIECES = new Piece[SHAPES][];
    private static final Poly[][][] CACHE = new Poly[SHAPES][4][];

    private static List<Plane> cube() {
        List<Plane> l = new ArrayList<Plane>(8);
        l.add(new Plane(1, 0, 0, 1));
        l.add(new Plane(-1, 0, 0, 0));
        l.add(new Plane(0, 1, 0, 1));
        l.add(new Plane(0, -1, 0, 0));
        l.add(new Plane(0, 0, 1, 1));
        l.add(new Plane(0, 0, -1, 0));
        return l;
    }

    static Piece[] pieces(int shape) {
        Piece[] r = PIECES[shape];
        if (r != null) {
            return r;
        }
        List<Piece> out = new ArrayList<Piece>(2);
        if (shape == 3) {
            // 楼梯 = 前下 1/4 台阶 + 后侧整高：两块凸体，交界面共面但互不重叠，
            // 因此不需要 CSG，只靠"面被别块埋没则丢弃"就能得到正确外表面。
            List<Plane> a = cube();
            a.add(new Plane(0, 1, 0, 0.5));
            a.add(new Plane(1, 0, 0, 0.5));
            out.add(new Piece(a));
            List<Plane> b = cube();
            b.add(new Plane(-1, 0, 0, -0.5));
            out.add(new Piece(b));
        } else {
            double h = shape == 0 ? 1.0 : (shape == 1 ? 0.5 : 0.25);
            List<Plane> a = cube();
            // y <= h*(1-x)：x=0 处高 h，x=1 处落到 0
            a.add(new Plane(h, 1, 0, h));
            out.add(new Piece(a));
        }
        r = out.toArray(new Piece[out.size()]);
        PIECES[shape] = r;
        return r;
    }

    /**
     * 形状在 (shape, facing) 下的世界面表（仍是 0..1 的方块局部坐标）。
     * facing：0=下坡朝 +X，1=朝 -Z，2=朝 -X，3=朝 +Z。
     */
    static Poly[] polys(int shape, int facing) {
        Poly[] c = CACHE[shape][facing];
        if (c != null) {
            return c;
        }
        List<Poly> out = new ArrayList<Poly>(12);
        Piece[] pcs = pieces(shape);
        for (int pi = 0; pi < pcs.length; pi++) {
            for (Poly p : faces(pcs[pi])) {
                // 别的凸块占去的那部分要减掉（楼梯的踏步立面就是被下块埋掉一半的）
                List<List<double[]>> rest = new ArrayList<List<double[]>>(2);
                rest.add(asList(p.v));
                for (int qi = 0; qi < pcs.length; qi++) {
                    if (qi == pi) {
                        continue;
                    }
                    List<List<double[]>> next = new ArrayList<List<double[]>>();
                    for (List<double[]> q : rest) {
                        subtract(q, pcs[qi].planes, next);
                    }
                    rest = next;
                }
                for (List<double[]> q : rest) {
                    if (q.size() >= 3 && Math.abs(area(q, new double[]{p.nx, p.ny, p.nz})) > 1e-7) {
                        out.add(rotate(new Poly(q.toArray(new double[q.size()][]), p.nx, p.ny, p.nz), facing));
                    }
                }
            }
        }
        c = out.toArray(new Poly[out.size()]);
        CACHE[shape][facing] = c;
        return c;
    }

    private static List<double[]> asList(double[][] a) {
        List<double[]> l = new ArrayList<double[]>(a.length);
        for (double[] v : a) {
            l.add(v);
        }
        return l;
    }

    /**
     * 从凸多边形中减去一个凸区域（由半空间集定义）。
     * <p>
     * 先做一次整体判外：只要有一个半空间把整块面都挡在外面，这块面就与凸区域无关，
     * 原样返回——不做这一步的话，后面的逐平面切分会把本来完整的面切成几条，
     * 中间那条假缝会被边框逻辑当成轮廓。
     */
    static void subtract(List<double[]> poly, Plane[] ps, List<List<double[]>> out) {
        if (poly.size() < 3) {
            return;
        }
        for (Plane pl : ps) {
            boolean allOut = true;
            for (double[] v : poly) {
                if (pl.sd(v[0], v[1], v[2]) <= 1e-12) {
                    allOut = false;
                    break;
                }
            }
            if (allOut) {
                out.add(poly);
                return;
            }
        }
        cut(poly, ps, 0, out);
    }

    /** 逐平面二分：外侧留下，内侧继续被后面的平面筛；全在内侧 = 被埋住，丢掉。 */
    private static void cut(List<double[]> poly, Plane[] ps, int i, List<List<double[]>> out) {
        if (poly.size() < 3 || i >= ps.length) {
            return;
        }
        Plane pl = ps[i];
        boolean coplanar = true;
        for (double[] v : poly) {
            if (Math.abs(pl.sd(v[0], v[1], v[2])) > 1e-9) {
                coplanar = false;
                break;
            }
        }
        if (coplanar) {
            // 整块面正好压在这个平面上：算作"内侧"，继续被后面的平面筛，
            // 全在内侧就丢掉（两块凸体的公共接合面正是这种情况）。
            cut(poly, ps, i + 1, out);
            return;
        }
        List<double[]> in = new ArrayList<double[]>();
        List<double[]> ex = new ArrayList<double[]>();
        split(poly, pl, in, ex);
        if (ex.size() >= 3) {
            out.add(ex);
        }
        cut(in, ps, i + 1, out);
    }

    /** 按平面把多边形劈成 n·p &lt;= d 与 n·p &gt;= d 两半（共线段两边都带）。 */
    private static void split(List<double[]> poly, Plane pl, List<double[]> in, List<double[]> ex) {
        int n = poly.size();
        for (int i = 0; i < n; i++) {
            double[] a = poly.get(i);
            double[] b = poly.get((i + 1) % n);
            double da = pl.sd(a[0], a[1], a[2]);
            double db = pl.sd(b[0], b[1], b[2]);
            if (da <= 0) {
                in.add(a);
            }
            if (da >= 0) {
                ex.add(a);
            }
            if ((da < 0 && db > 0) || (da > 0 && db < 0)) {
                double t = da / (da - db);
                double[] m = {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t};
                in.add(m);
                ex.add(m);
            }
        }
    }

    /** 点在形状实体内（tol 为宽容度，用于"边缘是否埋在邻块里"的判定）。 */
    static boolean contains(int shape, int facing, double x, double y, double z, double tol) {
        double[] q = rotY(x, z, (4 - facing) & 3);
        for (Piece pc : pieces(shape)) {
            if (pc.has(q[0], y, q[1], tol)) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- 面提取

    private static List<Poly> faces(Piece pc) {
        List<Plane> ps = new ArrayList<Plane>(8);
        for (Plane p : pc.planes) {
            ps.add(p);
        }
        List<Poly> out = new ArrayList<Poly>(ps.size());
        for (int i = 0; i < ps.size(); i++) {
            Plane p = ps.get(i);
            double[] n = {p.nx, p.ny, p.nz};
            double[] u = perp(n);
            double[] v = cross(n, u);
            double[] o = {n[0] * p.d, n[1] * p.d, n[2] * p.d};
            double r = 3.0;
            List<double[]> poly = new ArrayList<double[]>(8);
            poly.add(pt(o, u, v, -r, -r));
            poly.add(pt(o, u, v, r, -r));
            poly.add(pt(o, u, v, r, r));
            poly.add(pt(o, u, v, -r, r));
            for (int j = 0; j < ps.size() && poly.size() >= 3; j++) {
                if (j != i) {
                    poly = clip(poly, ps.get(j));
                }
            }
            if (poly.size() >= 3 && Math.abs(area(poly, n)) > 1e-7) {
                if (area(poly, n) < 0) {
                    java.util.Collections.reverse(poly);
                }
                out.add(new Poly(poly.toArray(new double[poly.size()][]), p.nx, p.ny, p.nz));
            }
        }
        return out;
    }

    private static double[] pt(double[] o, double[] u, double[] v, double a, double b) {
        return new double[]{o[0] + u[0] * a + v[0] * b, o[1] + u[1] * a + v[1] * b, o[2] + u[2] * a + v[2] * b};
    }

    /** Sutherland–Hodgman：保留 n·p &lt;= d 的一侧。 */
    static List<double[]> clip(List<double[]> poly, Plane pl) {
        List<double[]> out = new ArrayList<double[]>(poly.size() + 2);
        int n = poly.size();
        for (int i = 0; i < n; i++) {
            double[] a = poly.get(i);
            double[] b = poly.get((i + 1) % n);
            double da = pl.sd(a[0], a[1], a[2]);
            double db = pl.sd(b[0], b[1], b[2]);
            if (da <= 0) {
                out.add(a);
            }
            if ((da < 0 && db > 0) || (da > 0 && db < 0)) {
                double t = da / (da - db);
                out.add(new double[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t, a[2] + (b[2] - a[2]) * t});
            }
        }
        return out;
    }

    private static double area(List<double[]> poly, double[] n) {
        double ax = 0, ay = 0, az = 0;
        for (int i = 0; i < poly.size(); i++) {
            double[] a = poly.get(i);
            double[] b = poly.get((i + 1) % poly.size());
            ax += a[1] * b[2] - a[2] * b[1];
            ay += a[2] * b[0] - a[0] * b[2];
            az += a[0] * b[1] - a[1] * b[0];
        }
        return (ax * n[0] + ay * n[1] + az * n[2]) * 0.5;
    }

    // ---------------------------------------------------------------- 边框判定

    /** 探针沿面内向外探出的距离 */
    static final double PROBE_IN = 0.016;
    /**
     * 探针沿法线沉进表面的距离：只有"表面下面还有实体"才算接续。
     * 必须明显大于 {@link #BEHIND_TOL}，否则 90 度折角处的探针会被容差判成"还在实体里"，
     * 折角上的边框就被吞掉了。
     */
    static final double PROBE_DN = 0.006;
    /** 每条边切成几段来判（半埋的边要被切开）；连续段会合并，所以只增加判定次数。 */
    static final int SUBS = 8;
    /**
     * 判"整面被埋"时沿法线扎进去的深度。
     * <p>
     * 必须比 {@link #BEHIND_TOL} 大得多：扎 0.004 的话，斜面这种"面心踩在形状自己的
     * 边界上"的面会被自己的容差判成内实心，整面就被误剔除了。
     */
    static final double BURY_DN = 0.03;
    /** 判"这条边接着走"时允许的共面误差。小一点更准：几何是解析算出来的，不需要宽容。 */
    static final double BEHIND_TOL = 0.002;

    /** 「这一点还有同材质实体吗」。渲染器接世界查询，离线自检接假世界。 */
    interface SolidTest {
        boolean solid(double[] p);
    }

    static double[] center(Poly p) {
        double[] c = {0, 0, 0};
        int n = p.v.length;
        for (double[] v : p.v) {
            c[0] += v[0] / n;
            c[1] += v[1] / n;
            c[2] += v[2] / n;
        }
        return c;
    }

    /**
     * 整面是否被同材质实体盖住（两块背对背贴着、或被压在下面）。
     * <p>
     * 这种面一个像素也看不见，必须整面跳过——否则它自己看不见，但它沿边画出来的
     * 那两条边框带会有一半伸到接缝外面，凭空多出一道 1px 高的鳍。
     * <p>
     * 判据用面心 + 各顶点朝面心内缩一点点，全部落在实体里才算埋住；
     * 只要有一个角露出来就照常画（45° 斜坡贴着 26° 斜坡的侧面就是这种半埋面）。
     */
    static boolean buried(Poly p, SolidTest test) {
        double[] c = center(p);
        if (!behind(p, c, c, 0.0, test)) {
            return false;
        }
        for (double[] v : p.v) {
            if (!behind(p, c, v, 0.12, test)) {
                return false;
            }
        }
        return true;
    }

    /** 从 q 朝面心收进 k 比例，再沿法线挪出去 {@link #BURY_DN}，问这里有没有实体。 */
    private static boolean behind(Poly p, double[] c, double[] q, double k, SolidTest test) {
        double[] t = {q[0] + (c[0] - q[0]) * k + p.nx * BURY_DN,
                q[1] + (c[1] - q[1]) * k + p.ny * BURY_DN,
                q[2] + (c[2] - q[2]) * k + p.nz * BURY_DN};
        return test.solid(t);
    }

    /**
     * 算出多边形上所有"该画边框"的边段，每段 9 个 double：起点(3) 终点(3) 外侧方向(3)。
     * <p>
     * 判据是「边外侧、略微沉进表面」那一点还有没有同材质实体：
     * 有 → 表面在这里接着走（同材质拼接 / 埋在邻块里），不画；
     * 没有 → 这里是真实轮廓，画。
     * 一条边按 {@link #SUBS} 段采样，连续的"该画"段合并成一条，既能让半埋的边只画半条，
     * 又不会把整条边切成碎片。判定只有这一份实现，渲染器与离线自检共用。
     */
    static void collectTrim(Poly p, SolidTest test, List<double[]> out) {
        int cnt = p.v.length;
        double[] n = {p.nx, p.ny, p.nz};
        double[] c = center(p);
        boolean[] on = new boolean[SUBS];
        for (int e = 0; e < cnt; e++) {
            double[] a = p.v[e];
            double[] b = p.v[(e + 1) % cnt];
            double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2];
            double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6) {
                continue;
            }
            dx /= len;
            dy /= len;
            dz /= len;
            double[] w = cross(n, new double[]{dx, dy, dz});
            double[] mid = {(a[0] + b[0]) * 0.5, (a[1] + b[1]) * 0.5, (a[2] + b[2]) * 0.5};
            if (w[0] * (mid[0] - c[0]) + w[1] * (mid[1] - c[1]) + w[2] * (mid[2] - c[2]) < 0) {
                w = new double[]{-w[0], -w[1], -w[2]};
            }
            for (int s = 0; s < SUBS; s++) {
                double t = (s + 0.5) / SUBS;
                double[] probe = {a[0] + dx * len * t + w[0] * PROBE_IN - n[0] * PROBE_DN,
                        a[1] + dy * len * t + w[1] * PROBE_IN - n[1] * PROBE_DN,
                        a[2] + dz * len * t + w[2] * PROBE_IN - n[2] * PROBE_DN};
                on[s] = !test.solid(probe);
            }
            int s = 0;
            while (s < SUBS) {
                if (!on[s]) {
                    s++;
                    continue;
                }
                int last = s;
                while (last + 1 < SUBS && on[last + 1]) {
                    last++;
                }
                double t0 = (double) s / SUBS;
                double t1 = (double) (last + 1) / SUBS;
                out.add(new double[]{a[0] + dx * len * t0, a[1] + dy * len * t0, a[2] + dz * len * t0,
                        a[0] + dx * len * t1, a[1] + dy * len * t1, a[2] + dz * len * t1,
                        w[0], w[1], w[2]});
                s = last + 1;
            }
        }
    }

    // ---------------------------------------------------------------- 向量工具

    static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double dot(double[] a, double b0, double b1, double b2) {
        return a[0] * b0 + a[1] * b1 + a[2] * b2;
    }

    /** 平面内的一个正交基，保证 u × v = n。 */
    static double[] perp(double[] n) {
        double ax = Math.abs(n[0]), ay = Math.abs(n[1]), az = Math.abs(n[2]);
        double[] t;
        if (ax <= ay && ax <= az) {
            t = new double[]{0, -n[2], n[1]};
        } else if (ay <= az) {
            t = new double[]{n[2], 0, -n[0]};
        } else {
            t = new double[]{-n[1], n[0], 0};
        }
        double m = Math.sqrt(t[0] * t[0] + t[1] * t[1] + t[2] * t[2]);
        return new double[]{t[0] / m, t[1] / m, t[2] / m};
    }

    /**
     * 贴图 U 轴：取<b>最贴合该平面</b>的世界轴，即 |n·轴| 最小的那一根。
     * <p>
     * 不能用 {@link #perp} 那种任意切向：45° 斜面上它是一条斜线，投影范围 ±0.707，
     * 按整数格切分贴图会在斜面中间接出一条假缝，图案也会被切两次。
     * 换成世界轴之后水平方向严格 1 格 = 16px，斜面方向整体压进一格，接缝干净。
     * <p>
     * 注意判据是「哪根轴的 n 分量最小」——挑错了会拿到几乎平行于法线的轴，
     * v = n × u 退化成长度 0，整个面的 UV 塌成一条线。
     */
    static double[] pickU(double[] n) {
        double ax = Math.abs(n[0]), ay = Math.abs(n[1]), az = Math.abs(n[2]);
        if (ax <= ay && ax <= az) {
            return new double[]{1, 0, 0};
        }
        if (ay <= az) {
            return new double[]{0, 1, 0};
        }
        return new double[]{0, 0, 1};
    }

    /**
     * 贴图 V 轴：法线叉 U 轴。U 轴取的是世界轴，所以结果天然垂直、单位长度，
     * 不会像任意切向那样在某些面上退化成零向量。
     */
    static double[] pickV(double[] n, double[] uA) {
        return cross(n, uA);
    }

    /**
     * 轴上的 UV 刻度原点：把单位立方体的八个角投影到这根轴上，取最小值当原点，跨度当量程。
     * <p>
     * 用整个立方体而不是当前面自己的包围盒，是为了让同一个方块被切开的若干子面
     * （楼梯侧腿在 y=0.5 被切成两半）共用同一套刻度，图案才对得上。
     * 条带铺设也靠这个原点：带边界落在 {@code lo + 整数} 上，各子面对齐同一套格线。
     * <p>
     * 返回的第二个量（1/跨度）只在"整面压一格"的旧写法里用得着；体层现在改走
     * {@link #bandCount} 切条带、带内量程恒为 1，不再需要它。压进一格的老做法对 45° 斜面
     * 是 11.3px/格（沿坡向），与另一轴的 16px/格 不等密度，正是斜面上那条斜线的成因。
     */
    static double[] uvRef(double[] axis) {
        double lo = 1e9;
        double hi = -1e9;
        for (int i = 0; i < 8; i++) {
            double d = axis[0] * (i & 1) + axis[1] * ((i >> 1) & 1) + axis[2] * ((i >> 2) & 1);
            lo = Math.min(lo, d);
            hi = Math.max(hi, d);
        }
        double span = hi - lo;
        return new double[]{lo, span > 1.0 ? 1.0 / span : 1.0};
    }

    /** 顶点在这组基上的贴图坐标（单位是 1/16 图集格，即 0..16）。 */
    static double uv(double[] axis, double[] ref, double[] p) {
        return (dot(axis, p[0], p[1], p[2]) - ref[0]) * 16.0 * ref[1];
    }

    /**
     * 沿某根轴要切成几条带：每条带最多 1 格，这样带内可以按 16px/格 铺，
     * 两个方向的纹理密度一致，UV 又始终落在 0..16 内。
     * 渲染器与离线校验共用这一个判据，避免两边各写一套。
     */
    static int bandCount(double t0, double t1) {
        int n = (int) Math.ceil(t1 - 1e-9);
        return n < 1 ? 1 : n;
    }

    /** 供碰撞盒使用：把局部 XZ 角点转到朝向 f 下的 XZ。 */
    static double[] rotateXZ(double x, double z, int f) {
        return rotY(x, z, f);
    }

    /** 绕 (0.5, ·, 0.5) 转 90°*f，用整数三角避免浮点漂移。 */
    private static double[] rotY(double x, double z, int f) {
        int[][] cs = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
        double dx = x - 0.5, dz = z - 0.5;
        double c = cs[f & 3][0], s = cs[f & 3][1];
        return new double[]{0.5 + dx * c + dz * s, 0.5 - dx * s + dz * c};
    }

    private static Poly rotate(Poly p, int f) {
        double[][] v = new double[p.v.length][];
        for (int i = 0; i < v.length; i++) {
            double[] q = rotY(p.v[i][0], p.v[i][2], f);
            v[i] = new double[]{q[0], p.v[i][1], q[1]};
        }
        double[] n = rotY(p.nx * 0.5 + 0.5, p.nz * 0.5 + 0.5, f);
        return new Poly(v, (n[0] - 0.5) * 2, p.ny, (n[1] - 0.5) * 2);
    }
}
