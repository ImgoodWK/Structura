package structura.decor;

/**
 * 装饰的"第二组状态" —— 流动、红石、印记。
 *
 * <h3>为什么不在 {@link DecorData} 里挤</h3>
 * {@code DecorData} 的 32 位已经<b>正好用满</b>（边框样式 3 + 浓度 3 + 模式 1 + 照亮 1 + RGB 24）。
 * 再想塞一位就得砍颜色精度，而颜色是调色台的核心，砍不得。所以另开一个 int。
 *
 * <p>单独一个 int 还有个好处：<b>旧存档完全兼容</b>。老存档里没有 {@code e} 这个 NBT 键，
 * 读出来是 0，含义正好是"不流动、不接红石、没印记" —— 和 0.13.0 的行为一模一样。
 *
 * <h3>位布局</h3>
 * <pre>
 *   bit  0-1   流动模式  0 关 / 1 流动 / 2 呼吸 / 3 脉冲扫光
 *   bit  2     红石联动  0 关 / 1 开（信号强度决定灯条亮度）
 *   bit  3     红石反相  1 表示"有信号时熄灭"
 *   bit  4-6   印记类型  0 无 / 1 锈 / 2 油 / 3 尘 / 4 苔 / 5 水渍 / 6 裂纹 / 7 涂鸦
 *              （涂鸦的荧光版不占这三位，见 {@link #WEAR_GRAFFITI}）
 *   bit  7-9   印记浓度  0..5
 *   bit 10-11  流动速度  0..3（对应动画帧率四档）
 *   bit 12-13  警戒线透明度 0 不透明 / 1 62% / 2 37% / 3 19%
 *   bit 14-15  线宽      0 标准 / 1 细 / 2 粗 / 3 压条
 *   bit 16-31  警戒线第二色（RGB565）
 * </pre>
 *
 * <p><b>3 位的印记类型 0..7 已经占满</b>（无 / 锈 / 油 / 尘 / 苔 / 水 / 裂纹 / 涂鸦），
 * 所以 0.72.20 的「荧光涂鸦」不再占类型号，而是 7 号 + {@link DecorFilm} 的一位。
 * 0.44.0 曾在这七种之外再加一档"水渍（动态）"（类型 5 + {@link DecorFilm} 的动态位），
 * <b>0.56.0 已按玩家要求退役</b>：调色台回到七档，动态水渍的顶点起伏不再绘制。
 * 存档里旧数据带的动态位仍然能读（{@link DecorFilm} 保留），只是不产生任何效果。
 *
 * <p><b>速度为什么只占 2 位</b>：它的取值只有 0..3，早期写成 4 位纯属手滑。
 * 0.15.2 把空出来的两位让给警戒线透明度 —— 老存档里这两位恒为 0，
 * 读出来正好是"不透明"，和 0.15.1 完全一致。
 *
 * <p><b>透明度为什么必须靠贴图而不是顶点 alpha</b>：1.7.10 的方块渲染只有
 * alpha test，没有混合。顶点色带 alpha 只会被 test 掉（要么不画、要么全画），
 * 想要"半透"就只能预先生成一份按比例挖了孔的图。所以这里存的是<b>档位</b>，
 * 而不是一个 0..255 的连续值 —— 每多一档就是整套图（见 gen_ctm_edge.py）。
 *
 * <p><b>第二色为什么是 RGB565 而不是 24 位</b>：`DecorData` 那边 24 位颜色已经用满，
 * 这边只剩 16 位。降成 5/6/5 之后每个通道最少 5 位（32 级），配上"浓度"那条
 * 白→色的渐变，肉眼分辨不出和 24 位的区别；换成 8 位色相反而只能选 256 个色，
 * 挑"荧光橙"这种具体颜色会挑不准。
 *
 * <p><b>0 表示"没设过"</b>：老存档读出来是 0，此时按 {@link #HAZARD_RGB_DEFAULT} 处理
 * （近黑）。真正的纯黑 {@code 0x000000} 也会落到这个默认值 —— 差 20 级灰度，
 * 在警示胶带上分不出来，不值得为此多占一位。
 *
 * <p><b>0 必须是"标准"</b>：0.14.x 的老存档里这两位是 0，读出来必须还是原来那条线宽，
 * 不能因为加了新字段就让满世界的边框突然变细。
 */
public final class DecorExtra {

