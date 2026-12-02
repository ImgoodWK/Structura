package structura.ctm;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import structura.decor.DecorExtra;
import structura.decor.DecorFilm;
import structura.render.QuadrantIcon;

/**
 * 印记层：{@code [类型][浓度]} 一张 <b>320×320 大图</b>，按世界坐标切 5×5 格取一格。
 *
 * <h3>0.50.0 换回了什么</h3>
 * 0.28.0～0.49.0 走的是"拼接瓦片（jigsaw）"：一格一张 64×64，按四邻有没有同类型印记
 * 从 16 掩码里挑一张，再按坐标奇偶挑象限。它解决了 0.26 的两个毛病（周期只有 5 格、
 * 不认识邻居），但代价是实机看出来的：<b>每一格都自成一朵完整的斑</b>。
 * 一片墙刷满同一种印记时，16 掩码里"四周都接续"那张必然是<b>整格铺满、四边收口</b>的画法，
 * 于是整片看起来是"一格一格的方形水渍拼在一起"，没有"一片液体漫过好几格"的感觉。
 *
 * <p>玩家原话："还是会包裹整个方块，不是我想要的按照多个方块添加印记的形状随机添加、
 * 有边缘的、符合液体特征边缘的感觉"。这不是调参能修的 —— 是瓦片模型的固有形状：
 * 每格必须自己收边，收边就是"包裹"。
 *
 * <p>现在回到 0.14～0.26 的大图切块：<b>一张 320² 的液体图铺 5×5 格</b>，
 * 每个方块按自己的世界坐标取其中 64² 的一小块。相邻方块取到的是<b>大图上相邻的两块</b>，
 * 拼起来就是那张图的原样 —— 边缘是噪声自己长出来的水洼轮廓，跨格连续，
 * 不存在"每格收一次口"。
 *
 * <h3>为什么按世界坐标取块，而不是每格随机取块</h3>
 * 0.48.0 试过"每格随机"，离线模拟一看就是错的方向：随机拼出来的是一堆<b>互不相干的方块</b>，
 * 深色块在格线上被硬切，比 jigsaw 更像"贴瓷砖"。大图切块的全部价值就在于
 * <b>邻格取邻块</b> —— 这条不能省。
 *
 * <h3>UV 子图怎么来</h3>
 * {@link QuadrantIcon}（早就有了，大板 / 金箔一直在用）按 {@code n×n} 把一张图切成
 * 子区域，重写 {@code getInterpolatedU/V} 做线性映射。子块的 UV 首尾相接，
 * 双线性采样跨界时取到的就是<b>同一张图里相邻的像素</b>，天然无缝 ——
 * 这里<b>不能</b>再用 {@code InsetIcon} 内缩：内缩是为了躲开"隔壁是另一张瓦片"的污染，
 * 而这里隔壁就是原图邻居，缩了反而露出一圈底材。
 *
 * <h3>坐标怎么摊到 UV 上</h3>
 * 走 {@link BorderIcons#uDir} / {@link BorderIcons#vDir} 那张 UV 表（和边框、标线共用一份）：
 * 顶/底 u 沿 x、v 沿 z；侧面 u 沿墙走向、v 沿 y。这样<b>每个面都沿自己真实的纹理方向连续</b>，
 * 相邻方块在 u 或 v 上必然差 1 —— 取到的就是相邻子块。
 * 侧面额外加 {@code side} 做偏移，让东南西北四面不出现同一块图案。
 *
 * <h3>周期</h3>
 * 5 格一循环（320 / 64）。0.26 时代就是这样，玩家认可这个观感；
 * 要拉长周期，办法是给同一浓度多备几张不同形状的大图按区块轮换，不是改回 jigsaw。
 */
public final class WearIcons {

    /** 一张大图横/纵向切几格。320 = 5 × 64。 */
    public static final int N = 5;

    /** 裂纹的类型号 —— 它照旧走同一套切块，只是没有"接续"这个概念。 */
    public static final int CRACK = 6;

