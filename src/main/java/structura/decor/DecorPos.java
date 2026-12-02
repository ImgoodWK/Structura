package structura.decor;

/**
 * 装饰的"第五组状态" —— 线（边框 / 警戒线 / 标线）画在方块的哪一侧。
 *
 * <h3>为什么又是一个新 int</h3>
 * 前四组（{@link DecorData} / {@link DecorExtra} / {@link DecorMark} / {@link DecorFilm}）
 * 的 32 位<b>全部排满</b>，连 {@code DecorFilm} 都是只剩 1 位也宁可另开的状态。
 * 按项目一贯的规矩：不加新字段去"借"别人打包里的空值（那些 {@code withXxx}
 * 会整组重打包，借来的位会被静默抹掉），而是照 {@link DecorFilm} 的路子
 * 再开一个 int。旧存档读不到 {@code p} 键 → 0 → 外侧，和 0.63 的行为逐像素一致。
 *
 * <h3>三档位置</h3>
 * <pre>
 *   bit 0-1   位置  0 外侧（贴格线，现状）/ 1 居中 / 2 内侧
 *   bit 4     线发光  0 亮（默认，和 0.66 一致）/ 1 灭
 *   bit 5     呼吸灯  0 关（默认）/ 1 开
 *   bit 6-7   呼吸速度 0..3（4 档周期）
 * </pre>
 * 三档共用同一份值：边框样式（含警戒线 style 6）和标线（{@link DecorMark}）
 * 一起读它。这样调色台只有一个按钮，"这一格的线想画在哪"是一目了然的。
 *
 * <p>bit4 是 0.67 加的"线发光"开关。取 0=亮 是为了让旧存档（没有这一位、
 * 读出来恒 0）保持原来的发光行为；只有玩家主动关掉才置 1。
 * 它走的是和位置完全相同的一条数据链路（NBT / 同步包 / 复制笔），不新增字段。
 *
 * <h3>"内侧"到底画什么（0.64.1 按实机反馈修正）</h3>
 * <p>玩家给的判据是：<b>只画被包围格的一圈</b>。3×3 九格里给外围八格加线，
 * "内"档要看到的是<b>中心那一格四周的一圈</b>（四邻格各画朝中心的一条边），
 * 外轮廓和八格彼此之间的公共边一律不画。
 * <p>所以它不是"反转掩码"，也不是"mask=15 的格才画满框"—— 后者会把八格
 * 全部判为不画，正是实机里"什么都不显示"的原因。正确判据是逐边问：
 * <b>这条边对面那格是空格，且那个空格的四邻全都有线</b>（见
 * {@link DecorJoin#enclosedEmpty}）。满足才画，其余边让开。
 * <p>空心区域大于一格时不做推断：只有真正被围死的一格才算，宁可少画也不乱画。
 *
 * <p>三档都不改 CTM 的邻居判定（{@code DecorJoin.hasBorder} / {@code hasAnyLine}），
 * 只改"判定完之后画不画、画在格内什么位置" —— 这是玩家确认过的口径。
 */
public final class DecorPos {

    /** 0 外侧：贴着格线画，现状。老存档默认值。 */
    public static final int OUTER = 0;
    /** 1 居中：线画在格子中线的小框。 */
    public static final int CENTER = 1;
    /** 2 内侧：只画贴着"被围死的空格"的边。 */
    public static final int INNER = 2;
    public static final int COUNT = 3;

    /** 一整片"四邻全通"的掩码。 */
    public static final int MASK_ALL = 15;

    /** bit4：线发光关闭。0=亮（默认），1=灭。 */
    public static final int NO_GLOW = 1 << 4;
    /** bit5：发光亮度呼吸。0=关（默认），1=开。 */
    public static final int BREATHE = 1 << 5;
    /** bit6-7：呼吸速度 0..3。 */
    public static final int BREATHE_SPEED_MASK = 0x3 << 6;
    /** 呼吸速度档数。 */
    public static final int BREATHE_SPEED_COUNT = 4;
    /** 除位置档以外要保留的所有位（切档 / 复制 / 归一化都不能丢）。 */
    private static final int EXTRA_BITS = NO_GLOW | BREATHE | BREATHE_SPEED_MASK;

    private DecorPos() {
    }

    /** 保留位置（低 2 位）+ 发光 / 呼吸 / 速度位，其余丢弃。 */
    public static int of(int p) {
        int v = p & 0x3;
        return (v >= COUNT ? OUTER : v) | (p & EXTRA_BITS);
    }