    public static final int FLOW_OFF = 0;
    /** 光沿边框移动（相位每帧推进）。 */
    public static final int FLOW_RUN = 1;
    /** 整体明暗循环。 */
    public static final int FLOW_BREATHE = 2;
    /**
     * 脉冲扫光：一条窄亮带沿对角扫过，暗处压到两成半亮度而不是熄灭。
     * <p>做不出"沿着一圈边框跑的跑马灯"：mcmeta 的帧号是<b>全图共享</b>的，
     * 所有面同一时刻是同一帧，只能做"亮带从一侧扫到另一侧"。
     */
    public static final int FLOW_PULSE = 3;
    /** 流动模式总数：关 + 三档。 */
    public static final int FLOW_COUNT = 4;

    public static final int WEAR_NONE = 0;
    /** 油污的编号。0.61.0 起多一条每帧虹彩层（见 {@code TileDecorRenderer}）。 */
    public static final int WEAR_OIL = 2;
    /**
     * 水渍的编号。渲染器要按它单独走一条路（逐像素 alpha 混合，见
     * {@code GlFilm.beginTex}）—— 其余六种印记是"颜料"，
     * 天然不透明，只有水需要真的把底材透出来。
     */
    public static final int WEAR_WATER = 5;
    /**
     * 涂鸦的编号（0.72.20 起有「普通 / 荧光」两档，<b>类型号都是 7</b>）。
     *
     * <p>为什么荧光版不另开一个类型号：{@code bit 4-6} 这三位 0.14.0 起就被
     * "无 + 七种"占满了，再挪一位就是把全世界的线宽 / 警戒线颜色重新解码 ——
     * 老存档整片变色。所以照 0.44.0「水渍（动态）」的路子：类型仍是 7，
     * 荧光只占 {@link DecorFilm} 的一位，贴图另开 {@link #GRAFFITI_GLOW_SLOT} 号槽。
     */
    public static final int WEAR_GRAFFITI = 7;
    /** 印章类型总数：无 + 七种（<b>低三位的</b>取值上限，不是可用图案总数）。 */
    public static final int WEAR_COUNT = 8;

    // ---------------------------------------------------------------- 页 1 已撤（0.72.27）
    //
    // 0.72.23 一次性加过八个新图案（焦痕 / 划痕 / 霉斑 / 盐霜 / 焊痕 / 冲击坑 / 冰霜 / 电弧），
    // 存在"第二页"里：类型号 8..15、页号在 film。**0.72.27 全部删除** ——
    // 玩家原话「这批额外的印记也都删掉，效果不好，以后我挨个设计一个个加」。
    //
    // 删掉的不只是贴图：`effType` 不再读页号、`WEAR_SLOTS` 退回 9 档、
    // `GraffitiDecal` 那条"每格撒几朵"的贴花通路整条删除（它也是涂鸦被格线切成方块的根源）。
    // 存档里残留的页号位不再解码，那些格子按"无印记"显示 —— 这是想要的。
    //
    // 以后新增图案的规矩：**一次只加一种，编号从 8 起按发布顺序独占**，
    // 不要再用"低三位 + 页号"折叠 —— 折叠让编号和档位不是一对一，
    // 0.72.24 那个"第 8 档点了没反应"就是这么来的。

    /** 有效类型的上限（不含）：1..7。{@code effType} 的返回值永远小于它。 */
    public static final int EFF_COUNT = 8;

    /**
     * 荧光涂鸦的<b>贴图槽</b>号（8）。它不是类型号，永远不会出现在 NBT 里 ——
     * 只在 {@code WearIcons} 的图标表里当一层下标用，所以类型字段的三位不用动。
     *
     * <p>槽位规则：<b>槽 = 选择面板里的档位</b>：1..7 老七种、8 荧光涂鸦。
     */
    public static final int GRAFFITI_GLOW_SLOT = 8;
    /**
     * 图标表的槽位数：9（0..8）。
     *
     * <p>槽 0 不用（那是"无印记"），所以数组长度 = 8 档 + 1。
     */
    public static final int WEAR_SLOTS = GRAFFITI_GLOW_SLOT + 1;
    public static final int WEAR_MAX = 5;

    /** 印记选择面板的档数：无 + 七种 + 荧光涂鸦 = 9。 */
    public static final int WEAR_CHOICES = WEAR_SLOTS;

