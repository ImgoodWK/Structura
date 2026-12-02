package structura.ctm;

import net.minecraft.util.IIcon;

import structura.decor.DecorData;
import structura.decor.DecorExtra;

/**
 * 灯条变体图：{@code [流动档][线宽][样式][连通掩码]}。
 * <p>
 * 和 CTM 变体是同一套位序（bit0 = v-、bit1 = u+、bit2 = v+、bit3 = u-），
 * 但内容完全不同：这里只有灯条像素，其余全透明，用来叠在已经画好的面上面。
 * 尺寸和 UV 跟底图 1:1，所以同一组顶点换个图标就是"在原位画一条带子"。
 * <p>
 * 不按材质分组是有意的：灯条是几何构件（一段嵌进轮廓里的灯带），
 * 跟里面贴的是什么材料无关。这样任何建筑师工艺的构建——哪怕材质是原版石头——
 * 都能被这套东西描边，而不是只限于本 mod 登记过 CTM 的那几种。
 *
 * <h3>警戒线的透明度为什么要"很多套图"</h3>
 * 1.7.10 的方块渲染只有 alpha test，没有混合：顶点色带 alpha 只会被 test 掉，
 * 要么画要么不画。所以"半透明"只能用**预先生成挖了孔的图**来伪造 ——
 * 3 档透明度 × 3 档线宽 × 静态/动画，每档都是一整套 16 掩码。
 * 这也是为什么透明度是<b>离散档位</b>而不是 0..255 的滑条。
 *
 * <h3>警戒线为什么要两套图</h3>
 * 一个 {@code IIcon} 只能乘<b>一个</b>顶点色。要让边框同时出现两种颜色，就只有
 * "同一块几何画两遍、每遍换一张互补的镂空图、各乘一个颜色"这一条路 ——
 * A 层画偶数号斜纹、B 层画奇数号斜纹，两层拼起来正好铺满整条带子，
 * 而且全程没有 GL 混合、没有额外 draw call（都在同一个 Tessellator 里）。
 *
 * <h3>线宽为什么要独立一套图</h3>
 * 灯带的粗细必须真的画在不同像素上。缩放 UV 只会把整条带子连同位置一起挪，
 * 看起来是"内缩"，不是"变细"。所以三档线宽各出一套 64×64：
 * {@code ctm_edge}（标准 6px）、{@code ctm_edge_thin}（细 3px）、
 * {@code ctm_edge_thick}（粗 10px）。
 *
 * <h3>流动为什么是"换图标"而不是"改 UV"</h3>
 * 1.7.10 的区块渲染结果是缓存进 display list 的：UV 一变，那块几何就<b>过期</b>了，
 * 只能整块重建 —— 每帧重建一面墙是不可能的。而 mcmeta 多帧动画改的是<b>纹理内容</b>，
 * 几何完全不动，{@code TextureAtlasSprite.updateAnimation()} 自己会把当前帧换掉。
 * 所以"流动"被做成三套图：静态、流动（相位在帧间推进）、呼吸（明暗在帧间循环）。
 * 代价是所有流动灯条同步播放（同一张贴图只有一个帧号），换来的是零渲染开销。
 */
public final class CtmEdge {

    /** [流动档][线宽][样式][掩码]。第 0 档恒有；缺的档回退。 */
    private static final IIcon[][][][] ICONS =
            new IIcon[DecorExtra.FLOW_COUNT][DecorExtra.EDGE_W_COUNT]
                    [DecorData.STYLE_COUNT][16];

    /**
     * 警戒线专用：{@code [线宽][透明度][动画][掩码]}。
     *
     * <p>为什么不塞进上面那个四维数组再开两维：线宽/透明度/动画里，
     * 透明度和动画<b>只有样式 6 用得上</b>，给 7 个样式全部乘上 8 倍既浪费引用，
     * 也容易在下标处写错。这里只存警戒线，_A 是第一色层、_B 是第二色层。
     *
     * <p>动画维只有 {@code [0] 静态} 和 {@code [1] 4 帧滚动}，而且<b>只有透明度 0
     * 那一档有动画图</b>：抖动挖的孔在滚动时会闪成噪点，图集也要省
     * （每多一档透明度的动画就是 +1.5M 像素）。取不到会自动回退到静态。
     */
    private static final IIcon[][][][] HAZ_A =
            new IIcon[DecorExtra.EDGE_W_COUNT][DecorExtra.HAZARD_ALPHA_COUNT][2][16];
    private static final IIcon[][][][] HAZ_B =
            new IIcon[DecorExtra.EDGE_W_COUNT][DecorExtra.HAZARD_ALPHA_COUNT][2][16];

