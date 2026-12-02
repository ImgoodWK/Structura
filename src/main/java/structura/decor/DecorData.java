package structura.decor;

/**
 * 调色台的状态打包 —— 一个 int 装下颜色、浓度、模式和边框样式，正好用满 32 位。
 *
 * <p><b>为什么不用 metadata</b>：方块 metadata 只有 4 bit，光"变种"就能占满，
 * 装不下任意 RGB。而 1.7.10 的 {@code Block.getIcon(int side, int meta)} <b>不带坐标</b>，
 * 所以"逐方块的图标选择"根本做不到 —— 必须走 {@link TileDecor} 存数据 + 自定义渲染器
 * 在 {@code renderWorldBlock} 里按坐标取。这是整件事的起点。
 *
 * <p>位布局（样式和浓度各 3 bit 就够，省下来的正好给"照亮"）：
 * <pre>
 *   bit  0-2   边框样式  0 无 / 1 直线 / 2 虚线 / 3 双线 / 4 内嵌 / 5 角标 / 6 警戒线
 *   bit  3-5   染色浓度  0..5（6 档）
 *   bit  6     染色模式  0 发光染色（只染边框）/ 1 整块染色
 *   bit  7     照亮环境  0 关 / 1 开
 *   bit  8-31  颜色      0xRRGGBB
 * </pre>
 */
public final class DecorData {

    public static final int STYLE_NONE = 0;
    /**
     * 警戒线：45° 双色斜纹，像警示胶带。
     * <p>它和 1~5 的区别在于<b>不吃材质</b> —— 1~5 的边框层是从材质自身亮度派生的
     * 76 套（{@code edge/<材质>/<样式>}），而警戒线是印上去的胶带，
     * 全局共用一套图，两个颜色都由调色台给。实现上见 {@code BlockB#edgeIconFor}。
     */
    public static final int STYLE_HAZARD = 6;
    /** 样式总数：无 + 五种边框 + 警戒线。下标即 style 值。 */
    public static final int STYLE_COUNT = 7;
    /** style 占 3 bit，用值 7 表示"循环回无"。 */
    public static final int STYLE_MASK = 7;

    public static final int STRENGTH_MAX = 5;

    /** 浓度 0 档（已设过颜色）的亮度/不透明度地板，见 {@link #edgeDim} / {@link #edgeAlpha}。 */
    private static final float EDGE_DIM_MIN = 0.45F;
    private static final float EDGE_ALPHA_MIN = 0.18F;

    /** 发光染色：主体保持原色，只有边框被染色并自发光。 */
    public static final int MODE_GLOW = 0;
    /** 整块染色：主体和边框一起染。 */
    public static final int MODE_BLOCK = 1;

    /** 打开调色台时的默认色：冷白，和既有的霓虹/等离子同色温。 */
    public static final int DEFAULT_RGB = 0x9BE3FF;

    private DecorData() {
    }

    // ------------------------------------------------------------ 位打包
    public static int pack(int rgb, int style, int strength, int mode, boolean lit) {
        return ((rgb & 0xFFFFFF) << 8)
                | ((lit ? 1 : 0) << 7)
                | ((mode & 0x1) << 6)
                | ((strength & 0x7) << 3)
                | (style & STYLE_MASK);
    }

    public static int rgb(int d) {
        return (d >>> 8) & 0xFFFFFF;
    }

    public static int style(int d) {
        return d & STYLE_MASK;
    }

    public static int strength(int d) {
        return (d >>> 3) & 0x7;
    }

    public static int mode(int d) {
        return (d >>> 6) & 0x1;
    }

    public static boolean lit(int d) {
        return ((d >>> 7) & 0x1) != 0;
    }

    /** 什么都没有：不染色也不画边框，渲染走原路径。 */
    public static boolean isPlain(int d) {
        return style(d) == STYLE_NONE && strength(d) == 0;
    }

    /** 只改某个字段时，其余字段保持原样。 */
    public static int withStyle(int d, int style) {
        return pack(rgb(d), style, strength(d), mode(d), lit(d));
    }

    public static int withStrength(int d, int strength) {
        return pack(rgb(d), style(d), strength, mode(d), lit(d));
    }

    public static int withMode(int d, int mode) {
        return pack(rgb(d), style(d), strength(d), mode, lit(d));
    }

    public static int withRgb(int d, int rgb) {
        return pack(rgb, style(d), strength(d), mode(d), lit(d));
    }

    public static int withLit(int d, boolean lit) {
        return pack(rgb(d), style(d), strength(d), mode(d), lit);
    }