    /** 速度档数（动画帧率），0 最慢。 */
    public static final int SPEED_COUNT = 4;

    /**
     * 警戒线第二个颜色没设过时的默认值：近黑。
     * 警示胶带的经典搭配就是"亮色 + 黑"，所以默认黑比默认白合理得多。
     */
    public static final int HAZARD_RGB_DEFAULT = 0x141414;

    /**
     * 警戒线透明度档数：不透明 / 62% / 37% / 19% 可见面积。
     * <p>档位是离散的，每一档都是一整套挖了孔的图 —— 见类注释。
     */
    public static final int HAZARD_ALPHA_COUNT = 4;

    /** 线宽：0 = 标准（老存档默认），1 = 细，2 = 粗，3 = 压条（外哑光内发光）。 */
    public static final int EDGE_W_STD = 0;
    public static final int EDGE_W_THIN = 1;
    public static final int EDGE_W_THICK = 2;
    /**
     * 压条档：截面换成「外带 4px 哑光 + 2px 透空缝 + 内带 2px 发光」。
     *
     * <p>它不是"再粗一点"，也不是样式 3「双线」的别名 —— 样式 3 是在同一条
     * 6px 带里切两刀、两条线同属一个图标、乘同一个颜色、都发光；
     * 压条档的外带<b>不发光</b>、中缝透空，观感是"金属压边框里嵌了一道缝隙灯"。
     * 这也是它不能用顶点色/UV 缩放凑出来的原因，必须单独一套图。
     */
    public static final int EDGE_W_PLATE = 3;
    public static final int EDGE_W_COUNT = 4;

    private DecorExtra() {
    }

    // ------------------------------------------------------------ 打包
    public static int pack(int flow, boolean redstone, boolean invert,
                           int wear, int wearStrength, int speed) {
        return pack(flow, redstone, invert, wear, wearStrength, speed, EDGE_W_STD);
    }

    public static int pack(int flow, boolean redstone, boolean invert,
                           int wear, int wearStrength, int speed, int edgeWidth) {
        return pack(flow, redstone, invert, wear, wearStrength, speed, edgeWidth, 0);
    }

    public static int pack(int flow, boolean redstone, boolean invert,
                           int wear, int wearStrength, int speed, int edgeWidth,
                           int hazard565) {
        return pack(flow, redstone, invert, wear, wearStrength, speed, edgeWidth,
                hazard565, 0);
    }

    public static int pack(int flow, boolean redstone, boolean invert,
                           int wear, int wearStrength, int speed, int edgeWidth,
                           int hazard565, int hazardAlpha) {
        return ((hazard565 & 0xFFFF) << 16)
                | ((edgeWidth & 0x3) << 14)
                | ((hazardAlpha & 0x3) << 12)
                | ((speed & 0x3) << 10)
                | ((wearStrength & 0x7) << 7)
                | ((wear & 0x7) << 4)
                | ((invert ? 1 : 0) << 3)
                | ((redstone ? 1 : 0) << 2)
                | (flow & 0x3);
    }

    public static int flow(int e) {
        return e & 0x3;
    }

    public static boolean redstone(int e) {
        return ((e >>> 2) & 1) != 0;
    }

    public static boolean invert(int e) {
        return ((e >>> 3) & 1) != 0;
    }

    public static int wear(int e) {
        return (e >>> 4) & 0x7;
    }

    public static int wearStrength(int e) {
        return (e >>> 7) & 0x7;
    }

    public static int speed(int e) {
        return (e >>> 10) & 0x3;
    }

    /** 警戒线透明度档 0..3。 */
    public static int hazardAlpha(int e) {
        return (e >>> 12) & 0x3;
    }

    /** 透明度目录后缀：`_a1`..`_a3`，不透明档沿用老目录。 */
    public static String hazardAlphaDir(int a) {
        return a >= 1 && a <= 3 ? "_a" + a : "";
    }

    public static int edgeWidth(int e) {
        return (e >>> 14) & 0x3;
    }

    /** 原样的 RGB565 值，0 = 没设过。 */
    public static int hazard565(int e) {
        return (e >>> 16) & 0xFFFF;
    }

