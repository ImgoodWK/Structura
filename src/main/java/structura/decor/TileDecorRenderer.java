package structura.decor;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

import structura.BlockB;
import structura.BlockBRenderer;
import structura.ctm.BorderIcons;
import structura.ctm.MarkIcons;
import structura.ctm.WearCut;
import structura.ctm.WearIcons;
import structura.ctm.WearMesh;
import structura.render.GlFilm;
import structura.render.WorldReflect;

/**
 * 水面那一层膜的<b>每帧</b>渲染 —— 0.40.0 起水渍不再走方块渲染器。
 *
 * <h3>为什么必须搬出来</h3>
 * 0.29.0 起水渍一直想靠 {@code GlFilm.beginTex} 在
 * {@code BlockBRenderer.renderWorldBlock} 里开 GL 混合。那条路在本整合包下
 * <b>从来没生效过</b>：Angelica（celeritas）会把 ISBRH 的输出烘进 chunk mesh，
 * 建网格时改的 GL 状态（blend / depthMask / blendFunc）对之后真正的 draw
 * 没有任何影响。用户三轮反馈"还是不透明"、0.38.1 的截图里砖缝连一丝都透不上来，
 * 根子都在这里 —— 不是 alpha 不够小，是**混合压根没发生**。
 *
 * <p>方块实体渲染器（TESR）不进网格缓存，每帧现画，这里设的 GL 状态当帧有效。
 *
 * <h3>0.41.0 修的两件事</h3>
 * <ol>
 *   <li><b>坐标是相机相对的</b>。TESR 拿到的 {@code dx/dy/dz} 已经减过相机位置，
 *       而 {@code RenderBlocks} 发的是<b>世界绝对</b>顶点。0.40.0 直接把绝对坐标交给
 *       {@code RenderBlocks}，几何被画到几千格外 —— 水整层消失，不报错、不崩、
 *       日志里一个字都没有。
 *       <p>现在把平移交给
 *       {@link net.minecraft.client.renderer.Tessellator#setTranslation}，
 *       <b>不是</b> {@code glPushMatrix + glTranslated}：那对本整合包是空指针，
 *       0.41.0 第一次跑探针时客户端当场被它打崩。</li>
 *   <li><b>取图方式换成和方块渲染器完全一致的那一套</b>：{@code WearIcons.begin()}
 *       打开逐面取图开关，让 {@code BlockB.getIcon(...)} 每个面各自拿到自己的接续瓦片。
 *       0.40.0 用 {@code setOverrideBlockTexture} 把<b>一张</b>图盖到六个面上，
 *       和 0.28.0 之前那套"整面墙一朵花"的毛病一样。</li>
 * </ol>
 *
 * <p>每帧只发<b>一次</b> {@code renderStandardBlockWithColorMultiplier}：六个面由原版
 * 逐面问图标，和 ISBRH 那条路是同一份顶点、同一套 UV，接续不会错位。
 */
public class TileDecorRenderer extends TileEntitySpecialRenderer {

    /** 第一次被调用时打一行；之后每种"没画成"的原因各打一行（最多 5 行）。 */
    private static boolean saidEnter;
    private static boolean saidNotWater;
    private static boolean saidNotReady;
    private static boolean saidNotBlock;
    private static boolean saidNoWorld;
    /** 一次性报告水膜那一遍的 GL 状态（混合到底开成没开成）。 */
    private static boolean saidGl;
    /** 真正画出几何的帧数（诊断用，也是"TESR 这条路活着"的唯一证据）。 */
    private static int drawn;

    /**
     * "把已烘进网格的水膜清掉"这件事还没做。
     *
     * <p>不能在渲染线程里直接重建区块（正在遍历 chunk 列表的时候换掉它，
     * 轻则这一帧闪一片、重则 CME 崩客户端），所以只在这里挂个标记，
     * 由 {@link DecorSyncTicker} 在客户端 tick 里取走并做整包重建。
     */
    private static volatile boolean reloadRequested;

    /** 像素采样只做一次（每次 glReadPixels 都会强制同步，别每帧每格都来）。 */
    private static boolean sampled;

    /**
     * 验收采样：每 150 次进来采一组（前 {@link #probeLeft} 组）。
     *
     * <p>为什么要"多次"而不是只采第一帧：探针会换机位，
     * 第一帧相机可能根本没对着水面（0.54.1 就是这么采到一片锈迹的）。
     * 游戏目录放一个空文件 {@code structura_sample.flag} 才启用 ——
     * 不用 {@code structura_probe.flag}：那个会顺手唤醒 {@code WaterProbe}，
     * 它会另开一个世界抢相机。
     */
    private static int probeDraw;
    private static int probeLeft = 40;

    // ---- 逐遍诊断开关（0.54.1 验收用，默认全开）----
    // 排查"水看不见"时必须能把三遍分开：一层一层关掉，看画面变没变，
    // 才知道那层暗斑到底是谁画的。
    private static final boolean OFF_BODY =
            Boolean.parseBoolean(System.getProperty("structura.wear.nobody", "false"));
    private static final boolean OFF_GLOW =
            Boolean.parseBoolean(System.getProperty("structura.wear.noglow", "false"));
    private static final boolean OFF_REFLECT =
            Boolean.parseBoolean(System.getProperty("structura.wear.noreflect", "false"));
    /**
     * 0.62.0：0.61 那层每帧 TESR 虹彩<b>默认关</b>。
     *
     * <p>实机证据：旧版本日志 {@code GL_INVALID_ENUM} 0 条，0.61.0 一开油污格就
     * 8 万多条（时间点和第一格 {@code wear=2} 的渲染完全重合），而画面上并没有
     * 出现可见的彩色 —— Angelica/Iris 下这条每帧加法层既没效果又坏 GL 状态。
     * 油膜色已直接烘进 {@code ctm_wear/2/*} 的 albedo，不依赖这一遍。
     * 想再试 TESR 时用 {@code -Dstructura.wear.irid=true} 显式打开。
     */
    private static final boolean OFF_IRID =
            !Boolean.parseBoolean(System.getProperty("structura.wear.irid", "false"));
    private static boolean saidNoOilMask;
    private static boolean saidOil;

    /**
     * 自己的 {@code RenderBlocks} —— <b>不用全局单例</b>。
     *
     * <p>全局那个是给区块渲染用的，改了它的包围盒/override 就欠着一份状态要还；
     * 自己一份互不干扰。{@code RenderBlocks.getInstance()} 在 1.7.10 的 srg 表里
     * 没有对应项（实测反编译出来仍是 {@code getInstance}），打包重映射之后在实机上
     * 可能直接 {@code NoSuchMethodError}；构造函数是 {@code <init>}，不经过名字映射。
     */
    private static RenderBlocks rb;

    @Override
    public void renderTileEntityAt(TileEntity te, double dx, double dy, double dz,
                                   float partialTicks) {
        if (!(te instanceof TileDecor)) {
            return;
        }
        if (!saidEnter) {
            saidEnter = true;
            say("水膜 TESR 已被调用（每帧现画，GL 混合当帧生效）");
        }
        TileDecor td = (TileDecor) te;

        // 0.70：发光亮度呼吸。必须在"只处理水/油"那道早退之前 ——
        // 呼吸是线的属性，和这一格有没有印记无关。
        if (DecorPos.breathing(td.posData())) {
            drawBreathingLines(td, dx, dy, dz);
        }

        int extra = td.extra();
        int wear = DecorExtra.wear(extra);
        int strength = DecorExtra.wearStrength(extra);
        if ((wear != DecorExtra.WEAR_WATER && wear != DecorExtra.WEAR_OIL)
                || strength <= 0) {
            if (!saidNotWater) {
                saidNotWater = true;
                say("TESR 已调用，但这一格不是水渍/油污（wear=" + wear
                        + " strength=" + strength + "）");
            }
            return;
        }
        if (!WearIcons.ready()) {
            if (!saidNotReady) {
                saidNotReady = true;
                say("TESR 已调用，但印记图集还没登记好（ready()=false）");
            }
            return;
        }
        World world = td.getWorldObj();
        if (world == null) {
            if (!saidNoWorld) {
                saidNoWorld = true;
                say("TESR 已调用，但方块实体没有世界");
            }
            return;
        }
        int x = td.xCoord;
        int y = td.yCoord;
        int z = td.zCoord;
        Block block = world.getBlock(x, y, z);
        if (!(block instanceof BlockB)) {
            if (!saidNotBlock) {
                saidNotBlock = true;
                say("TESR 已调用，但这一格不是建材方块：" + block);
            }
            return;
        }

        // 油污不需要水膜那一整套：主体仍在网格里，0.62.0 起油膜色也烘进材质了。
        // 必须在绑图集 / beginWater() 之前分叉 —— 默认连 GL 都不碰，
        // 0.61 的每帧加法层在 Angelica 下会把 GL 状态搞出 8 万多条 INVALID_ENUM。
        if (wear == DecorExtra.WEAR_OIL) {
            if (OFF_IRID) {
                return;
            }
            Minecraft.getMinecraft().getTextureManager()
                    .bindTexture(TextureMap.locationBlocksTexture);
            drawOilIridescence(instance(world), block, world, x, y, z,
                    wear, strength, dx, dy, dz);
            return;
        }

        RenderBlocks rb = instance(world);
        // 图集必须自己绑一次：TESR 是独立的一次 draw，不能假设"上一步刚好绑着方块图集"。
        // 绑错的表现是水面变成 missingno（紫黑格）或者整层消失，两者都极难反查。
        Minecraft.getMinecraft().getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);

