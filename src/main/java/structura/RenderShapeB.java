package structura;

import java.util.ArrayList;
import java.util.List;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * 构建块渲染器：按几何轮廓现算 CTM。
 * <p>
 * 三件事：
 * <ol>
 *   <li><b>体层</b>：按世界空间的方向投影 UV，并且按 1 格为一格切开重铺，
 *       所以图案跨块连续、斜面不拉伸。</li>
 *   <li><b>边框层</b>：逐条多边形边采样，边外侧不是同材质实体才画，
 *       于是楼梯/斜坡拼起来时边框会连成一条干净的轮廓线。</li>
 *   <li><b>压条层</b>：贴在内侧 1px 的另一种材质，做出"双线"层次。</li>
 * </ol>
 */
public class RenderShapeB implements ISimpleBlockRenderingHandler {

    private static final double LIFT = 0.0015;
    private static final double W_TRIM = 2.0 / 16.0;
    private static final double W_INLAY = 1.0 / 16.0;

    @Override
    public int getRenderId() {
        return BlockShapeB.RENDER_ID;
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelId, RenderBlocks renderer) {
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block, int modelId, RenderBlocks renderer) {
        if (!(block instanceof BlockShapeB) || modelId != BlockShapeB.RENDER_ID) {
            return false;
        }
        final BlockShapeB b = (BlockShapeB) block;
        final int meta = world.getBlockMetadata(x, y, z);
        int shape = meta & 3;
        int facing = (meta >> 2) & 3;
        final int bx = x, by = y, bz = z;
        ShapeGeom.SolidTest near = new ShapeGeom.SolidTest() {
            @Override
            public boolean solid(double[] q) {
                return solidSame(world, bx, by, bz, b, meta, q);
            }
        };
        Tessellator tess = Tessellator.instance;
        int light = world.getLightBrightnessForSkyBlocks(x, y, z, 0);
        for (ShapeGeom.Poly p : ShapeGeom.polys(shape, facing)) {
            // 整面被同材质实体盖住（背对背贴着 / 压在下面）：一像素看不见，
            // 连带它的边框带也不要发，否则会从接缝里戳出来。
            if (ShapeGeom.buried(p, near)) {
                continue;
            }
            double[] n = {p.nx, p.ny, p.nz};
            double[] uA = ShapeGeom.pickU(n);
            double[] vA = ShapeGeom.pickV(n, uA);
            float shade = shadeOf(n);
            float[] ao = vertexAO(world, x, y, z, p, n);
            double[] aoPlane = aoPlaneOf(p, n, uA, vA, ao);
            bodyFace(tess, p, x, y, z, b.body(), uA, vA, shade, ao, aoPlane, light);
            trimEdges(tess, x, y, z, b, p, n, shade, light, near);
        }
        return true;
    }

    // ------------------------------------------------------------ 体层

    /**
     * 按「整格」把面切成条带铺体材质。
     * <p>
     * 每条带在轴向上最多 1 格，带内 UV 从 0 铺到 16×跨度 —— 于是
     * <b>两个方向的纹理密度都是 16px/格</b>，而 UV 始终落在图标的 0..16 里。
     * <p>
     * 不切条带的话，45° 斜面（沿坡向 1.414 格）只能把整个面压进一格：
     * U 方向 16px/格、V 方向 11.3px/格。两个方向的采样 footprint 差 41%，
     * 各向异性过滤在三角形对角线上判定的 mip/aniso 等级不一致，
     * 图案就会沿着那条线<b>错位、断裂</b>——正是"斜面被一条对角线切开"的观感。
     * 也不能把 V 直接铺到 22.6：那会越出 IIcon 范围，采到图集里相邻的别的贴图。
     * <p>
     * 轴对齐的面 t 范围本来就在一格内，只有 1 条带、UV 仍是 0..16，外观零变化。
     */
    private void bodyFace(Tessellator tess, ShapeGeom.Poly p, int bx, int by, int bz, IIcon icon,
                          double[] uA, double[] vA, float shade, float[] ao, double[] aoPlane, int light) {
        double lu = ShapeGeom.uvRef(uA)[0];
        double lv = ShapeGeom.uvRef(vA)[0];
        tess.setBrightness(light);

        double tu0 = 1e9, tu1 = -1e9, tv0 = 1e9, tv1 = -1e9;
        for (double[] q : p.v) {
            double a = ShapeGeom.dot(uA, q[0], q[1], q[2]) - lu;
            double b = ShapeGeom.dot(vA, q[0], q[1], q[2]) - lv;
            tu0 = Math.min(tu0, a);
            tu1 = Math.max(tu1, a);
            tv0 = Math.min(tv0, b);
            tv1 = Math.max(tv1, b);
        }
        List<double[]> base = new ArrayList<double[]>(p.v.length);
        for (double[] q : p.v) {
            base.add(q);
        }
        int nu = ShapeGeom.bandCount(tu0, tu1);
        int nv = ShapeGeom.bandCount(tv0, tv1);
        for (int i = 0; i < nu; i++) {
            double a0 = Math.max(tu0, i);
            double a1 = Math.min(tu1, i + 1.0);
            if (a1 - a0 < 1e-9) {
                continue;
            }
            for (int j = 0; j < nv; j++) {
                double b0 = Math.max(tv0, j);
                double b1 = Math.min(tv1, j + 1.0);
                if (b1 - b0 < 1e-9) {
                    continue;
                }
                List<double[]> poly = clipSlab(base, uA, lu + a0, lu + a1, vA, lv + b0, lv + b1);
                if (poly.size() < 3) {
                    continue;
                }
                double[] ru = {lu + i, 1.0};
                double[] rv = {lv + j, 1.0};
                emitPoly(tess, poly, p, uA, vA, ru, rv, icon, bx, by, bz, shade, ao, aoPlane);
            }
        }
    }