    /** 解码成 0xRRGGBB；没设过时给默认的近黑。 */
    public static int hazardRgb(int e) {
        int v = hazard565(e);
        if (v == 0) {
            return HAZARD_RGB_DEFAULT;
        }
        int r = (v >>> 11) & 0x1F;
        int g = (v >>> 5) & 0x3F;
        int b = v & 0x1F;
        // 5/6/5 → 8/8/8：把低位补上，否则 0xFF 只能到 248，纯白会偏灰
        r = (r << 3) | (r >>> 2);
        g = (g << 2) | (g >>> 4);
        b = (b << 3) | (b >>> 2);
        return (r << 16) | (g << 8) | b;
    }

    /**
     * 感知亮度（0..255）。只用来判断"这两个颜色放一起还像不像警戒线"。
     * <p>用 Rec.601 权重，不是简单平均：深蓝 R40 G76 B184 的算术平均是 100，
     * 看着像"中等亮度"，实际人眼读出来只有 77。
     */
    public static int luma(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return (r * 30 + g * 59 + b * 11) / 100;
    }

    /** 两色都没设过时 A 层的默认警示黄。 */
    public static final int HAZARD_A_FALLBACK = 0xFFC21A;
    /** A 比它暗、且 B 没设过时，给 B 补的亮色 —— 只补"没设过"的那一色。 */
    public static final int HAZARD_B_BRIGHT = 0xF2F2F2;
    /** 亮的一条至少要这么亮，才在暗处读得出来是"标识"而不是一片深色。 */
    public static final int HAZARD_LUMA_MIN = 150;
    /**
     * 两条颜色的亮度差下限 —— <b>只用于提示对比度</b>，不再拿它覆盖玩家选的颜色。
     * 0.67 之前拿它硬兜底，玩家明明选好了 A/B 却被换成黄+黑，"调色功能像坏了"。
     */
    public static final int HAZARD_LUMA_GAP = 70;

    /**
     * 这一格警戒线实际该用哪两个颜色 —— <b>GUI 与四处渲染器共用同一判据</b>。
     *
     * <p>0.68 起只有一条规则：<b>用户明确选过的颜色一律原样使用</b>。
     * 只有"B 没设过"（{@code hazard565==0}，老存档读出来就是这个值）时才兜底：
     * 深色 A + 默认近黑会读成"一整块黑紫"，这时保留 A、给 B 补一条亮色，
     * 而不是像 0.22~0.67 那样把两色一起换成黄+黑。
     * 两色都没设过 → 经典警示黄 + 近黑；只有 A 设过 → A 原样 + 按亮度决定 B。
     *
     * @param aRgb 主色（{@link DecorData#rgb}，A 层）；0 = 没设过
     * @param e    extra，B 层在 {@code hazard565} 里；0 = 没设过
     * @return {@code {A, B}}
     */
    public static int[] hazardPair(int aRgb, int e) {
        boolean aSet = aRgb != 0;
        boolean bSet = hazard565(e) != 0;
        int a = aSet ? (aRgb & 0xFFFFFF) : HAZARD_A_FALLBACK;
        int b = bSet ? hazardRgb(e) : HAZARD_RGB_DEFAULT;
        if (!bSet && luma(a) < HAZARD_LUMA_MIN) {
            // B 还是默认近黑、A 又暗：保留用户挑的 A，只把没设过的 B 补亮
            b = HAZARD_B_BRIGHT;
        }
        return new int[]{a, b};
    }

    public static int rgbTo565(int rgb) {
        int r = (rgb >>> 19) & 0x1F;
        int g = (rgb >>> 10) & 0x3F;
        int b = (rgb >>> 3) & 0x1F;
        return (r << 11) | (g << 5) | b;
    }

    /** 贴图目录后缀：标准档沿用老目录，其余各一个。 */
    public static String edgeWidthDir(int w) {
        switch (w) {
            case EDGE_W_THIN: return "_thin";
            case EDGE_W_THICK: return "_thick";
            case EDGE_W_PLATE: return "_plate";
            default: return "";
        }
    }

    /**
     * 这一格要不要第三遍（印记）或者换图标集（流动）。
     * <p>红石不算在内：没有灯条的时候红石没有任何东西可调，
     * 让它参与判断只会让"只开了红石开关"的方块白走一遍非标准路径。
     *
     * <p><b>0.72.23 起不要再用它判断"有没有印记"</b>：它只看 {@code extra}，
     * 看不到 film 里的类型页 —— 焦痕的有效类型是 8、低三位是 0，这里会读成"没有"。
     * 要判断就调 {@link #plain(int, int)} 或直接比 {@link #effType}。
     */
    public static boolean plain(int e) {
        return flow(e) == FLOW_OFF && wear(e) == WEAR_NONE;
    }

