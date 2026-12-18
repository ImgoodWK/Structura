package structura.ctm;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import structura.decor.DecorExtra;
import structura.render.OilFilm;

/** The atlas supplies the final silhouette, including its opacity and holes.
 * Keep RenderBlocks for chunk capture. Only the optional view-dependent film
 * needs per-vertex colours. */
public final class WearMesh {
    public static final int GRID = Math.min(64, Math.max(2,
            Integer.getInteger("structura.wear.grid", 32)));
    static final double EOUT = 0.0015D;
    private static final float[] SHADE = {0.5F, 1.0F, 0.8F, 0.8F, 0.6F, 0.6F};
    private static final int[] DX = {0, 0, 0, 0, -1, 1};
    private static final int[] DY = {-1, 1, 0, 0, 0, 0};
    private static final int[] DZ = {0, 0, -1, 1, 0, 0};
    private static final double[] OAA = {1, 1, 0, 0};
    private static final double[] OBA = {0, 1, 1, 0};
    private static final double[] OAB = {0, 0, 1, 1};
    private static final double[] OBB = {0, 1, 1, 0};

    private WearMesh() {}

    public static boolean emit(RenderBlocks rb, Block block, IBlockAccess world,
                               int x, int y, int z, int type, int strength,
                               float r, float g, float b) {
        if (world == null || !WearCut.known(type)) return false;
        double mnx = rb.renderMinX, mny = rb.renderMinY, mnz = rb.renderMinZ;
        double mxx = rb.renderMaxX, mxy = rb.renderMaxY, mxz = rb.renderMaxZ;
        boolean mirror = rb.field_152631_f;
        boolean any = false;
        try {
            // Vanilla otherwise mirrors each clipped strip separately on north and east.
            rb.field_152631_f = true;
            for (int side = 0; side < 6; side++) {
                if (!block.shouldSideBeRendered(world, x + DX[side], y + DY[side], z + DZ[side], side))
                    continue;
                IIcon ic = WearIcons.iconAt(world, x, y, z, side, type, strength);
                if (ic == null) continue;
                any = true;
                shade(side, r, g, b);
                bounds0(rb, side, 0, 0, 1, 1, mnx, mny, mnz, mxx, mxy, mxz, EOUT);
                renderFace(rb, block, x, y, z, side, ic);
            }
            return any;
        } finally {
            rb.field_152631_f = mirror;
            rb.setRenderBounds(mnx, mny, mnz, mxx, mxy, mxz);
        }
    }

    public static boolean emitTesr(RenderBlocks rb, Block block, IBlockAccess world,
                                   int x, int y, int z, int type, int strength, float r, float g, float b) {
        return emit(rb, block, world, x, y, z, type, strength, r, g, b);
    }

    public static boolean emitTesrOil(RenderBlocks rb, Block block, IBlockAccess world,
                                      int x, int y, int z, int type, int strength,
                                      double camX, double camY, double camZ) {
        if (world == null || !WearIcons.maskReady(type)) return false;
        Tessellator t = Tessellator.instance;
        float[] rgb = new float[3];
        boolean any = false;
        for (int side = 0; side < 6; side++) {
            if (!block.shouldSideBeRendered(world, x + DX[side], y + DY[side], z + DZ[side], side))
                continue;
            IIcon ic = WearIcons.maskIcon(world, type, strength, side, x, y, z);
            if (ic == null) continue;
            any = true;
            boolean orderA = side == 0 || side == 3 || side == 4;
            double[] oa = orderA ? OAA : OAB, ob = orderA ? OBA : OBB;
            for (int i = 0; i < GRID; i++) {
                for (int j = 0; j < GRID; j++) {
                    for (int k = 0; k < 4; k++) {
                        double a = (i + oa[k]) / GRID, b = (j + ob[k]) / GRID;
                        double px = x + posX(rb, side, a, b), py = y + posY(rb, side, b);
                        double pz = z + posZ(rb, side, a, b);
                        OilFilm.color(px, py, pz, side, OilFilm.thickness(px, py, pz),
                                camX, camY, camZ, rgb);
                        t.setColorRGBA_F(rgb[0], rgb[1], rgb[2], 1);
                        t.addVertexWithUV(px, py, pz,
                                ic.getInterpolatedU((side == 2 || side == 5 ? 1 - a : a) * 16),
                                ic.getInterpolatedV((side >= 2 ? 1 - b : b) * 16));
                    }
                }
            }
        }
        return any;
    }

