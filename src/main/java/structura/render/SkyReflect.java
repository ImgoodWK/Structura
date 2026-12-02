package structura.render;

/**
 * 水面反射的<b>环境色函数</b> —— 纯数学，一个 GL 调用都没有。
 *
 * <h3>为什么不是 cubemap（0.52.0 的教训）</h3>
 * 第一版走的是固定管线的老路子：{@code glGenTextures + glTexImage2D} 造一张立方体贴图，
 * 再用 {@code glTexGeni(GL_REFLECTION_MAP)} 让 GL 自己算反射向量。理论很漂亮，
 * <b>实机进世界第一帧就 EXCEPTION_ACCESS_VIOLATION</b>：
 * <pre>
 *   EXCEPTION_ACCESS_VIOLATION at pc=0x0000000000000000
 *   RCX=0x0C60 (GL_TEXTURE_GEN_S)  RDX=0x2500 (GENERATE_MODE)  R8=0x8512 (REFLECTION_MAP)
 *   j  org.lwjgl.opengl.GL11.nglTexGeni(IIIJ)V+0
 *   j  org.lwjgl.opengl.GL11.glTexGeni(III)V+20
 * </pre>
 * 寄存器里那三个值就是 {@code glTexGeni} 的入参。Angelica / Iris 用 <b>core profile</b>
 * 上下文，而 {@code glTexGen*} 是 OpenGL 3.2 就删掉的固定管线功能 —— lwjgl2 里
 * {@code nglTexGeni} 的函数指针是 <b>0</b>，一跳就崩，连异常都没有。
 *
 * <p>同一原因也否掉了 {@code glTexEnvi / GL_COMBINE}（纹理环境同样是 core profile
 * 删掉的东西）。所以这一层<b>只剩一条路</b>：反射向量自己算，环境颜色自己给，
 * 结果是<b>顶点色</b> —— 顶点色和纹理相乘是 Iris 的 gbuffer 着色器本来就在做的事，
 * 与固定管线无关，因此不会失效。
 *
 * <h3>环境长什么样</h3>
 * 天顶冷亮、地平线一道暖白亮带、地面暗绿，再叠低频噪声（云）与几条绕 Y 轴的
 * 竖直暗带（读起来像远处几根柱子）。{@code env} 按<b>方向</b>取色，所以反射
 * 永远连续、没有接缝，也不需要六个面对齐。
 *
 * <p>分辨率由顶点密度决定（动态水渍每格 {@code 6×6} 顶点），插值出来天然是糊的 ——
 * 正好是要的"稍微有点模糊的反射"，而不是一面清晰的镜子。
 */
public final class SkyReflect {

    /**
     * 太阳方向 —— 归一化后的 {@code (0.5, 0.866, -0.5)}，和
     * {@code TileDecorRenderer} 算水面明暗用的 {@code L_X/L_Y/L_Z} 是同一个方向。
     *
     * <p>两处必须一致：亮斑的位置要和起伏层"迎光面更亮"的那一侧对得上，
     * 否则会出现"高光在左边、明暗却说左边是背光"这种一眼假的矛盾。
     */
    private static final double SUN_X = 0.4472D;
    private static final double SUN_Y = 0.7746D;
    private static final double SUN_Z = -0.4472D;

    private SkyReflect() {
    }

    /**
     * 反射方向 → 环境色（sRGB 0..1）。
     *
     * @param x        反射向量（单位长度）
     * @param y        反射向量 y 分量，+1 朝上、-1 朝下
     * @param z        反射向量
     * @param day      世界亮度，1=正午 0=深夜，只做整体压暗
     * @param out      输出 [r, g, b]，0..1
     */
    public static void env(double x, double y, double z, float day, float[] out) {
        env(x, y, z, day, 0.0D, out);
    }

