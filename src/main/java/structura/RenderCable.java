package structura;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * 管路渲染器：几何 CTM。
 * <p>
 * 每个方块画「枢纽 + 六向短管」，短管抵到方块边界，与邻块的短管拼成一根连续的管。
 * 于是拐弯 / 三通 / 十字 / 上下穿墙全都自动成形，且不需要为每种拓扑准备贴图变体。
 * <p>
 * UV 是关键：管长方向（U）用<b>世界坐标的小数部分</b>，相邻方块自然接上同一张图，
 * 贴图里画在瓦片两端的那圈法兰就正好落在每个方块边界上，看起来像一节节的接头。
 * 环绕方向（V）把四张侧面摊成一个 0..1 的环带，每种材质只要一张可平铺的管皮。
 * <p>
 * 能量管再往前一步：它的贴图横向铺了 4 格，U 按 4 格一循环，
 * 于是贴图上那个沿 U 平移的光带在世界上就是<b>连续跨格</b>的，
 * 而不是每个方块各播一遍同一帧、看起来每节都在原地闪。
 */
public class RenderCable implements ISimpleBlockRenderingHandler {

    private static final double C0 = BlockCable.C0;
    private static final double C1 = BlockCable.C1;

    /** 各轴"垂直方向"的位掩码：X 轴垂直 = Y|Z，以此类推。 */
    private static final int[] PERP = {60, 51, 15};

    /**
     * 能量管贴图横向铺 4 格（每格 16px）。
     * <p>
     * 1.7.10 的 {@code TextureAtlasSprite} 用「图高 / 图宽」当帧数，所以动画帧必须是正方形；
     * 64x64 的图横向最多排下 4 个 16px 的格。U 也按 4 格一循环后，
     * 光带才会在相邻方块之间接上，看起来是从这头流到那头，而不是每节各自原地晃一下。
     */
    private static final double CONDUIT_CELLS = 4.0;

