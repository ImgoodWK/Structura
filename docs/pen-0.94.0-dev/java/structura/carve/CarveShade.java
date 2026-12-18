package structura.carve;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.util.IIcon;

import structura.Structura;

/**
 * 雕刻阴影层的贴图索引（0.88.0 起；0.89.0 加象限图与凸起）。
 *
 * <h3>为什么要有这个类</h3>
 * 0.86~0.87 的遮罩是<b>用几何画</b>的：把面切成 200 多个小方片、每片一个亮度，
 * 拼出渐变。因为 {@code renderFaceXxx} 的顶点色整块统一，想有渐变只能切块。
 * 4px 遮罩一面 221 块、整墙 9 格 1989 块 —— 掉帧就是从这来的。
 *
 * <p>现在改成<b>一张 alpha 贴图 + 一个四边形</b>：贴图 RGB 全黑、alpha 是压暗量，
 * 用 {@code GL_SRC_ALPHA / GL_ONE_MINUS_SRC_ALPHA} 叠在材质层上，
 * 最终亮度 = 原亮度 × (1 - alpha)。这和"变深色遮罩"的语义<b>一一对应</b>。
 *
 * <h3>两套图：整面（孤立一格）与象限（连上了）</h3>
 * <ul>
 *   <li><b>整面</b> 32×32 = 一整个面，128 张 —— 只服务"四边全露"的格，
 *       里面烤着洞底"上暗下亮"的渐变，也就是 0.87/0.88 的观感，一个像素都没变；</li>
 *   <li><b>象限</b> 32×32 但内容只占一个角 —— 服务连接起来的格。一个面 4 张，
 *       每张只管自己那两条边露不露。</li>
 * </ul>
 *
 * <h3>象限图为什么画布是 32×32，内容却只有 16×16</h3>
 * 这是 0.89.0 最要紧的一条。<b>{@code renderFaceXxx} 的 UV 是按包围盒在整面上的位置算的</b>
 * （{@code getInterpolatedU(x*16)}），也就是<b>一张图 = 一整面 16px</b>。
 * 一个只盖住 8px 象限的四边形，采到的是图标的<b>一半</b>。
 *
 * <p>所以：画布 32×32、内容贴在对应那一格（a 小 → 左半，b 大 → 上半）。
 * 四边形的 UV 正好落在那 16×16 上，<b>2 纹素 / 面像素</b>，和整面图同密度。
 * 如果直接把 16×16 的象限图铺上去，8px 只拿到 8 个纹素 —— 1 纹素 / 面像素，
 * 1px 的接触影会退化成硬边（0.82 那版"太粗糙"就是这个数量级）。
 *
 * <h3>为什么是固定张数，不是运行时合成</h3>
 * 阴影<b>只取决于</b>形体 / 形状 / 弧度 / 遮罩宽度 / 硬边软边 / 朝面类别 / 哪几条边露着，
 * 和材质无关 —— 所以它是<b>有限集</b>，可以离线烤成 PNG 打进 jar。
 *
 * <p>这正好绕开了"运行时生成贴图"这个坑：这个包的方块必须走图集
 * （Angelica 烘区块网格只认图集 UV），而图集在启动时就拼死了，
 * 运行时新增一张要<b>整表重载</b>，进游戏会卡好几秒。
 *
 * <h3>朝面只分两类</h3>
 * 竖直四面（{@code b} 映射到 y，按世界上下给方向差）和顶/底（{@code b} 映射到 z，
 * 天空光各向同性、遮蔽四周对称，不做方向差）。四个竖直面的图<b>完全相同</b>。
 *
 * <h3>贴图是怎么来的</h3>
 * 离线生成：整面图见 {@code gen_carve_shade.py}，象限图见 {@code gen_carve_link.py}
 * （两个脚本里的常数和 {@link CarveShape} 逐条对应）。改公式必须同步改脚本、
 * 重跑、重新打包 —— <b>只改 java 不会改变实机</b>。
 */
public final class CarveShade {

    /** 整面图：形状 2 × 弧度 4 × 遮罩 4 × 过渡 2 × 朝面 2 = 128。 */
    private static final IIcon[] WHOLE = new IIcon[128];

    /**
     * 象限图：形体 2 × 象限 4 × 露边组合 4（0 号占位不用）× 弧度 5 × 遮罩 4 × 过渡 2 × 朝面 2。
     * <p>凹的"露边=3"才有 5 档弧度（0..4px），其余组合弧度恒 0，但索引照留，查表不用分支。
     */
    private static final IIcon[] QUAD = new IIcon[2 * 4 * 4 * 5 * 4 * 2 * 2];

    private static boolean ready;

    /** 真正跑过几轮全量登记（诊断用：正常是 2 轮 —— 构造器 1 轮 + loadTextureAtlas 1 轮）。 */
    private static int passes;

    private CarveShade() {
    }

