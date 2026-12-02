package structura.decor;

/**
 * 第四组状态：水膜的<b>表现形式</b> —— 平平一层（原来的水渍）还是水波荡漾（0.43.0 的起伏）。
 *
 * <h3>为什么又开一个 int</h3>
 * 前三个 32 位都排满了：
 * <ul>
 *   <li>{@link DecorData}：样式 3 + 浓度 3 + 模式 1 + 照亮 1 + 颜色 24；</li>
 *   <li>{@link DecorExtra}：流动 2 + 红石 2 + 印记类型 3 + 印记浓度 3 + 速度 2 +
 *       警戒线透明度 2 + 线宽 2 + 第二色 16 —— 其中<b>印记类型只有 3 位</b>，
 *       0..7 被"无 + 锈 + 油 + 尘 + 苔 + 水 + 裂纹 + 涂鸦"正好占满；</li>
 *   <li>{@link DecorMark}：模式 2 + 四条边 4 + 线宽 2 + 颜色 24。</li>
 * </ul>
 * 想在印记那一栏再加一个"水渍（动态）"，就必须另找一位存。
 *
 * <h3>为什么不借别的字段里的空值</h3>
 * 这套代码里"看起来空着"的值都不安全：{@code withEdgeWidth} / {@code withWidth} /
 * {@code withHazardRgb} 这些 {@code withXxx} 都是<b>整组重打包</b>，玩家随手改一下线宽
 * 或第二色，借放在那一位上的标记就会被静默抹掉 —— 表现是"调完边框颜色，水波突然不动了"，
 * 这种 bug 没人能反查到根因。所以按前三组定下的规矩：<b>另开一个 int，旧存档读不到就是 0</b>。
 *
 * <h3>为什么不是纯粹的"第九种印记"</h3>
 * 对玩家而言它<b>就是</b>第九档：调色台的印记按钮会在"水渍"之后再走一格"水渍（动态）"，
 * 见 {@link DecorExtra#wearChoice}。但它和普通水渍<b>共用同一套 5 号贴图</b>
 * （接续掩码、象限、加法高光全都一样），区别只在渲染时多跑一遍顶点起伏。
 * 所以存储上拆成"类型 5 + 这一位"，{@code WearIcons} 那张三维图标表不用多开一层，
 * 也不用为它再烘 76 套图。
 *
 * <h3>位布局</h3>
 * <pre>
 *   bit 0     水膜动态  0 静态（老存档默认，和 0.41.0 完全一样）/ 1 动态
 *   bit 1     涂鸦荧光  1 表示这一格的涂鸦用荧光版贴图（0.72.20）
 *   bit 2-4   印记类型页 0 = 老七种（0.14.0 起）/ 1 = 0.72.23 的八种新图案
 *   bit 5-31  留空
 * </pre>
 *
 * <h3>为什么要"类型页"（0.72.23）</h3>
 * {@code DecorExtra} 的印记类型只有三位，0..7 被"无 + 锈油尘苔水裂纹涂鸦"占满。
 * 0.72.23 要再加焦痕 / 划痕 / 霉斑 / 盐霜 / 焊痕 / 冲击坑 / 冰霜 / 电弧灼痕八种，
 * 又不想动那三位（一挪就是全世界的线宽和警戒线颜色重新解码，老存档整片变色）。
 *
 * <p>所以照"荧光涂鸦"的老路，另找一位存<b>页号</b>：
 * {@code 有效类型 = (extra 里的三位) | (页号 << 3)}，取值 0..15。老存档没有这一位、
 * 读出来就是 0，有效类型等于原来的类型号 —— <b>一个字节都不用迁移</b>。
 *
 * <p>页 1 的八个类型号里，焦痕的有效类型是 8，<b>低三位是 0</b> ——
 * 和"无印记"撞号。这是页机制唯一的陷阱：任何拿 {@code DecorExtra.wear(e)} 当
 * "这一格有没有印记"用的地方都会把焦痕读成"没有"。所以 0.72.23 把这类判断
 * 全部收进了 {@link DecorExtra#effType}，别再直接比 {@code wear(e)}。
 *
 * <p><b>bit 1 为什么又是"一位顶一种印记"</b>：{@code DecorExtra} 的印记类型只有三位，
 * 0..7 早就满了。0.72.20 加的「荧光涂鸦」和 0.44.0 的「水渍（动态）」是同一种性质 ——
 * <b>形状全一样、只是表现不同</b>，所以照样拆成"类型 7 + 这一位"：
 * 存档动不了、图标表不用多开一层类型，GUI 那边只是多一个第 9 档。
 * 与动态水渍的区别是：动态水渍 0.56.0 已退役（这一位只读不生效），
 * 荧光是<b>真在用的</b>，渲染器 / 洪泛 / 复制笔都必须原样带着它走。
 */