    /** 线这一格要不要发光。旧存档 bit4=0 → 亮。 */
    public static boolean glow(int p) {
        return (p & NO_GLOW) == 0;
    }

    /** 切换发光开关，位置位原样保留。 */
    public static int withGlow(int p, boolean on) {
        int v = of(p) & ~NO_GLOW;
        return on ? v : (v | NO_GLOW);
    }

    /** 只取位置档（不受发光 / 呼吸位干扰）。GUI 比较按钮选中态时用。 */
    public static int pos(int p) {
        return of(p) & 0x3;
    }

    /** 这一格的线要不要做亮度呼吸。旧存档 bit5=0 → 不呼吸。 */
    public static boolean breathing(int p) {
        return (p & BREATHE) != 0;
    }

    /** 切呼吸开关，其余位（位置 / 发光 / 速度）原样保留。 */
    public static int withBreathe(int p, boolean on) {
        int v = of(p) & ~BREATHE;
        return on ? (v | BREATHE) : v;
    }

    /** 呼吸速度档 0..3。 */
    public static int breatheSpeed(int p) {
        return (p & BREATHE_SPEED_MASK) >>> 6;
    }

    /** 设呼吸速度档，其余位原样保留。 */
    public static int withBreatheSpeed(int p, int speed) {
        int v = of(p) & ~BREATHE_SPEED_MASK;
        return v | ((speed & 0x3) << 6);
    }

    /**
     * 呼吸一圈的周期（毫秒）。四档从慢到快，最慢 4s、最快 0.75s —— 再快就成了闪烁，
     * 不像呼吸。TESR 每帧按系统时间取相位，不依赖世界 tick。
     */
    public static long breathePeriod(int p) {
        switch (breatheSpeed(p)) {
            case 0: return 4000L;
            case 1: return 2500L;
            case 2: return 1500L;
            default: return 750L;
        }
    }

    public static boolean outer(int p) {
        return pos(p) == OUTER;
    }

    public static boolean center(int p) {
        return pos(p) == CENTER;
    }

    public static boolean inner(int p) {
        return pos(p) == INNER;
    }

    public static int next(int p) {
        // 切档时保留发光 / 呼吸 / 速度位
        return (pos(p) + 1) % COUNT | (p & EXTRA_BITS);
    }

    /**
     * 把 CTM 掩码变成"真正拿去取图"的掩码。
     * <ul>
     *   <li>外侧 / 居中：原样（居中换的是 UV，不是掩码）；</li>
     *   <li>内侧：用调用方逐边算好的 {@code innerMask}（置位 = 接续、不画）。</li>
     * </ul>
     * <p>{@code innerMask} 必须由渲染层按"对面是不是被围死的空格"算好传进来，
     * 这里只做选择，不碰世界 —— 保证这一格六个面共享同一份缓存结果。
     */
    public static int transform(int pos, int mask, int innerMask) {
        return inner(pos) ? (innerMask & 0xF) : (mask & 0xF);
    }

    /**
     * 带"这张掩码是否来自 CTM 邻接判定"的入口。
     *
     * <p>边框 / 警戒线永远按 CTM 掩码走。标线不一样：{@code MODE_SINGLE} 固定返回
     * mask=0、{@code MODE_MANUAL} 读玩家手点的边，它们<b>不参与连通判定</b>。
     * 如果也照"内侧"的规则处理，单格标线会被整格抹掉 —— 玩家明明画了线却消失。
     * 所以非 CTM 模式必须原样放行，只让居中档继续通过 UV 仿生效。
     */
    public static int transform(int pos, int mask, int innerMask, boolean ctm) {
        return ctm ? transform(pos, mask, innerMask) : (mask & 0xF);
    }

    /**
     * 只有居中档屏蔽凹角补角：居中把整条带子缩进格心，补角块留在格角会脱节。
     *
     * <p><b>内侧档必须保留补角</b>（0.64.2）：3×3 环里中心那一圈的四条边由四个
     * 边格画，四个转角要由四个对角格各补一小块才闭合。这些补块正是
     * {@code BorderIcons.cornerMaskOf} 的"两边接续 + 对角空"判据天然算出来的，
     * 之前和居中档一起被关掉，实机就是四个角缺一块。
     */
    public static boolean noCorner(int pos) {
        return center(pos);
    }

    public static String key(int p) {
        switch (pos(p)) {
            case CENTER: return "structura.pos.center";
            case INNER: return "structura.pos.inner";
            default: return "structura.pos.outer";
        }
    }
}
