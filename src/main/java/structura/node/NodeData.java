package structura.node;

/**
 * 节点桩的共用常量与几何：朝向基向量、线锚点、碰撞盒、配置位。
 *
 * <p>模型在一个「立柱朝 +w」的局部坐标里定义（u/v 为横向，w 为沿柱方向），
 * 六个朝向各给一组右手基（U×V=W），这样盒子六个面的绕序不用分情况改。
 */
public final class NodeData {

    /** 一组最多 64 个 —— 和合成产出的一叠对齐。 */
    public static final int MAX_NODES = 64;

    /** 相邻有效节点的最大跨接距离（格）。 */
    public static final double MAX_LINK = 24.0D;

    /** 头灯颜色。 */
    public static final int LAMP_OK = 0x35E0C8;
    public static final int LAMP_BAD = 0xE24B4A;

    /** 错误码。 */
    public static final byte ERR_NONE = 0;
    public static final byte ERR_FAR = 1;
    public static final byte ERR_HEIGHT = 2;
    public static final byte ERR_SEQ = 3;
    public static final byte ERR_FULL = 4;

    /**
     * cfg 位段（0.72.14 起 20 位，见设计稿 8.3）。
     * <pre>
     *   0-1   高度模式   2-4 线型    5-6 走线    7-8 线位置    9-10 线宽
     *   11    闭环       12-13 发光  14-15 呼吸速度            16 显示序号
     *   17    警戒不亮   18 隐藏模型 19 节点灯灭
     * </pre>
     * <p>17~19 三个新位都是<b>反向位</b>（置位 = 关掉），cfg=0 仍然等于 0.71 的观感：
     * 警戒线照常发光、模型可见、灯亮着。
     */
    public static final int HEIGHT_MASK = 0x3;
    public static final int HEIGHT_FIXED = 0;
    public static final int HEIGHT_ADAPT = 1;

    public static final int STYLE_SHIFT = 2;
    public static final int STYLE_MASK = 0x7;
    /** 0 警戒斜纹 / 1 双色分段 / 2 虚线段 / 3 双轨 / 4 光带 / 5 箭头流向 / 6 无线。 */
    public static final int STYLE_HAZARD = 0;
    public static final int STYLE_SEG = 1;
    public static final int STYLE_DASH = 2;
    public static final int STYLE_RAIL = 3;
    public static final int STYLE_GLOW = 4;
    public static final int STYLE_ARROW = 5;
    public static final int STYLE_NONE = 6;
    public static final int STYLE_COUNT = 7;

    public static final int ROUTE_SHIFT = 5;
    public static final int ROUTE_MASK = 0x3;
    public static final int ROUTE_STRAIGHT = 0;
    public static final int ROUTE_ELBOW = 1;
    public static final int ROUTE_SAG = 2;
    public static final int ROUTE_COUNT = 3;

    public static final int POS_SHIFT = 7;
    public static final int POS_MASK = 0x3;
    /** 0 居中 —— 让 cfg=0 的默认组看起来和 0.71 一致（线穿过头心）。 */
    public static final int POS_MID = 0;
    public static final int POS_UP = 1;
    public static final int POS_DOWN = 2;
    public static final int POS_COUNT = 3;
    /** 面板显示顺序：上 / 中 / 下。 */
    public static final int[] POS_ORDER = {POS_UP, POS_MID, POS_DOWN};

    public static final int WIDTH_SHIFT = 9;
    public static final int WIDTH_MASK = 0x3;
    /** 0 标准（2px）—— 同上，cfg=0 即 0.71 的观感。 */
    public static final int WIDTH_STD = 0;
    public static final int WIDTH_SLIM = 1;
    public static final int WIDTH_THICK = 2;
    /** 半宽（格），下标是 cfg 里的档位：标准 2px / 细 1px / 粗 3.5px。 */
    public static final float[] WIDTH_HALF = {0.0625F, 0.03125F, 0.109375F};
    /** 面板显示顺序：细 / 中 / 粗。 */
    public static final int[] WIDTH_ORDER = {WIDTH_SLIM, WIDTH_STD, WIDTH_THICK};