    /** 带类型页的版本 —— <b>渲染器一律用这个</b>。 */
    public static boolean plain(int e, int film) {
        return flow(e) == FLOW_OFF && effTypeOf(e, film) == WEAR_NONE;
    }

    // ------------------------------------------------------------ 只改一项
    public static int withFlow(int e, int flow) {
        return pack(flow, redstone(e), invert(e), wear(e), wearStrength(e), speed(e),
                edgeWidth(e), hazard565(e), hazardAlpha(e));
    }

    public static int withRedstone(int e, boolean on) {
        return pack(flow(e), on, invert(e), wear(e), wearStrength(e), speed(e),
                edgeWidth(e), hazard565(e), hazardAlpha(e));
    }

    public static int withInvert(int e, boolean on) {
        return pack(flow(e), redstone(e), on, wear(e), wearStrength(e), speed(e),
                edgeWidth(e), hazard565(e), hazardAlpha(e));
    }

    public static int withWear(int e, int wear) {
        return pack(flow(e), redstone(e), invert(e), wear, wearStrength(e), speed(e),
                edgeWidth(e), hazard565(e), hazardAlpha(e));
    }

    public static int withWearStrength(int e, int s) {
        return pack(flow(e), redstone(e), invert(e), wear(e), s, speed(e),
                edgeWidth(e), hazard565(e), hazardAlpha(e));
    }

    public static int withSpeed(int e, int s) {
        return pack(flow(e), redstone(e), invert(e), wear(e), wearStrength(e), s,
                edgeWidth(e), hazard565(e), hazardAlpha(e));
    }

    public static int withEdgeWidth(int e, int w) {
        return pack(flow(e), redstone(e), invert(e), wear(e), wearStrength(e), speed(e), w,
                hazard565(e), hazardAlpha(e));
    }

    /** 只改警戒线透明度档（0..3）。 */
    public static int withHazardAlpha(int e, int a) {
        return pack(flow(e), redstone(e), invert(e), wear(e), wearStrength(e), speed(e),
                edgeWidth(e), hazard565(e), a);
    }

    /** 只改第二色。传 0xRRGGBB。 */
    public static int withHazardRgb(int e, int rgb) {
        return pack(flow(e), redstone(e), invert(e), wear(e), wearStrength(e), speed(e),
                edgeWidth(e), rgbTo565(rgb), hazardAlpha(e));
    }

    // ------------------------------------------------------------ 名字
    public static String flowKey(int flow) {
        switch (flow) {
            case FLOW_RUN: return "structura.flow.run";
            case FLOW_BREATHE: return "structura.flow.breathe";
            case FLOW_PULSE: return "structura.flow.pulse";
            default: return "structura.flow.off";
        }
    }

    public static String flowShortKey(int flow) {
        return "structura.flow.short." + (flow % FLOW_COUNT);
    }

    public static String wearKey(int w) {
        return wearKey(w, 0);
    }

    /**
     * 印记的显示名 —— <b>调色台、复制笔摘要共用这一处</b>。
     *
     * <p>光看类型号不够：类型 5 加动态位是"水渍（动态）"，两者的贴图完全一样，
     * 玩家唯一能分辨的就是名字。所以名字必须由"类型 + 动态位"一起决定，
     * 不能只查 {@code structura.wear.<type>}。
     */
    public static String wearKey(int w, int film) {
        return "structura.wear." + wearChoice(w, film);
    }

    /**
     * 按<b>档位</b>取名字 —— 选择面板里列的是一串档位，不是类型号
     * （第 8 档"涂鸦（荧光）"的类型号仍是 7）。
     */
    public static String wearChoiceKey(int choice) {
        return "structura.wear." + choice;
    }