    /** 保留 u、v 两个方向都在 [u0,u1]×[v0,v1] 里的部分（半空间依次裁剪）。 */
    private static List<double[]> clipSlab(List<double[]> poly, double[] uA, double u0, double u1,
                                           double[] vA, double v0, double v1) {
        List<double[]> q = ShapeGeom.clip(poly, new ShapeGeom.Plane(uA[0], uA[1], uA[2], u1));
        q = ShapeGeom.clip(q, new ShapeGeom.Plane(-uA[0], -uA[1], -uA[2], -u0));
        q = ShapeGeom.clip(q, new ShapeGeom.Plane(vA[0], vA[1], vA[2], v1));
        q = ShapeGeom.clip(q, new ShapeGeom.Plane(-vA[0], -vA[1], -vA[2], -v0));
        return q;
    }

    private void emitPoly(Tessellator tess, List<double[]> poly, ShapeGeom.Poly src,
                          double[] uA, double[] vA, double[] ru, double[] rv, IIcon icon,
                          int bx, int by, int bz, float shade, float[] ao, double[] aoPlane) {
        int cnt = poly.size();
        if (cnt == 4) {
            // 四边形直接按四边形发出，和原版方块面一致；不自己拆成两个"退化四边形"。
            for (int i = 0; i < 4; i++) {
                vertex(tess, poly.get(i), src, uA, vA, ru, rv, icon, bx, by, bz, shade, ao, aoPlane);
            }
            return;
        }
        for (int k = 1; k < cnt - 1; k++) {
            vertex(tess, poly.get(0), src, uA, vA, ru, rv, icon, bx, by, bz, shade, ao, aoPlane);
            vertex(tess, poly.get(k), src, uA, vA, ru, rv, icon, bx, by, bz, shade, ao, aoPlane);
            vertex(tess, poly.get(k + 1), src, uA, vA, ru, rv, icon, bx, by, bz, shade, ao, aoPlane);
            vertex(tess, poly.get(0), src, uA, vA, ru, rv, icon, bx, by, bz, shade, ao, aoPlane);
        }
    }

    private void vertex(Tessellator tess, double[] v, ShapeGeom.Poly p, double[] uA, double[] vA,
                        double[] ru, double[] rv, IIcon icon, int bx, int by, int bz,
                        float shade, float[] ao, double[] aoPlane) {
        double u = ShapeGeom.uv(uA, ru, v);
        double w = ShapeGeom.uv(vA, rv, v);
        float c = shade * aoAt(p, ao, aoPlane, uA, vA, v);
        tess.setColorOpaque_F(c, c, c);
        tess.addVertexWithUV(bx + v[0], by + v[1], bz + v[2], icon.getInterpolatedU(u), icon.getInterpolatedV(w));
    }

    /** 有 AO 平面（非轴对齐面）就按平面求值，条带裁剪出来的新顶点也能拿到连续的值。 */
    private static float aoAt(ShapeGeom.Poly p, float[] ao, double[] plane,
                              double[] uA, double[] vA, double[] v) {
        if (plane != null) {
            double u = ShapeGeom.dot(uA, v[0], v[1], v[2]);
            double w = ShapeGeom.dot(vA, v[0], v[1], v[2]);
            double r = plane[0] * u + plane[1] * w + plane[2];
            return (float) Math.max(0.0, Math.min(1.0, r));
        }
        return nearestAO(p, ao, v);
    }

    // ------------------------------------------------------------ 边框层