    public static final int LOOP_BIT = 1 << 11;
    /**
     * 亮度档（两位）。<b>0.72.17 起只是顶点色乘数</b>：0=标准 1.0 / 1=亮 1.15 /
     * 2=更亮 1.32 / 3=最亮 1.55，不随时间变化、不产生任何额外几何。
     * 常量名沿用旧档位名（GLOW_*）是为了不让 NBT 里的旧值变语义。
     */
    public static final int GLOW_SHIFT = 12;
    public static final int GLOW_MASK = 0x3;
    public static final int GLOW_OFF = 0;
    public static final int GLOW_ON = 1;
    public static final int GLOW_BREATH = 2;
    public static final int GLOW_PULSE = 3;
    public static final int GLOW_COUNT = 4;
    /**
     * 呼吸/脉冲节奏（两位）。0.72.17 起<b>没有任何作用</b>（图案不再呼吸），
     * 字段保留只为旧存档/旧包里的值不被清掉。
     */
    public static final int SPEED_SHIFT = 14;
    public static final int SPEED_MASK = 0x3;
    /** 呼吸周期（毫秒），沿用 0.70 线发光呼吸的四档。 */
    public static final int[] SPEED_MS = {4000, 2500, 1500, 750};
    public static final int NUM_BIT = 1 << 16;

    /**
     * 17 位：警戒斜纹不发光。
     *
     * <p>警戒线是"警示条"不是"霓虹"：黄黑斜纹本身就够醒目，再叠一层向外的光晕
     * 在夜间会把条纹糊成一条亮带，反而看不清纹路。置位后只画平面色带
     * （主层增益也回 1.0），四档发光与速度档对它全部失效。
     */
    public static final int HAZ_FLAT_BIT = 1 << 17;
    /**
     * 18 位：隐藏节点模型。
     *
     * <p>只跳柱体本体、顶面印记与灯晕；<b>连线、序号牌、高亮环照旧</b> ——
     * 这就是"只留一张线网"的用法，走线密度大时柱体会挡住线。
     */
    public static final int HIDE_BODY_BIT = 1 << 18;
    /**
     * 19 位：节点灯不亮（反向位，cfg=0 时是亮着的）。
     *
     * <p>灯环改按普通灰件着色（吃环境光）、不画灯晕。灯环的颜色不再表示
     * 正常/非法，所以这个开关适合"只要一根结构柱"的场合。
     */
    public static final int LAMP_OFF_BIT = 1 << 19;

    /** 合法 cfg 的掩码：0..19 共 20 位。 */
    public static final int CFG_MASK = 0xFFFFF;

    // ------------------------------------------------------------------ cfg2
    //
    // cfg 的 0~19 已经满了（20 位），而这一轮要加的「上下双线 / 文字牌 / 高度微调」
    // 都属于"组属性"，再加就得挤掉现有位。所以单开第二组位段 cfg2，
    // 和 cfg 一样走 Rec → Packet → TileNode → TESR，**不进 cfg**。

    /** 上下双线：同一段连线在基准高度 ±gap 各画一条，中间空着（像线槽的上下沿）。 */
    public static final int C2_DUAL_BIT = 1 << 0;
    /** 显示文字牌。 */
    public static final int C2_TEXT_BIT = 1 << 1;
    /** 文字牌底板（半透明深色，亮墙前也读得清）。 */
    public static final int C2_TEXT_BACK_BIT = 1 << 2;

    /** 0 左右滚动（跑马灯）/ 1 上下轮播（按分隔符分段，逐段上下切换）。 */
    public static final int C2_MODE_SHIFT = 3;
    public static final int C2_MODE_MASK = 0x1;
    public static final int MODE_SCROLL = 0;
    public static final int MODE_FLIP = 1;

    public static final int C2_SCALE_SHIFT = 4;
    public static final int C2_SCALE_MASK = 0x7;
    /** 文字缩放 8 档。 */
    public static final float[] TEXT_SCALE = {0.60F, 0.80F, 1.00F, 1.20F, 1.50F, 1.80F, 2.20F, 2.60F};

    public static final int C2_TSPEED_SHIFT = 7;
    public static final int C2_TSPEED_MASK = 0x3;
    /** 滚动速度（格/秒）4 档 —— 慢到快。 */
    public static final float[] TEXT_SPEED = {0.18F, 0.32F, 0.55F, 0.90F};

