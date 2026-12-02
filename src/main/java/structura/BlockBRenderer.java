package structura;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.common.FMLLog;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;
import structura.ctm.BorderIcons;
import structura.ctm.MarkIcons;
import structura.ctm.WearIcons;
import structura.ctm.WearMesh;
import structura.decor.DecorData;
import structura.decor.DecorExtra;
import structura.decor.DecorMark;
import structura.decor.DecorPos;
import structura.decor.FaceGate;
import structura.decor.TileDecor;
import structura.render.GlFilm;
import structura.render.SoloAccess;

/**
 * 建材方块的渲染器 —— 让"染色"、"边框样式"、"流动"、"印记"能<b>逐方块</b>不同。
 *
 * <p><b>为什么非要自定义渲染器</b>：原版 {@code RenderBlocks} 决定贴图靠
 * {@code Block.getIcon(side, meta)}，而它<b>只有 meta 没有坐标</b>。想按格子选不同的
 * 边框图，只能在 {@code renderWorldBlock} 里拿得到坐标的地方自己接管。
 *
 * <p><b>最多三遍绘制</b>（同一个 Tessellator，零额外 draw call）：
 * <ol>
 *   <li><b>主体</b>：用方块自己的图标，颜色 = {@link DecorData#bodyTint}；</li>
 *   <li><b>边框</b>：把 {@code overrideBlockTexture} 换成该样式的<b>镂空层</b>，颜色 = 边框色。
 *       镂空层 alpha 为 0 的格子会被 alpha test 丢掉，所以只有边框像素真正盖上去。
 *       开了流动时这里换的是动画图标，几何不动、UV 不动，播放由 mcmeta 负责；</li>
 *   <li><b>印记</b>：再换一张只有污点的镂空图。同样靠 alpha test，不需要 GL 混合
 *       （这个构建环境没有 lwjgl 的 classpath，见 {@link WearIcons}）。</li>
 * </ol>
 *
 * <p><b>没有装饰的方块走原路径</b>（{@code renderStandardBlock}），不多花一次绘制。
 */
public class BlockBRenderer implements ISimpleBlockRenderingHandler {

    /** 复用的小数组，避免每方块每层都 new 一个 float[3]。渲染是同步的，用完即弃。 */
    private final float[] tint = new float[3];

    /** 红石无信号时灯条残留的亮度 —— 全黑就成了"没装灯条"，看不出这里有个开关。 */
    private static final float RS_FLOOR = 0.12F;