public final class DecorFilm {

    /** 静态水渍：平平一层水膜。0 必须是它 —— 老存档没有这个键，读出来得和以前一样。 */
    public static final int STILL = 0;

    /** 动态水渍：水膜之上再叠一层随时间流动的顶点起伏（{@code TileDecorRenderer} 第二遍）。 */
    public static final int DYNAMIC = 1;

    /**
     * 涂鸦荧光位（0.72.20）。只有 {@code wear == 7} 时才有意义。
     *
     * <p>它不换类型、不换形状，只换一张贴图（{@code ctm_wear/8/*}，`_s` 的 A 写 254
     * 让光影把它当自发光）—— 玩家看到的是"同一面墙亮了"。
     */
    public static final int GLOW = 2;

    /**
     * 类型页占 bit 2-4（0.72.23）。{@link #GLOW} 占着 bit 1，页号从 bit 2 起 ——
     * 两者互不干扰：<b>页 1 的对象永远不是荧光涂鸦</b>（涂鸦是页 0 的 7 号）。
     */
    public static final int PAGE_SHIFT = 2;
    public static final int PAGE_MASK = 7;

    /** 页 0：0.14.0 起的"无 + 七种"。老存档读出来就是这个值。 */
    public static final int PAGE_OLD = 0;
    /** 页 1：0.72.23 的八种表面图案（焦痕…电弧灼痕），有效类型 8..15。 */
    public static final int PAGE_NEW = 1;

    public static int pack(boolean dynamic) {
        return dynamic ? DYNAMIC : STILL;
    }

    public static boolean dynamic(int film) {
        return (film & DYNAMIC) != 0;
    }

    /** 只读荧光位本身（不看类型）—— GUI / 存档层用它原样搬运这一位。 */
    public static boolean glow(int film) {
        return (film & GLOW) != 0;
    }

    /** 印记类型页（0 或 1）。 */
    public static int page(int film) {
        return (film >>> PAGE_SHIFT) & PAGE_MASK;
    }

    /**
     * 换页，其余位原样保留。
     *
     * <p>必须"清一位再置一位"，不能 {@code film | (page << 2)} ——
     * 那样切回页 0 时旧页号还留在里面，表现是"选了锈迹，贴图还是焦痕"。
     */
    public static int withPage(int film, int page) {
        return (film & ~(PAGE_MASK << PAGE_SHIFT)) | ((page & PAGE_MASK) << PAGE_SHIFT);
    }

    /** 页号对应的 film 位（不带别的位）—— {@code DecorExtra} 拼装时用。 */
    public static int pageBits(int page) {
        return (page & PAGE_MASK) << PAGE_SHIFT;
    }

    /**
     * 这一格是不是荧光涂鸦。类型不对时那一位没有意义，一并判掉。
     *
     * <p>0.72.23 起参数可以是<b>有效类型</b>（0..15），所以掩码用 {@code 15} 不用 {@code 7}：
     * 电弧灼痕的有效类型是 15，{@code 15 & 7 == 7} —— 用 7 会把电弧读成"荧光涂鸦"，
     * 于是它被当成涂鸦换了贴图槽。
     */
    public static boolean paintGlow(int wear, int film) {
        return (wear & 15) == DecorExtra.WEAR_GRAFFITI && (film & GLOW) != 0;
    }

    /**
     * 这一格的水渍要不要荡漾 —— <b>只有水渍有这一说</b>。
     *
     * <p>其余六种印记是"颜料"，本来就不透明，也没有水面可起伏。把判据收在这里，
     * 免得渲染器、GUI、复制笔各写一遍 {@code wear == WEAR_WATER && ...}。
     */
    public static boolean waves(int wear, int film) {
        return (wear & 15) == DecorExtra.WEAR_WATER && dynamic(film);
    }

    private DecorFilm() {
    }
}