    /**
     * 登记全部阴影图 —— <b>必须在方块的 {@code registerBlockIcons} 里调</b>
     * （{@link structura.BlockB#registerBlockIcons}），0.91.1 之前错挂在雕刻笔上，
     * 那是物品图集，渲染时绑的却是方块图集，于是整面变成一块纯黑。
     *
     * <p>路径：{@code assets/structura/textures/blocks/carve/}
     * <ul>
     *   <li>整面 {@code shade_<o|r><弧度><宽><l|s>_<v|h>.png}</li>
     *   <li>凹象限 {@code q<象限><露边><弧度><宽><l|s>_<v|h>.png}</li>
     *   <li>凸象限 {@code p<象限><露边>0<宽><l|s>_<v|h>.png}</li>
     * </ul>
     */
    public static void register(IIconRegister reg) {
        String base = Structura.MODID + ":carve/";
        // ---- 守卫只能按"实例身份"，绝不能用 ready 布尔（0.91.3 的真凶）----
        //
        // TextureMap.func_110573_f() 的**第一句就是 mapRegisteredSprites.clear()**，
        // 而它在两处被调：TextureMap 的构造器，以及 func_110571_b()（= loadTextureAtlas）
        // 的第一句。也就是说<b>每一轮图集加载都会先清空登记表，再让所有方块重登一遍</b>。
        // （BlockB 里那段 0.14.1 写的"私有 registerIcons 只在构造器调用一次、
        //   重载不清这张表"是错的 —— 对着 1.7.10 Forge 的源码一眼就能否掉。）
        //
        // 后果：构造期登记的那 768 个精灵对象，在正式加载前就被 clear 掉、再也不会
        // 被登记回去 → 不进 Stitcher → 永远不 initSprite → getMinU/getMaxU 恒 0、
        // getIconWidth 恒 0。渲染时 8 个顶点 UV 全落在同一个纹素上，整面被涂成
        // 那个纹素的颜色（实测就是纯黑）。日志铁证（0.91.1/0.91.2）：
        //   雕刻阴影层状态：… 图=TextureAtlasSprite …shade_r11l_h 尺寸=0x0 UV=[0.0..0.0 / 0.0..0.0]
        //
        // 正确做法：拿"这一轮登记出来的实例"和上一轮缓存的比。
        // 同一个 pass 里 registerIcon 对同名返回同一个对象（func_94245_a 先查表），
        // 所以第一个之后的 127 个方块都会命中 early return；换轮后表被清空，
        // 这个探测名会造出**新实例**，与缓存不同 ⇒ 重新登记全部 768 张。
        int k0 = wholeKey(CarveShape.RECT, 0, 0, 0, 0);
        IIcon probe = reg.registerIcon(base + wholeName(CarveShape.RECT, 0, 0, 0, 0));
        if (ready && probe == WHOLE[k0]) {
            return;
        }
        for (int shape = CarveShape.RECT; shape <= CarveShape.ROUND; shape++) {
            // 阴影图只烤了 1~4px。0.92 的后四档不走这张图，循环不能跟着档数变，
            // 否则 wholeKey 的 & 3 会把后四档写进前四档的槽，把真图换成不存在的文件名。
            for (int radius = 0; radius < 4; radius++) {
                for (int mask = 0; mask < 4; mask++) {
                    for (int trans = 0; trans < 2; trans++) {
                        for (int cls = 0; cls < 2; cls++) {
                            WHOLE[wholeKey(shape, radius, mask, trans, cls)] =
                                    reg.registerIcon(base + wholeName(shape, radius, mask, trans, cls));
                        }
                    }
                }
            }
        }
        for (int relief = 0; relief < 2; relief++) {
            for (int cls = 0; cls < 2; cls++) {
                for (int corner = 0; corner < 4; corner++) {
                    // 露边组合 1=a 一条、2=b 一条、3=两条都露（只有这一种会出现圆角）
                    for (int exp = 1; exp <= 3; exp++) {
                        boolean both = exp == 3;
                        int maxR = both ? 4 : 0;
                        if (relief == CarveShape.RELIEF_RISE) {
                            maxR = 0;      // 凸的垫子是矩形，没有弧度
                        }
                        for (int rPx = 0; rPx <= maxR; rPx++) {
                            for (int mask = 0; mask < 4; mask++) {
                                for (int trans = 0; trans < 2; trans++) {
                                    QUAD[quadKey(relief, corner, exp, rPx, mask, trans, cls)] =
                                            reg.registerIcon(base
                                                    + quadName(relief, corner, exp, rPx, mask, trans, cls));
                                }
                            }
                        }
                    }
                }
            }
        }
        ready = true;
        // 一行诊断：确认登记的是<b>方块</b>图集、而且 768 张都拿到了。
        // 0.88～0.91 错登在物品图集上，实机表现是"雕刻区变成一块纯色"，
        // 而代码里怎么看都是对的 —— 只有这行日志能一眼说明白。
        int n = 0;
        for (IIcon ic : WHOLE) {
            if (ic != null) {
                n++;
            }
        }
        for (IIcon ic : QUAD) {
            if (ic != null) {
                n++;
            }
        }
        passes++;
        cpw.mods.fml.common.FMLLog.info("[Structura] 雕刻阴影图登记完成：" + n
                + " 张 · 第 " + passes + " 轮（图集 " + reg.getClass().getSimpleName() + "）"
                + " · 起点 UV=" + probe.getMinU() + ".." + probe.getMaxU()
                + "（登记时还是上一轮的旧对象，UV 要等 Stitcher 排版后才有效，"
                + "所以这里恒为旧值，别拿它当判据）");
    }

