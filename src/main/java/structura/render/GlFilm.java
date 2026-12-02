package structura.render;

import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import cpw.mods.fml.common.FMLLog;

/**
 * 「常量 alpha 的混合膜」—— 让叠层（边框灯条）能真的变<strong>透</strong>，而不只是变暗。
 *
 * <h3>为什么非要反射</h3>
 * 这个工程的构建 classpath 里<b>没有 lwjgl</b>（见 {@code buildi.sh} 的 javac 段：
 * 只挂了 {@code mc-mcp.jar} + AC，没有 {@code lwjgl.jar}）。所以
 * {@code import org.lwjgl.opengl.GL11} 直接编译不过 —— 这也是 0.14.0 设计印记时
 * 得出「只能用 alpha test」的直接原因。
 *
 * <p>但运行时 lwjgl 一定在（Minecraft 自己带的）。于是这里在类加载时用
 * {@link MethodHandles} 取一次静态方法句柄，之后就是普通的 {@code invokeExact}，
 * 不再是反射调用（没有装箱、没有 Object[] 分配）。
 *
 * <h3>为什么用 GL_CONSTANT_ALPHA 而不是顶点 alpha</h3>
 * {@code RenderBlocks} 画六个面全程只走 {@code Tessellator.setColorOpaque_F}，
 * 而它内部算的是 {@code setColorOpaque((int)(r*255), ...)} —— 第四个分量被写死成
 * 255（javap 确认，见 {@code _rbx/rb.txt}）。也就是说整条原版路径上，
 * <b>顶点 alpha 永远是 1</b>，改顶点色这条路根本走不通。
 * {@code glBlendColor + GL_CONSTANT_ALPHA} 不碰顶点数据，只改光栅化时乘的那个系数。
 *
 * <p><b>它可能静默失效</b>：如果方块被网格化缓存（Angelica / Sodium 的 chunk mesh），
 * 绘制时的 GL 状态由那套管线接管，这一层 blend 不参与。所以调用方必须
 * 同时保留「压亮度」的退化路径，见 {@code DecorData.edgeDim}。
 *
 * <h3>用法</h3>
 * <pre>
 *   boolean token = GlFilm.begin(alpha);
 *   try { ...画... } finally { GlFilm.end(token); }
 * </pre>
 * {@link #begin(float)} 返回 <b>false</b> 表示这一层没开成（alpha≈1、或方法句柄没取到），
 * 此时 {@link #end(boolean)} 什么都不做。
 */
public final class GlFilm {

    // 这些常量抄的是 GL 规范里的固定值，不是随便写的：
    // 之所以不写 GL11.GL_BLEND，是因为编译期根本没有那个类。
    private static final int GL_BLEND = 0x0BE2;
    private static final int GL_SRC_ALPHA = 0x0302;
    private static final int GL_ONE_MINUS_SRC_ALPHA = 0x0303;
    private static final int GL_CONSTANT_ALPHA = 0x8003;
    private static final int GL_ONE_MINUS_CONSTANT_ALPHA = 0x8004;
    /** {@code GL_ONE} —— 加法混合的目标因子。GL11 里没有同名的类可引用，只能写数值。 */
    private static final int GL_ONE = 1;
    private static final int GL_ALPHA_TEST = 0x0BC0;
    private static final int GL_POLYGON_OFFSET_FILL = 0x8037;
    private static final int GL_LIGHTING = 0x0B50;

    /**
     * {@link #beginAdd()} 期间被临时关掉的 alpha test 原状态。
     *
     * <p>加法高光的 alpha 只有 4~34（"加多少亮度"），而 {@code GL_ALPHA_TEST}
     * 是 {@code GL_GREATER 0.1} —— 25.5 以下的像素**根本不会被画**。
     * 不关的话这一层 80% 的像素直接消失，只剩最亮那几处。
     * 加法混合下 alpha=0 就是"加 0"，天然安全，所以这一遍可以整片关掉。
     */
    private static boolean savedAlphaTest;

    /** {@link #beginNoLight()} 期间被临时关掉的 {@code GL_LIGHTING} 原状态。 */
    private static boolean savedLighting;