    /**
     * {@code [槽][浓度]} 主体大图。
     *
     * <p>槽位比类型号多一个：0..7 是类型，**8 号是荧光涂鸦**
     * （类型仍是 7，靠 {@link structura.decor.DecorFilm#GLOW} 区分，见 {@link #begin}）。
     * 存档里永远不会出现 8 这个类型号 —— 它只是这张表多开的一行。
     */
    private static final IIcon[][] BASE =
            new IIcon[DecorExtra.WEAR_SLOTS][DecorExtra.WEAR_MAX + 1];

    /**
     * {@code [类型][浓度]} 水面<b>加法高光</b>大图（0.32.0 的 GLOW 层）。
     *
     * <p>0.26 的资源包里没有这张图（{@code _s} 是给光影的 PBR specular，不是加色层），
     * 所以现在恒为空，{@link #glowReady()} 返回 false，渲染器自动跳过这一遍 ——
     * 结构留着，将来补了 {@code _hl} 大图就能直接接上。
     */
    private static final IIcon[][] GLOW_BASE =
            new IIcon[DecorExtra.WEAR_SLOTS][DecorExtra.WEAR_MAX + 1];

    /**
     * {@code [类型][浓度]} 镜面反射用的<b>白色遮罩</b>大图（0.52.1）。
     *
     * <h3>为什么要多一套图</h3>
     * 反射层的颜色来自顶点色（环境色，见 {@code SkyReflect.env}），而 Iris 的
     * gbuffer 着色器把顶点色<b>乘</b>到贴图色上。如果用原水渍图当遮罩，
     * 环境色会被水渍的蓝灰（约 0.35）压暗三倍，反射永远起不来。
     * 所以这里另备一套"RGB 全白、alpha 沿用原图"的图：
     * 乘出来就是环境色本身，而 alpha 仍然逐像素地抠出水渍的形状 ——
     * 干痕处 alpha=0，不反光。
     *
     * <p>只有水渍（{@link DecorExtra#WEAR_WATER}）填了这套，其余类型恒为 null。
     */
    private static final IIcon[][] MASK_BASE =
            new IIcon[DecorExtra.WEAR_SLOTS][DecorExtra.WEAR_MAX + 1];

    /**
     * 大图 → 25 个切块，懒建。
     *
     * <p>建一次就够：{@link QuadrantIcon} 只是个 UV 映射器，同一个 {@code (iu, iv)}
     * 全世界复用同一个实例。区块构建线程会并发调 {@link #cell}，
     * 最坏情况是两个线程各建一份、后者覆盖前者，两者等价，没有可见性危害（数组元素随后只读）。
     */
    private static final Map<IIcon, IIcon[]> CELLS = new HashMap<IIcon, IIcon[]>();
    private static final Map<IIcon, IIcon[]> GLOW_CELLS = new HashMap<IIcon, IIcon[]>();
    private static final Map<IIcon, IIcon[]> MASK_CELLS = new HashMap<IIcon, IIcon[]>();

    /** 渲染期开关：为 true 时 {@link #base} 取 {@link #GLOW_BASE}。 */
    public static boolean glow;

    /** 渲染期开关。只有 {@code BlockBRenderer} 的印记那一遍（和三个直接发顶点的渲染器）会打开。 */
    public static boolean active;

    /**
     * 水膜是否已交给 {@code TileDecorRenderer} 每帧绘制（0.40.0，0.41.0 改成"先证后切"）。
     *
     * <p>为 true 时 {@code BlockBRenderer} <b>不再</b>画水渍那一遍 —— 否则同一层
     * 会被画两次（一次进网格缓存、一次每帧），水面直接加倍变实。
     *
     * <p><b>默认 false，由 TESR 自己证明"我画得出来"之后才置位。</b>
     * 0.40.0 是在 {@code StructuraClient.init()} 里直接置 true 的，于是
     * "注册成功"被当成了"一定能画" —— 结果 TESR 一个顶点都没画出来时，
     * 水就<b>整层消失</b>（实机原话："水直接看不到了"）。
     * 现在倒过来：先让方块渲染器照旧把水画进网格（实心，但一定看得见），
     * TESR 成功画出第一帧后再置位，并把周围的网格标记重建一次，切到半透明。
     * 于是最坏情况只是"水还是实心的"，不会消失。
     *
     * <p>{@code volatile} 是必须的：网格是在区块构建线程上读它的。
     */
    public static volatile boolean filmByTesr;