    public static void attachHaz(boolean second, int width, int alpha, int anim,
                                 int mask, IIcon icon) {
        IIcon[][][][] t = second ? HAZ_B : HAZ_A;
        if (width < 0 || width >= t.length
                || alpha < 0 || alpha >= t[width].length
                || anim < 0 || anim > 1
                || mask < 0 || mask > 15) {
            return;
        }
        t[width][alpha][anim][mask] = icon;
    }

    /**
     * 取警戒线的某一层。回退顺序（每一级都只为"不让整圈边框消失"）：
     * <ol>
     *   <li>要的线宽 + 要的透明度 + 要的动画；</li>
     *   <li>同一线宽、同一透明度的<b>静态</b>图（半透明档没有动画）；</li>
     *   <li>同一线宽的<b>不透明</b>静态图（资源包只带了老一套）；</li>
     *   <li>标准线宽的同类。</li>
     * </ol>
     */
    public static IIcon hazard(boolean second, int mask, int width, int alpha, int anim) {
        IIcon[][][][] t = second ? HAZ_B : HAZ_A;
        int m = mask & 15;
        int w = (width >= 0 && width < DecorExtra.EDGE_W_COUNT) ? width : 0;
        int a = (alpha >= 0 && alpha < DecorExtra.HAZARD_ALPHA_COUNT) ? alpha : 0;
        int an = (anim > 0) ? 1 : 0;
        IIcon icon = t[w][a][an][m];
        if (icon != null) {
            return icon;
        }
        if (an != 0 && (icon = t[w][a][0][m]) != null) {
            return icon;
        }
        if (a != 0 && (icon = t[w][0][0][m]) != null) {
            return icon;
        }
        if (w != 0) {
            if (t[0][a][0][m] != null) {
                return t[0][a][0][m];
            }
            return t[0][0][0][m];
        }
        return null;
    }

    public static boolean readyHaz() {
        return HAZ_A[0][0][0][0] != null;
    }

    // ------------------------------------------------------------ 凹角补角
    //
    // 0.24.1 才知道要的东西：一格里"哪几个角落要补一块"不能由 4 位掩码推出来
    // （还取决于对角那一格空不空），所以补角是<b>单独一层图</b>，
    // 渲染侧用面闸门把"这个角落需要补"的那几个面单独再画一遍。
    //
    // 图本身是从 mask=0 的同一个角裁下来的 —— 几何、斜纹相位、尖角裁法都天然一致，
    // 所以这里不需要任何"补角专用的画法"，只是多存 4 个引用。

    /** {@code [流动档][线宽][样式][角]}。角序 0=左上 1=右上 2=右下 3=左下（图标空间）。 */
    private static final IIcon[][][][] CORNER =
            new IIcon[DecorExtra.FLOW_COUNT][DecorExtra.EDGE_W_COUNT]
                    [DecorData.STYLE_COUNT][4];
    /** 警戒线补角，两层各一套（互补斜纹）。 */
    private static final IIcon[][][][] CORNER_HAZ_A =
            new IIcon[DecorExtra.EDGE_W_COUNT][DecorExtra.HAZARD_ALPHA_COUNT][2][4];
    private static final IIcon[][][][] CORNER_HAZ_B =
            new IIcon[DecorExtra.EDGE_W_COUNT][DecorExtra.HAZARD_ALPHA_COUNT][2][4];

    public static void attachCorner(int flowMode, int width, int style, int corner, IIcon icon) {
        if (flowMode < 0 || flowMode >= CORNER.length
                || width < 0 || width >= CORNER[flowMode].length
                || style <= 0 || style >= DecorData.STYLE_COUNT
                || corner < 0 || corner > 3) {
            return;
        }
        CORNER[flowMode][width][style][corner] = icon;
    }

    public static void attachCornerHaz(boolean second, int width, int alpha, int anim,
                                       int corner, IIcon icon) {
        IIcon[][][][] t = second ? CORNER_HAZ_B : CORNER_HAZ_A;
        if (width < 0 || width >= t.length
                || alpha < 0 || alpha >= t[width].length
                || anim < 0 || anim > 1
                || corner < 0 || corner > 3) {
            return;
        }
        t[width][alpha][anim][corner] = icon;
    }

