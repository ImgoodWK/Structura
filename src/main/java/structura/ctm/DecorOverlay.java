package structura.ctm;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.util.EnumFacing;
import net.minecraft.util.IIcon;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.common.tile.TileShape;
import structura.decor.DecorData;
import structura.decor.DecorExtra;
import structura.decor.IDecorHost;

/**
 * 给建筑师工艺的构建叠一层<b>发光灯条</b>。
 *
 * <h3>为什么不是"再做一套带灯条的 CTM 变体图"</h3>
 * 0.9.2 的 CTM 变体已经把边框烘进 albedo 了，但烘进去的边框<b>只能有一种颜色</b>，
 * 而调色台要在游戏里实时改色。所以灯条必须是<b>独立的第二遍绘制</b>：
 * 同一批顶点、换一张只有灯条像素的镂空图、乘上装饰色。
 *
 * <h3>怎么拿到"同一批顶点"</h3>
 * AC 的几何是它自己的 {@code Model} / {@code RenderRoof} 发出来的，我们既不想
 * 也没能力重算一遍。做法是在 {@code RenderTargetBase} 上挂两针：
 * {@code addVertex} 时把 {@code (位置, u, v)} 记下来，{@code endFace} 时
 * 把这一批顶点用灯条纹理<b>原样再发一次</b>。顶点一个没动，几何就一个像素也不会偏。
 *
 * <h3>"发光"是从哪来的</h3>
 * 不是自己写光照。AC 的 {@code RenderTargetWorld.brLightVertex} 里有一句
 * {@code if (emissive) { setLight(1.0F, 240); return; }} —— 只要交给它的纹理
 * {@code isEmissive()} 为真，它自己就把亮度顶到 240、并且跳过 AO。
 * 我们要做的只是把 {@link CtmTexture} 包在 {@code emissive()} 里。
 *
 * <h3>"只在真实轮廓上"是怎么来的</h3>
 * 和 CTM 用的是<b>同一个</b> 4 位接续掩码（{@link CtmHook#mask}）：邻居接上了，
 * 那一边的灯条就在变体图里被裁掉。所以一整条斜坡拼下来，中间那些拼缝不会亮，
 * 只有断开的地方（起头、收尾、拐弯）才有线。
 */
public final class DecorOverlay {

    /** 当前面的顶点（位置 + 面内 uv，未做 interpolate）。 */
    private static final ThreadLocal<State> STATE = new ThreadLocal<State>() {
        @Override
        protected State initialValue() {
            return new State();
        }
    };

    private static final class State {
        ITexture edge;
        /** 警戒线第二色层（可选）。和边框同一批顶点再画一遍，换互补的那张图。 */
        ITexture edge2;
        /** 印记层（可选）。和边框一样是"同一批顶点再画一遍"。 */
        ITexture wear;
        final float[] tint = {1.0F, 1.0F, 1.0F};
        final float[] tint2 = {1.0F, 1.0F, 1.0F};
        final float[] wearTint = {1.0F, 1.0F, 1.0F};
        final ArrayList<double[]> verts = new ArrayList<double[]>(8);
        EnumFacing lastDir;
        boolean slopeUv;
        boolean lastSlopeUv;
        boolean replaying;
    }

    /** 每次 {@code renderShapeTE} 开头清一次，避免上一个方块实体残留的方向被沿用。 */
    public static void reset() {
        State s = STATE.get();
        s.edge = null;
        s.edge2 = null;
        s.wear = null;
        s.verts.clear();
        s.lastDir = null;
        s.lastSlopeUv = false;
        s.slopeUv = false;
        s.replaying = false;
    }

    /**
     * 告诉下面"这一段用的是 u=1-x / v=1-z 那套手写 UV"。
     * 只有 {@code RenderRoof} 的斜面主面是这套约定，用错一张表灯条就会画到别的边上。
     */
    public static void setSlopeUv(boolean flag) {
        STATE.get().slopeUv = flag;
    }