    /**
     * 这一格的<b>有效类型</b>（0..7）—— <b>判断"是什么印记"只准用这个</b>。
     *
     * <p>0.72.27 起它就等于 {@code extra} 里的三位：0.72.23 的"类型页"随八个新图案
     * 一起撤了，页号不再解码（残留的页号位读出来就是"无印记"，那正是想要的）。
     *
     * <p>方法留着是因为全项目几十处调用都写 {@code effTypeOf(e, film)}，
     * 而且它把"判断是什么印记只准走这里"这条规矩固定在了一个入口上 ——
     * 将来再加图案（玩家要一种一种加）也只需要动这里。
     *
     * @param w    {@code extra} 里的三位类型号
     * @param film 第四组状态（现在只在涂鸦这一档区分荧光，与类型号无关）
     */
    public static int effType(int w, int film) {
        return w & 7;
    }

    /** 方便调用：直接吃 {@code extra} 和 {@code film}。 */
    public static int effTypeOf(int e, int film) {
        return effType(wear(e), film);
    }

    /**
     * 从世界读这一格的第四组状态；没有方块实体（或被别的 mod 占着）就给 0。
     *
     * <p>给"不走 {@code begin()} 的渲染载体"用：框架 / 大板 / 建筑工艺叠加层
     * 手上只有 {@code extra}，要算槽位就得自己问一次 tile。
     */
    public static int filmAt(net.minecraft.world.IBlockAccess world, int x, int y, int z) {
        if (world == null) {
            return 0;
        }
        net.minecraft.tileentity.TileEntity te = world.getTileEntity(x, y, z);
        return te instanceof IDecorHost ? ((IDecorHost) te).filmData() : 0;
    }

    /**
     * 有效类型 + film → 选择面板里的第几档（= 贴图槽位）。<b>一对一，可逆</b>。
     *
     * <p>0..7 就是类型号；8 是荧光涂鸦（类型 7 + 荧光位）。
     */
    public static int choiceOf(int eff, int film) {
        return (eff == WEAR_GRAFFITI && DecorFilm.glow(film)) ? GRAFFITI_GLOW_SLOT : (eff & 7);
    }

    /**
     * 这一格在调色台里算第几档。
     *
     * <p>0.56.0 之前这里还要把"类型 5 + 动态位"折成第 8 档"水渍（动态）"；
     * 动态水渍退役之后就是类型号本身。0.72.20 起 <b>7 号涂鸦 + 荧光位 = 第 8 档</b>。
     */
    public static int wearChoice(int w, int film) {
        return choiceOf(effType(w, film), film);
    }

    /**
     * 第 {@code choice} 档对应的<b>三位类型号</b>。
     *
     * <p>第 8 档必须<b>单列一行</b>（0.72.24 修的）：它的档位号 8 与槽位号相同，
     * 但类型号是 {@link #WEAR_GRAFFITI}=7。原先只有 {@code choice & 7} 一条兜底，
     * {@code 8 & 7 = 0} —— 于是调色台选「涂鸦（荧光）」写进去的是"类型 0 + 荧光位"，
     * 有效类型算出 0，贴图槽 0，<b>表现就是"点了没反应，墙上的印记直接变空白"</b>。
     */
    public static int wearOfChoice(int choice) {
        if (choice == GRAFFITI_GLOW_SLOT) {
            return WEAR_GRAFFITI;
        }
        return choice & 7;
    }

    /**
     * 第 {@code choice} 档对应的 film —— 只动荧光位和页号，别的位一律原样保留。
     *
     * <p>{@code with-wear} 那套是整组重打包，GUI 切档必须连 film 一起写回，
     * 否则"切一次印记，别处的状态被顺手清掉"就是这类 bug 的典型长相。
     */
    public static int filmOfChoice(int choice, int film) {
        int f = film & ~DecorFilm.GLOW;
        if (choice == GRAFFITI_GLOW_SLOT) {
            return DecorFilm.withPage(f, DecorFilm.PAGE_OLD) | DecorFilm.GLOW;
        }
        return DecorFilm.withPage(f, DecorFilm.PAGE_OLD);
    }

    /** 第 {@code choice} 档的有效类型号（第 8 档是 7）。 */
    public static int effOfChoice(int choice) {
        return wearOfChoice(choice);
    }

    /** 线宽名字（"细 / 标准 / 粗"）。 */
    public static String edgeWidthKey(int w) {
        return "structura.width." + (w & 3);
    }

    public static String edgeWidthShortKey(int w) {
        return "structura.width.short." + (w & 3);
    }

    public static String hazardAlphaKey(int a) {
        return "structura.alpha." + (a & 3);
    }

    public static String hazardAlphaShortKey(int a) {
        return "structura.alpha.short." + (a & 3);
    }
}