    public static final int C2_SEP_SHIFT = 9;
    public static final int C2_SEP_MASK = 0x3;
    /** 分隔符 4 档；最后一个是"不分段"（整串当一段）。 */
    public static final char[] TEXT_SEP = {'|', ';', '/', '\u0000'};
    public static final String[] TEXT_SEP_NAME = {"|", ";", "/", "无"};

    /** 高度微调：5 位，偏 16 → −16..+15 步，每步 1/32 格（±0.5 格）。 */
    public static final int C2_FINE_SHIFT = 11;
    public static final int C2_FINE_MASK = 0x1F;
    public static final int FINE_BIAS = 16;
    public static final double FINE_STEP = 0.03125D;

    public static final int C2_GAP_SHIFT = 16;
    public static final int C2_GAP_MASK = 0x3;
    /**
     * 双线间距 4 档（格）。锚点本身在 0.78 格高处、柱顶只有 0.94，
     * 所以间距不能大：再往上 0.24 格就飘到柱子外面去了。
     */
    public static final float[] DUAL_GAP = {0.10F, 0.14F, 0.18F, 0.24F};

    /** cfg2 的合法位范围：0..17 共 18 位。 */
    public static final int CFG2_MASK = 0x3FFFF;

    /** 文字内容上限（字符数）。再长牌子也放不下，逐帧发的包也会变胖。 */
    public static final int TEXT_MAX = 32;

    /** 节点本体基色（白件），灰件与斜段由它派生；0xFFFFFF = 出厂观感。 */
    public static final int COLOR_NODE = 0xFFFFFF;
    /** 光边（光晕）颜色；0 表示"跟随 A 色自动派生"，老存档就是这个值。 */
    public static final int COLOR_GLOW_AUTO = 0;
    public static final int COLOR_TEXT = 0xFFFFFF;

    public static boolean dual(int cfg2) {
        return (cfg2 & C2_DUAL_BIT) != 0;
    }

    public static int withDual(int cfg2, boolean on) {
        return on ? (cfg2 | C2_DUAL_BIT) : (cfg2 & ~C2_DUAL_BIT);
    }

    public static boolean textOn(int cfg2) {
        return (cfg2 & C2_TEXT_BIT) != 0;
    }

    public static int withTextOn(int cfg2, boolean on) {
        return on ? (cfg2 | C2_TEXT_BIT) : (cfg2 & ~C2_TEXT_BIT);
    }

    public static boolean textBack(int cfg2) {
        return (cfg2 & C2_TEXT_BACK_BIT) != 0;
    }

    public static int withTextBack(int cfg2, boolean on) {
        return on ? (cfg2 | C2_TEXT_BACK_BIT) : (cfg2 & ~C2_TEXT_BACK_BIT);
    }

    public static int textMode(int cfg2) {
        return (cfg2 >>> C2_MODE_SHIFT) & C2_MODE_MASK;
    }

    public static int withTextMode(int cfg2, int mode) {
        return (cfg2 & ~(C2_MODE_MASK << C2_MODE_SHIFT))
                | ((mode & C2_MODE_MASK) << C2_MODE_SHIFT);
    }

    public static int scaleIndex(int cfg2) {
        return (cfg2 >>> C2_SCALE_SHIFT) & C2_SCALE_MASK;
    }

    public static int withScaleIndex(int cfg2, int i) {
        return (cfg2 & ~(C2_SCALE_MASK << C2_SCALE_SHIFT))
                | ((i & C2_SCALE_MASK) << C2_SCALE_SHIFT);
    }

    /** 文字缩放系数（0.6 ~ 2.6）。 */
    public static float textScale(int cfg2) {
        int i = scaleIndex(cfg2);
        return TEXT_SCALE[i < 0 || i >= TEXT_SCALE.length ? 2 : i];
    }

    public static int textSpeedIndex(int cfg2) {
        return (cfg2 >>> C2_TSPEED_SHIFT) & C2_TSPEED_MASK;
    }

    public static int withTextSpeedIndex(int cfg2, int i) {
        return (cfg2 & ~(C2_TSPEED_MASK << C2_TSPEED_SHIFT))
                | ((i & C2_TSPEED_MASK) << C2_TSPEED_SHIFT);
    }