    public static boolean ready() {
        return ready;
    }

    /**
     * 孤立一格（四边全露）的整面阴影图 —— 0.88 的老路，观感不变。
     *
     * @param shape  {@link CarveShape#RECT} / {@link CarveShape#ROUND}
     * @param radius 弧度档位 0..3
     * @param mask   遮罩宽度档位 0..3
     * @param trans  {@link CarveShape#TRANS_VERT} / {@link CarveShape#TRANS_BEVEL}
     * @param side   0..5
     */
    public static IIcon whole(int shape, int radius, int mask, int trans, int side) {
        if (!ready) {
            return null;
        }
        if (shape != CarveShape.ROUND) {
            // 直角没有"弧度"可言，图都是一样的；归一到 0 档，省得为它生成 4 份
            radius = 0;
        }
        return WHOLE[wholeKey(shape, radius, mask, trans, side <= 1 ? 1 : 0)];
    }

    /**
     * 一个象限的阴影图（连接起来时才用）。
     *
     * @param relief {@link CarveShape#RELIEF_RECESS} / {@link CarveShape#RELIEF_RISE}
     * @param corner 0=左下 1=右下 2=左上 3=右上（(a,b) 正负，见 {@link CarveLink#aSign}）
     * @param exp    这个象限的两条边哪几条露着：1=a、2=b、3=都露
     * @param rPx    弧度像素 0..4（只有凹且 exp=3 才可能非 0）
     * @param mask   遮罩宽度档位 0..3
     * @param side   0..5
     */
    public static IIcon quad(int relief, int corner, int exp, int rPx,
                             int mask, int trans, int side) {
        if (!ready) {
            return null;
        }
        if (relief == CarveShape.RELIEF_RISE) {
            rPx = 0;
        }
        if (exp != 3) {
            rPx = 0;
        }
        return QUAD[quadKey(relief, corner, exp, rPx, mask, trans, side <= 1 ? 1 : 0)];
    }

    // ------------------------------------------------------------ 内部

    /**
     * 整面图的索引 —— <b>必须是 0..127 的连续值</b>。
     *
     * <p>0.89.0 这里写成了位打包（{@code shape | radius<<2 | mask<<4 | ...}）：
     * {@link CarveShape#RECT} / {@link CarveShape#ROUND} 分别是 1 和 2，占两位，
     * 于是键能到 255，而数组只有 128 —— <b>启动时 array 索引 129 越界，客户端直接崩</b>。
     * 这里改成按维连续编号，和 {@link #QUAD} 的写法保持一致。
     */
    private static int wholeKey(int shape, int radius, int mask, int trans, int cls) {
        int s = shape == CarveShape.ROUND ? 1 : 0;
        return (((s * 4 + (radius & 3)) * 4 + (mask & 3)) * 2 + (trans & 1)) * 2 + (cls & 1);
    }

    private static String wholeName(int shape, int radius, int mask, int trans, int cls) {
        // 文件名里的弧度/宽度都用 1..4 的像素数，和面板上显示的一致
        return "shade_" + (shape == CarveShape.ROUND ? "o" : "r")
                + (radius + 1) + (mask + 1)
                + (trans == CarveShape.TRANS_BEVEL ? "s" : "l")
                + "_" + (cls == 1 ? "h" : "v");
    }

    private static int quadKey(int relief, int corner, int exp, int rPx,
                               int mask, int trans, int cls) {
        return (((((relief * 4 + corner) * 4 + exp) * 5 + rPx) * 4 + mask) * 2 + trans) * 2 + cls;
    }

    private static String quadName(int relief, int corner, int exp, int rPx,
                                   int mask, int trans, int cls) {
        // 凹 = q、凸 = p，后面依次是 象限 / 露边 / 弧度px / 宽度px / 硬软 / 朝面
        return (relief == CarveShape.RELIEF_RISE ? "p" : "q")
                + corner + exp + rPx + (mask + 1)
                + (trans == CarveShape.TRANS_BEVEL ? "s" : "l")
                + "_" + (cls == 1 ? "h" : "v");
    }
}