    static void boundsE(RenderBlocks rb, int side, double a0, double b0,
                        double a1, double b1, double e) {
        bounds0(rb, side, a0, b0, a1, b1, 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D, e);
    }

    private static void bounds0(RenderBlocks rb, int side,
                                double a0, double b0, double a1, double b1,
                                double mnx, double mny, double mnz,
                                double mxx, double mxy, double mxz, double e) {
        double x0 = mnx + (mxx - mnx) * a0;
        double x1 = mnx + (mxx - mnx) * a1;
        double y0 = mny + (mxy - mny) * b0;
        double y1 = mny + (mxy - mny) * b1;
        double z0 = mnz + (mxz - mnz) * a0;
        double z1 = mnz + (mxz - mnz) * a1;
        double zb0 = mnz + (mxz - mnz) * b0;
        double zb1 = mnz + (mxz - mnz) * b1;
        switch (side) {
            case 0:
                rb.setRenderBounds(x0, mny - e, zb0, x1, mny - e, zb1);
                break;
            case 1:
                rb.setRenderBounds(x0, mxy + e, zb0, x1, mxy + e, zb1);
                break;
            case 2:
                rb.setRenderBounds(x0, y0, mnz - e, x1, y1, mnz - e);
                break;
            case 3:
                rb.setRenderBounds(x0, y0, mxz + e, x1, y1, mxz + e);
                break;
            case 4:
                rb.setRenderBounds(mnx - e, y0, z0, mnx - e, y1, z1);
                break;
            default:
                rb.setRenderBounds(mxx + e, y0, z0, mxx + e, y1, z1);
                break;
        }
    }

    /**
     * 给这一面的顶点上色。
     *
     * <p>必须自己设：{@code RenderBlocks.renderFaceXxx} 只在 {@code enableAO == true}
     * 时才调 {@code setColorOpaque_F}/{@code setBrightness}（反编译确认，那两个调用
     * 都在 AO 分支里）。AO 关着的时候它<b>一个颜色都不设</b> —— 于是这一层会继承
     * 上一遍留下的颜色，六个面同一个明暗，看着像一块贴纸。
     */
    static void shade(int side, float r, float g, float b) {
        float s = SHADE[side];
        Tessellator.instance.setColorRGBA_F(r * s, g * s, b * s, 1.0F);
    }

    static void renderFace(RenderBlocks rb, Block block, int x, int y, int z,
                                   int side, IIcon ic) {
        switch (side) {
            case 0:
                rb.renderFaceYNeg(block, x, y, z, ic);
                break;
            case 1:
                rb.renderFaceYPos(block, x, y, z, ic);
                break;
            case 2:
                rb.renderFaceZNeg(block, x, y, z, ic);
                break;
            case 3:
                rb.renderFaceZPos(block, x, y, z, ic);
                break;
            case 4:
                rb.renderFaceXNeg(block, x, y, z, ic);
                break;
            default:
                rb.renderFaceXPos(block, x, y, z, ic);
                break;
        }
    }

    // ------------------------------------------------------------------ 面上的 (a,b) → 方块内偏移
    //   0 底  YNeg：位置 (a, 0, b)
    //   1 顶  YPos：位置 (a, 1, b)
    //   2 北  ZNeg：位置 (a, b, 0)
    //   3 南  ZPos：位置 (a, b, 1)
    //   4 西  XNeg：位置 (0, b, a)
    //   5 东  XPos：位置 (1, b, a)

    private static double posX(RenderBlocks rb, int side, double a, double b) {
        switch (side) {
            case 0:
            case 1:
            case 2:
            case 3:
                return rb.renderMinX + (rb.renderMaxX - rb.renderMinX) * a;
            case 4:
                return rb.renderMinX - EOUT;
            default:
                return rb.renderMaxX + EOUT;
        }
    }

    private static double posY(RenderBlocks rb, int side, double b) {
        switch (side) {
            case 0:
                return rb.renderMinY - EOUT;
            case 1:
                return rb.renderMaxY + EOUT;
            default:
                return rb.renderMinY + (rb.renderMaxY - rb.renderMinY) * b;
        }
    }

    private static double posZ(RenderBlocks rb, int side, double a, double b) {
        switch (side) {
            case 0:
            case 1:
                return rb.renderMinZ + (rb.renderMaxZ - rb.renderMinZ) * b;
            case 2:
                return rb.renderMinZ - EOUT;
            case 3:
                return rb.renderMaxZ + EOUT;
            default:
                return rb.renderMinZ + (rb.renderMaxZ - rb.renderMinZ) * a;
        }
    }
}
