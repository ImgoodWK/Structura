package structura;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import structura.ctm.BorderIcons;
import structura.ctm.MarkIcons;
import structura.ctm.WearIcons;
import structura.decor.DecorData;
import structura.decor.DecorExtra;
import structura.decor.DecorMark;
import structura.decor.TileDecor;
import structura.render.AoGuard;
import structura.render.GlFilm;

/**
 * 框架方块的渲染器。和 {@link BlockBRenderer} 同构（两遍绘制、同一个 Tessellator），
 * 但第一遍画的不是自己的图标，而是<b>被装进来的那个方块</b>的六个面。
 *
 * <h3>为什么第一遍不能用 renderStandardBlock</h3>
 * {@code renderStandardBlock} 会调 {@code block.getIcon(side, meta)} —— 拿到的永远是框架自己的
 * {@code frame_body}，而"这一格装的是什么"只有按坐标查方块实体才知道。
 * 所以这里手动逐面画：{@code RenderBlocks.renderFaceXxx} 只负责顶点与 UV，颜色和亮度由我们自己设。
 *
 * <h3>舍弃了什么</h3>
 * <b>没有 AO。</b>逐面 AO 需要按三邻居算四个顶点的遮蔽，那是原版一千多行 {@code renderStandardBlock}
 * 的活；框架的可见面永远朝空气，本来也贴不到墙角。这里用原版"关 AO"时的方案：
 * 每面一个固定方向系数（下 0.5 / 上 1.0 / 南北 0.8 / 东西 0.6）+ 该格的方块光照。
 * 代价是相邻框架块之间不会有转角阴影，换来的是代码能被一眼看懂。
 *
 * <h3>内嵌方块拿不到图标时</h3>
 * 有些方块（纯 TESR 渲染的、贴图放在私有图集的）{@code getIcon} 会返回 null 或抛异常。
 * 那个面就退回空框架的型材图，不至于整块变透明黑洞。六个面各自判断，坏一面不影响其余五面。
 */
public class BlockFrameRenderer implements ISimpleBlockRenderingHandler {

    /** 原版关 AO 时的方向明暗：下 / 上 / 北 / 南 / 西 / 东。 */
    private static final float[] SHADE = {0.5F, 1.0F, 0.8F, 0.8F, 0.6F, 0.6F};

    private final float[] tint = new float[3];
    /** 复用的六面图标槽，避免每方块每帧 new 数组。渲染是同步的，用完即弃。 */
    private final IIcon[] icons = new IIcon[6];

    // ------------------------------------------------------------ 物品栏
    @Override
    public void renderInventoryBlock(Block block, int meta, int modelID, RenderBlocks rb) {
        BlockFrame bf = (BlockFrame) block;
        IIcon body = bf.emptyIcon();
        IIcon edge = bf.edgeIcon(0, 1);
        Tessellator t = Tessellator.instance;
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        t.startDrawingQuads();
        t.setTranslation(-0.5D, -0.5D, -0.5D);
        for (int i = 0; i < 6; i++) {
            icons[i] = body;
        }
        drawFaces(rb, block, 0.0D, 0.0D, 0.0D, 1.0F, 1.0F, 1.0F, false);
        if (edge != null) {
            // 物品栏里直接给直线灯条，让人一眼看出"这玩意自带包边"
            rb.setOverrideBlockTexture(edge);
            drawFaces(rb, block, 0.0D, 0.0D, 0.0D, 1.0F, 1.0F, 1.0F, true);
            rb.clearOverrideBlockTexture();
        }
        t.setTranslation(0.0D, 0.0D, 0.0D);
        t.draw();
    }