    // ------------------------------------------------------------ 取值
    /**
     * 主体层该乘的颜色。
     * <p>发光模式下主体<b>完全不动</b>（乘白 = 原色）—— 这是"只染边框"的定义；
     * 只有整块模式才会把主体一起拉向所选颜色。
     */
    public static void bodyTint(int d, float[] out) {
        // 有边框样式时主体一律不上色 —— 样式只染边框。
        //
        // 0.20.0 只在调色台的 setStyle 里把 MODE_BLOCK 掰回 MODE_GLOW，
        // 从标线笔/配置粘贴/老存档进来的仍然可能是 MODE_BLOCK：整面被染成
        // 深蓝 0x284CB8，再叠一圈黄黑带子，远看还是一片「黑紫块」。
        // 判据放在这里，是因为所有渲染路径（建材/框架/大板/AC）都要过 bodyTint。
        if (mode(d) == MODE_GLOW || style(d) != STYLE_NONE) {
            out[0] = out[1] = out[2] = 1.0F;
            return;
        }
        toColor(rgb(d), strength(d), out);
    }

    /**
     * 边框层该乘的颜色：<b>恒等于所选颜色</b>，浓度不参与混色。
     *
     * <p>0.19.0 及之前这里是"白 → 色"渐变（{@code 1 + (c-1)*k}），等价于
     * <b>浓度越低越接近白色</b>。结果就是"调淡 = 换了个颜色"：把浓度从 5 拖到 1，
     * 青色会一路褪成白线，而不是变成一条更淡的青色。
     *
     * <p>现在浓度只表达"覆盖强度"，见 {@link #edgeDim(int)}。颜色是恒定的。
     *
     * <p>两种例外保持旧曲线：
     * <ul>
     *   <li><b>整块染色</b>（{@link #MODE_BLOCK}）：主体也一起染，浓度在这里的语义
     *       真的是"上色多少"（0 = 保持原材质），边框必须跟主体同步，否则面和边会脱节；</li>
     *   <li><b>rgb == 0</b>：没设过颜色的老存档。当时画出来是白线，不能突然变黑线。</li>
     * </ul>
     */
    public static void edgeTint(int d, float[] out) {
        if (mode(d) == MODE_BLOCK) {
            toColor(rgb(d), strength(d), out);
            return;
        }
        int c = rgb(d);
        if (c == 0) {
            out[0] = out[1] = out[2] = 1.0F;
            return;
        }
        out[0] = ((c >> 16) & 0xFF) / 255.0F;
        out[1] = ((c >> 8) & 0xFF) / 255.0F;
        out[2] = (c & 0xFF) / 255.0F;
    }

    /**
     * 浓度 → 覆盖强度（0.22 ~ 1.0），乘在边框顶点色上。
     *
     * <p><b>为什么是"变暗"而不是"变透明"</b>：1.7.10 的方块渲染没有混合。
     * {@code RenderBlocks} 一路走 {@code Tessellator.setColorOpaque_F}，而它内部算的是
     * {@code setColorOpaque((int)(r*255), ...)} —— alpha 被写死成 255，顶点 alpha
     * 根本传不到光栅化（javap 确认，见 {@code _rbx/rb.txt}）。不透明 pass 里也没有
     * {@code GL_BLEND}，所以顶点级半透在这条路径上不存在。
     *
     * <p>剩下的只有两条路：
     * <ol>
     *   <li><b>预生成挖孔贴图</b>：{@code ctm_edge} 家族已经一千多张（38 个目录 × 6 样式
     *       × 16 掩码），每加一档浓度就要多一整套，4096 的图集直接放不下；</li>
     *   <li><b>压亮度</b>：线仍然是那个颜色、那个粗细，只是暗下去 ——
     *       低浓度时会融进方块自身的明度里，看上去就是"化掉了"。</li>
     * </ol>
     * 这里选 2，并且把地板压到 0.22：浓度 1 只剩两成多的亮度，已经不是"淡色线"
     * 而是"快看不见的线"。
     *
     * <p>0 档返回 1.0（满亮）而不是最暗 —— 0 档在老存档里的含义是"没上过色"，
     * 那时是白线满亮；把它压暗等于改老存档的观感。代价是 0 → 1 会有一次跳变，
     * 但那一步本来就是从"没上色"跨到"上色"。
     */
    public static float edgeDim(int d) {
        if (mode(d) == MODE_BLOCK) {
            // 整块染色：浓度已经在 toColor 里表达过了，再乘一次会双份变暗
            return 1.0F;
        }
        int s = strength(d);
        if (s <= 0) {
            // 0 档分两种：没设过颜色的老存档（rgb=0）保持白线满亮 —— 存档里
            // 那批方块是"没上色"的观感，突然变淡等于改了别人的旧建筑；
            // 设过颜色的走最淡那一档，否则拖到 0 仍是白线，和"越淡越透"直觉相反。
            return rgb(d) == 0 ? 1.0F : EDGE_DIM_MIN;
        }
        float k = Math.min(1.0F, s / (float) STRENGTH_MAX);
        // 只压一半：这一档是"半透失效时的兜底"，不是主要手段（见 edgeAlpha）
        return EDGE_DIM_MIN + (1.0F - EDGE_DIM_MIN) * k;
    }

