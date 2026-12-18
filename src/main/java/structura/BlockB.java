package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import structura.ctm.BorderIcons;
import structura.ctm.CtmEdge;
import structura.ctm.CtmRegistry;
import structura.ctm.MarkIcons;
import structura.ctm.WearIcons;
import structura.decor.DecorData;
import structura.decor.DecorExtra;
import structura.decor.DecorMark;
import structura.decor.FaceGate;
import structura.decor.IDecorHost;
import structura.decor.TileDecor;
import structura.render.CenterIcons;

/**
 * 通用建材方块：一个 Block 承载多个贴图变种（metadata）。
 * 放置时若 randomVariant 为真，随机落到某个变种上，做"随机材质变种"。
 *
 * <h3>装饰（染色 / 边框）为什么不进 metadata</h3>
 * 0.10.x 曾把"发光样式"编进 metadata（{@code meta = 变种 + 变种数 × 样式}），
 * 但那条路走到"任意颜色"就断了：metadata 只有 4 bit，而颜色要 24 bit。
 * 更硬的约束是 1.7.10 的 {@code Block.getIcon(int side, int meta)} <b>不带坐标</b> ——
 * 逐方块的图标选择在方块 API 层面根本不存在。
 *
 * <p>所以现在：<b>metadata 只表示变种</b>（回到最朴素的含义，旧存档照旧），
 * 颜色 / 浓度 / 模式 / 边框样式 / 照亮 全部进 {@link TileDecor}，
 * 由 {@link BlockBRenderer} 在拿得到坐标的地方逐格取用。
 *
 * <h3>为什么还有"孪生方块"</h3>
 * 1.7.10 的 {@code Block} 只有 {@code getLightValue()}（无参），方块的光照值就是
 * 实例字段，拿不到坐标和 metadata。"这一格亮、那一格不亮"只能让它们是不同的实例。
 */
public class BlockB extends Block {

    /** 点亮后给的光照等级。7 是"能看清脚下但照不亮整间屋子"。 */
    public static final int GLOW_LIGHT = 7;

    private final String[] texNames;
    private final IIcon[] icons;
    /** [变种][线宽][样式]，样式 0 恒为 null（无框）。线宽 0 = 标准。 */
    private final IIcon[][][] edge;
    private final boolean randomVariant;

    private float light = -1.0F;
    /** 光照等级不同的孪生实例，两者共享图标。 */
    private BlockB twin;
    private boolean litTwin;

    public BlockB(String unlocalizedName, String[] texNames, Material material,
                  float hardness, float resistance, boolean metalSound,
                  boolean randomVariant) {
        super(material);
        this.texNames = texNames;
        this.icons = new IIcon[texNames.length];
        this.edge = new IIcon[texNames.length][][];
        this.randomVariant = randomVariant;
        setBlockName(unlocalizedName);
        setHardness(hardness);
        setResistance(resistance);
        setStepSound(metalSound ? Block.soundTypeMetal : Block.soundTypeStone);
        setCreativeTab(Structura.TAB);
    }

    // ------------------------------------------------------------ 变种
    public String[] variantNames() {
        return texNames;
    }

    public int variantCount() {
        return texNames.length;
    }

    /**
     * 物品 / 创造栏能表示的档数。
     * <p>和 {@link #variantCount()} 不是一回事：CTM 方块的 metadata 是<b>连接状态</b>，
     * 只有 0 档能作为物品存在（{@code BlockCTM#damageDropped} 恒返回 0）。
     * 凿子那边要的是"物品能表示的档"，给多了会登记出一批永远取不到的 meta。
     */
    public int itemVariants() {
        return variantCount();
    }

    public int variantOf(int meta) {
        int n = texNames.length;
        if (n <= 0) {
            return 0;
        }
        int m = meta % n;
        return m < 0 ? 0 : m;
    }

    /**
     * 变种图标数组。
     * <p>给"一个方块里装多种材质"的子类用（{@code BlockBlend} 的 A / B 两面）。
     * 那些子类的 metadata 不是变种索引，{@link #variantOf} 对它们没有意义。
     */
    protected IIcon[] variantIcons() {
        return icons;
    }

    // ------------------------------------------------------------ 光照孪生
    public BlockB withLight(float level) {
        this.light = level;
        setLightLevel(level);
        return this;
    }