    /**
     * 每换一个面法线时调一次。同一朝向连续调用的会被合并 ——
     * 模型渲染器是逐顶点 {@code setNormal} 的，不去重就是每个顶点 4 次邻居查询。
     */
    public static void onNormal(EnumFacing dir, ITexture tex) {
        State s = STATE.get();
        if (dir == null || tex == null) {
            s.edge = null;
            s.wear = null;
            s.lastDir = null;
            return;
        }
        if (dir == s.lastDir && s.slopeUv == s.lastSlopeUv) {
            return;
        }
        s.lastDir = dir;
        s.lastSlopeUv = s.slopeUv;
        resolveInto(s, dir, s.slopeUv, tex);
    }

    /**
     * 建纹理时显式告诉这一面用哪个朝向、哪套 UV 约定。
     * <p>
     * 比 {@link #onNormal} 更权威：{@code RenderRoof} 的朝向是它自己按形状算出来的，
     * 而 {@code setNormal} 拿到的是变换后的法线再取最近轴，两者在斜面上可能差一格。
     * CTM 变体用的是前者，灯条必须跟它用同一个，否则一条边对不上。
     */
    public static void begin(EnumFacing dir, boolean slopeUv, ITexture tex) {
        State s = STATE.get();
        s.slopeUv = slopeUv;
        s.lastDir = dir;
        s.lastSlopeUv = slopeUv;
        resolveInto(s, dir, slopeUv, tex);
    }

    /** 这一格到底有没有叠加层。用来决定要不要接管渲染路径（什么都没有就零开销）。 */
    public static boolean active() {
        TileShape te = CtmHook.currentTile();
        if (!(te instanceof IDecorHost)) {
            return false;
        }
        IDecorHost h = (IDecorHost) te;
        return h.decorData() != 0 || h.extraData() != 0;
    }

    /** 主体该乘的颜色（整块染色模式）；返回 false 表示主体保持原样。 */
    public static boolean bodyTint(float[] out) {
        TileShape te = CtmHook.currentTile();
        if (!(te instanceof IDecorHost)) {
            return false;
        }
        int data = ((IDecorHost) te).decorData();
        if (data == 0 || DecorData.mode(data) != DecorData.MODE_BLOCK
                || DecorData.strength(data) <= 0) {
            return false;
        }
        DecorData.bodyTint(data, out);
        return true;
    }

    /** 把这一面要叠的两层（边框、印记）都算出来，写进 state。 */
    private static void resolveInto(State s, EnumFacing dir, boolean slopeUv, ITexture src) {
        s.edge = null;
        s.edge2 = null;
        s.wear = null;
        TileShape te = CtmHook.currentTile();
        if (te == null || !(te instanceof IDecorHost)) {
            return;
        }
        IDecorHost host = (IDecorHost) te;
        int data = host.decorData();
        int extra = host.extraData();
        if (data == 0 && extra == 0) {
            return;
        }

        // ---- 边框 ----
        int style = DecorData.style(data);
        if (style != 0) {
            int mask = CtmHook.mask(te, dir, slopeUv, src.baseBlock(), src.baseMeta());
            if (mask >= 0) {
                IIcon icon = CtmEdge.edge(style, mask, DecorExtra.flow(extra),
                        DecorExtra.edgeWidth(extra), DecorExtra.hazardAlpha(extra));
                if (icon != null) {
                    DecorData.edgeTint(data, s.tint);
                    // 警戒线的两色要成对判（判据见 DecorExtra.hazardPair）
                    int hazB = 0;
                    if (style == DecorData.STYLE_HAZARD) {
                        int[] pair = DecorExtra.hazardPair(DecorData.rgb(data), extra);
                        DecorData.tintRgb(pair[0], s.tint);
                        hazB = pair[1];
                    }
                    // 浓度只压亮度，颜色恒定（1.7.10 没有混合，见 DecorData.edgeDim）
                    float dim = DecorData.edgeDim(data);
                    s.tint[0] *= dim;
                    s.tint[1] *= dim;
                    s.tint[2] *= dim;
                    s.edge = edgeTexture(icon, src);
                    // 警戒线：第二色层。一张图只能乘一个颜色，所以靠两层互补斜纹
                    if (style == DecorData.STYLE_HAZARD) {
                        IIcon second = CtmEdge.edgeB(style, mask, DecorExtra.flow(extra),
                                DecorExtra.edgeWidth(extra), DecorExtra.hazardAlpha(extra));
                        if (second != null) {
                            DecorData.tintRgb(hazB, s.tint2);
                            s.tint2[0] *= dim;
                            s.tint2[1] *= dim;
                            s.tint2[2] *= dim;
                            s.edge2 = edgeTexture(second, src);
                        }
                    }
                }
            }
        }

        // ---- 印记 ----
        // 一格一张拼接瓦片：按这一面的四邻算接续掩码、按构建所在格坐标的奇偶选象限。
        // 邻格查询用 AC 自己的方块坐标 —— 构建一格内的坐标就是 tile 的方块坐标，
        // 跨格连续正好接得上（世界为 null 时 refresh 会当成"没有邻居"，退化成孤块）。
        // 有效类型（含类型页）—— 见 DecorExtra.effType 的说明
        int wear = DecorExtra.effTypeOf(extra, DecorExtra.filmAt(te.getWorldObj(),
                te.xCoord, te.yCoord, te.zCoord));
        int k = DecorExtra.wearStrength(extra);
        if (wear != DecorExtra.WEAR_NONE && k > 0) {
            IIcon icon = WearIcons.iconAt(te.getWorldObj(),
                    te.xCoord, te.yCoord, te.zCoord, dir.ordinal(), wear, k);
            if (icon != null) {
                s.wear = edgeTexture(icon, src);
            }
        }
    }