    /**
     * 当前环境还有没有固定管线光照 —— <b>三态</b>：-1 未探测 / 0 没有 / 1 有。
     *
     * <h3>为什么要探测</h3>
     * runClient17 走的是 lwjgl3 + <b>core profile</b>，那个上下文里
     * {@code GL_LIGHTING} 是<b>被删掉的枚举</b>：{@code glEnable/glDisable(GL_LIGHTING)}
     * 每次都让驱动记一条 {@code GL_INVALID_ENUM(1280)}。0.72 节点桩第一版就是这样，
     * 一屏四个节点每帧几十条错误 —— 日志刷到 11802 行，帧率跟着掉，
     * 而且"关光照"这件事本身也没做成。
     *
     * <p>判断方式取"有没有 lwjgl3 的运行时"而不是查 GL 版本号：
     * lwjgl3 的 {@code org.lwjgl.system.MemoryUtil} 只在 lwjgl3 里存在，
     * 而 dev 实例用的 lwjgl2 一定没有它。宁可把"compat profile 的 lwjgl3"
     * 也判成没有光照 —— 代价只是这一层被固定管线乘暗一点，仍然画得出来；
     * 反过来判错就是每帧几十条 GL 错误。
     */
    private static int fixedLight;

    private static boolean hasFixedLight() {
        if (fixedLight >= 0) {
            return fixedLight == 1;
        }
        try {
            Class.forName("org.lwjgl.system.MemoryUtil");
            fixedLight = 0;
        } catch (Throwable t) {
            fixedLight = 1;
        }
        return fixedLight == 1;
    }

    private static MethodHandle hEnable;
    private static MethodHandle hDisable;
    private static MethodHandle hIsEnabled;
    private static MethodHandle hBlendFunc;
    private static MethodHandle hBlendColor;
    private static MethodHandle hDepthMask;
    private static MethodHandle hReadPixels;

    static {
        // ---------------------------------------------------------------- 第一段：混合
        // **这一段的任何失败都会让整个类的功能降级**，所以只放"半透明膜"必需的六个入口。
        // 0.41.0 踩过的坑：把"查 ContextCapabilities.glPolygonOffset"也塞进这个 try，
        // 而那个字段是**包私有**的 —— MethodHandles.lookup() 拿不到，
        // findGetter 抛 IllegalAccessException，于是 hEnable/hBlendFunc/hDepthMask
        // 全被清成 null，混合彻底关闭：水又变成实心板，还和底材同深度打架。
        // 一个"可选的锦上添花"把整条主链路带下水，代价太大。
        try {
            MethodHandles.Lookup lookup = MethodHandles.lookup();
            MethodType takeInt = MethodType.methodType(void.class, int.class);
            MethodType twoInts = MethodType.methodType(void.class, int.class, int.class);
            MethodType takeBool = MethodType.methodType(void.class, boolean.class);
            MethodType fourFloats = MethodType.methodType(void.class, float.class, float.class,
                    float.class, float.class);

            Class<?> gl11 = Class.forName("org.lwjgl.opengl.GL11");
            Class<?> gl14 = Class.forName("org.lwjgl.opengl.GL14");

            hEnable = lookup.findStatic(gl11, "glEnable", takeInt);
            hDisable = lookup.findStatic(gl11, "glDisable", takeInt);
            hIsEnabled = lookup.findStatic(gl11, "glIsEnabled",
                    MethodType.methodType(boolean.class, int.class));
            hBlendFunc = lookup.findStatic(gl11, "glBlendFunc", twoInts);
            hDepthMask = lookup.findStatic(gl11, "glDepthMask", takeBool);
            hBlendColor = lookup.findStatic(gl14, "glBlendColor", fourFloats);
        } catch (Throwable t) {
            // 取不到就整体降级。宁可"只有压亮度"，也不能让渲染线程带上异常。
            // 但必须留一行日志 —— 否则"浓度拖下去只是变暗、没有变透"这个现象
            // 在实机上完全无从下手：代码看起来是对的，只有这里能说明原因。
            FMLLog.warning("[Structura] 取不到 lwjgl 的 blend 句柄，边框浓度只会变暗不会变透："
                    + t);
            hEnable = null;
            hDisable = null;
            hIsEnabled = null;
            hBlendFunc = null;
            hBlendColor = null;
            hDepthMask = null;
        }

        // ---------------------------------------------------------------- 第二段：验收
        // 只给自动化验收读一个像素用。它失败**不能**影响上面那段（各自独立 try）。
        try {
            Class<?> gl11 = Class.forName("org.lwjgl.opengl.GL11");
            hReadPixels = MethodHandles.lookup().findStatic(gl11, "glReadPixels",
                    MethodType.methodType(void.class, int.class, int.class, int.class,
                            int.class, int.class, int.class, java.nio.ByteBuffer.class));
        } catch (Throwable t) {
            hReadPixels = null;
        }
    }

