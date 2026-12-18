package structura;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.common.FMLLog;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import structura.ctm.CtmEdge;
import structura.ctm.WearIcons;
import structura.decor.DecorData;
import structura.decor.DecorExtra;
import structura.decor.TileDecor;

/**
 * ⚠️ <b>0.14.5 起已停用</b>：{@link BlockPanel} 改成覆写
 * {@code getIcon(IBlockAccess, x, y, z, side)} 返回 {@link structura.render.QuadrantIcon}，
 * 由原版 {@code renderStandardBlock}（含 AO）负责画。这个类保留只为能一键回退，
 * 不再被任何方块引用，也就不会被调用。
 *
 * <h3>它当初的前提是错的</h3>
 * 下面写着"取图标靠 {@code block.getIcon(side, meta)}，不带坐标，所以只能自己逐面手画" ——
 * 1.7.10 的 {@code Block} <b>有</b>带坐标的重载 {@code getIcon(IBlockAccess, int, int, int, int)}，
 * 原版 {@code RenderBlocks.getBlockIcon(block, access, x, y, z, side)} 走的就是它。
 * 走那条路既不用碰 {@code RenderBlocks.enableAO}，也不用碰 {@code overrideBlockTexture}
 * 和 MyCTMLib 对 {@code renderFaceYNeg} 的 redirect。详见 {@link BlockPanel} 的类注释。
 *
 * <h3>为什么自建渲染器会黑（踩坑记录，保留供查）</h3>
 * 无缝大板的渲染器。
 *
 * <h3>为什么当初没能复用 {@link BlockBRenderer}</h3>
 * 那个走的是 {@code renderStandardBlock}，它取图标靠 {@code block.getIcon(side, meta)} ——
 * <b>不带坐标</b>，所以每格拿到的是同一张图，画出来就是 1×1 重复。
 * 大板的全部意义在于"按世界坐标取大图的某一象限"，只能在拿得到坐标的地方逐面手画。
 *
 * <h3>为什么是"手写顶点"而不是调 {@code rb.renderFaceXxx}</h3>
 * 这里踩过一个大坑：0.14.1～0.14.3 一直用 {@code rb.renderFaceYPos(...)} 等原版方法画，
 * 实机上整个方块是<b>纯黑</b>（面内 RGB 1–4，周边地面 14–26，没有任何纹理）。
 * 查下来 {@code renderFaceXxx} 在发每个顶点之前会看 {@code RenderBlocks.enableAO}：
 *
 * <pre>
 * if (this.enableAO) {                              // private 字段
 *     t.setColorOpaque_F(colorRedTopLeft, ...);     // 12 个只有 AO 方法才填的字段
 *     t.setBrightness(brightnessTopLeft);
 * } else {
 *     // 什么都不设 —— 交给调用方
 * }
 * </pre>
 *
 * {@code RenderBlocks} 是全局单例，{@code enableAO} 会被上一个走 AO 的方块设成 true
 * 然后一直留着。试过用 {@code renderStandardBlockWithColorMultiplier}（它第一行就是
 * {@code enableAO = false}）做"守卫"，把 render bounds 压成全零再调一次、靠退化面拿副作用
 * —— 实机仍然黑。
 *
 * <p>所以改成<b>自己发顶点</b>：{@code addVertexWithUV} 直接读 {@code Tessellator} 当前的
 * 颜色 / 亮度字段，中间没有任何 {@code RenderBlocks} 的代码插手，也就没有
 * {@code enableAO}、没有 {@code overrideBlockTexture}、没有 MyCTMLib 对
 * {@code renderFaceYNeg} 的 {@code @Redirect}。
 * 顶点顺序是照着 1.7.10 的 {@code RenderBlocks.renderFaceXxx} 源码逐行搬的
 * （每个面都取"顶、底"两套 UV 里跟 {@code renderMin/Max} 对得上的那一套），
 * 所以贴图方向与走原版路径时完全一致。
 *
 * <h3>象限怎么配到面上</h3>
 * 每个面都有自己的两个切向轴，象限必须按<b>这两个轴</b>取，不能一律用 {@code (x, z)}：
 * <ul>
 *   <li>顶 / 底：u=x、v=z</li>
 *   <li>南 / 北：u=x、v=y</li>
 *   <li>东 / 西：u=z、v=y</li>
 * </ul>
 * 用错轴的话，竖直墙面上的纹理会沿高度方向重复，一眼就看出是拼的。
 *
 * <h3>光照</h3>
 * 没有 AO。大板用在平整的大面墙上，AO 的收益本来就小。这里用原版关 AO 时的
 * 方向系数（下 0.5 / 上 1.0 / 南北 0.8 / 东西 0.6）+ 该格亮度，和
 * {@code BlockFrameRenderer} 一致。
 */