    /**
     * 取补角图。回退顺序和 {@link #edge} 一模一样，最后一级是"没有就返回 null"——
     * 补角是可选的，缺了只是那个凹角留着缺口，不该让整圈边框消失。
     */
    public static IIcon corner(int style, int corner, int flowMode, int width, int alpha,
                               boolean second) {
        if (style <= 0 || style >= DecorData.STYLE_COUNT || corner < 0 || corner > 3) {
            return null;
        }
        int w = (width >= 0 && width < DecorExtra.EDGE_W_COUNT) ? width : 0;
        int a = (alpha >= 0 && alpha < DecorExtra.HAZARD_ALPHA_COUNT) ? alpha : 0;
        if (style == DecorData.STYLE_HAZARD) {
            IIcon[][][][] t = second ? CORNER_HAZ_B : CORNER_HAZ_A;
            int an = (flowMode > 0) ? 1 : 0;
            IIcon ic = t[w][a][an][corner];
            if (ic != null) {
                return ic;
            }
            if (an != 0) {
                ic = t[w][a][0][corner];
                if (ic != null) {
                    return ic;
                }
            }
            if (a != 0) {
                ic = t[w][0][0][corner];
                if (ic != null) {
                    return ic;
                }
            }
            if (w != 0) {
                ic = t[0][a][0][corner];
                return ic != null ? ic : t[0][0][0][corner];
            }
            return null;
        }
        int f = (flowMode > 0 && flowMode < CORNER.length) ? flowMode : 0;
        IIcon ic = CORNER[f][w][style][corner];
        if (ic != null) {
            return ic;
        }
        if (f != 0) {
            ic = CORNER[0][w][style][corner];
            if (ic != null) {
                return ic;
            }
        }
        if (w != 0) {
            ic = CORNER[f][0][style][corner];
            return ic != null ? ic : CORNER[0][0][style][corner];
        }
        return null;
    }

    /**
     * 统一入口：不管什么样式都从这里取第一色层。
     *
     * <p>警戒线走 {@link #hazard}，动画由 {@code flowMode} 兼职 —— 样式 6 没有灯条，
     * 那个字段本来就是空的，正好拿来当"斜纹滚不滚"的开关（调色台上就是"流动"那行）。
     * 其余样式忽略 {@code alpha}（它们没有半透明版本）。
     */
    public static IIcon edge(int style, int mask, int flowMode, int width, int alpha) {
        if (style == DecorData.STYLE_HAZARD) {
            return hazard(false, mask, width, alpha, flowMode > 0 ? 1 : 0);
        }
        return icon(style, mask, flowMode, width);
    }

    /** 同上，取第二色层；非警戒线返回 null。 */
    public static IIcon edgeB(int style, int mask, int flowMode, int width, int alpha) {
        if (style != DecorData.STYLE_HAZARD) {
            return null;
        }
        return hazard(true, mask, width, alpha, flowMode > 0 ? 1 : 0);
    }

    public static void attach(int flowMode, int width, int style, int mask, IIcon icon) {
        if (flowMode < 0 || flowMode >= ICONS.length
                || width < 0 || width >= ICONS[flowMode].length
                || style <= 0 || style >= DecorData.STYLE_COUNT
                || mask < 0 || mask > 15) {
            return;
        }
        ICONS[flowMode][width][style][mask] = icon;
    }

    /** 兼容旧调用：登记静态、标准线宽那一档。 */
    public static void attach(int style, int mask, IIcon icon) {
        attach(0, DecorExtra.EDGE_W_STD, style, mask, icon);
    }

    public static void attach(int flowMode, int style, int mask, IIcon icon) {
        attach(flowMode, DecorExtra.EDGE_W_STD, style, mask, icon);
    }

    /**
     * 取图。回退顺序：
     * <ol>
     *   <li>要的流动档 + 要的线宽；</li>
     *   <li>同一线宽的静态图（宁可不流，也不能让整圈边框消失）；</li>
     *   <li>标准线宽的同档（资源包/旧 jar 没带这一档时）。</li>
     * </ol>
     */
    public static IIcon icon(int style, int mask, int flowMode, int width) {
        if (style <= 0 || style >= DecorData.STYLE_COUNT) {
            return null;
        }
        int m = mask & 15;
        int w = (width >= 0 && width < DecorExtra.EDGE_W_COUNT) ? width : 0;
        int f = (flowMode > 0 && flowMode < ICONS.length) ? flowMode : 0;
        IIcon icon = ICONS[f][w][style][m];
        if (icon != null) {
            return icon;
        }
        if (f != 0 && (icon = ICONS[0][w][style][m]) != null) {
            return icon;
        }
        if (w != 0) {
            return ICONS[f][0][style][m] != null ? ICONS[f][0][style][m] : ICONS[0][0][style][m];
        }
        return null;
    }

    public static IIcon icon(int style, int mask, int flowMode) {
        return icon(style, mask, flowMode, DecorExtra.EDGE_W_STD);
    }

    public static IIcon icon(int style, int mask) {
        return icon(style, mask, 0, DecorExtra.EDGE_W_STD);
    }

    public static boolean ready() {
        return ICONS[0][0][1][0] != null;
    }

    private CtmEdge() {
    }
}