    public float lightLevel() {
        return light;
    }

    public BlockB twin() {
        return twin;
    }

    public void setTwin(BlockB other) {
        this.twin = other;
    }

    public boolean isLitTwin() {
        return litTwin;
    }

    public void setLitTwin(boolean flag) {
        this.litTwin = flag;
    }

    // ------------------------------------------------------------ 方块实体
    /**
     * 要不要挂装饰数据。
     * {@link BlockCTM} 的 metadata 是连接状态、也不参与染色，所以它关掉这条，
     * 免得每块碳纤维面板都白背一个方块实体。
     */
    protected boolean decorated() {
        return true;
    }

    /**
     * 这个方块要不要"材质自带的边框层"（{@code edge/<材质>/<样式>}）。
     * <p>面板、线脚、覆板、过渡都<b>不</b>需要：前两个用全局灯条图，
     * 后两个根本不画边框。给它们也注册会去要一批不存在的图，
     * 图集里塞进一堆 missingno，只在日志里刷警告。
     */
    protected boolean hasEdgeLayers() {
        return true;
    }

    /**
     * 这个方块的边框层有没有<b>按线宽派生</b>的档（{@code edge_thin/thick/plate/<材质>/}）。
     *
     * <p>默认有 —— {@code gen_edge_layers.py} 给 76 个建材一张不落地出了四档。
     * 唯独框架要返回 false：它的灯条层是 {@code gen_frame_layer.py} 单独算的型材剖面，
     * 只出标准线宽那一套（见 check_decor 里那条同名豁免）。
     *
     * <p>返回 true 而图不存在时，{@code registerIcon} 不会报错，要等图集构建才喊缺图 ——
     * 那一刻图上已经是 missingno，而 {@code edgeIcon()} 的"缺档回落标准档"永远等不到
     * （它看的是引用非空，不是文件存在）。所以这里必须说实话。
     */
    protected boolean hasWidthVariants(String tex) {
        return true;
    }

    // 这两个不带 @Override：手上的开发用 minecraft stub 只保留了无参的 hasTileEntity()，
    // 带注解会被判"没有可覆盖的方法"。签名和原版一致，运行期照样是正常覆盖。
    public boolean hasTileEntity(int meta) {
        return decorated();
    }

    public TileEntity createTileEntity(World world, int meta) {
        return decorated() ? new TileDecor() : null;
    }

    // ------------------------------------------------------------ 图标
    /**
     * 登记原图 + 它的居中派生图（路径只在第一层加 {@code c_} 前缀，见
     * {@code gen_center_textures.py}）。只用于边框 / 警戒线 / 标线 —— 这些图的
     * 线带贴在外缘，居中档必须用派生图才有内容（0.65.0，UV 缩放方案作废）。
     */
    private static IIcon regPair(IIconRegister reg, String path) {
        IIcon base = reg.registerIcon(Structura.MODID + ":" + path);
        int slash = path.indexOf('/');
        String cpath = slash < 0 ? ("c_" + path)
                : ("c_" + path.substring(0, slash) + path.substring(slash));
        CenterIcons.put(base, reg.registerIcon(Structura.MODID + ":" + cpath));
        return base;
    }

