package structura.ctm;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;

import structura.decor.DecorExtra;
import structura.decor.IDecorHost;

/**
 * 印记<b>跨格连片</b>的裁形数学 —— 一格印记该长什么样，只看两件东西：
 * <b>它四邻里谁也是同类印记</b>，和<b>它所在那片区域的世界噪声</b>。
 *
 * <h3>为什么形状只能在这里决定</h3>
 * 贴图是一条 320² 的大图切 5×5 格（{@link WearIcons#N}），场本身跨格连续。
 * 但一格只画它自己那 64px，<b>它无法知道自己边上对面有没有同类</b> ——
 * 于是水到了格边就被齐平切断，正是截图里那些直角。
 * 0.53.2 试过"每格边缘啃掉一些像素"，那只是把直角啃毛，四格拼起来仍然是
 * 四块各自收口的方块。要连成一片，就必须在<b>渲染时</b>拿到邻居状态。
 *
 * <h3>形状怎么来（0.58.0：三层频率 + 分布整形）</h3>
 *
 * <p>判据始终只有一句：<b>到没有同类邻居的那条边的距离 {@code m}，超过这一点的
 * 内缩深度 {@code d}，就保留</b>。0.55~0.57 也是这句话，但 {@code d} 的<b>分布</b>不对：
 * 它是"段间 + 格内 + 毛刺"三项相加再过一条 tanh，结果是大量位置挤在均值附近，
 * 沿边只有 4~6px 起伏。实测（2026-11-26 23:35 · runClient17 · cov=62%）边缘
 * 看起来仍然是"被均匀削了一圈" —— 玩家连续两轮报的就是这个。
 *
 * <p>0.58.0 换的是 {@code d} 的构造：
 * <ol>
 *   <li>{@link #blob} 是<b>三层</b>值噪声（0.75 / 3.2 / 7.8 个起伏每格，波长 85 / 20 / 8px）。
 *       第一层波长接近一格，它让<b>每条边、每一格</b>的咬深都不一样 ——
 *       这是"四格拼起来不再像方块"的关键，也是 0.55~0.57 一直缺的那一层
 *       （那时最低频是 1~1.6 个/格，且被 tanh 压平）；</li>
 *   <li>{@link #K} 把 blob 的偏差放大 4 倍，{@link #GAMMA} 再取 2.4 次幂把分布压向浅端：
 *       多数位置只缩 5~6px（面积还在），少数位置咬进去 20px（轮廓参差）；</li>
 *   <li>{@link #DLO} 保证最浅处也离格线 3px —— 不让任何一小段边缘和方块边重合。</li>
 * </ol>
 * 离线复刻（{@code _cut_sim.py}，同一套散列、同一套参数、块级二值 16 段）：
 * 七种飘渍 × 六种摆法，<b>贴边 0%、最长直段 0%</b>，覆盖率 47~61%
 * （与 0.57 实机 cov=62% 持平，所以面积不会突然缩水）。
 *
 * <h3>与离线模拟的关系</h3>
 * 这里的每一个常数都逐字来自 {@code _cut_sim.py} 的 {@code SHAPE} 表，
 * 噪声函数（{@link #hash}/{@link #vnoise}）也是同一套整数散列。
 * <b>改这里必须同步改那边</b>，否则交付给玩家的预览图和进游戏看到的不是一个东西。
 */
public final class WearCut {

    /** 类型数上限（{@code DecorExtra.WEAR_COUNT}）。参数表按类型号下标，0 号不用。 */
    private static final int T = 8;

