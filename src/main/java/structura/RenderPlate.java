package structura;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * 金属框蜂窝板渲染器。
 * <p>
 * 六个面交给原版 {@link RenderBlocks#renderStandardBlock} 画（光照、AO、邻居剔除都复用它），
 * 这里只额外叠一圈凸起的金属框。
 * <p>
 * 剖面：<b>外缘贴面（高 0）→ 向内 2px 斜坡抬到 1px → 内缘直接收在板面上方</b>。
 * 相邻两块的框在分界处各自降到 0，合成一道 V 形凹缝，所以不能用平面条：
 * 平面条会在同一个高度上叠两层，深度相同 → 闪。
 * <p>
 * <b>拐角必须对拼（mitre）。</b>早期把每个面拆成「两条通长 + 两条让位」的梯形，
 * 长边在角上已经是满高、短边才刚从 0 起，两边高度对不上，角上是一个真实的缺口。
 * 现在每个角拆成两个三角形，斜缝从外角连到内角，四条边带只负责 W..1-W 这一段，
 * 高度在共享边上严格相等 —— 一圈框闭合，没有针眼。
 * <p>
 * <b>侧面编号必须按 MC 的来</b>：{@code 0=-Y 1=+Y 2=-Z 3=+Z 4=-X 5=+X}，
 * 法线轴依次是 {@code y,y,z,z,x,x}。早期写的 {@code d >> 1} 得到 {@code x,x,y,y,z,z}，
 * 整整错开一根轴：底面那圈画到了 −X 面、顶面那圈画到了 +X 面，真正朝天的顶面永远没框，
 * 铺成地板后看上去就是「一块框都没有」。
 */
public class RenderPlate implements ISimpleBlockRenderingHandler {

    /** 框宽 2/16 格 */
    private static final double FW = 0.125;

    /** 框抬起的量 1/16 格。太小读不出型材，太大挡住蜂窝。 */
    private static final double FH = 0.0625;

    @Override
    public int getRenderId() {
        return BlockPlate.RENDER_ID;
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
        if (!(block instanceof BlockPlate) || modelId != BlockPlate.RENDER_ID) {
            return false;
        }
        BlockPlate plate = (BlockPlate) block;

        // renderAllFaces 没有 getter，这里直接压成 false：走 ISBRH 时它本来就该是 false，
        // 万一被上一次切面渲染留在 true，六个面会全部铺出来，相邻两块立刻同面打架。
        renderer.setRenderAllFaces(false);
        renderer.setRenderBounds(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);
        renderer.renderStandardBlock(block, x, y, z);

        Tessellator t = Tessellator.instance;
        t.setBrightness(world.getLightBrightnessForSkyBlocks(x, y, z, 0));
        for (int d = 0; d < 6; d++) {
            // 这一面被邻居挡住就整面不发：框在面外 1px，压在方块里没有意义，
            // 而且会跟邻居的贴面同深度闪。
            if (!block.shouldSideBeRendered(world, x, y, z, d)) {
                continue;
            }
            frame(t, plate, world, x, y, z, d);
        }
        return true;
    }

    /** MC 侧面编号 → 该面的法线轴。0=−Y 1=+Y → y；2=−Z 3=+Z → z；4=−X 5=+X → x。 */
    private static int axisOf(int d) {
        return d < 2 ? 1 : (d < 4 ? 2 : 0);
    }

    /** 原版六个面的亮度系数：底面 0.5、顶面 1.0、南北 0.8、东西 0.6。 */
    private static float shadeOf(int ca, boolean pos) {
        if (ca == 0) {
            return 0.60F;
        }
        if (ca == 1) {
            return pos ? 1.00F : 0.50F;
        }
        return 0.80F;
    }

    private void frame(Tessellator t, BlockPlate plate, IBlockAccess world,
                       int bx, int by, int bz, int d) {
        int ca = axisOf(d);
        boolean pos = (d & 1) != 0;
        int p = (ca + 1) % 3;
        int q = (ca + 2) % 3;
        float shade = shadeOf(ca, pos);

        // 满框变体恒画四条；仅外框变体只在这条边外面没有同族板时才画
        boolean bp0 = plate.perBlock() || !plateAt(world, bx, by, bz, p, -1);
        boolean bp1 = plate.perBlock() || !plateAt(world, bx, by, bz, p, 1);
        boolean bq0 = plate.perBlock() || !plateAt(world, bx, by, bz, q, -1);
        boolean bq1 = plate.perBlock() || !plateAt(world, bx, by, bz, q, 1);

        final double W = FW;
        final double I = 1.0 - FW;
        IIcon icon = plate.frameIcon();
        t.setColorOpaque_F(shade, shade, shade);

        // ---- 四条边带：只负责 W..I 这一段，角让给 mitre ----
        if (bq0) {
            quad(t, icon, ca, pos, p, q, bx, by, bz,
                    new double[]{W, I, I, W}, new double[]{0, 0, W, W},
                    new double[]{0, 0, 1, 1},
                    new double[]{W, I, I, W}, new double[]{0, 0, 1, 1});
        }
        if (bq1) {
            quad(t, icon, ca, pos, p, q, bx, by, bz,
                    new double[]{W, I, I, W}, new double[]{I, I, 1, 1},
                    new double[]{1, 1, 0, 0},
                    new double[]{W, I, I, W}, new double[]{1, 1, 0, 0});
        }
        if (bp0) {
            quad(t, icon, ca, pos, p, q, bx, by, bz,
                    new double[]{0, 0, W, W}, new double[]{W, I, I, W},
                    new double[]{0, 0, 1, 1},
                    new double[]{W, I, I, W}, new double[]{0, 0, 1, 1});
        }
        if (bp1) {
            quad(t, icon, ca, pos, p, q, bx, by, bz,
                    new double[]{I, I, 1, 1}, new double[]{W, I, I, W},
                    new double[]{1, 1, 0, 0},
                    new double[]{W, I, I, W}, new double[]{1, 1, 0, 0});
        }

        // ---- 四个角 ----
        // corner(ps,qs) 只看它相邻的两条边带：bp = "p 方向那条框画不画"，bq 同理。
        corner(t, icon, ca, pos, p, q, bx, by, bz, 0, 0, bp0, bq0);
        corner(t, icon, ca, pos, p, q, bx, by, bz, 1, 0, bp1, bq0);
        corner(t, icon, ca, pos, p, q, bx, by, bz, 0, 1, bp0, bq1);
        corner(t, icon, ca, pos, p, q, bx, by, bz, 1, 1, bp1, bq1);
    }

    /**
     * 一个角，三种情况：
     * <ul>
     *   <li><b>两侧都有框</b> —— 斜接（mitre）：斜缝从外角连到内角，两片三角形；</li>
     *   <li><b>只有 q 侧</b> —— q 带沿 p 方向直线延伸到角上（高度仍只看 q）；</li>
     *   <li><b>只有 p 侧</b> —— p 带沿 q 方向直线延伸。</li>
     * </ul>
     * 第二种最要紧：两块并排时，每块的「外侧边」在接缝处各有一个角。如果两边都做斜接，
     * 两个斜接背靠背，外框在一整条直边上会显出两个凹口；只有一侧有框时按直线延伸，
     * 整圈框才是连续的一条。
     */
    private void corner(Tessellator t, IIcon icon, int ca, boolean pos, int p, int q,
                        int bx, int by, int bz, int ps, int qs, boolean bp, boolean bq) {
        if (!bp && !bq) {
            return;
        }
        double I = 1.0 - FW;
        double op = ps;
        double oq = qs;
        double ep = ps == 0 ? FW : I;
        double eq = qs == 0 ? FW : I;

        if (bp && bq) {
            // 斜接：O(0) → A(ep,oq)(0) → W(ep,eq)(1) → B(op,eq)(0)，斜缝 O-W
            quad(t, icon, ca, pos, p, q, bx, by, bz,
                    new double[]{op, ep, ep, ep}, new double[]{oq, oq, eq, eq},
                    new double[]{0, 0, 1, 1},
                    new double[]{op, ep, ep, ep}, new double[]{0, 0, 1, 1});
            quad(t, icon, ca, pos, p, q, bx, by, bz,
                    new double[]{op, ep, op, op}, new double[]{oq, eq, eq, eq},
                    new double[]{0, 1, 0, 0},
                    new double[]{op, ep, op, op}, new double[]{0, 1, 0, 0});
        } else if (bq) {
            // 只有 q 带：沿 p 方向把它延长到角上，高度只看 q
            quad(t, icon, ca, pos, p, q, bx, by, bz,
                    new double[]{op, ep, ep, op}, new double[]{oq, oq, eq, eq},
                    new double[]{0, 0, 1, 1},
                    new double[]{op, ep, ep, op}, new double[]{0, 0, 1, 1});
        } else {
            // 只有 p 带：沿 q 方向延长
            quad(t, icon, ca, pos, p, q, bx, by, bz,
                    new double[]{op, op, ep, ep}, new double[]{oq, eq, eq, oq},
                    new double[]{0, 0, 1, 1},
                    new double[]{oq, eq, eq, oq}, new double[]{0, 0, 1, 1});
        }
    }

    /**
     * 发一个四边形。pp/qq 是面内两轴的坐标，hh 是抬起系数（0=贴面，1=FH），
     * (uu,vv) 是 0..16 的贴图坐标。绕序按 (p,q) 平面叉积自动校正，
     * 保证从 +ca 侧（pos=true）看是逆时针。
     */
    private void quad(Tessellator t, IIcon icon, int ca, boolean pos, int p, int q,
                      int bx, int by, int bz,
                      double[] pp, double[] qq, double[] hh,
                      double[] uu, double[] vv) {
        double s = pos ? 1.0 : 0.0;
        double ns = pos ? 1.0 : -1.0;
        double[][] v = new double[4][3];
        for (int i = 0; i < 4; i++) {
            v[i][ca] = s + ns * FH * hh[i];
            v[i][p] = pp[i];
            v[i][q] = qq[i];
        }

        double e1p = v[1][p] - v[0][p];
        double e1q = v[1][q] - v[0][q];
        double e2p = v[3][p] - v[0][p];
        double e2q = v[3][q] - v[0][q];
        double cr = e1p * e2q - e1q * e2p;
        if ((cr > 0.0) != pos) {
            double[] tv = v[1];
            v[1] = v[3];
            v[3] = tv;
            double tu = uu[1];
            uu[1] = uu[3];
            uu[3] = tu;
            double tvv = vv[1];
            vv[1] = vv[3];
            vv[3] = tvv;
        }

        for (int i = 0; i < 4; i++) {
            t.addVertexWithUV(bx + v[i][0], by + v[i][1], bz + v[i][2],
                    icon.getInterpolatedU(uu[i] * 16.0), icon.getInterpolatedV(vv[i] * 16.0));
        }
    }

    private static boolean plateAt(IBlockAccess w, int x, int y, int z, int axis, int dir) {
        if (axis == 0) {
            x += dir;
        } else if (axis == 1) {
            y += dir;
        } else {
            z += dir;
        }
        return w.getBlock(x, y, z) instanceof BlockPlate;
    }
}