    // ------------------------------------------------------------ 世界
    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z,
                                    Block block, int modelId, RenderBlocks rb) {
        if (!(block instanceof BlockFrame)) {
            return false;
        }
        BlockFrame bf = (BlockFrame) block;

        int data = 0;
        int extra = 0;
        int mark = 0;
        Block inner = null;
        int innerMeta = 0;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileDecor) {
            TileDecor td = (TileDecor) te;
            data = td.data();
            extra = td.extra();
            mark = td.mark();
            inner = td.innerBlock();
            innerMeta = td.innerMeta();
        }

        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        // drawFaces 是直接调 renderFaceXxx 的，而那一族方法在 enableAO 为真时会
        // 用 RenderBlocks 自己的 12 个 private 着色字段（默认全 0）覆盖掉
        // 下面设的颜色和亮度 —— 整块会画成纯黑。必须先显式关掉，见 AoGuard。
        AoGuard.off(rb, block, x, y, z);
        // 整块一个光照值。要逐面取邻居亮度的话，贴墙那一面会因为邻居格是被遮住的
        // 而变黑 —— 而那一面根本看不见，白算。这里给的是"这一格自己有多亮"。
        Tessellator.instance.setBrightness(
                world.getLightBrightnessForSkyBlocks(x, y, z, block.getLightValue()));

        // ---- 第一遍：内嵌方块的六个面 ----
        DecorData.bodyTint(data, tint);
        float r = tint[0];
        float g = tint[1];
        float b = tint[2];
        if (inner != null) {
            int c = renderColor(inner, innerMeta);
            r *= ((c >> 16) & 0xFF) / 255.0F;
            g *= ((c >> 8) & 0xFF) / 255.0F;
            b *= (c & 0xFF) / 255.0F;
            fillIcons(inner, innerMeta, bf);
        } else {
            IIcon empty = bf.emptyIcon();
            for (int i = 0; i < 6; i++) {
                icons[i] = empty;
            }
        }
        drawFaces(rb, block, x, y, z, r, g, b, false);

        // ---- 第二遍：边框（逐面掩码）----
        // 0.24.0 起和普通建材块统一：不再"一张满框图盖六面"，而是每个面各取一张。
        // 框架本来就是自己发六个面（drawFaces / renderFace），所以这里连
        // overrideBlockTexture 都不需要用 —— 每面的图标直接当参数传下去。
        int style = DecorData.style(data);
        if (style != DecorData.STYLE_NONE) {
            // 颜色恒定，浓度拆成"压亮度"（兜底）+ "常量 alpha"（真半透），
            // 原因见 DecorData.edgeDim / edgeAlpha
            float dim = DecorData.edgeDim(data);
            float a = DecorData.edgeAlpha(data);
            if (BorderIcons.ready()) {
                boolean haz = style == DecorData.STYLE_HAZARD;
                // 警戒线两色要成对判（判据见 DecorExtra.hazardPair）
                int[] pair = haz ? DecorExtra.hazardPair(DecorData.rgb(data), extra) : null;
                DecorData.edgeTint(data, tint);
                if (haz) {
                    DecorData.tintRgb(pair[0], tint);
                }
                boolean film = GlFilm.begin(a);
                BorderIcons.layer = 0;
                try {
                    drawBorderFaces(rb, block, world, x, y, z,
                            tint[0] * dim, tint[1] * dim, tint[2] * dim);
                    drawCornerFaces(rb, block, world, x, y, z,
                            tint[0] * dim, tint[1] * dim, tint[2] * dim);
                    // 警戒线第二色（互补斜纹），见 BlockBRenderer 里同段的说明
                    if (haz) {
                        BorderIcons.layer = 1;
                        DecorData.tintRgb(pair[1], tint);
                        drawBorderFaces(rb, block, world, x, y, z,
                                tint[0] * dim, tint[1] * dim, tint[2] * dim);
                        drawCornerFaces(rb, block, world, x, y, z,
                                tint[0] * dim, tint[1] * dim, tint[2] * dim);
                    }
                } finally {
                    // 三个 GL 状态全在 GlFilm 里成对复位，漏一个就是"后面所有方块半透明"
                    BorderIcons.layer = 0;
                    GlFilm.end(film);
                }
            } else {
                // ---- 兜底：满框路径 ----
                // 只在全局图集缺失时走到。没有 16 掩码可用，至少让边框别整圈消失 ——
                // 代价是相邻框架之间会有双线。
                IIcon edge = bf.edgeIconFor(0, style, DecorExtra.flow(extra),
                        DecorExtra.edgeWidth(extra), DecorExtra.hazardAlpha(extra));
                if (edge != null) {
                    DecorData.edgeTint(data, tint);
                    int hazB = 0;
                    if (style == DecorData.STYLE_HAZARD) {
                        int[] pair = DecorExtra.hazardPair(DecorData.rgb(data), extra);
                        DecorData.tintRgb(pair[0], tint);
                        hazB = pair[1];
                    }
                    boolean film = GlFilm.begin(a);
                    try {
                        rb.setOverrideBlockTexture(edge);
                        drawFaces(rb, block, x, y, z,
                                tint[0] * dim, tint[1] * dim, tint[2] * dim, true);
                        if (style == DecorData.STYLE_HAZARD) {
                            IIcon second = bf.hazardIconB(0, DecorExtra.flow(extra),
                                    DecorExtra.edgeWidth(extra), DecorExtra.hazardAlpha(extra));
                            if (second != null) {
                                DecorData.tintRgb(hazB, tint);
                                rb.setOverrideBlockTexture(second);
                                drawFaces(rb, block, x, y, z,
                                        tint[0] * dim, tint[1] * dim, tint[2] * dim, true);
                            }
                        }
                    } finally {
                        GlFilm.end(film);
                        rb.clearOverrideBlockTexture();
                    }
                }
            }
        }

        // ---- 第三遍：印记 ----
        // 逐面取格子：四个侧面按 (x+z, y)、顶底按 (x, z)，和普通建材块同一套规则。
        // 这里能逐面画是因为框架本来就是自己发六个面（见 drawFaces），不像方块方块
        // 那样被"六面共用一张 override 图"卡住。
        // 0.72.23：新八种存在"类型页"里，低三位可能是 0（焦痕）——
        // 必须换成有效类型，否则框架上刷的焦痕会被读成"没刷"。
        int wear = DecorExtra.effTypeOf(extra, DecorExtra.filmAt(world, x, y, z));
        int wearK = DecorExtra.wearStrength(extra);
        if (wear != DecorExtra.WEAR_NONE && wearK > 0) {
            rb.clearOverrideBlockTexture();
            drawWearFaces(rb, block, world, x, y, z, wear, wearK);
        }

        // ---- 第四遍：标线（0.25.0）----
        // 框架和普通建材走的是同一条判定链（{@link MarkIcons}），只是这边自己发面，
        // 不用像 BlockBRenderer 那样靠"清 override 让原版逐面回调 getIcon"。
        drawMarkFaces(rb, block, world, x, y, z, mark);
        return true;
    }

    /**
     * 标线层：六个面各取自己那一张（掩码逐面不同）。
     *
     * <p>和边框那一遍同构，两处差别：
     * <ul>
     *   <li>图来自 {@link MarkIcons#iconFor}，它自己会按"线宽 + 手动/CTM/单格"选图；</li>
     *   <li>颜色来自 {@code DecorMark} 里的 24 位色（标线没有浓度，所以不乘 dim，
     *       也没有常量 alpha 那一层）。</li>
     * </ul>
     *
     * <p>{@link MarkIcons#empty()} 那一张全透明图直接跳过 —— 手动模式下不画的面会返回它，
     * 发出去只是白刷几何（标线图 alpha test 会丢掉，但顶点是实打实要处理的）。
     */
    private void drawMarkFaces(RenderBlocks rb, Block block, IBlockAccess world,
                               int x, int y, int z, int mark) {
        if (DecorMark.off(mark) || !MarkIcons.ready()) {
            return;
        }
        IIcon blank = MarkIcons.empty();
        DecorMark.tint(mark, tint);
        Tessellator t = Tessellator.instance;
        for (int side = 0; side < 6; side++) {
            IIcon icon = MarkIcons.iconFor(world, x, y, z, side);
            if (icon == null || icon == blank) {
                continue;
            }
            float s = SHADE[side];
            t.setColorOpaque_F(tint[0] * s, tint[1] * s, tint[2] * s);
            setNormal(t, side);
            renderFace(rb, block, x, y, z, side, icon);
        }
    }

    /**
     * 印记层：六个面各用自己那一张拼接瓦片。
     *
     * <p>0.28.0 起一格一张 64×64，掩码按四邻算、象限按格坐标奇偶选 ——
     * 所以这里需要 {@code world} 才能知道邻居有没有同类型印记。
     */
    private void drawWearFaces(RenderBlocks rb, Block block, IBlockAccess world,
                               int bx, int by, int bz, int wear, int wearK) {
        Tessellator t = Tessellator.instance;
        double x = bx;
        double y = by;
        double z = bz;
        for (int side = 0; side < 6; side++) {
            IIcon w = WearIcons.iconAt(world, bx, by, bz, side, wear, wearK);
            if (w == null) {
                continue;
            }
            float s = SHADE[side];
            t.setColorOpaque_F(s, s, s);
            setNormal(t, side);
            renderFace(rb, block, x, y, z, side, w);
        }
    }

    /** 内嵌方块自己的颜色乘子（草、树叶那类会返回非白）。它坏了不该拖垮整块渲染。 */
    private int renderColor(Block inner, int meta) {
        try {
            return inner.getRenderColor(meta);
        } catch (Throwable ignored) {
            return 0xFFFFFF;
        }
    }

    /** 六个面各取一次图标。任一面拿不到（null 或抛异常）就退回空框架的型材图。 */
    private void fillIcons(Block inner, int meta, BlockFrame fallback) {
        IIcon fb = fallback.emptyIcon();
        for (int side = 0; side < 6; side++) {
            IIcon ic = null;
            try {
                ic = inner.getIcon(side, meta);
            } catch (Throwable ignored) {
                ic = null;
            }
            icons[side] = ic != null ? ic : fb;
        }
    }

    /**
     * 手画六个面。
     *
     * @param c        颜色乘子（已经含染色、内嵌方块自身色）
     * @param override true 表示用 {@code overrideBlockTexture}（灯条层），此时忽略 {@link #icons}
     */
    /**
     * 边框层逐面绘制：每个面单独问 {@link BorderIcons} 要图标。
     *
     * <p>和 {@link #drawFaces} 的差别只有一处 —— 那边六个面共用一张 override 图，
     * 这边每面一张。框架本来就是自己发顶点，所以不用像 BlockBRenderer 那样
     * 靠"清掉 override 让原版逐面回调 getIcon"绕路。
     *
     * <p>顶点色和亮度按面乘方向系数（下 0.5 / 上 1.0 / 南北 0.8 / 东西 0.6），
     * 和主体那一遍同一套 SHADE，否则灯条会和底下的面脱开。
     */
    private void drawBorderFaces(RenderBlocks rb, Block block, IBlockAccess world,
                                 int x, int y, int z, float cr, float cg, float cb) {
        Tessellator t = Tessellator.instance;
        for (int side = 0; side < 6; side++) {
            IIcon icon = BorderIcons.iconFor(world, x, y, z, side);
            if (icon == null) {
                continue;
            }
            float s = SHADE[side];
            t.setColorOpaque_F(cr * s, cg * s, cb * s);
            setNormal(t, side);
            renderFace(rb, block, x, y, z, side, icon);
        }
    }

    /**
     * 凹角补角那一遍（0.24.1）。
     *
     * <p>比 {@code BlockBRenderer} 简单：框架本来就是逐面自己发顶点，
     * 所以这里不需要面闸门，也没有 {@code overrideBlockTexture} ——
     * 直接按"这个角要补哪几个面"把面挑出来重画一遍那张补角图就行。
     *
     * <p>补角图只有那一角有像素，其余全透明，靠 alpha test 丢掉 ——
     * 和边框层同一条路，不额外引入任何混合状态。
     */
    private void drawCornerFaces(RenderBlocks rb, Block block, IBlockAccess world,
                                 int x, int y, int z, float cr, float cg, float cb) {
        Tessellator t = Tessellator.instance;
        for (int k = 0; k < 4; k++) {
            int gate = BorderIcons.cornerGate(k);
            if (gate == 0) {
                continue;
            }
            IIcon icon = BorderIcons.cornerIcon(k);
            if (icon == null) {
                continue;
            }
            for (int side = 0; side < 6; side++) {
                if ((gate & (1 << side)) == 0) {
                    continue;
                }
                float s = SHADE[side];
                t.setColorOpaque_F(cr * s, cg * s, cb * s);
                setNormal(t, side);
                renderFace(rb, block, x, y, z, side, icon);
            }
        }
    }

    private void drawFaces(RenderBlocks rb, Block block, double x, double y, double z,
                           float cr, float cg, float cb, boolean override) {
        Tessellator t = Tessellator.instance;
        if (override) {
            // 灯条层是同一个立方体再画一遍，亮度沿用当前格的设置
            for (int side = 0; side < 6; side++) {
                float s = SHADE[side];
                t.setColorOpaque_F(cr * s, cg * s, cb * s);
                setNormal(t, side);
                renderFace(rb, block, x, y, z, side, null);
            }
            return;
        }
        // 主体：逐面取图标，颜色按方向系数压暗（亮度已在 renderWorldBlock 里设好）
        for (int side = 0; side < 6; side++) {
            IIcon icon = icons[side];
            if (icon == null) {
                continue;
            }
            float s = SHADE[side];
            t.setColorOpaque_F(cr * s, cg * s, cb * s);
            setNormal(t, side);
            renderFace(rb, block, x, y, z, side, icon);
        }
    }

    private void renderFace(RenderBlocks rb, Block block, double x, double y, double z,
                            int side, IIcon icon) {
        switch (side) {
            case 0: rb.renderFaceYNeg(block, x, y, z, icon); break;
            case 1: rb.renderFaceYPos(block, x, y, z, icon); break;
            case 2: rb.renderFaceZNeg(block, x, y, z, icon); break;
            case 3: rb.renderFaceZPos(block, x, y, z, icon); break;
            case 4: rb.renderFaceXNeg(block, x, y, z, icon); break;
            default: rb.renderFaceXPos(block, x, y, z, icon); break;
        }
    }

    private void setNormal(Tessellator t, int side) {
        switch (side) {
            case 0: t.setNormal(0.0F, -1.0F, 0.0F); break;
            case 1: t.setNormal(0.0F, 1.0F, 0.0F); break;
            case 2: t.setNormal(0.0F, 0.0F, -1.0F); break;
            case 3: t.setNormal(0.0F, 0.0F, 1.0F); break;
            case 4: t.setNormal(-1.0F, 0.0F, 0.0F); break;
            default: t.setNormal(1.0F, 0.0F, 0.0F); break;
        }
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return StructuraRender.FRAME;
    }
}
