package structura.panel;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * 定制装饰板的渲染器（0.76.0）。
 *
 * <h3>为什么自己发顶点</h3>
 * 一格要画两半不同贴图的三角形，原版 {@code renderStandardBlock} 只会给每个面
 * 一个图标，做不到"一个面两种材质"。这里的做法和 {@code PanelRenderer} 一样：
 * 直接往 {@link Tessellator} 里塞顶点，绕开 {@code RenderBlocks} 的
 * {@code enableAO} / {@code overrideBlockTexture} / MyCTMLib 那些重定向。
 *
 * <h3>几何（和贴图里的边框严格对齐）</h3>
 * <pre>
 *   边框 2px + 45° 倒角 2px  ->  格子从方块边内缩 D = 4/64
 *   对角缝 4px（中线两侧各 2px）-> 格子离对角线 SEAM = 2√2/64
 * </pre>
 * 两格的三角形分别是：
 * <pre>
 *   格 0（右上，u&gt;v）：(D+SEAM,D) (1-D,D) (1-D,1-D-SEAM)
 *   格 1（左下，v&gt;u）：(D,D+SEAM) (D,1-D) (1-D-SEAM,1-D)
 * </pre>
 *
 * <h3>顶点顺序</h3>
 * 六个面各自的 UV 方向和绕序是从 {@code RenderBlocks.renderFaceXxx} 的顶点表里
 * 反推出来的（和 {@code PanelRenderer#emitFace} 同一套）。三角形按"沿 (0,0)-(1,1)
 * 对角线切四边形、保留原绕序"来发，所以不会因为背面剔除而整面不见 —— 底面是个
 * 镜像面，它的三角形顺序和其它五个面相反，这里按面写死。
 *
 * <h3>发光</h3>
 * 有 {@code _glow} 图标的材质直接换成那张图（自发光写在 {@code _s} 的 alpha 里，
 * 真机由 Iris 采样）。没有的材质退回"顶点提亮"：把那三个顶点的 lightmap 顶到
 * 240,240 —— 看着亮，但没有 bloom。两种都只影响这一格，不影响整块。
 */
public class CustomPanelRenderer implements ISimpleBlockRenderingHandler {

    /** 原版关 AO 时的方向明暗：下 / 上 / 北 / 南 / 西 / 东。 */
    private static final float[] SHADE = {0.5F, 1.0F, 0.8F, 0.8F, 0.6F, 0.6F};

    /** 格子离方块边的距离：边框 2px + 倒角 2px。 */
    private static final double D = 4.0D / 64.0D;
    /** 格子离对角缝中线的距离：缝宽 4px，各占 2px。√2 是把斜向距离换成 UV 轴向。 */
    private static final double SEAM = 2.0D * 1.4142135623730951D / 64.0D;
    /** 贴面抬起的厚度，避免和底板共面 z-fighting。单位是方块，0.0008 是装饰层一直在用的值。 */
    private static final double EPS = 0.0008D;

    /** 六个面的法线，抬贴面时沿它挪一点。 */
    private static final double[] NX = {0, 0, 0, 0, -1, 1};
    private static final double[] NY = {-1, 1, 0, 0, 0, 0};
    private static final double[] NZ = {0, 0, -1, 1, 0, 0};

    /**
     * 每面四角的绕序（UV 空间，按原版顶点表的顺序）。
     * <p>底面（side 0）是镜像的，所以它和另外五个面顺序不同 —— 这不是笔误。
     */
    private static final double[][] LOOP = {
            {0, 1, 0, 0, 1, 0, 1, 1},   // 下
            {1, 1, 1, 0, 0, 0, 0, 1},   // 上
            {1, 0, 0, 0, 0, 1, 1, 1},   // 北
            {0, 0, 0, 1, 1, 1, 1, 0},   // 南
            {1, 0, 0, 0, 0, 1, 1, 1},   // 西
            {0, 1, 1, 1, 1, 0, 0, 0},   // 东
    };

    /** 格 0（右上）每面的三个顶点，按底面/其它面分开写。 */
    private static double[] cellTri(int side, int cell, double d, double seam) {
        if (cell == 0) {
            if (side == 0) {
                // 底面镜像：(0,0) (1,0) (1,1)
                return new double[]{d + seam, d, 1 - d, d, 1 - d, 1 - d - seam};
            }
            // 其它面：(0,0) (1,1) (1,0)
            return new double[]{d + seam, d, 1 - d, 1 - d - seam, 1 - d, d};
        }
        if (side == 0) {
            // 底面：(0,0) (1,1) (0,1)
            return new double[]{d, d + seam, 1 - d - seam, 1 - d, d, 1 - d};
        }
        // 其它面：(0,0) (0,1) (1,1)
        return new double[]{d, d + seam, d, 1 - d, 1 - d - seam, 1 - d};
    }

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelID, RenderBlocks rb) {
        if (BlockCustomPanel.BLANK == null) {
            return;
        }
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setTranslation(-0.5D, -0.5D, -0.5D);
        t.setBrightness(0xF000F0);
        for (int side = 0; side < 6; side++) {
            t.setColorOpaque_F(SHADE[side], SHADE[side], SHADE[side]);
            t.setNormal((float) NX[side], (float) NY[side], (float) NZ[side]);
            double[] l = LOOP[side];
            for (int i = 0; i < 4; i++) {
                double u = l[i * 2];
                double v = l[i * 2 + 1];
                vtx(t, side, 0.0D, 0.0D, 0.0D, u, v, uvU(BlockCustomPanel.BLANK, u),
                        uvV(BlockCustomPanel.BLANK, v));
            }
        }
        t.setTranslation(0.0D, 0.0D, 0.0D);
        t.draw();
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z,
                                    Block block, int modelId, RenderBlocks rb) {
        if (!(block instanceof BlockCustomPanel)) {
            return false;
        }
        IIcon blank = BlockCustomPanel.BLANK;
        if (blank == null) {
            return false;
        }
        Tessellator t = Tessellator.instance;
        TileEntity te = world.getTileEntity(x, y, z);
        TileCustomPanel tp = te instanceof TileCustomPanel ? (TileCustomPanel) te : null;

        // 整块的亮度：取这一格自己的光。逐面取邻居会算出"贴墙那一面全黑"，
        // 而那一面本来就看不见，白算一遍还容易出别的岔子。
        int light = world.getLightBrightnessForSkyBlocks(x, y, z, block.getLightValue());

        for (int side = 0; side < 6; side++) {
            // 被邻居挡住的面不画。定制板是满格不透明块，贴墙时能省掉一半以上。
            if (!block.shouldSideBeRendered(world, x + adjX(side), y + adjY(side),
                    z + adjZ(side), side)) {
                continue;
            }
            float s = SHADE[side];

            // ---- 第一遍：底板（空白板的整面：边框 + 倒角 + 缝 + 中性中心）----
            t.setBrightness(light);
            t.setColorOpaque_F(s, s, s);
            t.setNormal((float) NX[side], (float) NY[side], (float) NZ[side]);
            double[] l = LOOP[side];
            for (int i = 0; i < 4; i++) {
                double u = l[i * 2];
                double v = l[i * 2 + 1];
                vtx(t, side, x, y, z, u, v, uvU(blank, u), uvV(blank, v));
            }
            if (tp == null) {
                continue;
            }

            // ---- 第二遍：两格材质，各画一个三角形 ----
            for (int c = 0; c < PanelData.CELLS; c++) {
                if (!tp.data().filled(c)) {
                    continue;
                }
                boolean wantGlow = tp.data().glow(c);
                IIcon icon = wantGlow ? tp.icon(c, true) : tp.icon(c, false);
                // 没登记发光图的材质：勾了发光也只能用原图 + 顶点提亮
                if (icon == null) {
                    icon = tp.icon(c, false);
                }
                if (icon == null) {
                    continue;
                }
                float inset = PanelMaterials.inset(tp.data().name(c), tp.data().meta(c));
                // 提亮只作用在这一格：把 lightmap 顶满，顶点色仍是本面的方向明暗
                t.setBrightness(wantGlow && !tp.hasGlowIcon(c) ? 0xF000F0 : light);
                t.setColorOpaque_F(s, s, s);
                t.setNormal((float) NX[side], (float) NY[side], (float) NZ[side]);
                double[] tri = cellTri(side, c, D, SEAM);
                for (int i = 0; i < 3; i++) {
                    double u = tri[i * 2];
                    double v = tri[i * 2 + 1];
                    vtx(t, side, x, y, z, u, v,
                            uvU(icon, mat(u, inset)), uvV(icon, mat(v, inset)));
                }
            }
        }
        // 亮度是 Tessellator 的粘性状态，收尾还回本格的正常值，别影响后面画的方块
        t.setBrightness(light);
        return true;
    }

    /** 格子坐标 [D,1-D] -> 材质 UV [inset,1-inset]。带边框的材质取样时让开一圈。 */
    private static double mat(double t, double inset) {
        return inset + (t - D) / (1.0D - 2.0D * D) * (1.0D - 2.0D * inset);
    }

    private static int adjX(int side) {
        return side == 4 ? -1 : (side == 5 ? 1 : 0);
    }

    private static int adjY(int side) {
        return side == 0 ? -1 : (side == 1 ? 1 : 0);
    }

    private static int adjZ(int side) {
        return side == 2 ? -1 : (side == 3 ? 1 : 0);
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return structura.StructuraRender.CUSTOM;
    }

    // ------------------------------------------------------------ 顶点
    private static void vtx(Tessellator t, int side, double x, double y, double z,
                            double u, double v, float uu, float vv) {
        double px;
        double py;
        double pz;
        switch (side) {
            case 0:
                px = x + u;
                py = y;
                pz = z + v;
                break;
            case 1:
                px = x + u;
                py = y + 1.0D;
                pz = z + v;
                break;
            case 2:
                px = x + 1.0D - u;
                py = y + 1.0D - v;
                pz = z;
                break;
            case 3:
                px = x + u;
                py = y + 1.0D - v;
                pz = z + 1.0D;
                break;
            case 4:
                px = x;
                py = y + 1.0D - v;
                pz = z + u;
                break;
            default:
                px = x + 1.0D;
                py = y + 1.0D - v;
                pz = z + 1.0D - u;
                break;
        }
        t.addVertexWithUV(px + NX[side] * EPS, py + NY[side] * EPS, pz + NZ[side] * EPS, uu, vv);
    }

    private static float uvU(IIcon icon, double u) {
        return icon.getMinU() + (float) u * (icon.getMaxU() - icon.getMinU());
    }

    private static float uvV(IIcon icon, double v) {
        return icon.getMinV() + (float) v * (icon.getMaxV() - icon.getMinV());
    }
}
