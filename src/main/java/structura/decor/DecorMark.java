package structura.decor;

/**
 * 标线（线框）—— 贴在方块表面边缘的一圈细线，<b>第三种</b>逐方块状态。
 *
 * <h3>为什么不塞进前两个 int</h3>
 * {@link DecorData} 是"颜色 + 浓度 + 模式 + 样式 + 照亮"，正好 32 位；
 * {@link DecorExtra} 是"流动 + 红石 + 印记 + 线宽 + 警戒线"，也已经被 0.16.0 填满
 * （只剩 {@code wearStrength} 的 6/7 两个语义上只能做"超浓"的值）。
 * 标线需要"模式 2 位 + 四条边各 1 位 + 线宽 2 位 + 颜色 24 位"，装不进去，
 * 所以按当初定下的规矩另开一个 int —— 旧存档读不到 {@code structura_m} 这个键，
 * 读出来是 0，含义正好是"没有标线"，行为与之前完全一致。
 *
 * <h3>位布局</h3>
 * <pre>
 *   bit  0-1   模式      0 关 / 1 CTM / 2 单方块 / 3 手动
 *   bit  2-5   手动边    位为 1 = 这条边画（只有手动模式读）
 *   bit  6-7   线宽      0 细(2px) / 1 标准(3px) / 2 粗(5px)
 *   bit  8-31  颜色      0xRRGGBB（24 位，正好填满剩下的位）
 * </pre>
 *
 * <h3>为什么"手动边"存的是"画哪几条"而不是"不画哪几条"</h3>
 * 因为这是给人设的：工具在手动模式下点一条边，玩家的心智模型是"这条亮了"。
 * 而<b>贴图掩码</b>的语义是反的（位为 1 = 接续、不画），所以渲染前取一次反。
 * 两处都写成一样的位序，只差一个 {@code ~}，比记两套含义好。
 *
 * <h3>颜色为什么是 24 位而警戒线只有 16 位</h3>
 * {@code DecorExtra} 那边 32 位已经排满，只挤出 16 位；这边 2+4+2=8 位用掉，
 * 刚好剩 24 位，没有理由再降精度。0 表示纯黑 —— 不在 mode=0 时读，所以无害。
 */
public final class DecorMark {

    /** 不画标线。老存档的默认值。 */
    public static final int MODE_OFF = 0;
    /**
     * CTM：整片连通的标线只在外轮廓上有线，内部那几条边自动消失。
     * <p>这就是"角标"那种效果的来源 —— 四格拼在一起，中间那个十字没有了，
     * 只剩外面一圈拐角。
     */
    public static final int MODE_CTM = 1;

    /** 单方块：每一格自己画满一圈，不管邻居有没有标线。 */
    public static final int MODE_SINGLE = 2;

    /**
     * 手动：四条边由玩家逐条开关。
     * <p>参考图里那些 L 形、T 形、十字形就是它的产物 —— 那不是三种图案，
     * 而是"两条相邻边 / 三条边 / 四条边"的组合。
     */
    public static final int MODE_MANUAL = 3;

    public static final int MODE_COUNT = 4;

    /**
     * 线宽档：标准 / 细 / 粗。
     * <p><b>0 必须是标准</b> —— 和 {@code edgeWidth} / {@code hazardAlpha} 的约定一致：
     * 老存档读不到这个字段时是 0，不能因为加了新功能就让全世界的线突然变细。
     */
    public static final int WIDTH_STD = 0;
    public static final int WIDTH_THIN = 1;
    public static final int WIDTH_THICK = 2;
    public static final int WIDTH_COUNT = 3;

    /** 手动模式下"四条边全画"的掩码 —— 工具用它做"一键满框"。 */
    public static final int EDGES_ALL = 0xF;

    /** 四条边的名字（索引即 bit 位）：v- / u+ / v+ / u-。 */
    public static final String[] EDGE_KEYS = {
            "structura.mark.edge.n", "structura.mark.edge.e",
            "structura.mark.edge.s", "structura.mark.edge.w",
    };

    private DecorMark() {
    }

    // ------------------------------------------------------------ 打包
    public static int pack(int mode, int edges, int width, int rgb) {
        return ((rgb & 0xFFFFFF) << 8)
                | ((width & 0x3) << 6)
                | ((edges & 0xF) << 2)
                | (mode & 0x3);
    }

    public static int mode(int m) {
        return m & 0x3;
    }

    /** 手动模式要画的边（位为 1 = 画）。 */
    public static int edges(int m) {
        return (m >>> 2) & 0xF;
    }

    public static int width(int m) {
        return (m >>> 6) & 0x3;
    }

    public static int rgb(int m) {
        return (m >>> 8) & 0xFFFFFF;
    }

    public static boolean off(int m) {
        return mode(m) == MODE_OFF;
    }

    // ------------------------------------------------------------ 只改一项
    public static int withMode(int m, int mode) {
        return pack(mode, edges(m), width(m), rgb(m));
    }

    public static int withEdges(int m, int edges) {
        return pack(mode(m), edges, width(m), rgb(m));
    }

    public static int withWidth(int m, int width) {
        return pack(mode(m), edges(m), width, rgb(m));
    }

    public static int withRgb(int m, int rgb) {
        return pack(mode(m), edges(m), width(m), rgb);
    }

    /** 翻转某一条边（手动模式用）。 */
    public static int toggleEdge(int m, int bit) {
        return withEdges(m, edges(m) ^ (1 << (bit & 3)));
    }

    /**
     * 渲染用的贴图掩码：<b>位为 1 = 这一侧接续、不画</b>（与 {@code ctm_edge} 同一套）。
     * <p>只有手动模式走这里 —— 另外两种模式在 {@code MarkIcons} 里按邻居算。
     */
    public static int maskOfEdges(int m) {
        return (~edges(m)) & 0xF;
    }

    /** 颜色 → 乘到白图上的顶点色。和调色台那条浓度曲线是两回事：标线没有浓度。 */
    public static void tint(int m, float[] out) {
        int c = rgb(m);
        out[0] = ((c >> 16) & 0xFF) / 255.0F;
        out[1] = ((c >> 8) & 0xFF) / 255.0F;
        out[2] = (c & 0xFF) / 255.0F;
    }

    // ------------------------------------------------------------ 名字
    public static String modeKey(int mode) {
        switch (mode) {
            case MODE_CTM: return "structura.mark.ctm";
            case MODE_SINGLE: return "structura.mark.single";
            case MODE_MANUAL: return "structura.mark.manual";
            default: return "structura.mark.off";
        }
    }

    public static String widthKey(int w) {
        switch (w) {
            case WIDTH_THIN: return "structura.mark.w.thin";
            case WIDTH_THICK: return "structura.mark.w.thick";
            default: return "structura.mark.w.std";
        }
    }

    /** 贴图目录后缀：细/粗各一个，标准沿用 {@code mark/}。 */
    public static String widthDir(int w) {
        switch (w) {
            case WIDTH_THIN: return "_thin";
            case WIDTH_THICK: return "_thick";
            default: return "";
        }
    }
}