    @Override
    public void registerBlockIcons(IIconRegister reg) {
        // ---- 全局灯条变体图 / 印记图 ----
        //
        // 这里**不需要**任何"图集重建了就重登一遍"的守卫。0.14.1 曾写成
        // `if (edgeReg != reg) {...; edgeReg = reg;}`，怀疑资源重载后图标失效，
        // 于是流动灯条画出了一整片**别的贴图**。那个猜测是错的，字节码可以直接否掉：
        //
        //   1. TextureMap 的私有 registerIcons()（先 mapRegisteredSprites.clear()，
        //      再遍历所有方块调 Block.registerIcons(this)）**只在构造器里被调用一次**；
        //   2. loadTextureAtlas() 只清 mapUploadedSprites 和 listAnimatedSprites，
        //      **不清 mapRegisteredSprites** —— 精灵对象跨资源重载是同一批实例，
        //      重载时由 Stitcher.getStichSlots() 重新 initSprite 写回 UV；
        //   3. 所以 `reg` 永远同一个、`registerIcon` 永远返回同一批对象，守卫恒假。
        //
        // 也就是说 0.14.1 的"修复"实际上什么都没做，而它引入的 `edgeProbe` 字段
        // 反而埋了个坑：万一将来图集真的换了实例，那段登记就再也不会执行。
        // 干脆回到最朴素的无条件登记 —— 它本来也只跑一次，代价为零。
        // 补角图（0.24.1）：`c0..c3` 只有静态那一套。流动档不另出一份 ——
        // 它画的本来就是"静态同一套几何、只是换纹理内容在动"，补角跟着静态图走
        // 相位也是对的（虚线与斜纹的周期都整除 64，见 gen_ctm_edge.py）。
        // 存下静态那一套，后面几个流动档按 `art` 复用它（art 决定用哪套带子）。
        IIcon[][][] cornerStill = new IIcon[DecorExtra.EDGE_W_COUNT][DecorData.STYLE_COUNT][4];
        for (int flow = 0; flow < DecorExtra.FLOW_COUNT; flow++) {
            // 压条档不出动画：它的截面是"哑光压条 + 缝隙灯"，整条一起明暗会把
            // 这道结构抹平（见 gen_extra.py 里跳过 PLATE_SUFFIX 的那段）。
            // 所以它对所有流动档都登记静态图 —— 一条目录、三个档位共用，
            // 既不紫黑也不多占图集。**不能靠"不登记"来省**：registerIcon 拿不到
            // 图会返回 missingno，整圈边框变紫黑格子（0.15.1 踩过）。
            String base = flow == DecorExtra.FLOW_RUN ? "ctm_edge_flow"
                    : (flow == DecorExtra.FLOW_BREATHE ? "ctm_edge_breath"
                    : (flow == DecorExtra.FLOW_PULSE ? "ctm_edge_pulse" : "ctm_edge"));
            for (int wd = 0; wd < DecorExtra.EDGE_W_COUNT; wd++) {
                // 目录名的拼法是 `基名 + [_a1.._a3] + 线宽后缀 [+ _b]`（见 gen_ctm_edge.py）。
                // `wdir` 已经含基名，所以警戒线那条**不能再自己补一遍 `ctm_edge`** ——
                // 0.15.0～0.25.0 一直写的是 `":ctm_edge" + adir + wdir`，拼出来是
                // `ctm_edge_a3ctm_edge_thin`，一个文件都不存在：图集报 815 张缺图，
                // 整个警戒线层（含补角、四档透明度、第二色层）全是 missingno。
                // 校验靠 check_tex_paths.py 的双前缀 lint + 图集日志。
                String wsuf = DecorExtra.edgeWidthDir(wd);
                String dir = (wd == DecorExtra.EDGE_W_PLATE && flow != DecorExtra.FLOW_OFF)
                        ? "ctm_edge" : base;
                String wdir = dir + wsuf;
                for (int s = 1; s < DecorData.STYLE_COUNT; s++) {
                    if (s == DecorData.STYLE_HAZARD) {
                        // 警戒线只在静态循环里登记一次（它的"流动/呼吸"由 flowMode 兼职成
                        // "斜纹滚不滚"，见 CtmEdge.edge）。再跑一遍会重复登记同一批图。
                        if (flow != DecorExtra.FLOW_OFF) {
                            continue;
                        }
                        for (int a = 0; a < DecorExtra.HAZARD_ALPHA_COUNT; a++) {
                            String adir = DecorExtra.hazardAlphaDir(a);
                            for (int m = 0; m < 16; m++) {
                                CtmEdge.attachHaz(false, wd, a, 0, m,
                                        regPair(reg, dir + adir + wsuf
                                                + "/" + s + "/" + m));
                                // 第二色层：同一套几何、互补的斜纹像素，目录加 `_b`
                                CtmEdge.attachHaz(true, wd, a, 0, m,
                                        regPair(reg, dir + adir + wsuf
                                                + "_b/" + s + "/" + m));
                            }
                            // 凹角补角：两层各一套（互补斜纹，缺一层那角就只剩一半颜色）
                            for (int k = 0; k < 4; k++) {
                                CtmEdge.attachCornerHaz(false, wd, a, 0, k,
                                        regPair(reg, dir + adir + wsuf
                                                + "/" + s + "/c" + k));
                                CtmEdge.attachCornerHaz(true, wd, a, 0, k,
                                        regPair(reg, dir + adir + wsuf
                                                + "_b/" + s + "/c" + k));
                            }
                        }
                        // 动画只出不透明档（半透明档挖了孔，滚动会闪成噪点）
                        for (int m = 0; m < 16; m++) {
                            CtmEdge.attachHaz(false, wd, 0, 1, m,
                                    regPair(reg, "ctm_edge_anim" + wsuf
                                            + "/" + s + "/" + m));
                            CtmEdge.attachHaz(true, wd, 0, 1, m,
                                    regPair(reg, "ctm_edge_anim" + wsuf
                                            + "_b/" + s + "/" + m));
                        }
                        for (int k = 0; k < 4; k++) {
                            CtmEdge.attachCornerHaz(false, wd, 0, 1, k,
                                    regPair(reg, "ctm_edge_anim" + wsuf
                                            + "/" + s + "/c" + k));
                            CtmEdge.attachCornerHaz(true, wd, 0, 1, k,
                                    regPair(reg, "ctm_edge_anim" + wsuf
                                            + "_b/" + s + "/c" + k));
                        }
                        continue;
                    }
                    // 灯条图只画了第 1、2 套（流动本身就是一圈均匀光带，样式差只体现在
                    // 虚线的断点上）。其余样式复用第 1 套 —— 不兜的话 registerIcon 会拿到
                    // 一张不存在的图，被贴图加载器换成 missingno，整圈灯条变成紫黑格子。
                    int art = (flow == DecorExtra.FLOW_OFF || s <= 2) ? s : 1;
                    for (int m = 0; m < 16; m++) {
                        CtmEdge.attach(flow, wd, s, m,
                                regPair(reg, wdir + "/" + art + "/" + m));
                    }
                    for (int k = 0; k < 4; k++) {
                        IIcon ic = flow == DecorExtra.FLOW_OFF
                                ? regPair(reg, wdir + "/" + art + "/c" + k)
                                : cornerStill[wd][art][k];
                        if (flow == DecorExtra.FLOW_OFF) {
                            cornerStill[wd][art][k] = ic;
                        }
                        CtmEdge.attachCorner(flow, wd, s, k, ic);
                    }
                }
            }
        }
        // 印记层：7 类型 × 5 浓度 = 35 张 320×320 大图（外加荧光涂鸦 5 张），
        // 运行时按世界坐标切 5×5 格取块。
        //
        // 0.50.0 从"16 掩码 × 4 象限 = 4200 张 64² 瓦片"退回大图：jigsaw 保证每格自己
        // 四边收口，一片墙刷满时看起来就是"一格一格包裹的方块"。大图切块让相邻方块
        // 取到大图上相邻的两块，拼起来才是"一片液体漫过好几格"。
        //
        // 文件名只到 <浓度>：1/1.png … 1/5.png，法线 _n、PBR specular _s 由光影自己读，
        // 这里一个都不登记。名字写错 Stitcher 会塞 missingno，那一格就是紫黑。
        for (int t = 1; t < DecorExtra.WEAR_COUNT; t++) {
            for (int k = 1; k <= DecorExtra.WEAR_MAX; k++) {
                if (t == 1) WearIcons.attachFloorRust(k, reg.registerIcon(Structura.MODID + ":ctm_wear/1_flat/" + k));
                WearIcons.attach(t, k,
                        reg.registerIcon(Structura.MODID + ":ctm_wear/" + t + "/" + k));
                // 白色遮罩（0.52.1 水渍反射 / 0.61.0 油污虹彩）：RGB 全白、alpha 沿用原图。
                // 这两层的颜色都写在顶点色里，贴图若带底色会把颜色再乘一遍
                // （水渍蓝灰会把环境色压暗三倍）。只有这两种类型有这一套。
                if (t == DecorExtra.WEAR_WATER || t == DecorExtra.WEAR_OIL) {
                    WearIcons.attachMask(t, k,
                            reg.registerIcon(Structura.MODID + ":ctm_wear/" + t + "_white/" + k));
                }
            }
        }
        // 荧光涂鸦：**第 8 号贴图槽**，不是第 8 种类型（类型号三位早满，见 DecorExtra.WEAR_GRAFFITI）。
        // 图在 ctm_wear/8/，配套 `_n` 与 `_s`；`_s` 的 A 写 254 = 满亮自发光，
        // 光影把它当 materialEmissive 采（和 0.72.19 的灯环同一条通路，光影包零改动）。
        for (int k = 1; k <= DecorExtra.WEAR_MAX; k++) {
            WearIcons.attach(DecorExtra.GRAFFITI_GLOW_SLOT, k,
                    reg.registerIcon(Structura.MODID + ":ctm_wear/"
                            + DecorExtra.GRAFFITI_GLOW_SLOT + "/" + k));
        }
        // ---- 0.72.27：页 1 的八种新图案已整体撤掉 ----
        // 玩家原话「这批额外的印记也都删掉，效果不好，以后我挨个设计一个个加」。
        // 贴图 ctm_wear/9..16 一并删除，槽位表退回 9 档（0..8）。
        // 以后加图案：图放新的槽号目录，这里 attach 一行，GraffitiDecal 那条"每格撒朵"
        // 的路已经删了 —— 新图案要么走大图切块（WearCut），要么单独写一条渲染通路。
        // 标线层：3 档线宽 × 16 掩码。也是全局一套 —— 标线是"涂上去的漆"，
        // 不该跟着底下是砖还是钢板变色（颜色由 DecorMark 的 24 位给）。
        // 每档只有一张 albedo，没有 _n/_s：涂装是平的、不发光。
        for (int wd = 0; wd < DecorMark.WIDTH_COUNT; wd++) {
            String dir = "mark" + DecorMark.widthDir(wd) + "/";
            for (int m = 0; m < 16; m++) {
                MarkIcons.attach(wd, m, regPair(reg, dir + m));
            }
        }
        // 全透明图：某些面不该画标线时用它顶掉，不能返回 null（会给 missingno）
        MarkIcons.attachEmpty(regPair(reg, "mark_empty"));
        for (int i = 0; i < texNames.length; i++) {
            icons[i] = reg.registerIcon(Structura.MODID + ":" + texNames[i]);

            // 边框层：从材质自身派生的可染镂空图（见 gen_edge_layers.py）。
            // 它进同一个图集，渲染时只是换一次 overrideBlockTexture，零额外 draw call。
            if (decorated() && hasEdgeLayers()) {
                IIcon[][] byWidth = new IIcon[DecorExtra.EDGE_W_COUNT][];
                boolean widths = hasWidthVariants(texNames[i]);
                for (int wd = 0; wd < DecorExtra.EDGE_W_COUNT; wd++) {
                    IIcon[] e = new IIcon[DecorData.STYLE_COUNT];
                    // 没有该线宽那一套就留空 —— null 会被 edgeIcon() 回落成标准档，
                    // 而"登记一个不存在的名字"会拿到一张 missingno，回落也就永远不触发。
                    if (wd == DecorExtra.EDGE_W_STD || widths) {
                        String dir = "edge" + DecorExtra.edgeWidthDir(wd) + "/" + texNames[i] + "/";
                        // 只到 STYLE_HAZARD 之前：警戒线是全局一套（见上面的登记），
                        // 76 个材质各出一份双色胶带既没意义，也会把图集撑爆
                        for (int s = 1; s < DecorData.STYLE_HAZARD; s++) {
                            e[s] = reg.registerIcon(Structura.MODID + ":" + dir + s);
                        }
                    }
                    byWidth[wd] = e;
                }
                edge[i] = byWidth;
            }

            // 登记过 CTM 的材质再拉 16 张变体图进图集。变体进图集而不是独立 PNG，
            // 是因为建筑师工艺的世界渲染画在同一个图集上（它不绑贴图），
            // 这样逐面换变体只是一个图标引用，没有额外 draw call。
            if (CtmRegistry.enabled(texNames[i])) {
                IIcon[] vars = new IIcon[16];
                for (int m = 0; m < 16; m++) {
                    vars[m] = reg.registerIcon(Structura.MODID + ":ctm/" + texNames[i] + "/" + m);
                }
                CtmRegistry.attach(this, i, vars);
            }
        }
    }