    // ------------------------------------------------------------ 纹理实例

    /**
     * 同一张灯条图 + 同一种投影方式复用同一个实例。
     * <p>{@code RenderTargetWorld.setTexture} 用引用比较判断要不要重设，
     * 每面 new 一个会持续触发光影材质覆盖。
     */
    private static final Map<IIcon, ITexture> FLAT = new IdentityHashMap<IIcon, ITexture>();
    private static final Map<IIcon, ITexture> PROJ = new IdentityHashMap<IIcon, ITexture>();

    private static ITexture edgeTexture(IIcon icon, ITexture src) {
        Map<IIcon, ITexture> cache = src.isProjected() ? PROJ : FLAT;
        ITexture t = cache.get(icon);
        if (t == null) {
            // emissive() 是"发光"的全部秘密：AC 看到这个标志就把亮度顶到 240
            t = new CtmTexture(icon, src.emissive());
            cache.put(icon, t);
        }
        return t;
    }

    // ------------------------------------------------------------ 顶点

    public static void record(double x, double y, double z, double u, double v) {
        State s = STATE.get();
        if (s.replaying) {
            return;
        }
        s.verts.add(new double[]{x, y, z, u, v});
    }

    public static ITexture edge2() {
        return STATE.get().edge2;
    }

    public static float[] tint2() {
        return STATE.get().tint2;
    }

    public static ITexture edge() {
        return STATE.get().edge;
    }

    public static float[] tint() {
        return STATE.get().tint;
    }

    /** 印记层；null 表示这一格没有印记（或者不是可染宿主）。 */
    public static ITexture wear() {
        return STATE.get().wear;
    }

    public static float[] wearTint() {
        return STATE.get().wearTint;
    }

    public static int size() {
        return STATE.get().verts.size();
    }

    public static double[] vertex(int i) {
        return STATE.get().verts.get(i);
    }

    /**
     * 把顶点数补到 {@code n}。
     * <p>{@code RenderTargetBase.addUVVertex} 在 {@code expandTrianglesToQuads} 打开时
     * 会把三角形的最后一个顶点<b>直接</b>再写一次（不经过 {@code addVertex}），
     * 所以计数会比我们记下的多一个。复制最后一个顶点正好补上那个缺角。
     */
    public static void padTo(int n) {
        ArrayList<double[]> v = STATE.get().verts;
        if (v.isEmpty()) {
            return;
        }
        while (v.size() < n) {
            v.add(v.get(v.size() - 1));
        }
    }

    public static boolean replaying() {
        return STATE.get().replaying;
    }

    public static void setReplaying(boolean flag) {
        STATE.get().replaying = flag;
    }

    public static void clear() {
        STATE.get().verts.clear();
    }

    private DecorOverlay() {}
}