    /**
     * 三层频率（单位：<b>每格几个起伏</b>，波长 = 1/频率 格）。
     *
     * <p><b>三层各管一件事，不能合并</b>：
     * <ul>
     *   <li>{@link #F1} 0.60~0.95（波长 70~105px，比一格还宽）—— 这一整段边<b>整体</b>
     *       咬多深。缺了它，四条边的内缩量高度相关，四格拼起来永远是缩小版方形；</li>
     *   <li>{@link #F2} 2.6~4.2（波长 15~25px）—— 格内大浪，一条 64px 边上两三个峰谷。
     *       <b>这一层才是玩家肉眼看到的"参差"</b>；</li>
     *   <li>{@link #F3} 6.2~9.6（波长 7~10px）—— 碎齿。硬约束：{@code WearMesh.GRID}=16，
     *       一块 4px，波长必须 ≲2 块才可能让相邻块一有一无。</li>
     * </ul>
     */
    private static final double[] F1 = {
            0.00, 0.75, 0.75, 0.85, 0.75, 0.60, 0.95, 0.80};
    private static final double[] F2 = {
            0.00, 3.20, 3.20, 3.60, 3.20, 2.60, 4.20, 3.40};
    private static final double[] F3 = {
            0.00, 7.80, 7.80, 8.40, 7.60, 6.20, 9.60, 8.20};

    /**
     * F2 / F3 的<b>相对摆幅</b>（0.60 = 最多把深度放大到 1.6 倍、最小 0.4 倍）。
     *
     * <p><b>这两个数原来是"加权融合进 blob"的权重，0.59 改成了相乘的摆幅</b>。
     * 原因（2026-11-27 玩家截图：一条 3 格长的直线贴在格线上）：
     * 旧写法把三层混成一个 blob 再取 {@code GAMMA} 次幂，而 blob 在低频谷底只有
     * 0.30~0.46，{@code t<0.5} 时 {@code t^3.2 ≈ 0.003} —— <b>中高频的起伏被幂次
     * 整个抹成 0</b>，d 退化成只剩浮动下限的 1.5px 摆动，看上去就是一条直线。
     * 实测剖面（{@code buildj/tmp/weartest/src/D6.java}，t=2 格[2,0]）：
     * blob 0.30~0.46、t^γ 0.003~0.052 → d 全程贴着 lo。
     *
     * <p>改成<b>相对摆幅</b>之后，低谷区（base 只有 8~10px）也拿到成比例的起伏，
     * 而且 base 再小也不会出现负深度。实测沿边极差中位数从 2.6px → 10~15px。
     */
    private static final double[] W2 = {
            0.00, 0.52, 0.52, 0.54, 0.52, 0.48, 0.46, 0.52};
    private static final double[] W3 = {
            0.00, 0.26, 0.26, 0.28, 0.26, 0.24, 0.26, 0.26};

    /**
     * 低频那一层的整形：{@code tanh} 放大偏差、{@code GAMMA} 次幂压均值。
     *
     * <p>它只管"这一片整体咬多深"（格间差异 + 面积），<b>不再负责参差</b>。
     * {@code GAMMA} 越大 → 均值越浅、面积越大；{@code DMAX} 越大 → 偶尔能咬更深。
     */
    private static final double[] K = {
            0.00, 4.2, 4.2, 4.0, 4.2, 5.5, 4.8, 4.4};
    private static final double[] GAMMA = {
            0.00, 3.2, 3.2, 3.1, 3.2, 2.2, 2.7, 3.2};

    /**
     * 深度范围（格）。{@code DLO} 是<b>浮动下限的基准</b>，实际下限 = {@code DLO*(0.60~1.40)}。
     *
     * <p>0.58 这里是 0.045（≈2.9px），而方块边框的暗区约 8px 宽 —— 2.9px 的偏移
     * 肉眼完全看不出来，于是"印记边界 = 格线"，就是玩家截图里那条 3 格长的直线。
     * 0.59 把基准抬到 0.115（≈7.4px），浮动后最低 4.4px、最高 10.3px。
     * {@code DMAX} 0.62 是"最深咬掉六成格"—— 只在 blob 高峰的少数位置出现。
     */
    private static final double[] DLO = {
            0.00, 0.115, 0.115, 0.110, 0.115, 0.110, 0.095, 0.115};
    private static final double[] DMAX = {
            0.00, 0.62, 0.62, 0.58, 0.62, 0.48, 0.56, 0.62};

    /**
     * 深度的<b>软上限</b>（格）= 28px。
     *
     * <p>1 格宽只有 64px，两侧都是孤立边时，{@code cut} 取 {@code m = min(u, 1-u)}
     * 最大只到 0.5。所以 {@code d} 一旦超过 0.5，中线就会被切穿 —— 实测 0.59 的第一版
     * （DMAX 0.62 再乘相对摆幅，峰值到 60px+）把 L 形咬成两截、1x4 长条断成三段。
     * 0.44 留出 8px 的连接。
     */
    private static final double DCAP = 0.44D;