    @Override
    public IIcon getIcon(int side, int meta) {
        return icons[variantOf(meta)];
    }

    /**
     * 按坐标取图标 —— <b>标线层的唯一入口</b>。
     *
     * <p>平时走 {@code super}，和 0.9.x 完全一样。只有 {@link MarkIcons#active} 为真
     * （也就是 {@code BlockBRenderer} 正在画标线那一遍）才换成标线图。
     *
     * <p><b>为什么用这条路而不是 {@code overrideBlockTexture}</b>：
     * {@code renderStandardBlockWithColorMultiplier} 一次画六个面、六面共用同一张
     * override 图，而标线的掩码<b>每个面都不一样</b>（顶面看水平邻居、北面看上下左右）。
     * 能让每个面各拿一张图的只有这里 —— 原版每个面开画前都会问一次
     * {@code getBlockIcon}，而它在没有 override 时走的就是这个方法。
     * 代价是标线层必须<b>清掉 override</b> 再画（否则六面又变回同一张）。
     *
     * <p>返回 {@code null} 会被 {@code getIconSafe} 换成 missingno（整面紫黑），
     * 所以"这个面不画"必须返回全透明图，不能返回 null。
     */
    @Override
    public IIcon getIcon(IBlockAccess world, int x, int y, int z, int side) {
        // 两个"逐面"的叠层各有一个开关，优先级：标线 → 边框 → 印记 → 正常。
        // 三者不会同时打开（渲染器是分遍画的），先后只是兜底。
        if (MarkIcons.active) {
            return MarkIcons.iconFor(world, x, y, z, side);
        }
        if (BorderIcons.active) {
            return BorderIcons.iconFor(world, x, y, z, side);
        }
        if (WearIcons.active()) {
            // 印记的掩码每个面都不一样（顶面看水平四邻、侧面看左右 + 上下），
            // 一张 override 图表达不了，只能让原版逐面来问。
            IIcon w = WearIcons.activeIcon(world, x, y, z, side);
            if (w != null) {
                return w;
            }
        }
        return super.getIcon(world, x, y, z, side);
    }