    @Override
    public int getRenderId() {
        return BlockCable.RENDER_ID;
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return false;
    }

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelId, RenderBlocks renderer) {
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block,
                                    int modelId, RenderBlocks renderer) {
        if (!(block instanceof BlockCable) || modelId != BlockCable.RENDER_ID) {
            return false;
        }
        BlockCable cab = (BlockCable) block;
        int m = BlockCable.mask(world, x, y, z, cab);
        int axis = dominant(m);
        Tessellator t = Tessellator.instance;
        t.setBrightness(world.getLightBrightnessForSkyBlocks(x, y, z, 0));

        double[] hub = {C0, C1, C0, C1, C0, C1};

        // 枢纽：被短管盖住的方向跳过，其余按"封头 / 管皮"分别处理
        for (int d = 0; d < 6; d++) {
            if ((m & (1 << d)) != 0) {
                continue;
            }
            int a = d >> 1;
            boolean axisDead = (m & (1 << (2 * a))) == 0 && (m & (1 << (2 * a + 1))) == 0;
            boolean cap;
            if (axisDead) {
                cap = a == axis;
            } else {
                cap = (m & PERP[a]) == 0 && (m & (1 << (d ^ 1))) != 0;
            }
            if (a == axis) {
                // 能量管的端面一律给封头图：它的管皮横向铺了 4 格，
                // 压到 6px 的小截面上会糊成一团；而端头本来也该是封头
                IIcon icon = (cap || cab.conduit()) ? cab.cap() : cab.surface();
                planar(t, icon, x, y, z, d, hub);
            } else {
                side(t, cab, x, y, z, d, hub, axis);
            }
        }

        // 短管：四张侧面；端面与邻块对接，内侧被枢纽盖住，都不用画
        for (int d = 0; d < 6; d++) {
            if ((m & (1 << d)) == 0) {
                continue;
            }
            int a = d >> 1;
            // 短管只画「枢纽以外」那一截：内端切在 C0 / C1 上。
            // 若内端仍留在 C0 / C1 之外的整段，短管侧面会和枢纽侧面同法线共面重叠
            // （两者都贴在 Y±C0/Z±C1 平面上），深度完全相同 → 边界处闪条纹。
            double[] bb = {C0, C1, C0, C1, C0, C1};
            if ((d & 1) == 0) {
                bb[a * 2] = 0.0;
                bb[a * 2 + 1] = C0;
            } else {
                bb[a * 2] = C1;
                bb[a * 2 + 1] = 1.0;
            }
            for (int e = 0; e < 6; e++) {
                if ((e >> 1) == a) {
                    continue;
                }
                side(t, cab, x, y, z, e, bb, a);
            }
        }
        return true;
    }

    /** 主轴 = 接通数最多的那根轴；全不通就取 X（孤立节点：两端封头、四面管皮）。 */
    private int dominant(int m) {
        int cx = ((m & 1) != 0 ? 1 : 0) + ((m & 2) != 0 ? 1 : 0);
        int cy = ((m & 4) != 0 ? 1 : 0) + ((m & 8) != 0 ? 1 : 0);
        int cz = ((m & 16) != 0 ? 1 : 0) + ((m & 32) != 0 ? 1 : 0);
        if (cx >= cy && cx >= cz) {
            return 0;
        }
        return cy >= cz ? 1 : 2;
    }

    // ------------------------------------------------------------ 两种贴图映射

    /** 与管轴平行的侧面：U 沿管长（世界坐标小数部分），V 沿环带摊开。 */
    private void side(Tessellator t, BlockCable cab, int bx, int by, int bz,
                      int d, double[] b, int axis) {
        int ca = d >> 1;
        boolean pos = (d & 1) != 0;
        int p = (ca + 1) % 3;
        int q = (ca + 2) % 3;
        double s = pos ? b[ca * 2 + 1] : b[ca * 2];

        int a1 = (axis + 1) % 3;
        int band = ((ca == a1) ? 0 : 1) + (pos ? 0 : 2);
        int cv = (ca == a1) ? (axis + 2) % 3 : a1;
        double v0 = b[cv * 2];
        double vspan = b[cv * 2 + 1] - v0;
        if (vspan < 1e-9) {
            vspan = 1.0;
        }

        double[][] v = quad(ca, s, p, q, b);
        double[][] uv = new double[4][2];
        for (int i = 0; i < 4; i++) {
            double w = v[i][axis] + (axis == 0 ? bx : axis == 1 ? by : bz);
            uv[i][0] = uOf(cab, w);
            uv[i][1] = band * 4.0 + (v[i][cv] - v0) / vspan * 4.0;
        }
        emit(t, cab.surface(), v, uv, bx, by, bz, ca, pos);
    }

    /** 管长方向的 U：实体管一格铺满整张图，能量管 4 格一循环。 */
    private static double uOf(BlockCable cab, double w) {
        if (cab.conduit()) {
            double t = w - CONDUIT_CELLS * Math.floor(w / CONDUIT_CELLS);
            return t * (16.0 / CONDUIT_CELLS);
        }
        return (w - Math.floor(w)) * 16.0;
    }

    /** 垂直于管轴的面：整张贴图铺满这个小方截面。 */
    private void planar(Tessellator t, IIcon icon, int bx, int by, int bz,
                        int d, double[] b) {
        int ca = d >> 1;
        boolean pos = (d & 1) != 0;
        int p = (ca + 1) % 3;
        int q = (ca + 2) % 3;
        double s = pos ? b[ca * 2 + 1] : b[ca * 2];
        double p0 = b[p * 2];
        double q0 = b[q * 2];
        double pspan = b[p * 2 + 1] - p0;
        double qspan = b[q * 2 + 1] - q0;
        if (pspan < 1e-9) {
            pspan = 1.0;
        }
        if (qspan < 1e-9) {
            qspan = 1.0;
        }

        double[][] v = quad(ca, s, p, q, b);
        double[][] uv = new double[4][2];
        for (int i = 0; i < 4; i++) {
            uv[i][0] = (v[i][p] - p0) / pspan * 16.0;
            uv[i][1] = (v[i][q] - q0) / qspan * 16.0;
        }
        emit(t, icon, v, uv, bx, by, bz, ca, pos);
    }

    /** 面上四角：(elp,elq) = (lo,lo) (hi,lo) (hi,hi) (lo,hi)。 */
    private double[][] quad(int ca, double s, int p, int q, double[] b) {
        double[][] v = new double[4][];
        v[0] = pt(ca, s, p, b[p * 2], q, b[q * 2]);
        v[1] = pt(ca, s, p, b[p * 2 + 1], q, b[q * 2]);
        v[2] = pt(ca, s, p, b[p * 2 + 1], q, b[q * 2 + 1]);
        v[3] = pt(ca, s, p, b[p * 2], q, b[q * 2 + 1]);
        return v;
    }

    private double[] pt(int ca, double s, int p, double vp, int q, double vq) {
        double[] r = new double[3];
        r[ca] = s;
        r[p] = vp;
        r[q] = vq;
        return r;
    }

    private void emit(Tessellator t, IIcon icon, double[][] v, double[][] uv,
                      int bx, int by, int bz, int ca, boolean pos) {
        // 顶点顺序按几何法线校正，避免出现背面
        double[] e1 = {v[1][0] - v[0][0], v[1][1] - v[0][1], v[1][2] - v[0][2]};
        double[] e2 = {v[3][0] - v[0][0], v[3][1] - v[0][1], v[3][2] - v[0][2]};
        double cr = e1[(ca + 1) % 3] * e2[(ca + 2) % 3] - e1[(ca + 2) % 3] * e2[(ca + 1) % 3];
        if ((cr > 0) != pos) {
            double[] tv = v[1];
            v[1] = v[3];
            v[3] = tv;
            double[] tu = uv[1];
            uv[1] = uv[3];
            uv[3] = tu;
        }

        // 朝下的面在光影里拿不到天空光，若再给 0.5 会黑到像破洞；
        // 0.66 让凹角读成"阴影里的金属"而不是缺口。
        float shade = ca == 1 ? (pos ? 1.0F : 0.66F) : (pos ? 0.82F : 0.70F);
        t.setColorOpaque_F(shade, shade, shade);
        for (int i = 0; i < 4; i++) {
            t.addVertexWithUV(bx + v[i][0], by + v[i][1], bz + v[i][2],
                    icon.getInterpolatedU(uv[i][0]), icon.getInterpolatedV(uv[i][1]));
        }
    }
}