    /**
     * 浓度 → 不透明度（0.30 ~ 1.0），交给 {@code GL_BLEND} 的常量 alpha。
     *
     * <p>为什么不走顶点 alpha：{@code Tessellator.setColorOpaque_F} 把它写死成 255，
     * 而 {@code RenderBlocks} 六个面全程只用这一个入口（javap 确认）。所以 alpha 只能
     * 从 GL 状态走 —— {@code glBlendColor + GL_CONSTANT_ALPHA}，不用碰顶点数据。
     *
     * <p><b>它会在某些渲染路径下静默失效</b>：如果方块被网格化缓存（Angelica/Sodium 的
     * chunk mesh），绘制时的 GL 状态由那套管线控制，这一层的 blend 不参与。
     * 所以 {@link #edgeDim(int)} 必须保留 —— 失效时退化成"变暗"，有生效时是
     * "同色但更透"，两档叠起来任何路径下都不会回到"越淡越白"。
     *
     * <p>地板取 0.30 而不是 0：真给 0 就等于"浓度 1 时线没了"，玩家会以为工具坏了。
     */
    public static float edgeAlpha(int d) {
        if (mode(d) == MODE_BLOCK) {
            return 1.0F;
        }
        int s = strength(d);
        if (s <= 0) {
            return rgb(d) == 0 ? 1.0F : EDGE_ALPHA_MIN;
        }
        float k = Math.min(1.0F, s / (float) STRENGTH_MAX);
        return EDGE_ALPHA_MIN + (1.0F - EDGE_ALPHA_MIN) * k;
    }

    /**
     * 警戒线的第二个颜色。
     *
     * <p>和 {@link #edgeTint} 一样恒定 —— 两个颜色必须同时"在"或同时"淡"，
     * 否则拖动浓度时斜纹会出现"一色还亮着、另一色先褪了"的错位。
     * {@code strength} 参数保留只为不改调用方；强度由 {@link #edgeDim(int)} 统一给。
     */
    public static void tintOf(int rgb, int strength, float[] out) {
        tintRgb(rgb, out);
    }

    /**
     * 把 {@code 0xRRGGBB} 直接摊成顶点色。
     *
     * <p>警戒线双色必须走这条：那两个颜色是"胶带自身的颜色"，是设计出来的
     * 一对高对比色，不该再跟着整块的浓度做任何渐变。{@code rgb == 0} 按白
     * （老存档没设过色的语义，和 {@link #edgeTint} 一致）。
     */
    public static void tintRgb(int rgb, float[] out) {
        if (rgb == 0) {
            out[0] = out[1] = out[2] = 1.0F;
            return;
        }
        out[0] = ((rgb >> 16) & 0xFF) / 255.0F;
        out[1] = ((rgb >> 8) & 0xFF) / 255.0F;
        out[2] = (rgb & 0xFF) / 255.0F;
    }

    private static void toColor(int rgb, int strength, float[] out) {
        float k = strength <= 0 ? 0.0F : Math.min(1.0F, strength / (float) STRENGTH_MAX);
        out[0] = 1.0F + (((rgb >> 16) & 0xFF) / 255.0F - 1.0F) * k;
        out[1] = 1.0F + (((rgb >> 8) & 0xFF) / 255.0F - 1.0F) * k;
        out[2] = 1.0F + ((rgb & 0xFF) / 255.0F - 1.0F) * k;
    }

    /** 给 {@code colorMultiplier} 用：半透明方块靠它做整块染色（它们不走第二遍边框）。 */
    public static int bodyRgb(int d) {
        float[] c = new float[3];
        bodyTint(d, c);
        return (clamp(c[0]) << 16) | (clamp(c[1]) << 8) | clamp(c[2]);
    }

    private static int clamp(float v) {
        int i = Math.round(v * 255.0F);
        return i < 0 ? 0 : (i > 255 ? 255 : i);
    }

    // ------------------------------------------------------------ 名字
    public static String styleKey(int style) {
        switch (style) {
            case 1: return "structura.style.line";
            case 2: return "structura.style.dash";
            case 3: return "structura.style.double";
            case 4: return "structura.style.inset";
            case 5: return "structura.style.corner";
            case STYLE_HAZARD: return "structura.style.hazard";
            default: return "structura.style.none";
        }
    }

    public static String modeKey(int mode) {
        return mode == MODE_BLOCK ? "structura.mode.block" : "structura.mode.glow";
    }
}