    /** 某个变种在某个样式下的边框层；没有就返回 null，渲染器会跳过第二遍。 */
    public IIcon edgeIcon(int meta, int style) {
        return edgeIcon(meta, style, DecorExtra.EDGE_W_STD);
    }

    /** 同上，指定线宽；这一档没图就退回标准档（老资源包只带标准档也能跑）。 */
    public IIcon edgeIcon(int meta, int style, int width) {
        int v = variantOf(meta);
        IIcon[][] byWidth = edge[v];
        if (byWidth == null || style <= 0 || style >= DecorData.STYLE_COUNT) {
            return null;
        }
        int w = (width >= 0 && width < byWidth.length) ? width : DecorExtra.EDGE_W_STD;
        IIcon[] e = byWidth[w];
        if (e == null || style >= e.length) {
            return null;
        }
        if (e[style] == null && w != DecorExtra.EDGE_W_STD) {
            e = byWidth[DecorExtra.EDGE_W_STD];
            return e == null ? null : e[style];
        }
        return e[style];
    }

    /**
     * 某一格的边框图标，<b>满框、掩码恒 0</b> —— 0.24.0 起这只是兜底路径。
     *
     * <p>主路径在 {@link BorderIcons}：六种样式都按面取 {@code ctm_edge/<样式>/<掩码>}，
     * 相邻格之间公共边只画一次，一整片铺下来只有一个外轮廓。
     * 这条满框路径只在<b>全局图集缺失</b>时才会被走到（资源包被换掉、旧 jar），
     * 此时没有 16 掩码可用，至少让边框别整圈消失 —— 代价是相邻格之间会有双线。
     *
     * <p>那为什么这里的取图顺序还是"先材质派生、再全局"？因为兜底场景下
     * 玩家多半是刚换了资源包，材质派生层（{@code edge/<材质>/<样式>}）反而更容易还在。
     * 正常游戏里这段一次都不会执行。
     *
     * <p>线宽三档各有一套图（{@code edge_thin/}、{@code edge_thick/}）——
     * 缩放 UV 只会把带子挪位置，粗细必须真画在不同像素上。
     */
    public IIcon edgeIconFor(int meta, int style, int flowMode) {
        return edgeIconFor(meta, style, flowMode, DecorExtra.EDGE_W_STD);
    }