    private void trimEdges(Tessellator tess, int bx, int by, int bz, BlockShapeB self,
                           ShapeGeom.Poly p, double[] n, float shade, int light,
                           ShapeGeom.SolidTest near) {
        List<double[]> segs = new ArrayList<double[]>();
        ShapeGeom.collectTrim(p, near, segs);
        for (double[] s : segs) {
            double[] q0 = {s[0], s[1], s[2]};
            double[] q1 = {s[3], s[4], s[5]};
            double[] w = {s[6], s[7], s[8]};
            tess.setBrightness(light);
            strip(tess, q0, q1, w, n, bx, by, bz, -W_TRIM, W_TRIM, self.edge(), 2.0, 0.0, shade * 1.05F);
            strip(tess, q0, q1, w, n, bx, by, bz, -W_TRIM - W_INLAY, W_INLAY, self.inlay(), 1.0, 0.0, shade);
        }
    }

    /** 沿边的一条窄带：offIn 起、宽 width，负值表示朝面内侧铺。V 轴 0=外沿、vIn=内沿。 */
    private void strip(Tessellator tess, double[] q0, double[] q1, double[] w, double[] n,
                       int bx, int by, int bz, double offIn, double width, IIcon icon,
                       double vIn, double vOut, float shade) {
        if (icon == null) {
            return;
        }
        double offOut = offIn + width;
        double[] a = {q0[0] + w[0] * offIn + n[0] * LIFT, q0[1] + w[1] * offIn + n[1] * LIFT, q0[2] + w[2] * offIn + n[2] * LIFT};
        double[] b = {q1[0] + w[0] * offIn + n[0] * LIFT, q1[1] + w[1] * offIn + n[1] * LIFT, q1[2] + w[2] * offIn + n[2] * LIFT};
        double[] c = {q1[0] + w[0] * offOut + n[0] * LIFT, q1[1] + w[1] * offOut + n[1] * LIFT, q1[2] + w[2] * offOut + n[2] * LIFT};
        double[] d = {q0[0] + w[0] * offOut + n[0] * LIFT, q0[1] + w[1] * offOut + n[1] * LIFT, q0[2] + w[2] * offOut + n[2] * LIFT};

        double[] e1 = {b[0] - a[0], b[1] - a[1], b[2] - a[2]};
        double[] e2 = {c[0] - b[0], c[1] - b[1], c[2] - b[2]};
        double[] cr = ShapeGeom.cross(e1, e2);
        boolean rev = (cr[0] * n[0] + cr[1] * n[1] + cr[2] * n[2]) < 0;

        tess.setColorOpaque_F(shade, shade, shade);
        if (!rev) {
            put(tess, a, bx, by, bz, icon, 0.0, vIn);
            put(tess, b, bx, by, bz, icon, 16.0, vIn);
            put(tess, c, bx, by, bz, icon, 16.0, vOut);
            put(tess, d, bx, by, bz, icon, 0.0, vOut);
        } else {
            put(tess, a, bx, by, bz, icon, 0.0, vIn);
            put(tess, d, bx, by, bz, icon, 0.0, vOut);
            put(tess, c, bx, by, bz, icon, 16.0, vOut);
            put(tess, b, bx, by, bz, icon, 16.0, vIn);
        }
    }

    private void put(Tessellator tess, double[] v, int bx, int by, int bz, IIcon icon, double u, double vv) {
        tess.addVertexWithUV(bx + v[0], by + v[1], bz + v[2], icon.getInterpolatedU(u), icon.getInterpolatedV(vv));
    }

    // ------------------------------------------------------------ 实体判定

    /** 探针点是否落在"同一种构建块"的实体里；是则该边不是外轮廓，不该画边框。 */
    static boolean solidSame(IBlockAccess world, int bx, int by, int bz, Block self, int selfMeta, double[] p) {
        int dx = (int) Math.floor(p[0]);
        int dy = (int) Math.floor(p[1]);
        int dz = (int) Math.floor(p[2]);
        double lx = p[0] - dx, ly = p[1] - dy, lz = p[2] - dz;
        Block nb = world.getBlock(bx + dx, by + dy, bz + dz);
        if (nb != self) {
            return false;
        }
        int m = (dx == 0 && dy == 0 && dz == 0) ? selfMeta : world.getBlockMetadata(bx + dx, by + dy, bz + dz);
        return ShapeGeom.contains(m & 3, (m >> 2) & 3, lx, ly, lz, ShapeGeom.BEHIND_TOL);
    }

    // ------------------------------------------------------------ 明暗

    static float shadeOf(double[] n) {
        if (n[1] > 0.99) {
            return 1.0F;
        }
        if (n[1] < -0.99) {
            return 0.5F;
        }
        return 0.62F + 0.30F * (float) Math.abs(n[1]);
    }