    /**
     * 切换之后，方块渲染器一共"让路"了多少格水渍 —— 只在验收时读。
     *
     * <p>它从 0 变正说明区块网格被重算过、里面那层实心水真的清掉了；
     * 一直是 0 就说明重建没生效（水会被画两遍：网格一层实心 + TESR 一层半透明）。
     */
    public static volatile int skippedByTesr;

    /** 当前这一遍的印记类型 / 浓度。 */
    private static int activeType;
    private static int activeStrength;

    /**
     * 当前这一遍的<b>有效类型</b>（0..15，含类型页）——
     * 渲染器判"是不是水渍 / 是不是要贴花"必须用它，不能用 {@link #activeType}。
     * 焦痕的有效类型是 8、低三位是 0，拿三位比就是"没刷"。
     */
    private static int activeEff;

    /**
     * 当前这一遍真正取哪一槽图 —— <b>0.72.23 起槽位 = 选择面板档位</b>：
     * 1..7 老七种、8 荧光涂鸦、9..16 新八种。
     * 0 表示"没开这一遍"，此时取图退回 {@code type}。
     */
    private static int activeSlot;

    // ------------------------------------------------------------ 登记

    /**
     * 登记一张大图。
     *
     * <p>只登记"整张图"，不在这里切 —— 切块按 {@code (iu, iv)} 懒建，
     * 因为一张图用得到的格子取决于世界坐标，启动时不知道会用到哪几格。
     * 25 个全建也就 25 个对象，但懒建能让"只刷了一小片"的世界零额外开销。
     */
    public static void attach(int slot, int strength, IIcon icon) {
        if (slot <= 0 || slot >= DecorExtra.WEAR_SLOTS
                || strength <= 0 || strength > DecorExtra.WEAR_MAX) {
            return;
        }
        BASE[slot][strength] = icon;
    }

    /** 登记水面加法高光层的大图（0.32.0）。索引规则和 {@link #attach} 一样。 */
    public static void attachGlow(int type, int strength, IIcon icon) {
        if (type <= 0 || type >= DecorExtra.WEAR_SLOTS
                || strength <= 0 || strength > DecorExtra.WEAR_MAX) {
            return;
        }
        GLOW_BASE[type][strength] = icon;
    }

    /** 登记镜面反射用的白色遮罩大图（0.52.1）。索引规则和 {@link #attach} 一样。 */
    public static void attachMask(int type, int strength, IIcon icon) {
        if (type <= 0 || type >= DecorExtra.WEAR_SLOTS
                || strength <= 0 || strength > DecorExtra.WEAR_MAX) {
            return;
        }
        MASK_BASE[type][strength] = icon;
    }

    /** 反射遮罩是否登记过。没有就整层跳过 —— 水面照旧有膜和起伏，只是不反光。 */
    public static boolean maskReady() {
        return maskReady(DecorExtra.WEAR_WATER);
    }

    /**
     * 指定类型的白色遮罩是否登记过（0.61.0）。
     *
     * <p>水渍用它做镜面反射，油污用它做薄膜虹彩；两者的 alpha 语义不同，
     * 但都要求 RGB 全白，否则顶点色会被贴图底色再乘一遍。
     */
    public static boolean maskReady(int type) {
        return type > 0 && type < DecorExtra.WEAR_SLOTS && MASK_BASE[type][1] != null;
    }

    /**
     * 取大图本身（没有切块的那个）。{@link #glow} 为 true 时取高光那张。
     *
     * <p>槽位优先于类型号：这一遍要是荧光涂鸦（{@link #activeSlot} = 8），
     * 传进来的 7 会被换掉。没开这一遍（{@code activeSlot == 0}）就直接认类型号 ——
     * 灌水笔 / 预览那些"只想知道某类型有没有图"的调用点不必自己算槽。
     */
    public static IIcon base(int type, int strength) {
        return baseSlot(activeSlot != 0 ? activeSlot : type, strength);
    }