    public IIcon edgeIconFor(int meta, int style, int flowMode, int width) {
        return edgeIconFor(meta, style, flowMode, width, 0);
    }

    public IIcon edgeIconFor(int meta, int style, int flowMode, int width, int alpha) {
        if (style != DecorData.STYLE_HAZARD) {
            // 材质派生层（{@code edge/<材质>/<样式>}）每格只有一张满框图，
            // 没有 16 掩码变体，所以这一档永远是 mask 0。
            IIcon own = flowMode > 0 ? CtmEdge.icon(style, 0, flowMode, width) : null;
            if (own == null) {
                own = edgeIcon(meta, style, width);
            }
            if (own != null) {
                return own;
            }
        }
        // 警戒线：全局一套 16 掩码图，不吃材质
        IIcon universal = CtmEdge.edge(style, 0, flowMode, width, alpha);
        if (universal != null) {
            return universal;
        }
        // 最后兜底：某个材质没生成派生边框层、样式又超出全局集时，
        // 至少退回它自己的派生图。返回 null 会让那一格一根线都没有，
        // 玩家只会看到「这格不显示线」，无从判断是哪一环缺了。
        return edgeIcon(meta, style, width);
    }

    /**
     * 警戒线的第二色层。没有就返回 null —— 渲染器据此跳过第二遍绘制，
     * 其余样式（1~5）永远返回 null，代价是一个 if。
     */
    public IIcon hazardIconB(int flowMode, int width) {
        return hazardIconB(0, flowMode, width, 0);
    }