    /** 由深到浅的过渡宽度（格）。越小边越硬；七种里只有裂纹该是硬边。 */
    private static final double[] RAMP = {
            0.000, 0.030, 0.030, 0.040, 0.034, 0.048, 0.012, 0.028};

    // -------------------------------------------------------------- 0.63 CTM 形状
    //
    // 旧模型（cutLegacy）是"以格心为峰的 blob，遇到孤立边就内缩"——
    // 无论邻接怎么变，每格本质还是一个圆斑，拼起来读得出格子。
    // 新模型把一格的形状拆成两部分：
    //   1) core：格心的一个多瓣团块（3 瓣 + 5 瓣，相位随世界坐标走）
    //   2) bridge：每条置位边向该边中点开一条宽 1/2 格的带子，和 core 取并集
    // 边口的横向位置严格锁在 0.5（保证两格桥口对齐），桥身随 d 增大才允许噪声
    // 滑动——这样跨格接缝永远连得上，而格子内部不是一条直尺画出来的带子。

    /** A/B：加 {@code -Dstructura.wear.legacyshape=true} 退回 0.62 的咬边算法。 */
    private static final boolean LEGACY =
            Boolean.getBoolean("structura.wear.legacyshape");

    /** core 半径（格）；裂纹走得满一些，别把贴图里的细线切掉。 */
    private static final double[] R0 = {
            0.00, 0.40, 0.40, 0.39, 0.40, 0.42, 0.48, 0.40};
    /** 三瓣 / 五瓣的幅度（相对 R0）。 */
    private static final double[] A3 = {
            0.00, 0.18, 0.18, 0.20, 0.18, 0.16, 0.04, 0.18};
    private static final double[] A5 = {
            0.00, 0.10, 0.10, 0.11, 0.10, 0.09, 0.02, 0.10};
    /** 桥半宽（格）：0.25 → 桥宽 1/2 格 = 32px。 */
    private static final double HALF = 0.25D;
    /** 桥身最大横向滑动（格）：±4px。边口处恒为 0。 */
    private static final double SWING = 0.065D;
    /** 形状边界的软过渡宽度（格）：约 2px。 */
    private static final double EDGE = 0.030D;

    private WearCut() {
    }

    // ------------------------------------------------------------------ 掩码

    /**
     * 第 {@code side} 面在<b>贴图方向</b>上的四邻接续掩码。
     *
     * <p>位序照抄 {@link BorderIcons#maskOf}：bit0 = v-、bit1 = u+、bit2 = v+、bit3 = u-，
     * 置位 = 那一侧有同类印记、<b>一点都不裁</b>。
     *
     * <p>注意 v 轴对侧面来说是<b>竖直</b>的（{@code V = (0,-1,0)}），所以侧面的
     * "v- 邻居"是<b>上面那一格</b>、"u+ 邻居"是沿墙走向的那一格 —— 这正是要的：
     * 一整面墙刷同一种水渍时，上下左右都接续，谁也不收口。
     */
    public static int mask(IBlockAccess world, int x, int y, int z, int side, int type) {
        int nb = neighbours(world, x, y, z, type);
        if (nb == 0) {
            return 0;
        }
        int[] u = BorderIcons.uDir(side);
        int[] v = BorderIcons.vDir(side);
        int m = 0;
        if ((nb & bitOf(-v[0], -v[1], -v[2])) != 0) {
            m |= 1;
        }
        if ((nb & bitOf(u[0], u[1], u[2])) != 0) {
            m |= 2;
        }
        if ((nb & bitOf(v[0], v[1], v[2])) != 0) {
            m |= 4;
        }
        if ((nb & bitOf(-u[0], -u[1], -u[2])) != 0) {
            m |= 8;
        }
        return m;
    }