    private GlFilm() {
    }

    /**
     * 读当前帧缓冲一个像素的 RGB —— <b>只给自动化验收用</b>。
     *
     * <p>为什么不用截图判断：在本整合包（Iris + Angelica）里，从
     * {@code RenderTickEvent} 读后缓冲拿到的是一张纯黑帧（世界被画进 FBO，
     * 只剩最后盖上去的 GUI），连原版 {@code ScreenShotHelper} 也一样 ——
     * 于是"水画没画出来"根本没法用截图判断。而在 TESR 内部、画水前/画水后
     * 各读一次同一个像素，就能直接算出这一层到底混了多少：
     * <pre>
     *   前 = 底材色      后 = 水膜色
     *   后 == 前            → 一个像素都没画（深度没过 / 没调度）
     *   后 == 水色（实心）   → 画了但没混合
     *   后 在两者之间        → 真混合
     * </pre>
     *
     * <p>读的是<b>当前绑定的帧缓冲</b>（Iris 可能绑着自己的 FBO），对这个判断没影响 ——
     * 只要前后两次读的是同一个目标就行。
     *
     * @return 0xRRGGBB；取不到时 -1
     */
    public static int readRgb(int x, int y) {
        if (hReadPixels == null) {
            return -1;
        }
        try {
            java.nio.ByteBuffer buf = java.nio.ByteBuffer.allocateDirect(4);
            hReadPixels.invokeExact(x, y, 1, 1, 0x1907 /* GL_RGB */,
                    0x1401 /* GL_UNSIGNED_BYTE */, buf);
            buf.rewind();
            int r = buf.get() & 0xFF;
            int g = buf.get() & 0xFF;
            int b = buf.get() & 0xFF;
            return (r << 16) | (g << 8) | b;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 方法句柄是否齐备。缺任何一个都会整体降级成 no-op。 */
    public static boolean ready() {
        return hEnable != null && hBlendColor != null && hBlendFunc != null
                && hDepthMask != null && hIsEnabled != null;
    }

    // ------------------------------------------------------------------ 清 Tessellator 的亮度标志

    private static java.lang.reflect.Field fHasBrightness;
    private static java.lang.reflect.Field fHasNormals;

    static {
        try {
            Class<?> tess = Class.forName("net.minecraft.client.renderer.Tessellator");
            java.lang.reflect.Field f = tess.getDeclaredField("hasBrightness");
            f.setAccessible(true);
            fHasBrightness = f;
            // hasNormals 同样是"粘"的：一旦为 true，draw() 会启用 NORMAL_ARRAY，
            // 而自己发顶点的那一遍根本没写 normalBuffer（全是 0）。
            // 现代 GL 下法线 (0,0,0) 会让 compat shader 算出黑或 NaN。
            java.lang.reflect.Field n = tess.getDeclaredField("hasNormals");
            n.setAccessible(true);
            fHasNormals = n;
        } catch (Throwable t) {
            fHasBrightness = null;
            fHasNormals = null;
        }
    }

    /**
     * 把 {@code Tessellator.hasBrightness} 清成 false —— <b>TESR 里画"原版发顶点"的图层必须先调它</b>。
     *
     * <h3>为什么</h3>
     * {@code RenderBlocks.renderFaceXxx} 在 {@code enableAO == false} 时<b>不设颜色也不设亮度</b>
     * （那两个 {@code setColorOpaque_F}/{@code setBrightness} 只存在于 AO 分支里，反编译确认）。
     * 于是顶点沿用批次里最后一次设置的亮度值 —— 而 {@code hasBrightness} 是<b>粘的</b>：
     * 一旦前一批（别的 TESR、或者水面的高光遍）设过，批量顶点就会多带一套"光照贴图"纹理坐标。
     * 区块网格里那张贴图是绑着的，所以 ISBRH 一切正常；<b>TESR 里它没绑</b>，
     * 于是每个顶点去方块图集上随便采一个像素，整层被乘成一个固定深色。
     *
     * <p>0.54.1 的水面"洋红变成暗紫、白遮罩变成深灰"、0.55.0 第一次实机水面发黑，
     * 都是同一个原因。判据：<b>画出来是中性灰/黑、而且换什么顶点色都只变一点</b>。
     *
     * <p>调用时机必须在 {@code startDrawingQuads()} 之后、<b>第一个顶点之前</b>：
     * 批到一半改这个标志会让缓冲区里两种顶点格式混在一起，那是花屏。
     */
    public static void clearBrightness(net.minecraft.client.renderer.Tessellator t) {
        if (fHasBrightness == null || t == null) {
            return;
        }
        try {
            fHasBrightness.setBoolean(t, false);
            if (fHasNormals != null) {
                fHasNormals.setBoolean(t, false);
            }
        } catch (Throwable ignored) {
            // 拿不到就算了：表现是这一层偏暗，不会崩
        }
    }

    /**
     * 开一层 {@code alpha} 的膜。
     *
     * @return 是否真的打开了。false 表示调用方不必再调 {@link #end(boolean)} 做恢复，
     *         但<b>调了也没事</b>（end 会自己判断）。
     */
    public static boolean begin(float alpha) {
        if (alpha >= 0.999F || !ready()) {
            return false;
        }
        try {
            hBlendColor.invokeExact(1.0F, 1.0F, 1.0F, alpha);
            Glsm.enableBlend();
            Glsm.blendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA);
            // 半透层不该写深度：它和主体共面，写了会把后面同位置的几何挡掉，
            // 而这一层本来就应该"让下面透出来"
            Glsm.depthMask(false);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 开一层「按贴图 alpha 混合」的膜 —— 水渍专用。
     *
     * <h3>和 {@link #begin(float)} 的区别</h3>
     * {@code begin} 用的是 {@code GL_CONSTANT_ALPHA} 作源因子，整遍**一个** alpha，
     * 贴图自带的 alpha 通道被完全忽略（边框灯条要的就是这个：整条一样透）。
     * 水不能这样 —— 水渍的不透明度是**逐像素**的：中心薄而透，边缘结垢发白更实。
     * 所以这里换成 {@code GL_SRC_ALPHA / GL_ONE_MINUS_SRC_ALPHA}，
     * 让贴图 alpha 直接参与混合。
     *
     * <p>于是水渍分成两个互不干扰的通道：
     * <ul>
     *   <li><b>形状</b>由 alpha test 决定（{@code alpha == 0} 的像素被 discard，
     *       轮廓边缘仍然是硬的，这正是水痕该有的锐利边）；</li>
     *   <li><b>透明度</b>由剩下的 alpha 值走混合算出来 ——
     *       底材颜色真的透上来，深浅建材自动适配，<b>不需要再挖孔</b>。</li>
     * </ul>
     *
     * <p>{@code scale} 再乘一道：{@code 1.0} 表示完全信任贴图 alpha，
     * 调小到 0.6 就是整体再淡一点（给"水太实"留一个不用重出贴图的旋钮）。
     *
     * @return 同 {@link #begin(float)}：false 表示没开成，end 调了也没事
     */
    public static boolean beginTex(float scale) {
        if (scale <= 0.02F || !ready()) {
            return false;
        }
        try {
            Glsm.enableBlend();
            Glsm.blendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            if (scale < 0.999F) {
                // 整体淡出：SRC_ALPHA 的源乘数是贴图 alpha，
                // 再用 blendColor 的 alpha 当"缩放"是拿不到的
                // （GL 的常量色只对 CONSTANT_* 因子生效），
                // 所以这里退化成常量 alpha —— 贴图 alpha 不再生效。
                hBlendColor.invokeExact(1.0F, 1.0F, 1.0F, scale);
                Glsm.blendFunc(GL_CONSTANT_ALPHA, GL_ONE_MINUS_CONSTANT_ALPHA);
            }
            // 半透层不写深度：和 {@link #begin(float)} 同理，这一层要让下面透出来
            Glsm.depthMask(false);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 开一层「按贴图 alpha 混合」的水膜 —— <b>给 TESR 用</b>（0.40.0）。
     *
     * <h3>为什么不能再用 {@link #beginTex}</h3>
     * {@code beginTex} 是在 {@code ISimpleBlockRenderingHandler.renderWorldBlock}
     * 里调的，而那一整段在 Angelica（celeritas）下是**建网格**：顶点被塞进
     * Tessellator、随后烘进 chunk mesh，真正 draw 的时候早已不在这个调用栈里。
     * 建网格期间开的 GL 状态对最终那次 draw <b>没有影响</b> —— 于是
     * 0.29.0~0.39.0 的"水渍走 GL 混合"在实机上从来没生效过：
     * 不管 alpha 写 0.62 还是 0.80，画出来都是**实心板**（0.38.1 的截图里，
     * 砖缝一丝都透不上来，而贴图本身是 0.80 的不透明度 —— 混合确实没发生）。
     *
     * <p>所以水膜改由 {@code TileDecorRenderer} 每帧画（TESR 不进网格缓存），
     * 这条路径上的 GL 状态是**当帧生效**的。
     *
     * <h3>和 {@link #beginAdd} 一样要关 alpha test</h3>
     * 水的 alpha 是"不透明度"，0 就是完全透明。留着 alpha test 会先把
     * 外沿那圈淡化像素砍掉，水的边又变成硬阶梯（正是用户说的"锯齿感"）。
     * 关掉之后 alpha=0 的像素由混合自然贡献 0，轮廓才是柔的。
     */
    public static boolean beginWater() {
        if (!ready()) {
            return false;
        }
        try {
            savedAlphaTest = Glsm.present() ? true : (boolean) hIsEnabled.invokeExact(GL_ALPHA_TEST);
            if (savedAlphaTest) {
                Glsm.disableAlphaTest();
            }
            Glsm.enableBlend();
            Glsm.blendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            Glsm.depthMask(false);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 关掉固定管线光照 —— <b>自己发顶点、自己给颜色的那一遍专用</b>（0.42.0）。
     *
     * <h3>不关会怎样</h3>
     * 世界渲染阶段 {@code GL_LIGHTING} 是开着的，原版靠它算六个面的明暗（顶面 1.0、
     * 侧面 0.8/0.6）。{@code RenderBlocks} 走的是 {@code setColorOpaque_F}，颜色会被
     * 光照再乘一次 —— 那是它要的。但波光层是<b>自己 {@code setColorRGBA_F} 给色</b>的，
     * 被光照乘一遍之后，侧面那一遍直接暗到看不见，而这一层本来是要"发光"的。
     *
     * <p>0.43.0 的法线起伏层同样要用它：那一层的光照明暗是<b>自己算</b>的
     * （把法线点积光源算成顶点色），再让固定管线按面法线乘一遍就成了双重着色。
     *
     * @return 同 {@link #beginWater}：false 表示没关成，end 调了也没事
     */
    public static boolean beginNoLight() {
        // Angelica 在场：它的 CompatShaderTransformer 在 core profile 下**模拟**固定管线
        // 光照，所以"core profile 没有 GL_LIGHTING"这个判断对它不成立 —— 光照其实一直开着，
        // 不关就会把我们的顶点色再乘一遍（玩家反馈的"受环境光影响"）。
        // 关它也必须经 GLSM，否则重放用的材质还是"有光照"。
        if (Glsm.present()) {
            savedLighting = Glsm.lightingEnabled();
            Glsm.disableLighting();
            return true;
        }
        if (hDisable == null || hIsEnabled == null) {
            return false;
        }
        if (!hasFixedLight()) {
            // 纯净 core profile 里没有固定管线光照：顶点色本来就直算，也没有可关的东西
            return false;
        }
        try {
            // 记下原状态再关：万一进来时它本来就是关的（别处已经关过），
            // 无条件 enable 会把光照**还给**后面所有几何 —— 那是"整世界变亮"这种
            // 一眼能看出、但根本不会怀疑到水上的事故。
            savedLighting = (boolean) hIsEnabled.invokeExact(GL_LIGHTING);
            hDisable.invokeExact(GL_LIGHTING);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 配对 {@link #beginNoLight}。token 为 false 时什么都不做。 */
    public static void endNoLight(boolean token) {
        if (!token) {
            return;
        }
        if (Glsm.present()) {
            if (savedLighting) {
                Glsm.enableLighting();
                savedLighting = false;
            }
            return;
        }
        if (hEnable == null) {
            return;
        }
        try {
            if (savedLighting) {
                hEnable.invokeExact(GL_LIGHTING);
                savedLighting = false;
            }
        } catch (Throwable t) {
            // 渲染线程上不能抛
        }
    }

    /**
     * 开一层<b>加法</b>混合的膜 —— 水面高光专用（0.32.0）。
     *
     * <h3>为什么高光必须单独一遍</h3>
     * {@link #beginTex} 走的是 {@code SRC_ALPHA, ONE_MINUS_SRC_ALPHA}，
     * 这条公式的结果永远夹在 src 和 dst 之间：<b>不管 albedo 写多亮，
     * 都超不过底材</b>。白色地砖是 232，水面只能把它压到 216 —— 于是
     * "反光"在真混合下根本画不出来（0.30.0 和 0.31.0 两轮都栽在这里）。
     *
     * <p>换成 {@code SRC_ALPHA, ONE}：结果 = {@code src * srcAlpha + dst}，
     * 只加不减，可以比底材更亮。贴图 alpha 就是"这块高光有多强"，
     * RGB 就是"加什么颜色"（这里给冷白，因为水面映的是天光）。
     *
     * <p>同样不写深度：它和主体共面，写深度会把后面同位置的几何挡掉。
     *
     * @return 同 {@link #begin(float)}：false 表示没开成，end 调了也没事
     */
    public static boolean beginAdd() {
        if (!ready()) {
            return false;
        }
        try {
            // 先记下 alpha test 原状态再关 —— 高光的 alpha 是"强度"（4~34），
            // 不是"透明度"，套 alpha test 会把大半张图丢掉（见 savedAlphaTest）。
            // Angelica 在场时不问真实 GL（它有影子状态），直接按"刚才开着"处理。
            savedAlphaTest = Glsm.present() ? true : (boolean) hIsEnabled.invokeExact(GL_ALPHA_TEST);
            if (savedAlphaTest) {
                Glsm.disableAlphaTest();
            }
            Glsm.enableBlend();
            Glsm.blendFunc(GL_SRC_ALPHA, GL_ONE);
            Glsm.depthMask(false);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 恢复 {@link #begin(float)} 动过的三个状态。
     *
     * <p>三件事<b>必须都做</b>：blendFunc 回到最常见的 SRC_ALPHA、depthMask 打开、
     * blend 关掉。漏任何一个都不是"这一格画错"，而是<b>后面所有方块</b>跟着错 ——
     * 所以调用方一律写在 finally 里。
     */
    public static void end(boolean token) {
        if (!token || !ready()) {
            return;
        }
        try {
            Glsm.depthMask(true);
            Glsm.blendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            Glsm.disableBlend();
            // 加法那一遍关掉过 alpha test，这里必须还回去 ——
            // 少了它，之后所有方块面的镂空都会失效（树叶变实心板）。
            if (savedAlphaTest) {
                Glsm.enableAlphaTest();
                savedAlphaTest = false;
            }
        } catch (Throwable t) {
            // 恢复失败时也不能抛 —— 渲染线程上抛异常会带走整帧
        }
    }
}