    /** 诊断剩余行数（前 3 格印记遍打一行）。 */
    private static int wearDbgLeft = 3;

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelID, RenderBlocks rb) {
        // 物品栏里的方块没有坐标、也就没有装饰数据，画原色立方体就够了。
        // 用 Tessellator 的平移代替 glTranslatef —— 这个构建环境里没有 lwjgl 的 classpath。
        if (block.getIcon(2, meta) == null) {
            return;
        }
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setTranslation(-0.5D, -0.5D, -0.5D);

        // 六面交给原版那条路，不要逐个调 renderFaceXxx（0.14.x 就是这么画的，
        // 图标在背包里发黑）。原因有两层，缺一不可：
        //
        //   1. renderFaceXxx 在 enableAO 为真时会用 12 个 private 字段着色，
        //      而那批字段只有 AO 那条路才填 —— 物品栏里没人填，就是全新单例时的 0
        //      → 纯黑。而 renderStandardBlockWithColorMultiplier 第一句就是
        //      putfield enableAO, 0（javap 已确认），顺手把这条隐患解掉；
        //   2. 它按 1.0 / 0.8 / 0.6 给每面定明暗，观感就是原版物品栏的方块。
        //
        // 它内部会读 blockAccess（物品栏里是 null，直接 NPE）和
        // shouldSideBeRendered（拿自己当邻居 → 六面全被剔除），所以临时挂上
        // SoloAccess（满亮度、返回本方块）并打开 renderAllFaces。
        IBlockAccess oldAccess = rb.blockAccess;
        rb.blockAccess = new SoloAccess(block, meta);
        // renderAllFaces 是 private，只有 setter、没有 getter —— 收尾固定设回 false
        // （世界渲染那边每次画印记前都会显式 setRenderAllFaces(false)，不依赖残留值）
        rb.setRenderAllFaces(true);
        // 这条路径**不重置** render bounds（RenderBlocks 是全局单例，
        // 上一次渲染留下的 0..0.0625 之类会原样套上来），必须自己设满格。
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        rb.renderStandardBlockWithColorMultiplier(block, 0, 0, 0, 1.0F, 1.0F, 1.0F);
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        rb.setRenderAllFaces(false);
        rb.blockAccess = oldAccess;

        t.setTranslation(0.0D, 0.0D, 0.0D);
        t.draw();
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z,
                                    Block block, int modelId, RenderBlocks rb) {
        if (!(block instanceof BlockB)) {
            return false;
        }
        int data = 0;
        int extra = 0;
        int mark = 0;
        int wearFilm = 0;
        int pos = DecorPos.OUTER;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof structura.decor.IDecorHost) {
            pos = ((structura.decor.IDecorHost) te).posData();
        }
        if (te instanceof TileDecor) {
            TileDecor td = (TileDecor) te;
            data = td.data();
            extra = td.extra();
            mark = td.mark();
            // 第四组：涂鸦的普通 / 荧光就存在这一位里（见 DecorFilm.GLOW）。
            // 名字带 wear 前缀是必须的：下面那一遍里有个 `boolean film`（GlFilm 的
            // 混合开关）就叫 film，撞名之后 javac 直接指向 `boolean` 不能转 `int`。
            wearFilm = td.filmData();
        }

        // 线发光开关（0.67）：关掉时把线那一遍的顶点色压暗。emissive 由 _s 贴图
        // 决定、顶点色压不掉，但整体亮度降下来后观感就是"这条线不亮了"。
        // 不用换图、零图集开销 —— 这是玩家选定的"顶点色近似"方案。
        float glowDim = DecorPos.glow(pos) ? 1.0F : 0.30F;

        int style = DecorData.style(data);
        int wear = DecorExtra.wear(extra);
        int wearK = DecorExtra.wearStrength(extra);
        // 0.72.23：新八种存在"类型页"里，低三位可能是 0（焦痕就是 0）——
        // 拿三位判"有没有印记"会把整个页面当成没刷。**所有判据只认有效类型**。
        int wearEff = DecorExtra.effTypeOf(extra, wearFilm);
        boolean needWear = wearEff != DecorExtra.WEAR_NONE && wearK > 0;
        // 验收诊断：只打前几格带印记的，看渲染线程到底读到了什么。
        // "画面没涂鸦"和"这里读到的 wear 是 0"是两件完全不同的事。
        boolean needEdge = style != DecorData.STYLE_NONE;
        boolean needMark = !DecorMark.off(mark);

        if (DecorData.isPlain(data) && DecorExtra.plain(extra, wearFilm)
                && !needEdge && !needWear && !needMark) {
            // 没有装饰 —— 原路径，一次绘制，行为和 0.9.x 完全一致
            return rb.renderStandardBlock(block, x, y, z);
        }

        BlockB bb = (BlockB) block;
        int meta = world.getBlockMetadata(x, y, z);
        // 必须自己设一次包围盒。RenderBlocks 是全局单例，renderMinX..renderMaxZ 会被
        // 上一个渲染器改掉：覆板留 0..0.0625、线脚留 0..0.25、过渡留 1/8 步长……
        // 而 renderStandardBlockWithColorMultiplier **不会**自己重置这几个字段
        // （javap 里它直接读 renderMinY/renderMinZ 发顶点）。不设的话，本方块就会
        // 按别人剩下的那一套发出顶点和 UV —— 面变小、贴图被裁成一小块。
        // 走这个渲染器的方块全是满格立方体（薄板/线脚/覆板/大板各有自己的渲染器）。
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        boolean ao = Minecraft.isAmbientOcclusionEnabled() && block.getLightValue() == 0;
        // 半透明方块（玻璃那批）不走额外的两遍：alpha 混合叠两次会明显变暗，
        // 而且玻璃上的实心边框观感也怪。它们的"整块染色"由 colorMultiplier 负责。
        boolean solidPass = block.getRenderBlockPass() == 0;

        float rs = redstoneFactor(world, x, y, z, extra);

        // ---- 第一遍：主体 ----
        DecorData.bodyTint(data, tint);
        rb.clearOverrideBlockTexture();
        drawPass(rb, block, x, y, z, tint[0] * rs, tint[1] * rs, tint[2] * rs, ao);

        if (!solidPass) {
            return true;
        }

        // ---- 第二遍：边框 ----
        if (needEdge) {
            int flowMode = DecorExtra.flow(extra);
            int width = DecorExtra.edgeWidth(extra);
            int alpha = DecorExtra.hazardAlpha(extra);
            // 浓度 → 覆盖强度。颜色本身是恒定的（见 DecorData.edgeTint），
            // 浓度只压亮度 + 常量 alpha
            float dim = DecorData.edgeDim(data);
            float ea = DecorData.edgeAlpha(data);

            if (BorderIcons.ready()) {
                // ---- 逐面掩码：六种样式全部走这条路 ----
                //
                // 原来只有警戒线走这里，其余样式用 setOverrideBlockTexture 一张图盖六面，
                // 掩码只能写死 0（四边全画）→ 每格都是自己的一个圈，相邻两格之间出现
                // 双线，一整面墙像"一格格贴的瓷砖"。0.24.0 起六种样式统一：
                // ctm_edge/<样式>/<0..15> 本来就有全部 16 张掩码（见 BorderIcons 的说明）。
                //
                // 清掉 override 后原版会逐面问 getIcon，掩码就能一个面一个算法
                // （顶面看水平四邻、侧面看左右 + 上下）。
                boolean haz = style == DecorData.STYLE_HAZARD;
                // 警戒线两色是一对"设计色"，必须成对判（见 DecorExtra.hazardPair）
                int[] pair = haz ? DecorExtra.hazardPair(DecorData.rgb(data), extra) : null;
                rb.clearOverrideBlockTexture();
                BorderIcons.active = true;
                BorderIcons.layer = 0;
                try {
                    if (haz) {
                        DecorData.tintRgb(pair[0], tint);
                    } else {
                        DecorData.edgeTint(data, tint);
                    }
                    float gd = dim * glowDim;
                    drawOverlayPass(rb, block, x, y, z,
                            tint[0] * rs * gd, tint[1] * rs * gd, tint[2] * rs * gd, ea);
                    // 凹角补角：同一块几何再画一遍，只放"这个角要补"的那几个面。
                    // 见 BorderIcons 的说明 —— 4 位掩码表达不了"对角那一格空不空"。
                    drawCornerPass(rb, block, x, y, z,
                            tint[0] * rs * gd, tint[1] * rs * gd, tint[2] * rs * gd, ea);
                    // 第二色层：同一块几何再画一遍，换互补斜纹图 + 换顶点色。
                    // 只有警戒线有第二层，其余样式的 layer 恒 0，不重画。
                    if (haz) {
                        BorderIcons.layer = 1;
                        DecorData.tintRgb(pair[1], tint);
                        drawOverlayPass(rb, block, x, y, z,
                                tint[0] * rs * gd, tint[1] * rs * gd, tint[2] * rs * gd, ea);
                        drawCornerPass(rb, block, x, y, z,
                                tint[0] * rs * gd, tint[1] * rs * gd, tint[2] * rs * gd, ea);
                    }
                } finally {
                    // 漏复位 = 全世界方块按边框的图去取图标，一片透明/花屏 —— 一律 finally
                    BorderIcons.active = false;
                    BorderIcons.layer = 0;
                    rb.clearOverrideBlockTexture();
                }
            } else {
                // ---- 兜底：满框路径 ----
                // 只在全局图集缺失时走到（资源包被换掉、旧 jar）。此时没有 16 掩码可用，
                // 至少让边框别整圈消失 —— 代价是相邻格之间会有双线。
                IIcon edge = bb.edgeIconFor(meta, style, flowMode, width, alpha);
                if (edge != null) {
                    if (flowMode > 0) {
                        debugFlowIcon(edge, bb.edgeIcon(meta, style), bb.getIcon(2, meta));
                    }
                    DecorData.edgeTint(data, tint);
                    int hazB = 0;
                    if (style == DecorData.STYLE_HAZARD) {
                        int[] pair = DecorExtra.hazardPair(DecorData.rgb(data), extra);
                        DecorData.tintRgb(pair[0], tint);
                        hazB = pair[1];
                    }
                    rb.setOverrideBlockTexture(edge);
                    float gd = dim * glowDim;
                    drawOverlayPass(rb, block, x, y, z,
                            tint[0] * rs * gd, tint[1] * rs * gd, tint[2] * rs * gd, ea);

                    if (style == DecorData.STYLE_HAZARD) {
                        IIcon second = bb.hazardIconB(0, flowMode, width, alpha);
                        if (second != null) {
                            DecorData.tintRgb(hazB, tint);
                            rb.setOverrideBlockTexture(second);
                            drawOverlayPass(rb, block, x, y, z,
                                    tint[0] * rs * gd, tint[1] * rs * gd, tint[2] * rs * gd, ea);
                        }
                    }
                    rb.clearOverrideBlockTexture();
                }
            }
        }

        // ---- 第三遍：印记 ----
        //
        // 0.28.0 起不再是"一张 320²/512² 的大图铺 5×5 / 8×8 格、分两遍取格子"。
        // 一格一张 64×64 拼接瓦片：六个面各按自己的四邻算接续掩码、按格坐标奇偶选象限，
        // 所以这一遍**清掉 override**，一遍画完六面（道理和下面的标线那一遍完全一样）。
        //
        // 之前用 FaceGate 分"四个侧面 / 两个顶底"两遍，是因为六面共用一张 override 图
        // 而两侧的取格轴不同；现在每面各拿一张，那两遍就纯属白刷几何了。
        // 水膜改由 TESR 每帧画之后，这条路**不再**把水烘进网格。
        // 计数是为了能一句话确认"重建真的发生了"：这个数从 0 变正，说明
        // 区块网格确实被重算过、里面那层实心水已经让位（见 DecorSyncTicker）。
        if (needWear && WearIcons.ready() && wearEff == DecorExtra.WEAR_WATER
                && WearIcons.filmByTesr) {
            WearIcons.skippedByTesr++;
        }
        if (needWear && WearIcons.ready() && !(wearEff == DecorExtra.WEAR_WATER
                && WearIcons.filmByTesr)) {
            if (wearDbgLeft > 0) {
                wearDbgLeft--;
                FMLLog.info("[Structura] 印记遍 (%d,%d,%d) wear=%d eff=%d k=%d filmByTesr=%s "
                                + "solid=%s left=%d",
                        x, y, z, wear, wearEff, wearK, WearIcons.filmByTesr, solidPass,
                        wearDbgLeft);
            }
            // 顶点还是原版发的（手写顶点在大板上已经证明会黑）。
            // renderAllFaces 会整个绕过 shouldSideBeRendered，先压掉 —— 世界渲染里它本来就该是 false。
            rb.setRenderAllFaces(false);
            // 水渍走逐像素 alpha 混合（0.29.0）—— 见下面 beginTex 那一行
            boolean film = false;
            try {
                rb.clearOverrideBlockTexture();
                WearIcons.begin(wear, wearK, wearFilm);
                // ---- 只有水渍开混合 ----
                // 其余六种印记是颜料：它们本来就不该让底材透上来，
                // 而且一旦开 blend，它们也得跟着处理深度写入，
                // 平白多一层风险。所以只在 wear == WEAR_WATER 时进这条路。
                //
                // 水渍的贴图 alpha 现在有两个职责：
                //   alpha == 0  → alpha test 丢弃，这就是**形状轮廓**；
                //   alpha 其余值 → 走 GL 混合，这就是**逐像素的透明度**。
                // 于是轮廓和水痕仍然是硬的（水就该有清晰的边），
                // 而"隔着水看见底材"是真算出来的，不再是挖孔筛子。
                if (wearEff == DecorExtra.WEAR_WATER) {
                    film = GlFilm.beginTex(1.0F);
                }
                // ---- 0.54.0：印记改由 WearMesh 自己发顶点 ----
                //
                // 原版那条路（renderStandardBlockWithColorMultiplier）六个面全程只调
                // setColorOpaque_F，它内部把 alpha 写死成 255 —— 而"跨格连片"的形状
                // 只能写进顶点 alpha（这一格的贴图不知道自己边上对面有没有同类印记）。
                // 所以这一遍整体换掉，不再是"原版发顶点 + 换图"。
                //
                // 包围盒显式给满格：上面几遍（边框/补角）可能把 renderBounds 改成过
                // 0.0625 那种小框，沿用就会把印记缩成一条边。
                rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
                WearMesh.emit(rb, block, world, x, y, z, wearEff, wearK, rs, rs, rs);
                GlFilm.end(film);
                film = false;
                rb.clearOverrideBlockTexture();
                // ---- 第三遍 b：水面加法高光（0.32.0）----
                //
                // 必须**单独一遍**，不能塞进上面那次绘制。原因：上面走
                // SRC_ALPHA/ONE_MINUS_SRC_ALPHA，结果永远夹在 src 和 dst 之间 ——
                // 白色地砖（232）上水面只能压到 216，永远不可能"比底材更亮"，
                // 所以反光在真混合下画不出来。这一遍换成 SRC_ALPHA/ONE（加法），
                // 贴图 alpha 就是高光强度，于是白底上也能点出比底材更亮的地方。
                //
                // 贴图是 *_hl.png，独立于主体那张：两张图的 alpha 含义不同
                // （主体=不透明度，高光=强度），混用会互相污染。
                if (wearEff == DecorExtra.WEAR_WATER && WearIcons.glowReady()) {
                    WearIcons.glow = true;
                    film = GlFilm.beginAdd();
                    // 高光同样要跟着裁形走（0.54.0）——
                    // 这一层是加法混合，若仍用原版顶点，整块方脸的每一个像素都有叠加，
                    // 于是刚被裁掉的那一圈外面会浮起一层"方框状"的亮边。
                    // 顶点 alpha 在这里就是裁形系数，贴图 alpha 仍然是高光强度（两者相乘）。
                    rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
                    WearMesh.emitTesr(rb, block, world, x, y, z, wearEff, wearK, rs, rs, rs);
                }
            } finally {
                // 三件事都要做：GL 复位、glow 复位、图标开关复位。
                // 漏任何一个不是"这一格画错"，而是后面所有方块跟着错。
                GlFilm.end(film);
                WearIcons.glow = false;
                WearIcons.end();
                rb.clearOverrideBlockTexture();
            }
        }
        // ---- 第四遍：标线 ----
        //
        // 和前三遍最大的不同：**不设 override**。
        // 前两遍是"同一张图盖到六个面上"，而标线的掩码每个面都不同
        // （顶面看水平邻居、北面看上下左右），一张图表达不了。
        // 清掉 override 之后，原版每个面会各自去问
        // getBlockIcon → Block.getIcon(IBlockAccess, x, y, z, side)，
        // 由 BlockB 在那里按面返回（见 MarkIcons.active 的说明）。
        // 所以这一遍是"一遍画完六面"，没有额外的绘制调用。
        if (needMark && MarkIcons.ready()) {
            // 闸门/全脸开关都要复位干净：印记那一段可能留下 FaceGate.mask
            rb.setRenderAllFaces(false);
            // 印记那一遍是逐小块改 renderBounds 的（见 WearMesh），收尾必须退回满格，
            // 否则标线会按最后那一个小块的位置和尺寸发顶点。
            rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
            try {
                rb.clearOverrideBlockTexture();
                DecorMark.tint(mark, tint);
                MarkIcons.active = true;
                drawOverlayPass(rb, block, x, y, z,
                        tint[0] * rs * glowDim, tint[1] * rs * glowDim, tint[2] * rs * glowDim);
            } finally {
                // 漏复位 = 全世界建材的图标都变成标线图，整片白框 —— 一律 finally
                MarkIcons.active = false;
                rb.clearOverrideBlockTexture();
            }
        }
        return true;
    }

    /**
     * 叠层（边框 / 印记 / 标线）专用绘制 —— <b>不能走 AO 版</b>。
     *
     * <p>1.7.10 的 {@code RenderBlocks.renderStandardBlockWithAmbientOcclusion} 是
     * <b>自己内联发顶点</b>的（javap 里 8 次 {@code getBlockIcon(Block, IBlockAccess, …)}，
     * 一次 {@code renderFaceXxx} 都没调），而 {@code overrideBlockTexture} 只在
     * {@code renderFaceXxx} 开头被读 —— 用 {@code awk} 扫那 4000 行字节码，
     * 整个 AO 方法里对 {@code overrideBlockTexture} 的引用数是 <b>0</b>。
     *
     * <p>后果：开平滑光照时，第二遍和第三遍画出来的其实是**主体贴图**，
     * 边框和印记根本不会出现（而且会平白多刷两遍几何）。换走
     * {@code renderStandardBlockWithColorMultiplier} → 它调
     * {@code renderFaceYNeg/YPos/ZNeg/ZPos/XNeg/XPos}，override 才生效。
     *
     * <p>顺带一个好处：叠层本来就是要"自发光"的，不参与 AO 反而更对。
     */
    public static void drawOverlayPass(RenderBlocks rb, Block block, int x, int y, int z,
                                 float r, float g, float b) {
        drawOverlayPass(rb, block, x, y, z, r, g, b, 1.0F);
    }

    /**
     * 带不透明度的叠层绘制 —— 让"浓度"真的能变透，而不只是变暗。
     *
     * <p>顶点 alpha 这条路走不通：{@code Tessellator.setColorOpaque_F} 内部是
     * {@code setColorOpaque((int)(r*255), ...)}，第四个分量硬编码 255，
     * 而 {@code RenderBlocks} 六个面全程只调这一个入口（javap 确认）。
     * 所以 alpha 只能从 GL 状态给：{@code glBlendColor + GL_CONSTANT_ALPHA}，
     * 顶点数据一个字节都不用改，其他 mod 的 ISR 也不会被影响。
     *
     * <p>三个必须恢复的状态都放在 finally：blend 开关、blendFunc、depthMask。
     * 漏一个就是"后面所有方块都半透明"或者"整个世界不写深度"，比不生效难查得多。
     *
     * <p><b>a >= 1 时走原路径</b>：浓度 5 和整块染色不碰 GL 状态 —— 最常见的用法
     * 路径上零风险，blend 只在真的需要变淡时才开。
     */
    public static void drawOverlayPass(RenderBlocks rb, Block block, int x, int y, int z,
                                 float r, float g, float b, float a) {
        // a >= 1 时 begin 直接返回 false，不碰任何 GL 状态 —— 浓度 5 和整块染色
        // 这两个最常见的用法走的就是"零额外操作"那条路
        boolean film = GlFilm.begin(a);
        try {
            rb.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
        } finally {
            GlFilm.end(film);
        }
    }

    /**
     * 凹角补角那一遍 —— 最多四次 {@code renderStandardBlockWithColorMultiplier}，
     * 每次只放"这个角要补"的那几个面。
     *
     * <p><b>为什么用面闸门而不是手写顶点</b>：补角是一块（内缩 + 带宽）见方的小方块，
     * 位置和 UV 却要按六个面各自的图标坐标算 —— 手写就是六套映射，
     * 0.14.4 已经证明这种活在没有实机反馈时写不对。换成"原版发顶点 + 只放需要的面"，
     * 顶点、UV、亮度全走现成那条路，唯一要守的就是闸门必须复位（见 finally）。
     *
     * <p><b>代价</b>：最多多四次 {@code renderStandardBlockWithColorMultiplier}。
     * 安全的是"没有凹角就一次都不进"—— 大片实心墙的内部四个 {@code cornerGate}
     * 全是 0（对角都是实的），连判断都省了。
     */
    public static void drawCornerPass(RenderBlocks rb, Block block, int x, int y, int z,
                                float r, float g, float b, float a) {
        if (BorderIcons.cornerGate(0) == 0 && BorderIcons.cornerGate(1) == 0
                && BorderIcons.cornerGate(2) == 0 && BorderIcons.cornerGate(3) == 0) {
            return;
        }
        try {
            // renderAllFaces 会整个绕过 shouldSideBeRendered，闸门就失效了。
            // 世界渲染里它本来就该是 false（印记那一段也显式压过一次），这里再兜一次。
            rb.setRenderAllFaces(false);
            for (int k = 0; k < 4; k++) {
                int gate = BorderIcons.cornerGate(k);
                if (gate == 0) {
                    continue;
                }
                IIcon ic = BorderIcons.cornerIcon(k);
                if (ic == null) {
                    continue;
                }
                FaceGate.mask = gate;
                rb.setOverrideBlockTexture(ic);
                drawOverlayPass(rb, block, x, y, z, r, g, b, a);
            }
        } finally {
            // 漏复位 = 全世界方块缺面，比黑屏还难查 —— 一律 finally
            FaceGate.mask = FaceGate.OFF;
            rb.clearOverrideBlockTexture();
        }
    }

    /**
     * 流动/呼吸第一次上屏时打一行诊断，只打一次。
     *
     * <p>实机上"开了流动，方块面变成一整片别的贴图"这个现象，离线已经排掉了
     * 贴图内容、动画分帧、Stitcher 布局、资源包覆盖、缺图 —— 剩下唯一没法离线看到的
     * 就是<b>运行期真正拿到手的那个 IIcon 的 UV</b>。所以把它的类名、名字、尺寸、
     * 帧数、UV 跨度一次性打进日志；下次进游戏开一下流动，日志里就能直接看出：
     * <ul>
     *   <li>跨度 ≈ 1 个图集格 → 图标没问题，问题在别处（PBR/光影/别的 mod 抢了绘制）；</li>
     *   <li>跨度是几十上百格 → 图标本身被张冠李戴了，顺着类名就能找到是谁换的；</li>
     *   <li>类名不是 {@code TextureAtlasSprite} → 有 mod 在中间包了一层。</li>
     * </ul>
     */
    private static boolean loggedFlow;

    private void debugFlowIcon(IIcon flow, IIcon still, IIcon body) {
        if (loggedFlow) {
            return;
        }
        loggedFlow = true;
        FMLLog.info("[Structura] 流动边框图标诊断（只打印一次）");
        dumpIcon("  流动", flow);
        dumpIcon("  静态", still);
        dumpIcon("  主体", body);
        FMLLog.info("  平滑光照 ambientOcclusion=%d（0=关，走 ColorMultiplier，override 生效）",
                Minecraft.getMinecraft().gameSettings.ambientOcclusion);
    }

    private void dumpIcon(String tag, IIcon icon) {
        if (icon == null) {
            FMLLog.info("%s = null", tag);
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(tag).append(" class=").append(icon.getClass().getName())
                .append(" name=").append(icon.getIconName())
                .append(" size=").append(icon.getIconWidth()).append('x').append(icon.getIconHeight())
                .append(String.format(" U[%.6f..%.6f] V[%.6f..%.6f] 跨度 U=%.6f V=%.6f",
                        icon.getMinU(), icon.getMaxU(), icon.getMinV(), icon.getMaxV(),
                        icon.getMaxU() - icon.getMinU(), icon.getMaxV() - icon.getMinV()));
        // 以 8192x4096 的图集为标尺换算成"几个 64px 格"，一眼能看出量级
        float du = icon.getMaxU() - icon.getMinU();
        float dv = icon.getMaxV() - icon.getMinV();
        sb.append(String.format("  ≈%.1f x %.1f 个 64px 格", du * 8192.0F / 64.0F, dv * 4096.0F / 64.0F));
        FMLLog.info("%s", sb.toString());
    }

    /**
     * 红石联动：信号强度直接当亮度系数用。
     *
     * <p>只在渲染时读一次，不维护任何状态 —— 信号变了方块会收到邻居更新
     * （{@link BlockB#onNeighborBlockChange}），那一刻重绘一次就够了。
     * 这样"机器一开，整条走线亮起来"是零成本的：没有 tick、没有方块实体更新、没有包。
     */
    public static float redstoneFactor(IBlockAccess world, int x, int y, int z, int extra) {
        if (!DecorExtra.redstone(extra)) {
            return 1.0F;
        }
        if (!(world instanceof World)) {
            return 1.0F;
        }
        int p = 0;
        try {
            p = ((World) world).getStrongestIndirectPower(x, y, z);
        } catch (Throwable ignored) {
            return 1.0F;
        }
        if (DecorExtra.invert(extra)) {
            p = 15 - p;
        }
        return RS_FLOOR + (1.0F - RS_FLOOR) * (Math.min(15, Math.max(0, p)) / 15.0F);
    }

    /**
     * 复刻 {@code RenderBlocks.renderStandardBlock} 的分支：开 AO 走 AO 版，否则走
     * 纯色乘子版。之所以不直接调 {@code renderStandardBlock}，是因为它内部会调
     * {@code block.colorMultiplier} —— 那样两遍绘制就只能拿到同一个颜色，没法
     * "主体白、边框彩"。
     */
    private void drawPass(RenderBlocks rb, Block block, int x, int y, int z,
                          float r, float g, float b, boolean ao) {
        if (ao) {
            rb.renderStandardBlockWithAmbientOcclusion(block, x, y, z, r, g, b);
        } else {
            rb.renderStandardBlockWithColorMultiplier(block, x, y, z, r, g, b);
        }
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return StructuraRender.DECOR;
    }
}