    /** 六个轴向邻居的"同类印记"位：{@code -x=1 +x=2 -y=4 +y=8 -z=16 +z=32}。 */
    private static int bitOf(int dx, int dy, int dz) {
        if (dx < 0) {
            return 1;
        }
        if (dx > 0) {
            return 2;
        }
        if (dy < 0) {
            return 4;
        }
        if (dy > 0) {
            return 8;
        }
        if (dz < 0) {
            return 16;
        }
        return 32;
    }

    // 一次 renderStandardBlock 会问六个面，不缓存就是 36 次 getTileEntity。
    private static int cacheX = Integer.MIN_VALUE;
    private static int cacheY;
    private static int cacheZ;
    private static int cacheType;
    private static int cacheNb;

    /**
     * 丢掉四邻缓存。 <b>每渲染一格之前必须调一次。</b>
     *
     * <p>缓存键是"这一格自己的坐标 + 类型"，但缓存的内容取决于<b>邻居</b>。
     * 玩家在隔壁刷了一格水渍：这一格的坐标和类型都没变，键命中，于是拿到的是
     * 邻居还没被刷上时的旧掩码 —— 表现为"新刷的那格自己不收口了，旁边那格却还留着
     * 一刀"，直到走远再回来（区块重算、缓存被别的格冲掉）才连上。
     * 这种"要逛一圈才对"的毛病在实机上极难定位，所以宁可每格清一次。
     *
     * <p>代价可以忽略：一次渲染一格的六个面只清一次，换来的是缓存真正只在
     * 同一格的六个面之间复用（6 次 getTileEntity → 6 次查询摊到六面）。
     */
    public static void reset() {
        cacheX = Integer.MIN_VALUE;
    }

    private static int neighbours(IBlockAccess world, int x, int y, int z, int type) {
        if (x == cacheX && y == cacheY && z == cacheZ && type == cacheType) {
            return cacheNb;
        }
        int nb = 0;
        if (same(world, x - 1, y, z, type)) {
            nb |= 1;
        }
        if (same(world, x + 1, y, z, type)) {
            nb |= 2;
        }
        if (same(world, x, y - 1, z, type)) {
            nb |= 4;
        }
        if (same(world, x, y + 1, z, type)) {
            nb |= 8;
        }
        if (same(world, x, y, z - 1, type)) {
            nb |= 16;
        }
        if (same(world, x, y, z + 1, type)) {
            nb |= 32;
        }
        cacheX = x;
        cacheY = y;
        cacheZ = z;
        cacheType = type;
        cacheNb = nb;
        return nb;
    }