public class PanelRenderer implements ISimpleBlockRenderingHandler {

    /** 原版关 AO 时的方向明暗：下 / 上 / 北 / 南 / 西 / 东。 */
    private static final float[] SHADE = {0.5F, 1.0F, 0.8F, 0.8F, 0.6F, 0.6F};

    private final float[] tint = new float[3];

    /** 一次性诊断开关：第一次画大板时往日志打一行，定位"黑块"用。 */
    private static boolean diagDone;

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelID, RenderBlocks rb) {
        IIcon icon = block.getIcon(2, meta);
        if (icon == null) {
            return;
        }
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setTranslation(-0.5D, -0.5D, -0.5D);
        // 物品栏不需要世界光照，给原版"火把亮度"就够；颜色纯白，染色在背包里没有意义。
        t.setBrightness(0xF000F0);
        for (int side = 0; side < 6; side++) {
            emitFace(t, icon, side, 0, 0, 0.0D, 0.0D, 0.0D, 1.0F, 1.0F, 1.0F);
        }
        t.setTranslation(0.0D, 0.0D, 0.0D);
        t.draw();
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z,
                                    Block block, int modelId, RenderBlocks rb) {
        if (!(block instanceof BlockPanel)) {
            return false;
        }
        BlockPanel bp = (BlockPanel) block;
        int meta = world.getBlockMetadata(x, y, z);

        int data = 0;
        int extra = 0;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileDecor) {
            TileDecor td = (TileDecor) te;
            data = td.data();
            extra = td.extra();
        }

        diagnose(bp, meta, data, extra, x, y, z);

        Tessellator t = Tessellator.instance;
        int light = world.getLightBrightnessForSkyBlocks(x, y, z, block.getLightValue());
        t.setBrightness(light);

        float rs = redstoneFactor(world, x, y, z, extra);

        // ---- 第一遍：大板的六个面，逐面按切向轴取象限 ----
        DecorData.bodyTint(data, tint);
        for (int side = 0; side < 6; side++) {
            IIcon base = bp.getIcon(side, meta);
            if (base == null) {
                continue;
            }
            // 象限必须按该面的两个切向轴取：顶/底 (x,z)、南北 (x,y)、东西 (z,y)
            int qx;
            int qz;
            switch (side) {
                case 0:
                case 1:
                    qx = x;
                    qz = z;
                    break;
                case 2:
                case 3:
                    qx = x;
                    qz = y;
                    break;
                default:
                    qx = z;
                    qz = y;
                    break;
            }
            float s = SHADE[side] * rs;
            emitFace(t, base, side, qx, qz, x, y, z, tint[0] * s, tint[1] * s, tint[2] * s);
        }

        // ---- 第二遍：灯条（全局那套，白灯条 + 装饰色）----
        int style = DecorData.style(data);
        if (style != DecorData.STYLE_NONE) {
            IIcon edge = CtmEdge.edge(style, 0, DecorExtra.flow(extra),
                    DecorExtra.edgeWidth(extra), DecorExtra.hazardAlpha(extra));
            if (edge != null) {
                DecorData.edgeTint(data, tint);
                // 警戒线的两色要成对判（判据见 DecorExtra.hazardPair）
                int hazB = 0;
                if (style == DecorData.STYLE_HAZARD) {
                    int[] pair = DecorExtra.hazardPair(DecorData.rgb(data), extra);
                    DecorData.tintRgb(pair[0], tint);
                    hazB = pair[1];
                }
                for (int side = 0; side < 6; side++) {
                    float s = SHADE[side] * rs;
                    emitFace(t, edge, side, 0, 0, x, y, z,
                            tint[0] * s, tint[1] * s, tint[2] * s);
                }
                // 警戒线第二色：大板自己发顶点，直接再发一遍六个面就行
                if (style == DecorData.STYLE_HAZARD) {
                    IIcon second = CtmEdge.edgeB(style, 0, DecorExtra.flow(extra),
                            DecorExtra.edgeWidth(extra), DecorExtra.hazardAlpha(extra));
                    if (second != null) {
                        DecorData.tintRgb(hazB, tint);
                        for (int side = 0; side < 6; side++) {
                            float s = SHADE[side] * rs;
                            emitFace(t, second, side, 0, 0, x, y, z,
                                    tint[0] * s, tint[1] * s, tint[2] * s);
                        }
                    }
                }
            }
        }

        // ---- 第三遍：印记 ----
        // 印记已有完整的面窗口，不再切大板象限。
        // 大板是自己发顶点的，所以直接问 WearIcons 要图，不经过 Block.getIcon。
        // 有效类型（含类型页）—— 见 DecorExtra.effType 的说明
        int wear = DecorExtra.effTypeOf(extra, DecorExtra.filmAt(world, x, y, z));
        int wearK = DecorExtra.wearStrength(extra);
        if (wear != DecorExtra.WEAR_NONE && wearK > 0
                && !(wear == DecorExtra.WEAR_WATER && WearIcons.filmByTesr)) {
            for (int side = 0; side < 6; side++) {
                IIcon w = WearIcons.iconAt(world, x, y, z, side, wear, wearK);
                if (w == null) {
                    continue;
                }
                float s = SHADE[side] * rs;
                emitFace(t, w, side, -1, -1, x, y, z, s, s, s);
            }
        }
        return true;
    }

    /**
     * 发一个满格的面。
     *
     * <p>顶点顺序照搬 1.7.10 {@code RenderBlocks.renderFaceYPos} 等六个方法里
     * {@code enableAO == false} 的那条分支（顶点表已逐行核对过源码）。
     * UV 走 {@link #quadU}/{@link #quadV}，把 0..16 映射到"第 q 个象限"，
     * 与原来 {@code QuadrantIcon} 的数学完全一致。
     */
    private void emitFace(Tessellator t, IIcon icon, int side, int qx, int qz,
                          double x, double y, double z, float r, float g, float b) {
        float u0 = qx < 0 ? icon.getMinU() : quadU(icon, qx, 0.0D);
        float u1 = qx < 0 ? icon.getMaxU() : quadU(icon, qx, 16.0D);
        float v0 = qz < 0 ? icon.getMinV() : quadV(icon, qz, 0.0D);
        float v1 = qz < 0 ? icon.getMaxV() : quadV(icon, qz, 16.0D);

        double x0 = x;
        double x1 = x + 1.0D;
        double y0 = y;
        double y1 = y + 1.0D;
        double z0 = z;
        double z1 = z + 1.0D;

        t.setColorOpaque_F(r, g, b);
        switch (side) {
            case 0: // 下
                t.setNormal(0.0F, -1.0F, 0.0F);
                t.addVertexWithUV(x0, y0, z1, u0, v1);
                t.addVertexWithUV(x0, y0, z0, u0, v0);
                t.addVertexWithUV(x1, y0, z0, u1, v0);
                t.addVertexWithUV(x1, y0, z1, u1, v1);
                break;
            case 1: // 上
                t.setNormal(0.0F, 1.0F, 0.0F);
                t.addVertexWithUV(x1, y1, z1, u1, v1);
                t.addVertexWithUV(x1, y1, z0, u1, v0);
                t.addVertexWithUV(x0, y1, z0, u0, v0);
                t.addVertexWithUV(x0, y1, z1, u0, v1);
                break;
            case 2: // 北（-Z）
                t.setNormal(0.0F, 0.0F, -1.0F);
                t.addVertexWithUV(x0, y1, z0, u1, v0);
                t.addVertexWithUV(x1, y1, z0, u0, v0);
                t.addVertexWithUV(x1, y0, z0, u0, v1);
                t.addVertexWithUV(x0, y0, z0, u1, v1);
                break;
            case 3: // 南（+Z）
                t.setNormal(0.0F, 0.0F, 1.0F);
                t.addVertexWithUV(x0, y1, z1, u0, v0);
                t.addVertexWithUV(x0, y0, z1, u0, v1);
                t.addVertexWithUV(x1, y0, z1, u1, v1);
                t.addVertexWithUV(x1, y1, z1, u1, v0);
                break;
            case 4: // 西（-X）
                t.setNormal(-1.0F, 0.0F, 0.0F);
                t.addVertexWithUV(x0, y1, z1, u1, v0);
                t.addVertexWithUV(x0, y1, z0, u0, v0);
                t.addVertexWithUV(x0, y0, z0, u0, v1);
                t.addVertexWithUV(x0, y0, z1, u1, v1);
                break;
            default: // 东（+X）
                t.setNormal(1.0F, 0.0F, 0.0F);
                t.addVertexWithUV(x1, y0, z1, u0, v1);
                t.addVertexWithUV(x1, y0, z0, u1, v1);
                t.addVertexWithUV(x1, y1, z0, u1, v0);
                t.addVertexWithUV(x1, y1, z1, u0, v0);
                break;
        }
    }

    /** 0..16 映射到"第 q 个象限"的 u（q 取 0..3）。 */
    private static float quadU(IIcon icon, int q, double p) {
        double t = (p * 0.0625D + (q & 3)) * 0.25D;
        return icon.getMinU() + (float) t * (icon.getMaxU() - icon.getMinU());
    }

    /** 0..16 映射到"第 q 个象限"的 v（q 取 0..3）。 */
    private static float quadV(IIcon icon, int q, double p) {
        double t = (p * 0.0625D + (q & 3)) * 0.25D;
        return icon.getMinV() + (float) t * (icon.getMaxV() - icon.getMinV());
    }

    private float redstoneFactor(IBlockAccess world, int x, int y, int z, int extra) {
        if (!DecorExtra.redstone(extra) || !(world instanceof World)) {
            return 1.0F;
        }
        int p;
        try {
            p = ((World) world).getStrongestIndirectPower(x, y, z);
        } catch (Throwable ignored) {
            return 1.0F;
        }
        if (DecorExtra.invert(extra)) {
            p = 15 - p;
        }
        return 0.12F + 0.88F * (Math.min(15, Math.max(0, p)) / 15.0F);
    }

    /**
     * 一次性诊断。只在第一次画大板时写一行到日志，用来区分"绘制没发生"和"图标的 UV 是坏的"。
     *
     * <p>判读：{@code w=0 h=0} 说明这个 sprite 没被 {@code initSprite} 处理过，
     * 它的 {@code minU..maxU} 全是 0 —— 那样所有顶点都会采到图集同一个像素，
     * 画出来就是一块纯色（通常是黑）。
     */
    private void diagnose(BlockPanel bp, int meta, int data, int extra, int x, int y, int z) {
        if (diagDone) {
            return;
        }
        diagDone = true;
        try {
            IIcon b = bp.getIcon(0, meta);
            FMLLog.info("[Structura] 大板渲染诊断（只打印一次） x=%d y=%d z=%d meta=%d data=%d extra=%d PANEL=%d",
                    Integer.valueOf(x), Integer.valueOf(y), Integer.valueOf(z),
                    Integer.valueOf(meta), Integer.valueOf(data), Integer.valueOf(extra),
                    Integer.valueOf(StructuraRender.PANEL));
            if (b == null) {
                FMLLog.info("  主体图标 = null  ← 六个面都会被跳过，方块是空的");
            } else {
                FMLLog.info("  主体图标 class=%s name=%s w=%d h=%d U[%f..%f] V[%f..%f]",
                        b.getClass().getName(), b.getIconName(),
                        Integer.valueOf(b.getIconWidth()), Integer.valueOf(b.getIconHeight()),
                        Float.valueOf(b.getMinU()), Float.valueOf(b.getMaxU()),
                        Float.valueOf(b.getMinV()), Float.valueOf(b.getMaxV()));
                FMLLog.info("  象限 UV qx=1 → U[%f..%f]，跨度=%f（应约为整图 1/4）",
                        Float.valueOf(quadU(b, 1, 0.0D)), Float.valueOf(quadU(b, 1, 16.0D)),
                        Float.valueOf(quadU(b, 1, 16.0D) - quadU(b, 1, 0.0D)));
            }
        } catch (Throwable t) {
            FMLLog.info("[Structura] 大板渲染诊断自身出错: " + t);
        }
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return StructuraRender.PANEL;
    }
}