    public IIcon hazardIconB(int mask, int flowMode, int width, int alpha) {
        return CtmEdge.edgeB(DecorData.STYLE_HAZARD, mask, flowMode, width, alpha);
    }

    // ------------------------------------------------------------ 渲染
    @Override
    public int getRenderType() {
        return StructuraRender.DECOR;
    }

    /**
     * 面闸门 —— 印记要"四个侧面用一格、顶底用另一格"，而原版是六面共用一张图。
     *
     * <p>这里只是在原版那个判断上加一个"这一段允不允许画这个面"的条件，
     * 遮挡关系仍然走 {@code super}（闸门放行的面，该被邻居挡住还是会被挡住）。
     */
    @Override
    public boolean shouldSideBeRendered(IBlockAccess world, int x, int y, int z, int side) {
        int gate = FaceGate.mask;
        if (gate != FaceGate.OFF && (gate & (1 << (side & 7))) == 0) {
            return false;
        }
        return super.shouldSideBeRendered(world, x, y, z, side);
    }

    /**
     * 半透明方块（玻璃那批）不走第二遍边框，它们的"整块染色"由这里负责 ——
     * 原版 {@code renderStandardBlock} 每面都会读一次这个值。
     */
    @Override
    public int colorMultiplier(IBlockAccess world, int x, int y, int z) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof TileDecor)) {
            return 0xFFFFFF;
        }
        int d = ((TileDecor) te).data();
        if (DecorData.isPlain(d) || DecorData.mode(d) == DecorData.MODE_GLOW) {
            return 0xFFFFFF;
        }
        return DecorData.bodyRgb(d);
    }

    // ------------------------------------------------------------ 杂项
    /**
     * 红石联动只靠这一条：信号变了，邻居更新会把这条调到，重绘一次就够。
     *
     * <p>不做 tick、不做方块实体更新、不发包 —— 渲染时现读
     * {@code getStrongestIndirectPower}，"机器一开整条线亮起来"是零成本的。
     * 代价是只在方块更新时刷新：如果有人用命令直接改红石而不触发更新，画面会滞后一帧。
     */
    @Override
    public void onNeighborBlockChange(World world, int x, int y, int z, Block neighbor) {
        if (world == null || world.isRemote) {
            return;
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileDecor && DecorExtra.redstone(((TileDecor) te).extra())) {
            world.markBlockRangeForRenderUpdate(x, y, z, x, y, z);
        }
    }

    @Override
    public int damageDropped(int meta) {
        return variantOf(meta);
    }

    @Override
    public int onBlockPlaced(World world, int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ, int meta) {
        if (randomVariant && texNames.length > 1 && meta == 0) {
            return world.rand.nextInt(texNames.length);
        }
        return meta;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        // 创造栏只列变种；染色和边框靠调色台现场调，不会把物品栏撑大。
        // 孪生实例由 Structura 设为 setCreativeTab(null)，根本走不到这里。
        for (int i = 0; i < texNames.length; i++) {
            list.add(new ItemStack(item, 1, i));
        }
    }
}