    /**
     * 当前这一遍真正在用的是哪个槽（没 {@code begin} 过就退回类型号）。
     *
     * <p>0.72.21 的涂鸦贴花要自己按槽取图集 —— 它不发"一格一块"，
     * 拿不到 {@code icon()} 那条路的返回值，所以得能问"现在是槽 7 还是槽 8"。
     */
    public static int slotOfActive() {
        return activeSlot != 0 ? activeSlot : activeType;
    }

    /** 按槽取整张大图 —— 涂鸦贴花把它当 5×5 的簇贴图集用。 */
    public static IIcon slotBase(int slot, int strength) {
        return baseSlot(slot, strength);
    }

    /** 按<b>槽</b>取大图 —— 荧光涂鸦只有这一层能区分出 8 号槽。 */
    private static IIcon baseSlot(int slot, int strength) {
        if (slot <= 0 || slot >= DecorExtra.WEAR_SLOTS
                || strength <= 0 || strength > DecorExtra.WEAR_MAX) {
            return null;
        }
        return (glow ? GLOW_BASE : BASE)[slot][strength];
    }

    /**
     * 取大图上的第 {@code (cu, cv)} 块（0..N-1，自动取模）。
     *
     * <p>{@code cu/cv} 是世界坐标沿该面 u/v 轴的投影，所以相邻方块自然落到相邻块。
     * 负坐标用 {@code ((v % N) + N) % N} 折回来，不用 {@code Math.floorMod}（1.7.10 的 Java 6 没有）。
     */
    public static IIcon cell(int type, int strength, int cu, int cv) {
        return cellSlot(activeSlot != 0 ? activeSlot : type, strength, cu, cv);
    }

    private static IIcon cellSlot(int slot, int strength, int cu, int cv) {
        IIcon b = baseSlot(slot, strength);
        if (b == null) {
            return null;
        }
        return cellOf(glow ? GLOW_CELLS : CELLS, b, cu, cv);
    }

    /** 把一张大图按 {@code (cu, cv)} 切成第 {@code (iu, iv)} 块，懒建、缓存。 */
    private static IIcon cellOf(Map<IIcon, IIcon[]> map, IIcon b, int cu, int cv) {
        IIcon[] cells = map.get(b);
        if (cells == null) {
            cells = new IIcon[N * N];
            map.put(b, cells);
        }
        int iu = ((cu % N) + N) % N;
        int iv = ((cv % N) + N) % N;
        int idx = iu + iv * N;
        IIcon ic = cells[idx];
        if (ic == null) {
            ic = new QuadrantIcon(b, N, iu, iv);
            cells[idx] = ic;
        }
        return ic;
    }

    /**
     * 一格一面取图 —— 切块的全部坐标逻辑都在这。
     *
     * @param side 0 下 / 1 上 / 2 北 / 3 南 / 4 西 / 5 东（{@code EnumFacing} 序号）
     */
    public static IIcon icon(int type, int strength, int side, int x, int y, int z) {
        return iconSlot(activeSlot != 0 ? activeSlot : type, type, strength, side, x, y, z);
    }

    private static IIcon iconSlot(int slot, int type, int strength, int side,
                                  int x, int y, int z) {
        int s = side & 7;
        int cu = cuOf(s, x, y, z);
        int cv = cvOf(s, x, y, z);
        IIcon ic = cellSlot(slot, strength, cu, cv);
        dbg(type, strength, s, x, y, z, cu, cv, ic);
        return ic;
    }

    /**
     * 大图列索引（沿该面的 u 轴）。
     *
     * <p>只取 u/v 表的<b>轴向</b>，不要符号。负方向会出事：北面 u 轴是 -x，
     * 若照抄符号让块索引随 x 递减，画面相邻的两格在纹理上就差了整整一个块宽
     * （块内 u 从低到高排，{@link QuadrantIcon} 也不镜像），离线模拟一铺就是棋盘格 ——
     * 那是"镜像了却没镜像回去"。块索引必须和画面方向同向递增。
     *
     * <p>侧面再加一个按朝向的偏移：东南西北四面各自从大图不同位置起头，
     * 免得一个长方体四个面挂着同一块图案。顶/底不加。
     */
    private static int cuOf(int s, int x, int y, int z) {
        int[] u = BorderIcons.uDir(s);
        int v = x * Math.abs(u[0]) + y * Math.abs(u[1]) + z * Math.abs(u[2]);
        if (s >= 2) {
            v += s;
        }
        return v;
    }