        boolean film = GlFilm.beginWater();
        // RenderBlocks 只负责往当前这个 Tessellator 里塞顶点，它自己不负责
        // startDrawing / draw —— ISBRH 那条路上这两件事由区块构建器做。
        // TESR 里必须自己开、自己收，否则 addVertex 会抛 "Not tessellating!"。
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        // ---- 0.55.0：把 Tessellator 的"亮度"标志清掉 ----
        //
        // RenderBlocks.renderFaceXxx 在 enableAO == false 时既不设颜色也不设亮度，
        // 顶点就会沿用批次里最后一次的亮度值。而 hasBrightness 是粘的（前一批设过就一直带着），
        // 一旦带上，顶点会多存一套光照贴图坐标 —— 区块网格里那张图是绑着的，TESR 里没有。
        // 结果是整层去方块图集上乱采一个像素，被乘成固定深色：0.54.1 的"洋红变暗紫"、
        // 0.55.0 第一次实机水面发黑，都是它。见 GlFilm.clearBrightness 的说明。
        GlFilm.clearBrightness(t);
        // 顶点偏移 = -相机坐标：TESR 的 dx 已经是「方块 - 相机」，再减去方块坐标就是纯的
        // -相机坐标。不能用 glPushMatrix + glTranslated —— 本整合包上下文里
        // GL11.nglPushMatrix 的函数地址是 0，lwjgl2 不查地址直接跳，客户端当场
        // EXCEPTION_ACCESS_VIOLATION（0.41.0 第一次跑探针就崩在这里）。
        t.setTranslation(dx - x, dy - y, dz - z);
        try {
            rb.blockAccess = world;
            // 包围盒给**精确**的满格：外推由 {@code WearMesh.bounds()} 按面法线加定值
            // {@code WearMesh.EOUT} 完成。0.54.1 之前是"把包围盒撑成 -e…1+e"，
            // 那是按比例放大 —— 面正中间那一点位置根本没动，于是中心照样 z-fighting，
            // 表现出来就是"整片印记都在闪"（玩家 2026-11-26 报的）。
            rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
            rb.setRenderAllFaces(false);
            // AO 必须关：开着它 renderFaceXxx 会去读 enableAO 的 12 个私有颜色/亮度字段，
            // 而我们一个都没填 → 全 0 → 纯黑（0.14.x 的老坑）。
            rb.enableAO = false;
            // 逐面取图：清掉 override，让原版每个面去问 getIcon ——
            // 由 WearIcons.active 换成这一面自己的接续瓦片（和 ISBRH 那条路同一套）。
            rb.clearOverrideBlockTexture();
            WearIcons.begin(wear, strength);

            // ================= 第一遍：水膜（半透明主体）=================
            //
            // 光照还是关掉（{@link GlFilm#beginNoLight}）：这一遍的明暗由
            // {@code RenderBlocks} 的 {@code setColorOpaque_F} 按面给，
            // 再让固定管线乘一遍就是双重着色。0.42.0 在波光层踩过同一个坑。
            boolean noLight = GlFilm.beginNoLight();
            if (!saidGl) {
                saidGl = true;
                say("水膜GL：ready=" + GlFilm.ready() + " 混合=" + film + " 关光照=" + noLight);
            }
            startQuads(t);
            try {                // 画之前先读几个像素（相机正对着平台，屏幕中心那一片就是这一格的上表面）。
                // 为什么读 5 个点：水渍贴图里有 alpha==0 的干痕，正好落在中心像素上时
                // "画前/画后一样"会骗人。5 个点里只要有 2 个变了，就说明这一层真的画上去了。
                int[] before = null;
                int[][] pts = null;
                if (probeLeft > 0 && (probeDraw++ % 150) == 0
                        && new java.io.File("structura_sample.flag").exists()) {
                    Minecraft mc = Minecraft.getMinecraft();
                    int cxp = mc.displayWidth / 2;
                    int cyp = mc.displayHeight / 2;
                    pts = new int[][]{
                            {cxp, cyp}, {cxp - 40, cyp}, {cxp + 40, cyp},
                            {cxp, cyp - 40}, {cxp, cyp + 40}};
                    before = new int[pts.length];
                    for (int i = 0; i < pts.length; i++) {
                        before[i] = GlFilm.readRgb(pts[i][0], pts[i][1]);
                    }
                }
                // ---- 0.55.0：水的主体也走几何裁形（和六个颜料型印记同一条路）----
                //
                // 0.54.1 为了让水"确实看得见"退回了 {@code renderStandardBlockWithColorMultiplier}
                // —— 那是整面六个四边形，形状完全由贴图 alpha 决定：一格一格各自铺，
                // 组边界被齐平切断，格心永远是满的。玩家 2026-11-26 报的
                // "形状都不对、占用满整个方块"就是这个。
                //
                // 现在换成 {@link WearMesh#emit}：走 {@code RenderBlocks.renderFaceXxx}，
                // 顶点由原版发（所以颜色/亮度/半透明都正常），形状由 {@link WearCut}
                // 的门槛场按四邻裁 —— 一格里的哪一小块要不要画是算出来的。
                // 这条路 0.54.0 在 ISBRH 里试过，缺点是 8px 台阶；现在 GRID 提到 12，
                // 而且只有跨在团块边界上的面才真的细分，整面满覆盖时仍是一个四边形。
                //
                // 顶点 alpha 在这条路里恒为 1（{@code renderFaceXxx} 内部 {@code setColorOpaque_F}），
                // 半透明靠的是<b>贴图 alpha</b> 走 GL 混合 —— 也就是 0.40~0.53 一直成立的那一套。
                if (!OFF_BODY) {
                    WearMesh.emit(rb, block, world, x, y, z, wear, strength,
                            BODY_R, BODY_G, BODY_B);
                }
                if (before != null && probeLeft > 0) {
                    probeLeft--;
                    StringBuilder sb = new StringBuilder("水膜像素采样：");
                    int changed = 0;
                    for (int i = 0; i < pts.length; i++) {
                        int after = GlFilm.readRgb(pts[i][0], pts[i][1]);
                        sb.append(i == 0 ? "" : " | ").append(hex(before[i])).append("→")
                                .append(hex(after));
                        if (before[i] >= 0 && after >= 0 && before[i] != after) {
                            changed++;
                        }
                    }
                    sb.append(changed == 0
                            ? "　⇒ 五个点全都没变：这一层没画上去（深度被挡或没调度）"
                            : "　⇒ " + changed + "/5 个点变了：这一层确实画上去了");
                    say(sb.toString());
                }
            } finally {
                // 先提交，再换 GL 状态 —— 后面的加法高光要改 blendFunc，
                // 而 blendFunc 是"绘制时"生效的，攒在同一个批次里会一起用最后一个。
                endQuads(t);
                GlFilm.endNoLight(noLight);
            }
            drawn++;
            if (drawn == 1) {
                say("水膜已画出第一帧：" + x + "," + y + "," + z
                        + " 面=" + (block.getRenderType()) + " 图=" + WearIcons.ready());
            }
            if (!WearIcons.filmByTesr) {
                // 已证明"这条路能画"：从现在起方块渲染器不再把水烘进网格。
                // 但已经加载的区块里那一层是**烘进去的**（实心），必须重建成才让位，
                // 否则同一格会被画两遍（网格里一层实心 + 这里一层半透明）。
                //
                // 用**整包重建**而不是 markBlockRangeForRenderUpdate：后者只能覆盖
                // 这一格周围的一小片，走远了的下一个区块仍然是双层的，那种"有的地方
                // 更实"的毛病比一次卡顿难查得多。重建放到客户端 tick 里做（见
                // DecorSyncTicker），不能在渲染途中换 chunk 列表。
                WearIcons.filmByTesr = true;
                reloadRequested = true;
            }

            // ================= 第二遍：法线起伏（0.43.0；0.56.0 退役）=================
            // **动态水渍已去掉**（玩家 2026-11-26：「水渍去掉动态水渍」）。
            // 那一遍是"顶点按高度场真的在动 + 逐顶点算法线色"，两遍（压暗/提亮）
            // 都靠 {@code WAVE_N×WAVE_N} 的自发顶点，实机上又最容易被 Tessellator
            // 的粘性亮度坑到。现在水面只有：水膜 + 静态高光 + 静态涟漪反光。
            // 想找回来做 A/B：{@code -Dstructura.wear.waves=true}。
            double sec = (double) (world.getTotalWorldTime() & 0xFFFFF) + partialTicks;
            boolean wavy = WAVES && DecorFilm.waves(wear, td.film());
            if (wavy) {
                drawWavePass(t, world, x, y, z, wear, strength, sec,
                        dx * dx + dy * dy + dz * dz);
            }
            // 不用动态，但**反射法线仍然要有起伏**：平法线 + 菲涅尔 = 一块铝箔。
            // 用同一个高度场、把时间项冻结（sec = 0）就是"静止的细浪"——
            // 反光被它打碎成随视角滑动的碎光，而不是均匀一层。
            boolean relief = !wavy && RELIEF;

            // ================= 第三遍：静态高光（0.42.0 补回）=================
            // 网格那条路上 GLOW 是 {@code BlockBRenderer} 画的，{@code filmByTesr}
            // 一置位水渍整遍让路，高光**跟着一起没了** —— 这是 0.41.0 交付时留下的
            // 一个已知差异（"水自身的亮斑比以前弱一点"）。现在补回来。
            //
            // 顺序：必须排在起伏层**之后**。这一遍画在 y=1.001，起伏层在
            // 1.0015~1.0075，两者都不写深度，谁后画谁在上面 —— 高光放最后，
            // 水面原有的亮斑强度才和 0.42.0 完全一致，不会被起伏的暗面吃掉。
            drawGlowPass(t, rb, block, x, y, z, wear, strength);

            // ================= 第四遍：镜面反射（0.52.0）=================
            // 排在最后：这一层是"水面的最外层"，压在体积色、起伏明暗和高光之上
            // 才像一层真的镜面。静态水渍也画（法线纯竖直，反射只随视角滑、不抖）；
            // 动态水渍把起伏层的法线一起带进来，反射图像会被水纹拉弯。
            drawReflectPass(t, world, x, y, z, wear, strength, sec,
                    dx, dy, dz, wavy, relief);
        } finally {
            // 五件事都必须复位：Tessellator、逐面取图开关、override、blockAccess、GL。
            // 漏任何一个都不是"这一格画错"，而是后面所有几何跟着错 —— 一律 finally。
            //
            // 注意**不再**在这里 t.draw()：上面每一遍都是 {@code startDrawingQuads}
            // 配 {@code finally { t.draw(); }}。在已经 draw 过之后再来一次，
            // Tessellator 会抛 "Not tesselating!"（draw 里第一行就查 isDrawing）。
            // 偏移是 Tessellator 上的状态，不清掉的话**后面所有**几何都会跟着平移 ——
            // 满世界错位的代价比这一格不画大得多。
            t.setTranslation(0.0D, 0.0D, 0.0D);
            WearIcons.glow = false;
            WearIcons.end();
            rb.clearOverrideBlockTexture();
            rb.blockAccess = null;
            GlFilm.end(film);
        }
    }

    // ------------------------------------------------------------ 0.61.0：油污薄膜虹彩

    /**
     * 每帧给油污叠一层视角相关的虹彩。
     *
     * <p>主体油污仍然走 ISBRH 烘进网格（七种颜料一律如此），这里<b>只加光</b>：
     * RGB 全白的 {@code ctm_wear/2_white/*} 抠形状，颜色由 {@link WearMesh#emitTesrOil}
     * 逐顶点算。加法混合让底材透上来，不会把油污变成一层实色塑料。
     *
     * <p>和水面第 3 遍（静态高光）不同：那一遍是固定冷白，这里每个顶点的颜色
     * 都随膜厚和视线角变，所以必须单独一批、单独的 GL 状态，不能合批。
     */
    private static void drawOilIridescence(RenderBlocks rb, Block block, World world,
                                           int x, int y, int z, int wear, int strength,
                                           double dx, double dy, double dz) {
        if (OFF_IRID) {
            return;
        }
        if (!WearIcons.maskReady(DecorExtra.WEAR_OIL)) {
            if (!saidNoOilMask) {
                saidNoOilMask = true;
                say("油污虹彩跳过：白色遮罩没登记（ctm_wear/2_white/*）");
            }
            return;
        }
        Tessellator t = Tessellator.instance;
        boolean add = GlFilm.beginAdd();
        boolean noLight = GlFilm.beginNoLight();
        try {
            rb.blockAccess = world;
            rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
            rb.setRenderAllFaces(false);
            rb.enableAO = false;
            rb.clearOverrideBlockTexture();
            WearIcons.begin(wear, strength);
            GlFilm.clearBrightness(t);
            t.setTranslation(dx - x, dy - y, dz - z);
            startQuads(t);
            try {
                WearMesh.emitTesrOil(rb, block, world, x, y, z, wear, strength,
                        x - dx, y - dy, z - dz);
            } finally {
                endQuads(t);
            }
            if (!saidOil) {
                saidOil = true;
                say("油污虹彩已画第一帧：" + x + "," + y + "," + z
                        + " 浓度=" + strength + " 相机=" + String.format("%.1f/%.1f/%.1f",
                        x - dx, y - dy, z - dz));
            }
        } finally {
            t.setTranslation(0.0D, 0.0D, 0.0D);
            WearIcons.end();
            rb.clearOverrideBlockTexture();
            rb.blockAccess = null;
            GlFilm.endNoLight(noLight);
            GlFilm.end(add);
        }
    }

    // ------------------------------------------------------------ 第三遍：静态高光

    /**
     * 水面的**加法**高光层（{@code ctm_wear/5/*_hl.png}）—— 0.42.0 从方块渲染器搬过来。
     *
     * <p>必须单独一遍、换成 {@code SRC_ALPHA, ONE}：主体走 {@code SRC_ALPHA,
     * ONE_MINUS_SRC_ALPHA}，结果永远夹在 src 和 dst 之间 —— 白色地砖上水面只能
     * 被压暗，"比底材更亮"的反光**在真混合下画不出来**（0.30/0.31 两轮都栽在这）。
     *
     * <p>包围盒必须和第一遍**完全一致**：高光是"同一份顶点再画一次"，
     * 差一个像素就会看到一层亮边浮在水面之上。
     */
    private static void drawGlowPass(Tessellator t, RenderBlocks rb, Block block,
                                     int x, int y, int z, int wear, int strength) {
        if (wear != DecorExtra.WEAR_WATER || !WearIcons.glowReady() || OFF_GLOW) {
            return;
        }
        boolean add = GlFilm.beginAdd();
        try {
            WearIcons.glow = true;
            // 形状必须和主体**完全一致**：两边都走 {@link WearMesh#emit}，共用同一张
            // lattice 缓存（键含类型 + 掩码），所以高光是"同一份裁形再画一遍"，
            // 不会出现"水被啃掉了、高光还留着"的亮边。
            //
            // 0.56.0 之前这里是 {@code renderStandardBlockWithColorMultiplier} + 比例撑开
            // ({@code -e…1+e})。比例撑开治不了面心的 z-fighting（面正中那点位置不变），
            // 而 emit 里每个面统一沿法线外推 {@code EOUT} —— 边缘和中心都不闪。
            rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
            rb.setRenderAllFaces(false);
            rb.clearOverrideBlockTexture();
            startQuads(t);
            try {
                WearMesh.emit(rb, block, rb.blockAccess, x, y, z, wear, strength,
                        1.0F, 1.0F, 1.0F);
            } finally {
                endQuads(t);
            }
        } finally {
            WearIcons.glow = false;
            GlFilm.end(add);
        }
    }

    // ------------------------------------------------------------ 第二遍：法线起伏

    private static final double TWO_PI = Math.PI * 2.0D;

    /**
     * 网格边长：每格切成 {@code n×n} 个四边形。
     *
     * <p>最短的那组波是 0.93 格一个周期（见 {@link #waveField}），n=6 时每波长
     * 6.5 个采样点 —— 顶点色插值之后高光过渡已经连续，看不出"低多边形"的棱线。
     * 再往上加只是翻倍顶点，肉眼换不出差别。
     */
    private static final int WAVE_N = 6;

    /**
     * 动态水渍（第二遍）总开关，<b>0.56.0 起默认关</b>。
     *
     * <p>玩家 2026-11-26 明确要求去掉动态水渍。留这个开关只为 A/B 对照：
     * {@code -Dstructura.wear.waves=true} 能把 0.43.0 那套起伏原样带回来。
     */
    private static final boolean WAVES =
            Boolean.parseBoolean(System.getProperty("structura.wear.waves", "false"));

    /**
     * 静态微起伏（反射层专用），默认开。
     *
     * <p>没有动态之后，如果反射法线也是纯竖直的，菲涅尔就只剩"一整片均匀的环境色"——
     * 看着像铺了层铝箔。这里把同一个高度场的<b>时间项冻结</b>当法线用：
     * 水面自己有静止的细浪，反光被它打碎成随视角滑动的碎光。
     * {@code -Dstructura.wear.relief=false} 可退回"纯平面镜"。
     */
    private static final boolean RELIEF =
            Boolean.parseBoolean(System.getProperty("structura.wear.relief", "true"));

    /** 只画这么远之内的起伏。再远每格只剩几个像素，全是白花的顶点。 */
    private static final double WAVE_RANGE = 26.0D;

    /** 几何起伏的振幅（格）：±3 毫米。真水面也就这个量级，肉眼主要靠光影去读。 */
    private static final double WAVE_AMP = 0.0030D;

    /**
     * 法线坡度增益 —— <b>这一层"像法线贴图"的关键就是这个数</b>。
     *
     * <p>位移只有 3 毫米，按真几何算出来的坡度不到 1°，光照几乎不动。
     * 而真实的法线贴图干的也正是这件事：<b>几何几乎不动，法线按放大的地形走</b>。
     * 这里把梯度乘 0.30，法线偏角被拉到 15~30°，光照明暗才读得出"起伏"。
     * 调大 = 水更"抖"、亮暗更碎；调小 = 更接近镜面。
     */
    private static final double WAVE_SLOPE = 0.30D;

    /**
     * 静态细浪的坡度增益（0.56.0 加）—— 比动态那一档<b>低</b>。
     *
     * <p>动态的浪一直在变，坡度大一点才看得出"在动"；静态的浪永远停在那里，
     * 坡度给足 0.30 会把反射方向掰到 30°，倒影被扭成固定花纹，像一层油膜。
     * 0.14 只把法线推开 8° 左右：碎光还在，条带感不明显。
     */
    private static final double RELIEF_SLOPE = 0.14D;

    // 光源方向与半角向量，类加载时算一次。
    // 取 normalize(0.5, 0.866, -0.5)：从斜上方来，和 MC 的天光同侧 ——
    // 这样"迎光的一侧亮"不会和世界里的影子方向打架。
    private static final double L_X;
    private static final double L_Y;
    private static final double L_Z;
    /** 半角向量 {@code normalize(L + V)}，V = 正上方（俯视看水面，视线基本垂直）。 */
    private static final double H_X;
    private static final double H_Y;
    private static final double H_Z;
    /** 平水面的高光值 —— 每点都要减掉，否则整片水面会匀匀地亮一层。 */
    private static final double BASE_SPEC;
    /** 平水面的漫反射值，用来算"比平均亮多少 / 暗多少"。 */
    private static final double BASE_DIFF;

    static {
        double lx = 0.5D;
        double ly = 0.866D;
        double lz = -0.5D;
        double ll = Math.sqrt(lx * lx + ly * ly + lz * lz);
        L_X = lx / ll;
        L_Y = ly / ll;
        L_Z = lz / ll;
        double hx = L_X;
        double hy = L_Y + 1.0D;      // + 视线 (0,1,0)
        double hz = L_Z;
        double hl = Math.sqrt(hx * hx + hy * hy + hz * hz);
        H_X = hx / hl;
        H_Y = hy / hl;
        H_Z = hz / hl;
        BASE_SPEC = Math.pow(H_Y, 18.0D);
        // 基准取"比平水面略低"而不是正上方：波面法线大半时间是斜的，
        // 用 0 当基准会让整片水匀匀地被压暗（合成预览里就是一片灰）。
        // 减 0.055 之后亮暗大致对半分，水才是"有起有伏"而不是"整体发暗"。
        BASE_DIFF = L_Y - 0.055D;
    }

    /** 逐顶点现算的梯度暂存（[0]=∂h/∂x，[1]=∂h/∂z）。渲染线程单线程，不必每次 new。 */
    private static final double[] GRAD = new double[2];

    /**
     * 水面**起伏 / 法线**那一层 —— 0.43.0 用来替掉 0.42.0 的波光贴图层。
     *
     * <h3>0.42.0 的波光为什么不对味</h3>
     * 那一层是"一张碎光图 + 顶点 alpha 行波"。读起来是水面上<b>浮着一层会动的亮斑</b>；
     * 用户的原话是"想要凹凸起伏"—— 要让水面<b>自己</b>在光里起伏，
     * 而不是把一朵花贴上去再让它飘。差别就在于明暗跟不跟着<b>法线</b>走。
     *
     * <h3>没有着色器怎么做动态法线</h3>
     * 1.7.10 的固定管线没有法线贴图这套东西，但"法线 → 明暗"这件事本来就长在
     * {@code GL_LIGHTING} 里。既然塞不进一张法线图，那就<b>把法线算出来</b>：
     * <ul>
     *   <li>顶面切成 {@code WAVE_N × WAVE_N} 个四边形，顶点按高度场真的<b>在动</b>
     *       （±3 毫米，贴着看水面轮廓能看出起伏）；</li>
     *   <li>每个顶点用高度场的<b>解析梯度</b>算一条被放大的法线，点积光源得漫反射，
     *       再用半角向量算一道窄高光；</li>
     *   <li>结果不画进贴图，而是<b>写进顶点色</b>：暗面叠深青、亮面叠天光白。</li>
     * </ul>
     * 于是"凹凸"是每帧现算的、随时间流动的，而且不依赖任何贴图 ——
     * 水渍贴图整个换掉，它照样在动。
     *
     * <h3>为什么是两遍（暗 + 亮）</h3>
     * 一遍画不出完整的明暗：{@code SRC_ALPHA, ONE_MINUS_SRC_ALPHA} 的结果永远夹在
     * src 和 dst 之间，白色地砖上"比底材更亮"根本画不出来；反过来
     * {@code SRC_ALPHA, ONE} 只能加不能减，凹处压不暗。所以拆成一遍压暗、一遍提亮，
     * 两遍都用<b>同一张水渍图的 UV 和 alpha</b> 当遮罩 —— 形状和主体逐像素重合，
     * 不会在格内留下一块矩形的"水的影子"。
     *
     * <h3>为什么格线上不会断</h3>
     * 高度场、梯度、法线全部只由<b>世界坐标 + 时间</b>决定：公共边两侧取到的是
     * 同一个函数、同一个入参，逐位相同。UV 用 {@code getInterpolatedU} 按格内坐标算，
     * 和 {@code RenderBlocks} 顶面那条路是同一套公式 —— 所以两层纹理严丝合缝。
     */
    private static void drawWavePass(Tessellator t, World world, int x, int y, int z,
                                     int wear, int strength, double sec, double distSq) {
        if (distSq > WAVE_RANGE * WAVE_RANGE) {
            return;
        }
        IIcon ic = WearIcons.iconAt(world, x, y, z, 1, wear, strength);
        if (ic == null) {
            return;
        }
        cutType = wear;
        WearCut.reset();
        cutMask = WearCut.mask(world, x, y, z, 1, wear);
        // ---- 暗面：正常混合，把背光的那一半压下去 ----
        boolean film = GlFilm.beginWater();
        boolean noLight = GlFilm.beginNoLight();
        try {
            startQuads(t);
            try {
                waveGrid(t, ic, x, y, z, sec, false);
            } finally {
                endQuads(t);
            }
        } finally {
            GlFilm.endNoLight(noLight);
            GlFilm.end(film);
        }
        // ---- 亮面：加法混合，把迎光的那一半（含高光）提上去 ----
        boolean add = GlFilm.beginAdd();
        noLight = GlFilm.beginNoLight();
        try {
            startQuads(t);
            try {
                waveGrid(t, ic, x, y, z, sec, true);
            } finally {
                endQuads(t);
            }
        } finally {
            GlFilm.endNoLight(noLight);
            GlFilm.end(add);
        }
    }

    /** 一层起伏面：{@code WAVE_N × WAVE_N} 个四边形，逐顶点算法线色。 */
    /**
     * 当前这一格的裁形上下文 —— 起伏层和反射层都是<b>顶面</b>的独立网格，
     * 必须和水膜用同一个 {@link WearCut#cut}、同一套噪声，否则会出现
     * "水膜被裁掉了、起伏层还在那里画一个方块轮廓"。
     *
     * <p>15 = 四邻全接续 = 不收口，是中性值；两层用完不复位也不会误裁别的东西
     * （这两个顶点函数只被这两层调用）。
     */
    private static int cutType;
    private static int cutMask = 15;

    private static void waveGrid(Tessellator t, IIcon ic, int x, int y, int z,
                                 double sec, boolean lit) {
        final int n = WAVE_N;
        // 基准高度：水膜在 +0.001，这里抬到 +0.0045，起伏 ±0.003 ——
        // 最低点 +0.0015 仍在膜之上，两层的深度永远不打架，也不会被底材挡掉。
        final double base = y + 1.0D + 0.0045D;
        for (int i = 0; i < n; i++) {
            double u0 = (double) i / n;
            double u1 = (double) (i + 1) / n;
            for (int j = 0; j < n; j++) {
                double v0 = (double) j / n;
                double v1 = (double) (j + 1) / n;
                // 绕序照抄 RenderBlocks.renderFaceYPos（javap 逐条核过）：
                // (maxU,maxV) → (maxU,minV) → (minU,minV) → (minU,maxV)。
                // 自己排一个"更自然"的顺序就是给自己找背面剔除的麻烦 ——
                // 顶面被剔掉的表现是"水整层看不见"。
                waveVertex(t, ic, x, z, u1, v1, base, sec, lit);
                waveVertex(t, ic, x, z, u1, v0, base, sec, lit);
                waveVertex(t, ic, x, z, u0, v0, base, sec, lit);
                waveVertex(t, ic, x, z, u0, v1, base, sec, lit);
            }
        }
    }

    private static void waveVertex(Tessellator t, IIcon ic, int x, int z,
                                   double u, double v, double base,
                                   double sec, boolean lit) {
        double wx = x + u;
        double wz = z + v;
        GRAD[0] = 0.0D;
        GRAD[1] = 0.0D;
        double h = waveField(wx, wz, sec);

        // 法线 n = normalize(-s·∂h/∂x, 1, -s·∂h/∂z)。坡度已经乘过放大系数，
        // 所以这不是"3 毫米起伏的真法线"，而是被夸到肉眼能看见的那一条。
        double nx = -WAVE_SLOPE * GRAD[0];
        double nz = -WAVE_SLOPE * GRAD[1];
        double inv = 1.0D / Math.sqrt(nx * nx + 1.0D + nz * nz);
        nx *= inv;
        nz *= inv;
        double ny = inv;

        // 漫反射取"相对平水面的偏移"而不是绝对值：水面整体该多亮由贴图和底材决定，
        // 这一层只负责起伏带来的那点明暗差。高光同理，减掉 BASE_SPEC 之后
        // 只有"比平面更对准半角"的地方才会闪。
        double rel = (nx * L_X + ny * L_Y + nz * L_Z) - BASE_DIFF;
        double m = Math.max(0.0D, nx * H_X + ny * H_Y + nz * H_Z);
        double spec = Math.max(0.0D, Math.pow(m, 18.0D) - BASE_SPEC);

        double a;
        float cr;
        float cg;
        float cb;
        if (lit) {
            a = clamp01(rel / 0.24D) * 0.26D + spec * 0.62D;
            if (a > 0.82D) {
                a = 0.82D;
            }
            cr = 0.78F;
            cg = 0.90F;
            cb = 1.00F;
        } else {
            a = clamp01(-rel / 0.38D) * 0.38D;
            cr = 0.03F;
            cg = 0.10F;
            cb = 0.16F;
        }
        // 跨格裁形（0.54.0）：顶面 u 沿 +x、v 沿 +z，所以噪声坐标就是 (x+u, z+v)
        if (cutMask != 15) {
            a *= WearCut.cut(cutType, cutMask, u, v, x + u, z + v);
        }
        t.setColorRGBA_F(cr, cg, cb, (float) a);
        // UV 走 getInterpolatedU/V，和 RenderBlocks 顶面同一套映射：
        // u 随 +x、v 随 +z，格内 0..16。贴图 alpha 会乘在顶点 alpha 上（GL_MODULATE），
        // 所以水痕轮廓之外本来就 a=0，不会糊出方格。
        t.addVertexWithUV(wx, base + WAVE_AMP * h, wz,
                ic.getInterpolatedU(u * 16.0D), ic.getInterpolatedV(v * 16.0D));
    }

    // ------------------------------------------------------------ 第四遍：镜面反射

    /**
     * 水膜主体的染色 —— 0.53.0 起<b>不再是纯白</b>。
     *
     * <h3>为什么必须压暗（对比油渍得出的结论）</h3>
     * 油渍是不透明层，走区块网格 → 地形 gbuffer，光影会按材质给它直射光、天光、
     * 雾和色调映射；它"看起来湿"靠的是<b>暗底 + 亮高光</b>这个对比。
     *
     * <p>水渍 0.51.0 把贴图 alpha 降到 130~200 之后，主体用的还是
     * {@code (1,1,1)} 的白乘子，贴图本身 RGB 约 {@code (84,98,121)}（亮度 97）。
     * 于是它叠在<b>亮地砖</b>上只是"稍微压暗一点点"，叠在<b>暗地砖</b>上却是
     * "整体提亮成灰雾" —— 实机里那正是"像一层塑料膜"而不是水。
     * 水是吸收介质：<b>水面永远比它映着的东西暗一档</b>，亮的只有反射。
     *
     * <p>这一组数把膜压到 {@code 0.62/0.70/0.82}（偏冷的深水色，比贴图原色再暗三成），
     * 目的是<b>给反射腾出对比空间</b>：底色不再贴着天花板的亮度，
     * 菲涅尔反射一上来就能读出来。alpha 一点没动，底材照样透得出来。
     *
     * <p>0.53.0 曾把它抬到 {@code 0.74/0.82/0.92}（等于整体<b>变亮</b> 19%，
     * 和注释里"暗一档"的说法是矛盾的），叠上当时满值的反射遮罩就成了
     * "整块方块都在发光"。0.53.1 退回 0.52.3 验收过的这一组。
     */
    /**
     * 水膜的<b>主体染色</b>。
     *
     * <h3>它为什么会让浅色底材显得很暗</h3>
     * 水渍贴图自己的 albedo 就是深蓝灰（实测 5/4.png 平均 77,90,113 ≈ 0.30~0.44），
     * 它本来就是"照着深色金属底材"调的。渲染时还要再乘两道：
     * 这个染色（0.62/0.70/0.82）和面明暗（侧面 0.8）。三样相乘只剩 <b>0.15~0.20</b>
     * —— 铺在碳板上"看着刚刚好"，铺到浅色大理石上就是一块块深色斑。
     *
     * <p><b>0.55.0 起默认改成 1,1,1（不压暗）</b>：水渍不再走"正版整面渲染 + 三道相乘"，
     * 而是和六个颜料型一样走几何裁形，面明暗由 {@code WearMesh.shade()} 给一次。
     * 把 0.62 那组叠回去只会让浅色底材更黑，所以默认取贴图本色。
     * 想按老样子压暗，仍然可以用 {@code -Dstructura.wear.body=r,g,b}。
     */
    private static final float[] BODY = body();

    private static float[] body() {
        String s = System.getProperty("structura.wear.body", "");
        if (s.length() > 0) {
            String[] p = s.split(",");
            if (p.length == 3) {
                try {
                    return new float[]{Float.parseFloat(p[0].trim()),
                            Float.parseFloat(p[1].trim()), Float.parseFloat(p[2].trim())};
                } catch (NumberFormatException e) {
                    // 参数写坏了就用默认值，绝不能因为调试参数让渲染线程挂掉
                }
            }
        }
        return new float[]{1.0F, 1.0F, 1.0F};
    }

    private static final float BODY_R = BODY[0];
    private static final float BODY_G = BODY[1];
    private static final float BODY_B = BODY[2];

    /**
     * 反射强度下限 —— 正对着看（视线垂直于水面）时的那一点底噪。
     *
     * <p>真实水 F0 只有 0.02。游戏里照物理给，俯视就"完全没有反光"，
     * 用户三轮都说"太差"，所以这一档不能降。
     *
     * <p><b>0.56.0 从 0.20 抬到 0.30</b>：动态水渍去掉之后，水面不再有"自己在动"
     * 的明暗，俯视时如果反射只剩两成，整片水就是一层灰膜。抬到 0.30 之后
     * 正上方看也有可见的天光，配合静态细浪 + 太阳高光，"普通水渍也有反光"才成立。
     */
    private static final double REFLECT_BASE = 0.30D;

    /**
     * 贴图 alpha 的补偿系数。
     *
     * <p>反射层的最终 alpha = 顶点 alpha × 贴图 alpha（{@code GL_MODULATE}），
     * 而水渍贴图的 alpha 已经被 0.51.0 降到 130~200（0.51~0.78）。
     * 不补偿的话最厚那档只剩七成，掠射角的镜面就"起不来"。
     * 取 0.70 是按浓度 5（200/255）估的中值 —— 薄水渍上反射略强一点，
     * 反而对：水越浅，底下越硬，反光越像镜子。
     */
    private static final double REFLECT_COMP = 1.00D;

    /** 反射层的高度：压在起伏层（1.0015~1.0075）之上 1 毫米处的一层薄膜。 */
    private static final double REFLECT_LIFT = 0.0002D;

    /**
     * 走世界射线的最远距离（格）。
     *
     * <p>每个顶点一条射线、25 步、每步一次 {@code getBlock}，一格就是 36×25 ≈ 900 次查询；
     * 全视野几百格会直接把渲染线程按死。所以只让<b>近处</b>的格子走射线 ——
     * 那些格子占的屏幕面积最大、倒影也最该清楚；远处的格子退回纯天空，
     * 反正那么远本来也糊成一片。
     */
    private static final double PROBE_RANGE = 14.0D;

    /**
     * 水面镜面反射那一遍。
     *
     * <h3>为什么要菲涅尔</h3>
     * 真正的镜面读感是<b>近透远亮</b>：脚底下的水看得见底材，几十格外的水面
     * 几乎全是天空。物理上就是 Schlick 近似 {@code F = (1 - cosθ)^3}，
     * θ 是视线与法线的夹角。这里逐顶点算（相机坐标 TESR 本来就有，
     * {@code dx/dy/dz} 就是方块到相机的向量）。
     *
     * <p>不这么做的后果很具体：整片水面一样亮，看着像铺了一层铝箔，
     * 而不是水 —— 那正是"再来一层高光"永远做不像的原因。
     *
     * <h3>几何</h3>
     * 和起伏层<b>共用同一份高度场和梯度</b>（{@link #waveField}）：动态水渍切
     * {@code WAVE_N×WAVE_N} 个格子，静态水渍一格一个四边形。两层的反射向量
     * 来自同一个法线，所以反射的扭曲和水纹严丝合缝，不会各晃各的。
     */
    private static void drawReflectPass(Tessellator t, World world, int x, int y, int z,
                                        int wear, int strength, double sec,
                                        double dx, double dy, double dz,
                                        boolean wavy, boolean relief) {
        if (wear != DecorExtra.WEAR_WATER || OFF_REFLECT) {
            return;
        }
        // 取**白色遮罩**那一套图标，不是主体水渍图：反射的颜色写在顶点色里，
        // 而 Iris 的 gbuffer 会把顶点色乘到贴图上 —— 用原图（蓝灰）会把环境色
        // 压暗三倍。遮罩 RGB 全白，乘出来就是环境色本身，alpha 仍逐像素抠形状。
        if (!WearIcons.maskReady()) {
            // 静默跳过是 0.52.x 埋下的坑：实机上"水面不反光"和"这一层没画"
            // 在画面上完全一样，日志里却一个字都没有，只能靠猜。
            if (!saidNoMask) {
                saidNoMask = true;
                say("反射层跳过：白色遮罩没登记（ctm_wear/5_white/*），"
                        + "水面只剩膜 + 起伏 + 高光");
            }
            return;
        }
        IIcon ic = WearIcons.maskIcon(wear, strength, 1, x, y, z);
        if (ic == null) {
            if (!saidNoMask) {
                saidNoMask = true;
                say("反射层跳过：这一格的遮罩切块取不到（type=" + wear
                        + " strength=" + strength + "）");
            }
            return;
        }
        cutType = wear;
        WearCut.reset();
        cutMask = WearCut.mask(world, x, y, z, 1, wear);
        // 夜里反射要跟着暗：0=正午 11=深夜，取天空光衰减的 85%。
        // 名字是 calculateSkylightSubtracted(float)（MCP），1.7.10 里没有
        // getSkylightSubtracted 这个无参版本 —— 0.52.0 第一次构建就栽在这。
        int sky = world.calculateSkylightSubtracted(1.0F);
        float day = 1.0F - (sky / 15.0F) * 0.85F;

        double camX = x - dx;
        double camY = y - dy;
        double camZ = z - dz;

        // 本格亮度：天空那一路要按它压暗（黑屋子里不该映出一片发光的天空）。
        // 命中方块那一路自己按命中点取光，不用这个。
        float localLight = WorldReflect.light(world, x, y, z);

        // 只有近处的格子值得走射线。远处的格子每格只剩几十个像素，
        // 而且射线在那么远的尺度上本来就该被雾吃掉 —— 直接落到天空那一路，
        // 既省 CPU，又避免"远处的倒影比近处还清楚"这种反直觉的观感。
        double distSq = dx * dx + dy * dy + dz * dz;
        double probeLen = distSq <= PROBE_RANGE * PROBE_RANGE ? WorldReflect.LEN : 0.0D;

        // 混合方式**不是**加法。菲涅尔的公式是
        //   final = 环境 × F + 底色 × (1 - F)
        // 而 SRC_ALPHA / ONE_MINUS_SRC_ALPHA 干的正好就是 src·a + dst·(1-a) ——
        // 所以把 F 直接写进顶点 alpha 就是这条公式本身。
        // 用加法（SRC_ALPHA, ONE）的话掠射角会变成"底色 + 环境色"，亮到发白，
        // 一片水塘在远处看着像一块过曝的金属板。
        boolean film = GlFilm.beginWater();
        boolean noLight = GlFilm.beginNoLight();
        try {
            startQuads(t);
            try {
                reflectGrid(t, ic, world, x, y, z, sec, camX, camY, camZ,
                        wavy, relief, day, localLight, probeLen);
            } finally {
                endQuads(t);
            }
            if (!saidReflect) {
                saidReflect = true;
                // 这一行是判断"反射层到底有没有画"的唯一直接证据。
                // 没有它，"水面不反光"就只剩猜：遮罩没登记？批次没提交？还是单纯太暗？
                say("反射层已画第一帧：" + x + "," + y + "," + z
                        + " 遮罩=" + ic.getClass().getSimpleName()
                        + " 动态=" + wavy + " day=" + String.format("%.2f", day)
                        + " 本格亮度=" + String.format("%.2f", localLight)
                        + " 采样=世界射线");
            }
        } finally {
            GlFilm.endNoLight(noLight);
            GlFilm.end(film);
        }
    }

    /** 反射层的"已画出第一帧"只打一次。 */
    private static boolean saidReflect;

    /** "遮罩缺失所以整层没画"只报一次 —— 没有这行，实机上和"参数太弱"分不开。 */
    private static boolean saidNoMask;

    private static void reflectGrid(Tessellator t, IIcon ic, World world, int x, int y, int z,
                                    double sec, double camX, double camY, double camZ,
                                    boolean wavy, boolean relief,
                                    float day, float localLight, double probeLen) {
        // **无论静态还是动态，都用 WAVE_N×WAVE_N 的网格**。
        // 静态水渍若退化成"一格一个四边形"，反射色只有四个顶点、在格内线性插值，
        // 相邻两格的渐变在格线上会断开 —— 那是比"不反光"更糟的方框感。
        // wavy 只决定顶点的高度和法线要不要随波起伏，不决定几何密度。
        final int n = WAVE_N;
        final double base = y + 1.0D + 0.0045D + REFLECT_LIFT;
        for (int i = 0; i < n; i++) {
            double u0 = (double) i / n;
            double u1 = (double) (i + 1) / n;
            for (int j = 0; j < n; j++) {
                double v0 = (double) j / n;
                double v1 = (double) (j + 1) / n;
                // 绕序照抄起伏层（也就是 renderFaceYPos），背面剔除才不会把这一层剔掉
                reflectVertex(t, ic, world, x, z, u1, v1, base, sec, camX, camY, camZ,
                        wavy, relief, day, localLight, probeLen);
                reflectVertex(t, ic, world, x, z, u1, v0, base, sec, camX, camY, camZ,
                        wavy, relief, day, localLight, probeLen);
                reflectVertex(t, ic, world, x, z, u0, v0, base, sec, camX, camY, camZ,
                        wavy, relief, day, localLight, probeLen);
                reflectVertex(t, ic, world, x, z, u0, v1, base, sec, camX, camY, camZ,
                        wavy, relief, day, localLight, probeLen);
            }
        }
    }

    private static void reflectVertex(Tessellator t, IIcon ic, World world, int x, int z,
                                      double u, double v, double base, double sec,
                                      double camX, double camY, double camZ,
                                      boolean wavy, boolean relief,
                                      float day, float localLight, double probeLen) {
        double wx = x + u;
        double wz = z + v;
        double nx;
        double ny;
        double nz;
        double h = 0.0D;
        if (wavy || relief) {
            GRAD[0] = 0.0D;
            GRAD[1] = 0.0D;
            // 动态用真实时间；静态（0.56.0 默认）把时间项冻结 —— 同一片细浪永不移动，
            // 但法线照样偏 15~30°，菲涅尔才有东西可"碎"。
            h = waveField(wx, wz, wavy ? sec : 0.0D);
            // 和起伏层同一套法线（坡度已乘放大系数），这样两层的水纹完全对齐
            double slope = wavy ? WAVE_SLOPE : RELIEF_SLOPE;
            nx = -slope * GRAD[0];
            nz = -slope * GRAD[1];
            double inv = 1.0D / Math.sqrt(nx * nx + 1.0D + nz * nz);
            nx *= inv;
            nz *= inv;
            ny = inv;
        } else {
            nx = 0.0D;
            ny = 1.0D;
            nz = 0.0D;
        }
        // 法线不再交给 GL（0.52.0 用 glTexGen + GL_REFLECTION_MAP，在 core profile 里
        // 那个函数指针是 0，一调用就是 EXCEPTION_ACCESS_VIOLATION）。这里自己算反射向量。
        // setNormal 仍然留着：起伏层用它参与光照，这一层虽然关了光照，但对齐法线
        // 能让将来接别的着色方式时不用再改。

        // 视线（从表面指向相机）与菲涅尔
        double vy = camY - (base + WAVE_AMP * h);
        double vx = camX - wx;
        double vz = camZ - wz;
        double vl = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (vl < 1.0E-6D) {
            vl = 1.0E-6D;
        }
        vx /= vl;
        vy /= vl;
        vz /= vl;
        double cos = nx * vx + ny * vy + nz * vz;
        if (cos < 0.0D) {
            cos = 0.0D;
        } else if (cos > 1.0D) {
            cos = 1.0D;
        }

        // 反射向量 R = 2(N·V)N - V。水面基本都朝上，所以 R 的 y 为正 ——
        // 采到的是天空那一侧，远看自然就"映着天"。
        double rx = 2.0D * cos * nx - vx;
        double ry = 2.0D * cos * ny - vy;
        double rz = 2.0D * cos * nz - vz;
        // 反射色的来源：沿 (rx,ry,rz) 在体素世界里走一条射线，撞到方块就用它的颜色，
        // 撞不到才是天空。这是 0.53.0 和 0.52.x 的根本区别 ——
        // 之前这里只有一条竖直渐变，"映着什么"完全不存在，所以怎么调都"不反光"。
        // 近处的格子才走射线（跟着相机变，远到一定程度射线已经没有意义），
        // 远处的格子传一个 < START 的长度，直接落到天空那一路。
        WorldReflect.sample(world, wx, base + WAVE_AMP * h, wz, rx, ry, rz,
                probeLen, localLight, day, sec, ENV);

        // ---- 太阳高光（0.56.0 加）----
        // 反射向量对准光源 → 水面上出现一块亮斑（就是"太阳的倒影"）。
        // 静态细浪把法线打歪，R 逐顶点不同，所以这块亮斑会随视角滑动、被浪碎成几点；
        // 换成平法线时它只会是均匀一层 —— 那正是"水不亮"的原因之一。
        // pow 60 收窄：给宽了整片水一过曝就发白，看着像油膜的彩虹。
        double sd = rx * L_X + ry * L_Y + rz * L_Z;
        if (sd > 0.0D) {
            // 幂 26（不是物理的几百）：1.7.10 里没有真实太阳方向，L 是人造的斜上方，
            // 收太窄就"永远射不中"，水面看着没高光；26 让正常俯视 30~60° 都能吃到一点。
            double spec = Math.pow(sd, 26.0D) * 0.60D * day;
            if (spec > 0.0D) {
                ENV[0] = (float) Math.min(1.0D, ENV[0] + spec);
                ENV[1] = (float) Math.min(1.0D, ENV[1] + spec);
                ENV[2] = (float) Math.min(1.0D, ENV[2] + spec);
            }
        }

        // Schlick：F = (1 - cosθ)^n。俯视近处 F→0（透出底色），远处掠射 F→1（像镜子）。
        // 菲涅尔：物理上是 (1-cos)^5（水的 F0≈0.02），游戏里那样等于"俯视完全没反光"——
        // 实机验收的原话是"反射效果还没油渍的污染强"。
        // 0.53.0 把幂从 1.6 收到 1.30：45° 处 0.35 → 0.37、20° 处 0.57 → 0.62、
        // 掠射封顶仍是 0.95 —— "斜着看过去是一片镜子"必须在正常视角下就成立，
        // 而不是只有贴着地平线的那一条才反光。
        double t1 = 1.0D - cos;
        double a = REFLECT_BASE + (1.0D - REFLECT_BASE) * Math.pow(t1, 1.30D);
        a /= REFLECT_COMP;
        // 0.53.1：**不再让反射吃掉整片水渍**。
        //
        // 0.53.0 的上限是 0.95，配合当时"遮罩 alpha 一律 255"，等于在浓度 5
        // （中心格覆盖率 81~93%）上糊了一层 95% 不透明的环境色 —— 实机原话是
        // "整个方块反光了"。反射本该是水**表面**的一层光泽，水渍自己的颜色、
        // 水痕的浓淡必须始终透得出来，否则就成了一块贴在地上的镜子。
        //
        // 0.85 只是封顶：真正的层次交给遮罩贴图的 alpha（见 ctm_wear/5_white，
        // 那里已经按水痕明暗做了 95~240 的权重），所以深处接近镜面、薄处只有浅光。
        if (a > 0.88D) {
            a = 0.88D;
        }
        // 跨格裁形（0.54.0）：和水膜同一套函数，形状逐像素对齐
        if (cutMask != 15) {
            a *= WearCut.cut(cutType, cutMask, u, v, x + u, z + v);
        }
        t.setColorRGBA_F(ENV[0], ENV[1], ENV[2], (float) a);
        // 位置抬升只在动态时做：静态细浪只需要法线，几何保持一张平面，
        // 免得水膜（平面）与反射层（±3mm）在极近视角下露缝。
        t.addVertexWithUV(wx, base + (wavy ? WAVE_AMP * h : 0.0D), wz,
                ic.getInterpolatedU(u * 16.0D), ic.getInterpolatedV(v * 16.0D));
    }

    /** 反射色的输出缓冲（{@code WorldReflect.sample} 写、渲染线程单线程，不必每次 new）。 */
    private static final float[] ENV = new float[3];

    /**
     * 水面高度场 —— <b>三组方向波叠加，返回 [-1,1]，同时把梯度写进 {@link #GRAD}</b>。
     *
     * <h3>为什么用解析梯度而不是差分</h3>
     * 每个顶点本来就要 sin，顺手取一次 cos 就有导数了；差分要再求两次高度
     * （多一倍三角）。而且差分有步长误差：步长取大了高光被抹平，取小了浮点噪声会抖。
     *
     * <h3>为什么三组方向各不相同、波长互不整除</h3>
     * 一组正弦是规整的平行条纹，一眼就假。三组（1.7 / 1.2 / 0.9 格）斜着交叉之后，
     * 干涉图样既不成栅格、也不会在视野里"排队"。
     * <p><b>波长为什么定在 1 格上下</b>：MC 里一格就是一米，风起时的涟漪也就
     * 十几厘米到三十厘米 —— 一格画三五个波才像水；波长给到 3 格那种，
     * 一小片水渍上只有半个波，看起来是"雾在飘"而不是"水在动"。
     *
     * <h3>为什么用世界坐标</h3>
     * 相邻两格在公共边上取的是<b>同一个函数、同一个入参</b>，高度与法线逐位相同 ——
     * 这是"格线不露缝"的唯一保证（UV 变换、格内小数这些"省事"的走法都会破坏它）。
     */
    private static double waveField(double wx, double wz, double sec) {
        double h = 0.0D;
        // 三条幅度之和 = 1.0，于是 h ∈ [-1,1]
        // 主波占一半幅度、方向集中 —— 水面反光本来就该是"成条"的，
        // 三组等幅各朝 120° 只会得到一片各向同性的雾。后两组负责把条带打碎、打弯。
        h += wave(wx, wz, sec, 0.560D, 0.180D, 0.0130D, 0.50D);   // 波长 1.7 格
        h += wave(wx, wz, sec, 0.200D, 0.780D, 0.0095D, 0.30D);   // 波长 1.2 格
        h += wave(wx, wz, sec, -0.550D, 0.920D, 0.0175D, 0.20D);  // 波长 0.9 格
        return h;
    }

    /**
     * 一组行波。
     *
     * @param kx  波数 x（周/格）
     * @param kz  波数 z（周/格）
     * @param spd 相位速度（周/tick）：0.013 约等于 3.8 秒走一个周期，接近微风下的水面
     */
    private static double wave(double wx, double wz, double sec,
                               double kx, double kz, double spd, double amp) {
        double th = TWO_PI * (kx * wx + kz * wz - spd * sec);
        double c = Math.cos(th);
        double k = amp * TWO_PI;
        GRAD[0] += k * kx * c;
        GRAD[1] += k * kz * c;
        return amp * Math.sin(th);
    }

    private static double clamp01(double v) {
        return v < 0.0D ? 0.0D : (v > 1.0D ? 1.0D : v);
    }

    /** 进入时 Tessellator 被外部留在绘制态这件事只报一次。 */
    private static boolean saidBusy;

    /**
     * 开一个新批次 —— <b>不假设进来时 Tessellator 是干净的</b>。
     *
     * <h3>为什么必须这样</h3>
     * 0.42.0 第一次跑就崩在 {@code startDrawingQuads}：{@code IllegalStateException:
     * Already tessellating!}。栈是
     * {@code CeleritasWorldRenderer.dispatchTE → TileEntityRendererDispatcher
     * → renderTileEntityAt}，也就是说<b>还没轮到我们，{@code isDrawing} 已经是 true</b>。
     * Angelica 在世界加载那个阶段会借用全局 Tessellator 收几何，收没收干净不归我们管。
     *
     * <p>0.41.0 直接 {@code startDrawingQuads()} 没炸，只是因为那时存档里没有
     * 恰好在那个时刻被调度的水渍 —— 换成"加载时视野内就有水渍"立刻暴露。
     * 所以这里补一层：撞上了就先把对方的批次 {@code draw()} 出去（{@code draw()}
     * 本身会把 {@code isDrawing} 复位），再开自己的。丢掉别人的几何比崩游戏糟糕得多，
     * 但 {@code draw()} 不会丢 —— 它就是把已经攒好的顶点提交出去。
     */
    private static void startQuads(Tessellator t) {
        try {
            t.startDrawingQuads();
        } catch (IllegalStateException e) {
            if (!saidBusy) {
                saidBusy = true;
                say("TESR 进来时 Tessellator 已在绘制中（" + e.getMessage()
                        + "），已代为收尾再开新批次");
            }
            endQuads(t);
            t.startDrawingQuads();
        }
    }

    /**
     * 收尾。没在绘制态时 {@code draw()} 会抛 {@code Not tesselating!} —— 吃掉它。
     *
     * <p>出现在这里的含义是"这一遍一个顶点都没发就退出了"（比如水渍图没登记、
     * 或者 {@code WearIcons} 的开关被别的路径清掉了）。那不是错误，只是空批次。
     */
    private static void endQuads(Tessellator t) {
        try {
            t.draw();
        } catch (IllegalStateException ignored) {
            // 空批次，没什么可画的
        }
    }

    private static String hex(int rgb) {
        return rgb < 0 ? "n/a" : "#" + Integer.toHexString(0x1000000 | rgb).substring(1);
    }

    /** 诊断只打一次的位置统一走这里，免得渲染线程里拼字符串花时间。 */
    private static void say(String msg) {
        cpw.mods.fml.common.FMLLog.info("[Structura] " + msg);
        // 自动化验收时日志框架可能根本不落盘（实测 gradle 启动的客户端里
        // latest.log 停在"加入游戏"那行）。探针开了就把关键几行写到文件里，
        // 这是判断"TESR 到底有没有被调度"唯一可靠的证据。
        try {
            if (new java.io.File("structura_probe.flag").exists()) {
                java.io.FileWriter w = new java.io.FileWriter("_tesr.log", true);
                w.write(msg + "\n");
                w.close();
            }
        } catch (Throwable t) {
            // 写不了就算了
        }
    }

    /** 已经画出过几何的帧数 —— 0 就是"这条路没通"，用来一句话区分"参数问题"和"没调度"。 */
    public static int drawnFrames() {
        return drawn;
    }

    /**
     * 取走"待重建"标记（取一次就清）。
     *
     * <p>放在 tick 里消费而不是渲染里直接调 {@code loadRenderers()}：后者会把
     * 所有区块列表整个换掉，渲染途中做等于把脚下踩的梯子抽了。
     */
    public static boolean consumeReload() {
        boolean r = reloadRequested;
        reloadRequested = false;
        return r;
    }

    /**
     * 0.70：线发光呼吸 —— 每帧重画一次三类发光层（边框 / 警戒线 / 标线），
     * 顶点色乘一个随时间正弦起伏的系数。
     *
     * <p><b>为什么必须走 TESR</b>：ISBRH 的输出会被 Angelica 烘进 chunk mesh，
     * 顶点色建网格那一刻就定死了。只在 {@code BlockBRenderer} 里按时间算
     * {@code glowDim} 不会让画面动起来 —— 除非每隔几 tick 重建区块，那要掉帧。
     * 这里每帧现画，无需重建、无 GL 混合层（0.61 油污的教训）。
     *
     * <p><b>底层静态线保留</b>：万一这一遍因为图集/GL 状态没画出来，玩家看到的
     * 仍是 0.67 那条常亮线，而不是一片空白。TESR 层按法线外扩 2mm 压在底材之上，
     * 避免和烘焙层共面闪烁。
     */
    private void drawBreathingLines(TileDecor td, double dx, double dy, double dz) {
        World world = td.getWorldObj();
        if (world == null) {
            return;
        }
        int x = td.xCoord;
        int y = td.yCoord;
        int z = td.zCoord;
        Block block = world.getBlock(x, y, z);
        if (!(block instanceof BlockB)) {
            return;
        }
        int pos = td.posData();
        int data = td.data();
        int extra = td.extra();
        int mark = td.mark();
        int style = DecorData.style(data);
        boolean needEdge = style != DecorData.STYLE_NONE;
        boolean needMark = !DecorMark.off(mark);
        if (!needEdge && !needMark) {
            return;
        }

        // 呼吸系数：0.35..1.00。最暗仍留三成半，不至于像整条线消失。
        long period = DecorPos.breathePeriod(pos);
        double phase = (double) (System.currentTimeMillis() % period) / (double) period;
        float breath = 0.35F + 0.65F * (float) (0.5D + 0.5D * Math.sin(phase * Math.PI * 2.0D
                - Math.PI * 0.5D));
        float k = breath * (DecorPos.glow(pos) ? 1.0F : 0.30F)
                * BlockBRenderer.redstoneFactor(world, x, y, z, extra);
        float[] tint = new float[3];

        Minecraft.getMinecraft().getTextureManager()
                .bindTexture(TextureMap.locationBlocksTexture);
        RenderBlocks rb = instance(world);
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        // 必须清亮度标志：renderFaceXxx 在 enableAO=false 时不设亮度，
        // hasBrightness 是粘的，带着它去 TESR 会把整层乘成常数。
        GlFilm.clearBrightness(t);
        t.setTranslation(dx - x, dy - y, dz - z);
        try {
            rb.blockAccess = world;
            // 定值外扩（不是按比例）：六个面各自沿法线推出 2mm，面心不动。
            final double e = 0.002D;
            rb.setRenderBounds(-e, -e, -e, 1.0D + e, 1.0D + e, 1.0D + e);
            rb.setRenderAllFaces(false);
            rb.enableAO = false;
            rb.clearOverrideBlockTexture();

            // ---- 边框 / 警戒线 ----
            if (needEdge && BorderIcons.ready()) {
                int flowMode = DecorExtra.flow(extra);
                int width = DecorExtra.edgeWidth(extra);
                int alpha = DecorExtra.hazardAlpha(extra);
                float dim = DecorData.edgeDim(data);
                float ea = DecorData.edgeAlpha(data);
                boolean haz = style == DecorData.STYLE_HAZARD;
                int[] pair = haz ? DecorExtra.hazardPair(DecorData.rgb(data), extra) : null;
                BorderIcons.active = true;
                BorderIcons.layer = 0;
                try {
                    if (haz) {
                        DecorData.tintRgb(pair[0], tint);
                    } else {
                        DecorData.edgeTint(data, tint);
                    }
                    float m = dim * k;
                    BlockBRenderer.drawOverlayPass(rb, block, x, y, z,
                            tint[0] * m, tint[1] * m, tint[2] * m, ea);
                    BlockBRenderer.drawCornerPass(rb, block, x, y, z,
                            tint[0] * m, tint[1] * m, tint[2] * m, ea);
                    if (haz) {
                        BorderIcons.layer = 1;
                        DecorData.tintRgb(pair[1], tint);
                        BlockBRenderer.drawOverlayPass(rb, block, x, y, z,
                                tint[0] * m, tint[1] * m, tint[2] * m, ea);
                        BlockBRenderer.drawCornerPass(rb, block, x, y, z,
                                tint[0] * m, tint[1] * m, tint[2] * m, ea);
                    }
                } finally {
                    BorderIcons.active = false;
                    BorderIcons.layer = 0;
                    rb.clearOverrideBlockTexture();
                }
            }

            // ---- 标线 ----
            if (needMark && MarkIcons.ready()) {
                rb.setRenderBounds(-e, -e, -e, 1.0D + e, 1.0D + e, 1.0D + e);
                rb.clearOverrideBlockTexture();
                DecorMark.tint(mark, tint);
                MarkIcons.active = true;
                try {
                    BlockBRenderer.drawOverlayPass(rb, block, x, y, z,
                            tint[0] * k, tint[1] * k, tint[2] * k);
                } finally {
                    MarkIcons.active = false;
                    rb.clearOverrideBlockTexture();
                }
            }
        } finally {
            t.setTranslation(0.0D, 0.0D, 0.0D);
            t.draw();
            BorderIcons.active = false;
            BorderIcons.layer = 0;
            MarkIcons.active = false;
            FaceGate.mask = FaceGate.OFF;
            rb.clearOverrideBlockTexture();
        }
    }

    /** 懒建一份自己的 {@code RenderBlocks}（见字段说明：不走全局单例）。 */
    private static RenderBlocks instance(World world) {
        if (rb == null) {
            rb = new RenderBlocks(world);
        }
        return rb;
    }
}