    /** 滚动速度（格/秒）。 */
    public static float textSpeed(int cfg2) {
        int i = textSpeedIndex(cfg2);
        return TEXT_SPEED[i < 0 || i >= TEXT_SPEED.length ? 1 : i];
    }

    public static int sepIndex(int cfg2) {
        return (cfg2 >>> C2_SEP_SHIFT) & C2_SEP_MASK;
    }

    public static int withSepIndex(int cfg2, int i) {
        return (cfg2 & ~(C2_SEP_MASK << C2_SEP_SHIFT)) | ((i & C2_SEP_MASK) << C2_SEP_SHIFT);
    }

    /** 分隔符；0 表示"不分段"。 */
    public static char sepChar(int cfg2) {
        int i = sepIndex(cfg2);
        return TEXT_SEP[i < 0 || i >= TEXT_SEP.length ? 0 : i];
    }

    public static int gapIndex(int cfg2) {
        return (cfg2 >>> C2_GAP_SHIFT) & C2_GAP_MASK;
    }

    public static int withGapIndex(int cfg2, int i) {
        return (cfg2 & ~(C2_GAP_MASK << C2_GAP_SHIFT)) | ((i & C2_GAP_MASK) << C2_GAP_SHIFT);
    }

    public static float dualGap(int cfg2) {
        int i = gapIndex(cfg2);
        return DUAL_GAP[i < 0 || i >= DUAL_GAP.length ? 1 : i];
    }

    /** 高度微调（格），−0.5 ~ +0.47。 */
    public static double fineOffset(int cfg2) {
        int v = ((cfg2 >>> C2_FINE_SHIFT) & C2_FINE_MASK) - FINE_BIAS;
        return v * FINE_STEP;
    }

    public static int fineSteps(int cfg2) {
        return ((cfg2 >>> C2_FINE_SHIFT) & C2_FINE_MASK) - FINE_BIAS;
    }

    public static int withFineSteps(int cfg2, int v) {
        int c = Math.max(-FINE_BIAS, Math.min(15, v)) + FINE_BIAS;
        return (cfg2 & ~(C2_FINE_MASK << C2_FINE_SHIFT)) | (c << C2_FINE_SHIFT);
    }

    /** 线高 = 位置档（上/中/下）+ 微调。 */
    public static double posOffset(int cfg, int cfg2) {
        return posOffset(cfg) + fineOffset(cfg2);
    }

    /**
     * 连线两层颜色的透明度（0..255），<b>不进 cfg</b> —— cfg 17 位已经用满。
     *
     * <p>面板给 5 档：0 / 25% / 50% / 75% / 不透明。半透明只在 TESR 里做：
     * ISBRH 那一路开 GL 混合无效（见 MEMORY 铁律），而连线本来就走 TESR。
     */
    public static final int ALPHA_OPAQUE = 255;
    public static final int[] ALPHA_STEPS = {0, 64, 128, 191, 255};
    public static final String[] ALPHA_NAMES = {"0", "25", "50", "75", "100"};

    public static final int COLOR_A = 0xF2C21A;
    public static final int COLOR_B = 0x1A1A1A;

    /**
     * 六个朝向的右手基：U×V=W。
     * 0=下（吊装）1=上（地面）2=北 3=南 4=西 5=东。
     */
    public static final double[][] U = {
            {1, 0, 0}, {0, 0, 1}, {0, 1, 0}, {1, 0, 0}, {0, 0, 1}, {0, 1, 0}
    };
    public static final double[][] V = {
            {0, 0, 1}, {1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, 1, 0}, {0, 0, 1}
    };
    public static final double[][] W = {
            {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}
    };

    /**
     * 每个朝向的局部原点偏移。W 为负向的三个朝向，底座贴在格子的「远面」，
     * 所以原点要从格角挪 +1，否则锚点会跑到格子外（离线测试踩过）。
     */
    public static final double[][] ORG = {
            {0, 1, 0}, {0, 0, 0}, {0, 0, 1}, {0, 0, 0}, {1, 0, 0}, {0, 0, 0}
    };

    /** 锚点沿柱方向的距离：落在头部中心。 */
    public static final double ANCHOR_W = 0.78D;

    private NodeData() {
    }

    public static int heightMode(int cfg) {
        return cfg & HEIGHT_MASK;
    }

    public static boolean adaptive(int cfg) {
        return heightMode(cfg) == HEIGHT_ADAPT;
    }