    private static int cvOf(int s, int x, int y, int z) {
        int[] v = BorderIcons.vDir(s);
        return x * Math.abs(v[0]) + y * Math.abs(v[1]) + z * Math.abs(v[2]);
    }

    /**
     * 镜面反射那一层要用的<b>白色遮罩</b>切块 —— 坐标规则和 {@link #icon} 完全一致，
     * 所以反射的形状和主体水渍逐像素重合，不会错开。
     *
     * @return null 表示这个类型没有反射层（只有水渍有）
     */
    public static IIcon maskIcon(int type, int strength, int side, int x, int y, int z) {
        if (type <= 0 || type >= MASK_BASE.length
                || strength <= 0 || strength > DecorExtra.WEAR_MAX) {
            return null;
        }
        IIcon b = MASK_BASE[type][strength];
        if (b == null) {
            return null;
        }
        int s = side & 7;
        return cellOf(MASK_CELLS, b, cuOf(s, x, y, z), cvOf(s, x, y, z));
    }

    // ------------------------------------------------------------ 验收诊断

    /**
     * 取块诊断：前若干个<b>不同坐标</b>各打一行，之后完全静默。
     *
     * <p>为什么要在渲染热路径里留这个：水渍"每格固定、不随机"这种症状，
     * 离线能排掉贴图内容、UV 数学、图集布局，剩下唯一看不到的就是<b>运行期
     * 真正传进来的坐标和最终那个 icon 的 UV 跨度</b>。有了这几行，
     * 日志里一眼能分出三种情况：
     * <ul>
     *   <li>{@code iu/iv} 随坐标在变、UV 跨度 ≈ 1/25 → 取块正确，问题在别处；</li>
     *   <li>{@code iu/iv} 恒定 → 坐标没传进来（渲染器给了 0）；</li>
     *   <li>UV 跨度 ≈ 整张图 → 有路径绕过 {@code getInterpolatedU}。</li>
     * </ul>
     * 30 行的成本，比再猜三轮便宜。
     */
    private static final java.util.Set<Long> DBG_SEEN = new java.util.HashSet<Long>();
    private static int dbgLines;

    private static void dbg(int type, int strength, int side, int x, int y, int z,
                            int cu, int cv, IIcon ic) {
        if (dbgLines >= 30) {
            return;
        }
        long key = ((long) (x & 0x7FFFF) << 42) | ((long) (y & 0x7FFFF) << 21) | (z & 0x7FFFF);
        if (!DBG_SEEN.add(key)) {
            return;
        }
        dbgLines++;
        int iu = ((cu % N) + N) % N;
        int iv = ((cv % N) + N) % N;
        if (ic == null) {
            cpw.mods.fml.common.FMLLog.info(
                    "[Structura] 取块 t=%d c=%d side=%d (%d,%d,%d) cu=%d cv=%d -> iu=%d iv=%d 图标=null",
                    type, strength, side, x, y, z, cu, cv, iu, iv);
            return;
        }
        cpw.mods.fml.common.FMLLog.info(
                "[Structura] 取块 t=%d c=%d side=%d (%d,%d,%d) cu=%d cv=%d -> iu=%d iv=%d "
                        + "class=%s U[%.5f..%.5f] V[%.5f..%.5f]",
                type, strength, side, x, y, z, cu, cv, iu, iv,
                ic.getClass().getSimpleName(),
                ic.getMinU(), ic.getMaxU(), ic.getMinV(), ic.getMaxV());
    }

    public static boolean ready() {
        return BASE[1][1] != null;
    }