    private float[] vertexAO(IBlockAccess world, int bx, int by, int bz, ShapeGeom.Poly p, double[] n) {
        int cnt = p.v.length;
        float[] ao = new float[cnt];
        for (int i = 0; i < cnt; i++) {
            double[] v = p.v[i];
            double[] prev = p.v[(i + cnt - 1) % cnt];
            double[] next = p.v[(i + 1) % cnt];
            double[] e1 = norm(v[0] - prev[0], v[1] - prev[1], v[2] - prev[2]);
            double[] e2 = norm(next[0] - v[0], next[1] - v[1], next[2] - v[2]);
            int k = 0;
            if (occl(world, bx, by, bz, v, n, e1, 0)) {
                k++;
            }
            if (occl(world, bx, by, bz, v, n, e2, 0)) {
                k++;
            }
            if (occl(world, bx, by, bz, v, n, e1, 1) || occl(world, bx, by, bz, v, n, e2, 1)) {
                k++;
            }
            ao[i] = 1.0F - 0.24F * k;
        }
        return ao;
    }

    /**
     * 把斜面四角的 AO 拟合成面上的一个平面（最小二乘），返回 {a,b,c} 使 ao = a·u + b·v + c。
     * <p>
     * 斜面四角的 AO 是各算各的（贴地那两角会被地板压暗），四点不共面。四边形拆成两个
     * 三角形后两片各自线性插值，对角线两侧梯度不同，面上会浮出一条折痕——看起来就像
     * "这一面被一条对角线切成两块"。拟合之后两片插值的是同一个线性函数，折痕从成因上
     * 消失，而"离地越近越暗"的整体走向还在。条带裁剪产生的新顶点也能直接代入求值，
     * 不会在条带边界上出现 AO 台阶。
     * <p>
     * 只对<b>非轴对齐</b>的面返回非 null。轴对齐面的四角 AO 是原版那种角部压暗，
     * 拟合会把这种立体感抹平，所以墙面、地面一律沿用逐顶点值。
     */
    private static double[] aoPlaneOf(ShapeGeom.Poly p, double[] n, double[] uA, double[] vA, float[] ao) {
        int cnt = p.v.length;
        if (cnt < 4) {
            return null;
        }
        double m = Math.max(Math.abs(n[0]), Math.max(Math.abs(n[1]), Math.abs(n[2])));
        if (m > 0.999) {
            return null;
        }
        double suu = 0, suv = 0, su = 0, svv = 0, sv = 0, s1 = 0, sau = 0, sav = 0, sa = 0;
        for (int i = 0; i < cnt; i++) {
            double u = ShapeGeom.dot(uA, p.v[i][0], p.v[i][1], p.v[i][2]);
            double v = ShapeGeom.dot(vA, p.v[i][0], p.v[i][1], p.v[i][2]);
            double a = ao[i];
            suu += u * u;
            suv += u * v;
            su += u;
            svv += v * v;
            sv += v;
            s1 += 1;
            sau += a * u;
            sav += a * v;
            sa += a;
        }
        double det = det3(suu, suv, su, suv, svv, sv, su, sv, s1);
        if (Math.abs(det) < 1e-9) {
            return null;
        }
        return new double[]{
                det3(sau, suv, su, sav, svv, sv, sa, sv, s1) / det,
                det3(suu, sau, su, suv, sav, sv, su, sa, s1) / det,
                det3(suu, suv, sau, suv, svv, sav, su, sv, sa) / det};
    }

    private static double det3(double a1, double a2, double a3,
                               double b1, double b2, double b3,
                               double c1, double c2, double c3) {
        return a1 * (b2 * c3 - b3 * c2) - a2 * (b1 * c3 - b3 * c1) + a3 * (b1 * c2 - b2 * c1);
    }

    /** side=0 沿单侧边缘采样，side=1 采样两轴合成方向。 */
    private boolean occl(IBlockAccess world, int bx, int by, int bz, double[] v, double[] n,
                         double[] e, int side) {
        double k = side == 0 ? 0.42 : 0.30;
        double x = v[0] + n[0] * 0.30 + e[0] * k;
        double y = v[1] + n[1] * 0.30 + e[1] * k;
        double z = v[2] + n[2] * 0.30 + e[2] * k;
        Block nb = world.getBlock(bx + (int) Math.floor(x), by + (int) Math.floor(y), bz + (int) Math.floor(z));
        return nb != null && nb.isOpaqueCube();
    }

    private static double[] norm(double x, double y, double z) {
        double m = Math.sqrt(x * x + y * y + z * z);
        if (m < 1e-9) {
            return new double[]{0, 0, 0};
        }
        return new double[]{x / m, y / m, z / m};
    }

    private static float nearestAO(ShapeGeom.Poly p, float[] ao, double[] v) {
        int best = 0;
        double bd = 1e9;
        for (int i = 0; i < p.v.length; i++) {
            double[] q = p.v[i];
            double d = (q[0] - v[0]) * (q[0] - v[0]) + (q[1] - v[1]) * (q[1] - v[1]) + (q[2] - v[2]) * (q[2] - v[2]);
            if (d < bd) {
                bd = d;
                best = i;
            }
        }
        return ao[best];
    }
}