    public static int style(int cfg) {
        return (cfg >>> STYLE_SHIFT) & STYLE_MASK;
    }

    public static int withHeight(int cfg, int mode) {
        return (cfg & ~HEIGHT_MASK) | (mode & HEIGHT_MASK);
    }

    public static int withStyle(int cfg, int style) {
        return (cfg & ~(STYLE_MASK << STYLE_SHIFT)) | ((style & STYLE_MASK) << STYLE_SHIFT);
    }

    public static int route(int cfg) {
        return (cfg >>> ROUTE_SHIFT) & ROUTE_MASK;
    }

    public static int withRoute(int cfg, int route) {
        return (cfg & ~(ROUTE_MASK << ROUTE_SHIFT)) | ((route & ROUTE_MASK) << ROUTE_SHIFT);
    }

    public static int pos(int cfg) {
        return (cfg >>> POS_SHIFT) & POS_MASK;
    }

    public static int withPos(int cfg, int pos) {
        return (cfg & ~(POS_MASK << POS_SHIFT)) | ((pos & POS_MASK) << POS_SHIFT);
    }

    public static int width(int cfg) {
        return (cfg >>> WIDTH_SHIFT) & WIDTH_MASK;
    }

    public static int withWidth(int cfg, int w) {
        return (cfg & ~(WIDTH_MASK << WIDTH_SHIFT)) | ((w & WIDTH_MASK) << WIDTH_SHIFT);
    }

    public static boolean loop(int cfg) {
        return (cfg & LOOP_BIT) != 0;
    }

    public static int withLoop(int cfg, boolean on) {
        return on ? (cfg | LOOP_BIT) : (cfg & ~LOOP_BIT);
    }

    public static int glow(int cfg) {
        return (cfg >>> GLOW_SHIFT) & GLOW_MASK;
    }

    public static int withGlow(int cfg, int g) {
        return (cfg & ~(GLOW_MASK << GLOW_SHIFT)) | ((g & GLOW_MASK) << GLOW_SHIFT);
    }

    public static int speed(int cfg) {
        return (cfg >>> SPEED_SHIFT) & SPEED_MASK;
    }

    public static int withSpeed(int cfg, int s) {
        return (cfg & ~(SPEED_MASK << SPEED_SHIFT)) | ((s & SPEED_MASK) << SPEED_SHIFT);
    }

    public static boolean num(int cfg) {
        return (cfg & NUM_BIT) != 0;
    }

    public static int withNum(int cfg, boolean on) {
        return on ? (cfg | NUM_BIT) : (cfg & ~NUM_BIT);
    }

    /**
     * 17 位：<b>线不恒亮</b>（0.72.17 起语义变了）。
     *
     * <p>原来叫「警戒不亮」，用来单独掐掉警戒斜纹外面那层光晕。光晕整层删掉以后，
     * 这一位改指<b>连线和文字牌还要不要自发光</b>：置位 = 回到"跟世界亮度走"
     * （夜里会暗、洞里更暗）；不置位（默认）= 关光照 + lightmap 顶满 + 关雾，
     * 任何时候都一样亮。
     * <p>位和默认值都没变，所以旧存档里"原来就设了警戒不亮"的线，升级后正好落在
     * 玩家当初想要的那一边（不亮），不用迁移。
     */
    public static boolean hazFlat(int cfg) {
        return (cfg & HAZ_FLAT_BIT) != 0;
    }

    public static int withHazFlat(int cfg, boolean on) {
        return on ? (cfg | HAZ_FLAT_BIT) : (cfg & ~HAZ_FLAT_BIT);
    }

    /** 18 位：隐藏节点模型。 */
    public static boolean hideBody(int cfg) {
        return (cfg & HIDE_BODY_BIT) != 0;
    }

    public static int withHideBody(int cfg, boolean on) {
        return on ? (cfg | HIDE_BODY_BIT) : (cfg & ~HIDE_BODY_BIT);
    }

    /** 19 位：节点灯灭（反向位，cfg=0 时灯是亮的）。 */
    public static boolean lampOff(int cfg) {
        return (cfg & LAMP_OFF_BIT) != 0;
    }

    public static int withLampOff(int cfg, boolean on) {
        return on ? (cfg | LAMP_OFF_BIT) : (cfg & ~LAMP_OFF_BIT);
    }