    /** 水面加法高光层是否登记过。没有就退回"不画高光"，不会白刷一遍几何。 */
    public static boolean glowReady() {
        return GLOW_BASE[DecorExtra.WEAR_WATER][1] != null;
    }

    /** 打开印记这一遍。用 {@link #end()} 关，别直接改 {@link #active}。 */
    public static void begin(int type, int strength) {
        begin(type, strength, 0);
    }

    /**
     * 打开印记这一遍，并带上第四组状态 —— 涂鸦要靠它区分普通 / 荧光，
     * 0.72.23 起新八种还要靠它区分<b>类型页</b>。
     *
     * <p>类型号只有三位（0..7 早满），新图案在存档里是"低三位 + 页号"，
     * 所以取图这一层要把两边合起来算成<b>有效类型</b>，再折算成槽位：
     * <pre>
     *   eff  = 低三位 | (页号 &lt;&lt; 3)        // 0..15
     *   slot = eff &gt;= 8 ? eff + 1 : (荧光涂鸦 ? 8 : eff)
     * </pre>
     * 前七种的形状裁切（{@code WearCut}）仍按低三位走 —— 荧光涂鸦挨着普通涂鸦时
     * 该连成一片，那是同一面墙上的漆。新八种不走裁形（贴花自己管边界）。
     */
    public static void begin(int type, int strength, int film) {
        int eff = DecorExtra.effType(type, film);
        activeType = type;
        activeEff = eff;
        activeStrength = strength;
        activeSlot = DecorExtra.choiceOf(eff, film);
        active = eff > 0 && eff < DecorExtra.EFF_COUNT
                && strength > 0 && strength <= DecorExtra.WEAR_MAX;
    }

    public static void end() {
        active = false;
        glow = false;
        activeType = 0;
        activeEff = 0;
        activeStrength = 0;
        activeSlot = 0;
    }

    /** 当前这一遍的有效类型（0..15）。没 {@code begin} 过就退回三位类型号。 */
    public static int effType() {
        return activeEff != 0 ? activeEff : activeType;
    }

    // ------------------------------------------------------------ 逐面取图

    /**
     * {@code BlockB.getIcon(IBlockAccess, ...)} 在 {@link #active} 时走这里。
     * <p>返回 {@code null} 表示"这一面没有印记图"，调用方应退回主体图标 ——
     * 绝不能把 null 交给 {@code getIconSafe}（那会变成 missingno，整面紫黑）。
     */
    public static IIcon activeIcon(IBlockAccess world, int x, int y, int z, int side) {
        return iconAt(world, x, y, z, side, activeType, activeStrength);
    }

    /**
     * 某一格某一面的切块 —— <b>三个自己发顶点的渲染器的统一入口</b>。
     *
     * <p>{@code type} / {@code strength} 由调用方给（它们本来就握着那份数据），
     * 免得再开一个静态开关去同步。{@code world} 现在用不上了（切块只看坐标），
     * 但签名留着：调用点有十几处，将来若要按邻居裁剪边缘也还得用它。
     */
    public static IIcon iconAt(IBlockAccess world, int x, int y, int z, int side,
                               int type, int strength) {
        // 这几个调用点（框架 / 面板 / 叠加层）**不走 begin()**，手上只有三位类型号。
        // 0.72.23 起新八种存在"类型页"里，所以这里得自己从方块实体上读第四组状态，
        // 合成有效类型再折算槽位 —— 不这么做，框架上刷的焦痕会被当成"没刷"。
        // 读一次 tile 的成本可以接受：这几种载体本来就每面都要问一次图。
        int slot;
        if (active) {
            slot = activeSlot != 0 ? activeSlot : type;
        } else {
            int film = 0;
            if (world != null) {
                net.minecraft.tileentity.TileEntity te = world.getTileEntity(x, y, z);
                if (te instanceof structura.decor.IDecorHost) {
                    film = ((structura.decor.IDecorHost) te).filmData();
                }
            }
            slot = DecorExtra.choiceOf(DecorExtra.effType(type, film), film);
        }
        return iconSlot(slot, type, strength, side, x, y, z);
    }

    private WearIcons() {
    }
}