    /**
     * 这一格是不是同类型印记。只看<b>类型</b>，不看浓度 ——
     * 浓度 2 的水渍挨着浓度 5 的水渍，本来就是同一滩水的厚薄变化。
     *
     * <p>0.72.23 起比的是<b>有效类型</b>（含类型页）：焦痕的低三位是 0，
     * 拿三位比会把"焦痕挨着焦痕"读成"旁边没印记"，于是每一格都按孤立边收口 ——
     * 一片焦痕会变成一格一格的方块。
     */
    public static boolean same(IBlockAccess world, int x, int y, int z, int type) {
        if (world == null) {
            return false;
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IDecorHost)) {
            return false;
        }
        IDecorHost host = (IDecorHost) te;
        return DecorExtra.effTypeOf(host.extraData(), host.filmData()) == type;
    }

    // ------------------------------------------------------------------ 裁形

    /**
     * 这一点的裁形系数 0..1（1 = 完整保留）。
     *
     * <p>三步：取到最近孤立边的距离 {@code m} → 算这一点的团块场 {@code blob}
     * 和随 {@code m} 抬高的门槛 {@code thr} → 比较。边缘就是 {@code blob == thr}
     * 那条<b>等值线</b>，所以能来回穿越、能长舌、能咬缺。
     *
     * @param type 印记类型
     * @param mask {@link #mask} 的结果
     * @param u    贴图 u（0..1，格内）
     * @param v    贴图 v（0..1，格内）
     * @param nx   世界噪声坐标 —— 由该面 u 轴投影得到，跨格连续
     * @param ny   同上，沿 v 轴
     */
    public static double cut(int type, int mask, double u, double v, double nx, double ny) {
        if (type <= 0 || type >= T) {
            return 1.0D;
        }
        if (LEGACY) {
            return cutLegacy(type, mask, u, v, nx, ny);
        }
        return cutCtm(type, mask, u, v, nx, ny);
    }

    /**
     * 0.63 的 CTM 形状：多瓣 core ∪ 置位边的桥。
     *
     * <p>返回 0..1 的覆盖率。四邻全空（mask=0）就是一瓣状孤斑；任一位置位就从
     * 格心朝那条边开一条宽 1/2 格的带子，边口锁死在 0.5，因此两格在公共边上的
     * 桥口逐点对齐，拼起来是一条连续印记，而不是四个圆斑。
     *
     * <p><b>桥身滑动只随世界坐标走</b>：{@code nx/ny} 是顶点世界坐标在该面的投影，
     * 相邻两格公共边取到同一个值，滑动量逐点相同；边口处再乘 {@code d}（到边距离）
     * 衰减到 0，保证接缝处绝不错位。
     */
    private static double cutCtm(int type, int mask, double u, double v,
                                 double nx, double ny) {
        if (mask == 15) {
            // 四邻同类 = 这一格在一大片印记内部，整面满铺。
            return 1.0D;
        }
        int seed = 17 + type * 131;

        // 1) 多瓣 core：半径随极角做 3 瓣 + 5 瓣起伏，相位随世界噪声缓慢游走。
        //    用相对幅度乘在 R0 上，保证半径恒 > 0（不会出现 core 消失）。
        double dx = u - 0.5D;
        double dy = v - 0.5D;
        double rad = Math.sqrt(dx * dx + dy * dy);
        double ang = Math.atan2(dy, dx);
        double p3 = 6.2831853D * vnoise(nx * 0.45D, ny * 0.45D, seed + 733);
        double p5 = 6.2831853D * vnoise(nx * 0.45D, ny * 0.45D, seed + 911);
        double R = R0[type] * (1.0D + A3[type] * Math.sin(3.0D * ang + p3)
                + A5[type] * Math.sin(5.0D * ang + p5));

        // 孤立边的参差直接刻进 core 半径：多瓣 + 旧 depth 的细齿，两者都只由
        // 世界坐标决定，所以相邻两格在公共边上取到的轮廓逐点相同。
        double m = 9.0D;
        if ((mask & 1) == 0 && v < m) {
            m = v;
        }
        if ((mask & 2) == 0 && 1.0D - u < m) {
            m = 1.0D - u;
        }
        if ((mask & 4) == 0 && 1.0D - v < m) {
            m = 1.0D - v;
        }
        if ((mask & 8) == 0 && u < m) {
            m = u;
        }
        double d = depth(type, nx, ny);
        double shrink = (m <= 8.0D) ? smoothstep(d, d + RAMP[type], m) : 1.0D;
        R *= 0.55D + 0.45D * shrink;
        double core = 1.0D - smoothstep(R - EDGE, R + EDGE, rad);

        // 2) 桥：四条置位边各一条，到格心后收尾（不横跨整格），和 core 取并集。
        //    位序照抄 mask：bit0=v- bit1=u+ bit2=v+ bit3=u-。
        double cover = core;
        if ((mask & 1) != 0) {
            cover = Math.max(cover, bridge(nx, ny, seed + 101, v, u));
        }
        if ((mask & 2) != 0) {
            cover = Math.max(cover, bridge(nx, ny, seed + 211, 1.0D - u, v));
        }
        if ((mask & 4) != 0) {
            cover = Math.max(cover, bridge(nx, ny, seed + 307, 1.0D - v, u));
        }
        if ((mask & 8) != 0) {
            cover = Math.max(cover, bridge(nx, ny, seed + 401, u, v));
        }

        // 3) 凹角补块：两条相邻边都置位时，它们各自的带子在公共角上会各空一块，
        //    不补就是"L 形少一个角"。和 BorderIcons 的 cornerGate 同一个道理，
        //    这里直接按到两条边的距离填一个小方块，不需要额外的图集。
        if ((mask & 3) == 3) {
            cover = Math.max(cover, elbow(1.0D - u, v));
        }
        if ((mask & 6) == 6) {
            cover = Math.max(cover, elbow(1.0D - u, 1.0D - v));
        }
        if ((mask & 12) == 12) {
            cover = Math.max(cover, elbow(u, 1.0D - v));
        }
        if ((mask & 9) == 9) {
            cover = Math.max(cover, elbow(u, v));
        }
        return cover;
    }

    /**
     * 一条边桥的覆盖率。{@code d} = 到这条边的距离（0 = 在边上），
     * {@code t} = 沿边方向的横向坐标（0..1，边中点 = 0.5）。
     *
     * <p>边口 {@code d→0} 时中心锁在 0.5、宽度就是 2×HALF = 1/2 格；
     * 越往格心走，允许由世界噪声把桥心左右推最多 {@link #SWING}，幅度随 d 线性长起来。
     * 过了格心（d > 0.42）桥尾渐隐、交给 core，避免"死端"一路画到对面的空边。
     * 这样接缝处两格的桥口严格对齐，格子内部又有一条弯曲的舌头。
     */
    private static double bridge(double nx, double ny, int seed,
                                 double d, double t) {
        double slide = SWING * (2.0D * vnoise(nx * 3.2D, ny * 3.2D, seed) - 1.0D);
        double w = Math.min(1.0D, d / HALF);   // 边口 0 → 格心方向渐增
        double c = 0.5D + slide * w;
        double lat = 1.0D - smoothstep(HALF - EDGE, HALF + EDGE, Math.abs(t - c));
        double lon = 1.0D - smoothstep(0.42D, 0.60D, d);
        return lat * lon;
    }

    /** 两条置位边的公共角补块：到两条边的距离都小于 HALF 时填实。 */
    private static double elbow(double da, double db) {
        double a = 1.0D - smoothstep(HALF - EDGE, HALF + EDGE, da);
        double b = 1.0D - smoothstep(HALF - EDGE, HALF + EDGE, db);
        return a * b;
    }

    /** 0.62 及以前的咬边算法，A/B 用；见类注释。 */
    private static double cutLegacy(int type, int mask, double u, double v,
                                    double nx, double ny) {
        // 到<b>最近一条孤立边</b>的距离，不把四条边的因子相乘 ——
        // 相乘会在拐角连切两三次，L 形折线摆法直接掉到 13%，印记裂成几个碎点。
        double m = 9.0D;
        if ((mask & 1) == 0 && v < m) {
            m = v;
        }
        if ((mask & 2) == 0 && 1.0D - u < m) {
            m = 1.0D - u;
        }
        if ((mask & 4) == 0 && 1.0D - v < m) {
            m = 1.0D - v;
        }
        if ((mask & 8) == 0 && u < m) {
            m = u;
        }
        if (m > 8.0D) {
            // 四条边都有同类邻居 —— 这一格在团块内部，一点都不裁
            return 1.0D;
        }
        double d = depth(type, nx, ny);
        return smoothstep(d, d + RAMP[type], m);
    }

    /**
     * 这一点要退开多少格 —— <b>低频定面积，中高频给参差</b>。
     *
     * <pre>
     * base = lo + (DMAX-DLO) * t^GAMMA      // t = 0.5*(1+tanh((n(F1)-0.5)*K))
     * lo   = DLO * (0.60 + 0.80*n(2.2/格))  // 下限自己也在变
     * d    = base * (1 + W2*(2n(F2)-1) + W3*(2n(F3)-1))
     * </pre>
     *
     * <p><b>为什么中高频是"乘"而不是"加进 blob 再取幂"</b>（0.59 的结论）：
     * <ul>
     *   <li>加进 blob 再取幂 → blob 落在低频谷底（实测 0.30~0.46）时
     *       {@code t^GAMMA ≈ 0.003}，中高频被一起压成 0，d 变成常数 → <b>直线</b>；</li>
     *   <li>改成相乘 → 低谷区 base 小，起伏也按比例小，但**永远不是 0**
     *       （base 8px 时仍有 ±3px）。沿边极差中位数 2.6px → 10~15px。</li>
     * </ul>
     * 而且相乘天然保证 d > 0，不需要 clamp —— clamp 会造平台，平台就是直线。
     *
     * <p>三项都只由<b>世界坐标</b>决定，所以相邻两格在公共边上取到同一入参，
     * 有邻居的那条边本来就不裁，跨格连续不靠这里。
     */
    public static double depth(int type, double nx, double ny) {
        int seed = 17 + type * 131;
        // 1) 低频：这一段整体咬多深（幂次压均值 → 面积）
        double low = vnoise(nx * F1[type], ny * F1[type], seed + 131);
        double t = 0.5D * (1.0D + Math.tanh((low - 0.5D) * K[type]));
        // 2) 下限本身随噪声浮动（0.60~1.40 × DLO）—— 常数下限在触底处就是一条贴格线的直线
        double lo = DLO[type] * (0.60D + 0.80D
                * vnoise(nx * 2.2D, ny * 2.2D, seed + 521));
        double base = lo + (DMAX[type] - DLO[type]) * Math.pow(t, GAMMA[type]);
        // 3) 中高频：相对摆幅
        double w = W2[type] * (2.0D * vnoise(nx * F2[type], ny * F2[type], seed + 263) - 1.0D)
                + W3[type] * (2.0D * vnoise(nx * F3[type], ny * F3[type], seed + 397) - 1.0D);
        // 相对摆幅整体负偏半格：中心下移 → 平均内缩少 4px（覆盖率 +12 个点），
        // 摆幅<b>完全不变</b>。想让"平均更浅"就靠这一项，不要去压 W2/W3
        // （压了会把参差一起压没，那就退回 0.58 的直线）。
        double d = base * (1.0D + w - 0.28D * (W2[type] + W3[type]));
        if (d < 0.015D) {
            d = 0.015D;
        }
        // 软上限：1 格宽只有 64px，两侧各咬超半格就会把细结构切断（实测 L 形覆盖率
        // 掉到 24%、1x4 长条断成三段）。0.44 格 = 28px，中间至少留 8px。
        // 用 tanh 而不是 clamp —— clamp 让 d 在限值上停住，停住那段边界就是直线（铁律②）。
        return DCAP * Math.tanh(d / DCAP);
    }

    /**
     * 值噪声，格点步长 1，<b>无周期</b> —— 世界坐标直接进来。
     *
     * <p>无周期这一点是必须的：相邻两格在公共边上取到的是同一个入参，
     * 结果逐位相同，接缝两侧的裁形就天然对得上（J3）。
     */
    static double vnoise(double x, double y, int seed) {
        int ix = floor(x);
        int iy = floor(y);
        double fx = x - ix;
        double fy = y - iy;
        double sx = fx * fx * (3.0D - 2.0D * fx);
        double sy = fy * fy * (3.0D - 2.0D * fy);
        double a = hash(ix, iy, seed);
        double b = hash(ix + 1, iy, seed);
        double c = hash(ix, iy + 1, seed);
        double d = hash(ix + 1, iy + 1, seed);
        return (a + (b - a) * sx) * (1.0D - sy) + (c + (d - c) * sx) * sy;
    }

    /**
     * 32 位整数散列 —— 必须与 {@code _cut_sim.py} 的 {@code _h} 完全一致。
     *
     * <p>Java 的 {@code int} 溢出就是 mod 2³²，和 Python 那边每一步 {@code & 0xFFFFFFFF}
     * 等价；右移必须用 {@code >>>}（逻辑右移），用 {@code >>} 会带符号扩展、整张图变样。
     */
    private static double hash(int ix, int iy, int seed) {
        int n = ix * 374761393 + iy * 668265263 + seed * 1274126177;
        n ^= n >>> 13;
        n *= 1274126177;
        n ^= n >>> 16;
        return (n & 0x7FFFFFFF) / 2147483647.0D;
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }

    private static double smoothstep(double e0, double e1, double x) {
        if (e1 <= e0) {
            return x < e0 ? 0.0D : 1.0D;
        }
        double t = (x - e0) / (e1 - e0);
        if (t <= 0.0D) {
            return 0.0D;
        }
        if (t >= 1.0D) {
            return 1.0D;
        }
        return t * t * (3.0D - 2.0D * t);
    }

    /** 参数表是否覆盖了这个类型（类型号越界时渲染器要能安全退回原路径）。 */
    public static boolean known(int type) {
        return type > 0 && type < T;
    }
}