    /** 线半宽（格），越界取标准档。 */
    public static float lineHalf(int cfg) {
        int w = width(cfg);
        return WIDTH_HALF[w < 0 || w >= WIDTH_HALF.length ? WIDTH_STD : w];
    }

    /**
     * 线沿世界竖直方向的偏移（格）：上沿 +2px / 居中 0 / 下沿 −2px。
     * 判"同高"用的仍是未偏移的锚点，偏移只影响画，不影响合法性。
     */
    public static double posOffset(int cfg) {
        int p = pos(cfg);
        return p == POS_UP ? 0.125D : (p == POS_DOWN ? -0.125D : 0.0D);
    }

    public static int widthIndex(int i) {
        return WIDTH_ORDER[i < 0 || i > 2 ? 1 : i];
    }

    public static int breathePeriod(int cfg) {
        int s = speed(cfg);
        return SPEED_MS[s < 0 || s >= SPEED_MS.length ? 0 : s];
    }

    /** 有效链是否还要跨接这一段。 */
    public static boolean links(int cfg) {
        return style(cfg) != STYLE_NONE;
    }

    /** 线锚点的世界坐标（浮点）。锚点 = 格心 + 沿柱方向 0.78 格。 */
    public static double[] anchor(int orient, int x, int y, int z) {
        if (orient < 0 || orient > 5) {
            orient = 1;
        }
        return new double[]{
                x + ORG[orient][0] + U[orient][0] * 0.5D + V[orient][0] * 0.5D + W[orient][0] * ANCHOR_W,
                y + ORG[orient][1] + U[orient][1] * 0.5D + V[orient][1] * 0.5D + W[orient][1] * ANCHOR_W,
                z + ORG[orient][2] + U[orient][2] * 0.5D + V[orient][2] * 0.5D + W[orient][2] * ANCHOR_W
        };
    }

    /** 锚点按 1/16 格定点化，便于精确比较高度（固定模式容差就是一格 1/16）。 */
    public static int[] anchor16(int orient, int x, int y, int z) {
        double[] a = anchor(orient, x, y, z);
        return new int[]{(int) Math.round(a[0] * 16.0D), (int) Math.round(a[1] * 16.0D),
                (int) Math.round(a[2] * 16.0D)};
    }

    /**
     * 整块模型的外包盒（未旋转时的 u/v/w 范围），用于碰撞。
     * 0.72.5 新模型：底板 8/16、灯环 6/16、柱身 4/16，总高 15/16 —— 最宽处是底板，取 8/16。
     */
    public static final double BOX_U0 = 0.25D;
    public static final double BOX_U1 = 0.75D;
    public static final double BOX_V0 = 0.25D;
    public static final double BOX_V1 = 0.75D;
    public static final double BOX_W1 = 0.9375D;

    /**
     * 按朝向算世界 AABB：取 8 个角再求 min/max。
     * 返回值直接喂给 {@code Block.setBlockBounds}。
     */
    public static double[] aabb(int orient, int x, int y, int z) {
        if (orient < 0 || orient > 5) {
            orient = 1;
        }
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, minZ = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE, maxY = -Double.MAX_VALUE, maxZ = -Double.MAX_VALUE;
        for (int i = 0; i < 8; i++) {
            double u = (i & 1) == 0 ? BOX_U0 : BOX_U1;
            double v = (i & 2) == 0 ? BOX_V0 : BOX_V1;
            double w = (i & 4) == 0 ? 0.0D : BOX_W1;
            double px = x + ORG[orient][0] + U[orient][0] * u + V[orient][0] * v + W[orient][0] * w;
            double py = y + ORG[orient][1] + U[orient][1] * u + V[orient][1] * v + W[orient][1] * w;
            double pz = z + ORG[orient][2] + U[orient][2] * u + V[orient][2] * v + W[orient][2] * w;
            minX = Math.min(minX, px);
            minY = Math.min(minY, py);
            minZ = Math.min(minZ, pz);
            maxX = Math.max(maxX, px);
            maxY = Math.max(maxY, py);
            maxZ = Math.max(maxZ, pz);
        }
        return new double[]{minX - x, minY - y, minZ - z, maxX - x, maxY - y, maxZ - z};
    }
}