    /**
     * 带时间的环境色 —— 0.53.0 起反射要"动"。
     *
     * <h3>为什么原来的噪声不够</h3>
     * 0.52 的云噪声是<b>方向空间里的静态值</b>：同一块水面，只要视角不动、
     * 反光就一动不动。水面的说服力有一半来自"倒影在动"（真实水面是这样，油渍不是，
     * 所以这里反而不能照抄油渍）。加上 {@code sec} 之后，云和暗带会顺着风向缓慢漂移，
     * 幅度也抬了一档 —— 反射里终于有"东西在流"。
     *
     * @param sec 世界时间（tick，可以是小数）
     */
    public static void env(double x, double y, double z, float day, double sec, float[] out) {
        double f = 0.30D + 0.70D * day;

        // 竖直渐变：y = +1 天顶，y = 0 地平线，y = -1 地面
        double r;
        double g;
        double b;
        if (y >= 0.0D) {
            double t = Math.pow(y, 0.65D);
            // 天顶 (166,199,236) ↔ 地平线 (228,234,242)
            r = 166 + (228 - 166) * (1 - t);
            g = 199 + (234 - 199) * (1 - t);
            b = 236 + (242 - 236) * (1 - t);
        } else {
            double t = Math.pow(-y, 0.55D);
            // 地平线 (226,232,240) ↔ 地面 (44,58,44)
            r = 226 + (44 - 226) * t;
            g = 232 + (58 - 232) * t;
            b = 240 + (44 - 240) * t;
        }

        // 地平线亮带：|y| 越小越亮。远处水面掠射时反射的正是这一圈，
        // 缺了它"远处的镜子感"就是一片与天顶同色的平板。
        double band = Math.exp(-(y * y) / 0.010D);
        r += 26 * band;
        g += 24 * band;
        b += 18 * band;

        // ---- 太阳的镜面反射 ----
        // 这是"镜面感"真正的来源。只有一圈弥散的环境色时，水面永远是
        // "整片偏蓝偏亮"，用户的原话是"反射效果还没油渍的污染强"——
        // 因为油渍在光影下有一块刺眼的白斑，而水面没有。
        // 真实水面最抓眼的也正是太阳那个高光：方向极窄、亮度直接顶到白。
        //
        // 方向取 (0.5, 0.866, -0.5)（和 TileDecorRenderer 的光源同一个方向，
        // 归一化后 0.447/0.774/-0.447），这样亮斑和世界里的明暗关系一致。
        double sd = x * SUN_X + y * SUN_Y + z * SUN_Z;
        if (sd > 0.0D) {
            // 两段：窄芯（太阳本体，几乎纯白）+ 宽晕（天光散射，让亮斑有过渡）。
            // 芯的指数不能太高 —— 顶点间距是 1/6 格，太窄会整片"漏掉"峰值，
            // 表现为亮斑一闪一闪；90 次方在 6×6 顶点密度下稳定又够锐。
            double core = Math.pow(sd, 90.0D);
            double halo = Math.pow(sd, 6.0D) * 0.22D;
            r += (core * 1.00D + halo * 0.55D) * 235.0D;
            g += (core * 0.99D + halo * 0.58D) * 232.0D;
            b += (core * 0.96D + halo * 0.62D) * 226.0D;
        }

        // 低频噪声（云 / 远景起伏）。频率 2.2 是照"一格 6 个顶点"的量级选的：
        // 再高就低于顶点密度、插值直接抹平；再低就没有斑驳感。
        // 幅度从 9 提到 16：反射"有没有映着东西"全看这一点明暗，
        // 太小就是一片平光，看着像给水面拧亮了亮度条而不是镜面。
        // 风的偏移：0.006 tick 的比例，一秒漂 0.12 个噪声单位（约 3°）——
        // 肉眼能看出云在走，又不至于让人盯着水面看"闪"。
        double wx = sec * 0.006D;
        double n = noise3(x * 2.2D + wx, y * 2.2D, z * 2.2D - wx * 0.5D);
        // 第二层高频：给"云边"一点毛边。权重压到 0.35，6×6 顶点插值之后
        // 正好是"糊但看得出层次"的那一档；再高就变成噪点。
        n += 0.35D * noise3(x * 5.4D - wx * 1.6D, y * 5.4D + wx, z * 5.4D);
        double amp = 22.0D + 22.0D * band;
        r += n * amp;
        g += n * amp;
        b += n * amp * 0.85D;

        // 竖直暗带：绕 Y 轴一圈几条不同频率的正弦叠出"远处的柱子/建筑剪影"。
        // 只作用在地平线上下 —— 天顶和脚底下不该有竖条。
        if (y > -0.55D && y < 0.75D) {
            double ang = Math.atan2(z, x);
            double s = Math.sin(ang * 3.0D + 0.7D) * 0.5D
                    + Math.sin(ang * 7.0D - 1.3D) * 0.3D
                    + Math.sin(ang * 13.0D + 2.1D) * 0.2D;
            double k = Math.max(0.0D, s);
            double fade = 1.0D - Math.min(1.0D, Math.abs(y - 0.1D) / 0.65D);
            double dark = k * fade * 70.0D;
            r -= dark;
            g -= dark * 0.92D;
            b -= dark * 0.85D;
        }

        // 最后再抬一点整体亮度：这一层是"加在"水渍之上的环境色，
        // 而水渍本身的蓝灰偏暗，不抬的话混完只是"变浅"，读不出"在反光"。
        double gain = 1.18D;
        out[0] = (float) (clamp(r * gain) * f / 255.0D);
        out[1] = (float) (clamp(g * gain) * f / 255.0D);
        out[2] = (float) (clamp(b * gain) * f / 255.0D);
    }

    private static double clamp(double v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }

    /** 3D 值噪声：三线性插值的哈希。只要连续，不需要别的性质。 */
    private static double noise3(double x, double y, double z) {
        int xi = (int) Math.floor(x);
        int yi = (int) Math.floor(y);
        int zi = (int) Math.floor(z);
        double xf = x - xi;
        double yf = y - yi;
        double zf = z - zi;
        double u = xf * xf * (3 - 2 * xf);
        double v = yf * yf * (3 - 2 * yf);
        double w = zf * zf * (3 - 2 * zf);
        double c000 = hash(xi, yi, zi);
        double c100 = hash(xi + 1, yi, zi);
        double c010 = hash(xi, yi + 1, zi);
        double c110 = hash(xi + 1, yi + 1, zi);
        double c001 = hash(xi, yi, zi + 1);
        double c101 = hash(xi + 1, yi, zi + 1);
        double c011 = hash(xi, yi + 1, zi + 1);
        double c111 = hash(xi + 1, yi + 1, zi + 1);
        double x00 = c000 + (c100 - c000) * u;
        double x10 = c010 + (c110 - c010) * u;
        double x01 = c001 + (c101 - c001) * u;
        double x11 = c011 + (c111 - c011) * u;
        double y0 = x00 + (x10 - x00) * v;
        double y1 = x01 + (x11 - x01) * v;
        return (y0 + (y1 - y0) * w) * 2.0D - 1.0D;
    }

    private static double hash(int x, int y, int z) {
        int h = x * 374761393 + y * 668265263 + z * 2147483647;
        h = (h ^ (h >>> 13)) * 1274126177;
        h = h ^ (h >>> 16);
        return (h & 0xFFFF) / 65535.0D;
    }
}
