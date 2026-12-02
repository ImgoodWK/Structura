package structura.ctm;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import structura.decor.DecorData;
import structura.decor.DecorPos;
import structura.render.CenterIcons;
import structura.decor.DecorExtra;
import structura.decor.DecorJoin;
import structura.decor.IDecorHost;

/**
 * 边框层的<b>逐面连通</b>：六种样式（直线 / 虚线 / 双线 / 内嵌 / 角标 / 警戒线）
 * 全部走同一套 4 位掩码，外加<b>逐面的凹角补角</b>。
 *
 * <h3>0.24.0 之前为什么是"分开的"</h3>
 * 那时候只有警戒线走这条路，样式 1~5 走 {@code setOverrideBlockTexture} ——
 * 一张图盖六个面，掩码只能写死 0（四边全画）。于是每一格都是**自己的一个圈**，
 * 相邻两格之间出现双线，一整面墙看着像"一格格贴的瓷砖"而不是连续的边框。
 * 玩家原话：「CTM 应该还支持警戒线、虚线、角标等，不应该和其他的线分开」。
 *
 * <h3>为什么现在能统一</h3>
 * {@code ctm_edge/<样式>/<0..15>} 这套图<b>六种样式都生成过完整 16 掩码</b>
 * （见 {@code gen_ctm_edge.py}，每个样式 16 张，位序 bit0=v-、bit1=u+、
 * bit2=v+、bit3=u-，置位 = 那一侧接续、不画）。生成器早就齐了，
 * 只是渲染端一直没走这条路。
 *
 * <p>材质派生层 {@code edge/<材质>/<样式>} 只有一张满框图 —— 要给 77 个材质
 * × 5 个样式再乘 16 张就是 +18000 张图，图集会从 8192×4096 涨到 16384×8192，
 * 光方块图集就要 500MB 显存，1.7.10 撑不住。所以连通这条路只能走全局层，
 * 材质派生层降级成"全局层缺失时的兜底"（见 {@code BlockB#edgeIconFor}）。
 *
 * <h3>一条边要不要让</h3>
 * 判据在 {@link DecorJoin#hasBorder}：邻居那一格只要有<b>任何样式</b>的边框，
 * 这条公共边就让开 —— 不管是虚线挨实线、角标挨警戒线。反过来说，
 * 只有邻格是"全空"时自己才画封口，这样一条线走到端点会收口，而不是秃着。
 *
 * <h3>0.24.1 的凹角缺口</h3>
 * 4 位掩码只能表达"这条边接不接"，表达不了"这个凹角要不要补一块"：
 * 补角的形状是<b>两条邻格带子的丁字接头</b>，而它落在<b>本格</b>的角上。
 * 拿十字举例 —— 中心格四邻全接，掩码 15，本来什么都不画；可四条手臂的带子
 * 各自齐头收在格边上，中心格四个角各空出一块（内缩 + 带宽）见方的小方块。
 *
 * <p>要不要补，取决于<b>对角那一格空不空</b>（对角有格子就不要补，那地方本来
 * 就该是连续的实心面）。所以按"边 4 位 + 角 4 位"出图是 47 张/组，
 * 而 ctm_edge 已经 20.6M 像素、方块图集就 8192×4096 —— ×3 直接撞墙。
 * 于是补角做成<b>独立的一层</b>：一格里哪几个角落要补，就把
 * {@code mask=0} 那张图的对应角裁出来（{@code c0..c3}）单独画一遍，
 * 渲染侧用面闸门（{@code FaceGate}）只放需要补的那几个面。
 * 每组多 4 张小图像素级无损的裁片，图集只涨 ~5%。
 *
 * <h3>{@link #layer} 是什么</h3>
 * 警戒线是两层互补斜纹、各乘一个颜色（一个图标只能乘一个顶点色）。
 * 第一层画完再画第二层时只能换图 —— 层号放在这里，
 * {@code getIcon} 才知道该给 A 层还是 B 层。其余样式只用第 0 层。
 */
public final class BorderIcons {

    /** 渲染期开关，只在 {@code BlockBRenderer} 的边框那一遍里打开。 */
    public static boolean active;

    /** 0 = 第一色层（A），1 = 第二色层（B）。只有警戒线用得到第二层。 */
    public static int layer;

    /**
     * 六个面在<b>图标空间</b>里 u / v 正方向对应的世界偏移。
     *
     * <p>这一张表是整套逐面判定的唯一来源：{@code maskOf} 用它算四边的接续位，
     * {@code cornerMaskOf} 用它算四个角的补角位，{@code MarkIcons} 也借它算标线的
     * 六面掩码。原来是各处写死几行 {@code pack4(hor(...), ...)}，和补角要用的
     * "哪条边"没有字面对应关系，两处各写一份必然有一天会写歪。
     *
     * <p><b>0.25.0 修正了三个面</b>（底、北、南）。原来的值是照着"从下往上看会
     * 左右镜像"推的，但那是<b>玩家视角</b>的镜像，不是 UV 的。以 1.7.10
     * {@code RenderBlocks} 的顶点表为准（每面四个 {@code addVertexWithUV} 的坐标与
     * {@code interpolateU/V} 参数逐个对照，见下表"依据"列）：
     *
     * <pre>
     *   面      顶点(u 最小处)             顶点(u 最大处)         ⇒ u+ 方向
     *   顶 YPos (minX,maxY,minZ) U(minX)  (maxX,maxY,maxZ) U(maxX)   +x 东
     *   底 YNeg (minX,minY,maxZ) U(minX)  (maxX,minY,minZ) U(maxX)   +x 东
     *   北 ZNeg (maxX,maxY,minZ) U(minX)  (minX,maxY,minZ) U(maxX)   -x 西
     *   南 ZPos (minX,maxY,maxZ) U(minX)  (maxX,maxY,maxZ) U(maxX)   +x 东
     *   西 XNeg (minX,maxY,minZ) U(minZ)  (minX,maxY,maxZ) U(maxZ)   +z 南
     *   东 XPos (maxX,minY,minZ) U(maxZ)  (maxX,minY,maxZ) U(minZ)   -z 北
     * </pre>
     *
     * <p>错这三个面时，"东边接续"会被塞进 bit1（u+）、于是裁掉<b>西</b>边那条带子 ——
     * 一整面东西向的长墙看不出问题（两边都接续，两个 bit 都置位），
     * 但<b>端头和拐角</b>会把线画在对面的那一侧。位序沿用生成器：
     * bit0 = v-、bit1 = u+、bit2 = v+、bit3 = u-。
     */
    private static final int[][] U = {
            {1, 0, 0},      // 底：u+ = 东
            {1, 0, 0},      // 顶：u+ = 东
            {-1, 0, 0},     // 北：u+ = 西
            {1, 0, 0},      // 南：u+ = 东
            {0, 0, 1},      // 西：u+ = 南
            {0, 0, -1}};    // 东：u+ = 北

    private static final int[][] V = {
            {0, 0, 1},      // 底：v+ = 南
            {0, 0, 1},      // 顶：v+ = 南
            {0, -1, 0},     // 北：v+ = 下
            {0, -1, 0},     // 南
            {0, -1, 0},     // 西
            {0, -1, 0}};    // 东

    /**
     * 一圈 18 个邻居的接续位，索引 = ((dy+1)*3 + (dz+1))*3 + (dx+1)。
     *
     * <p>为什么是 18 而不是 26：六个面的"角"都是<b>两条边</b>相交，而边要么都在
     * 水平面上（顶/底面），要么一条水平一条竖直（四个侧面）。所以同一竖直柱里
     * 斜着上下的那 8 个（dx、dz 都不为 0 且 dy 不为 0）永远用不到。
     */
    private static final int[] NB = new int[27];

    private static int cacheX = Integer.MIN_VALUE;
    private static int cacheY;
    private static int cacheZ;
    private static IBlockAccess cacheWorld;
    private static int cacheStyle;
    private static int cacheFlow;
    private static int cacheWidth;
    private static int cacheAlpha;
    /** 第五组：线画在哪一侧（外侧 / 居中 / 内侧），见 {@link DecorPos}。 */
    private static int cachePos;
    /** 六个面各自的 4 位接续掩码。 */
    private static final int[] cacheMask = new int[6];
    /** 内侧档专用：六个面各自的 4 位掩码，只有贴着"被围死空格"的边留 0（画）。 */
    private static final int[] cacheInnerMask = new int[6];
    /** 六个面各自的 4 位补角掩码（bit0=左上 bit1=右上 bit2=右下 bit3=左下）。 */
    private static final int[] cacheCorner = new int[6];
    /** 四个角各自该补哪几个面（一位一个面），渲染器直接拿去当 {@code FaceGate.mask}。 */
    private static final int[] cacheGate = new int[4];

    /**
     * 按面取图 —— {@code BlockB.getIcon(IBlockAccess, ...)} 在 {@link #active} 时走这里。
     * <p>返回 {@code empty} 而不是 null：null 会被 {@code getIconSafe} 换成 missingno。
     */
    public static IIcon iconFor(IBlockAccess world, int x, int y, int z, int side) {
        refresh(world, x, y, z);
        int style = cacheStyle;
        if (style <= 0 || style >= DecorData.STYLE_COUNT) {
            return MarkIcons.empty();
        }
        int f = side & 7;
        int mask = DecorPos.transform(cachePos, cacheMask[f], cacheInnerMask[f]);
        IIcon ic;
        if (style == DecorData.STYLE_HAZARD) {
            // 警戒线：双层互补斜纹 + 透明度档 + 滚动。只有它用得到 layer / alpha。
            ic = CtmEdge.hazard(layer == 1, mask, cacheWidth, cacheAlpha,
                    cacheFlow > 0 ? 1 : 0);
        } else {
            ic = CtmEdge.icon(style, mask, cacheFlow, cacheWidth);
        }
        if (ic == null) {
            return MarkIcons.empty();
        }
        // 居中档：掩码照旧，换成登记时成对的派生图（整张线图缩到格心的小框）。
        // 0.64 的 UV 缩放方案采到原图透明中心，已作废。
        return DecorPos.center(cachePos) ? CenterIcons.of(ic) : ic;
    }

    /**
     * 第 {@code corner} 个角要补的那几个面（一位一个面，可直接当 {@code FaceGate.mask}）。
     * <p>0 = 这一角谁都不用补 —— 渲染器据此完全跳过这一遍。
     */
    public static int cornerGate(int corner) {
        return (corner >= 0 && corner < 4) ? cacheGate[corner] : 0;
    }

    /** 第 {@code corner} 个角的补角图；缺图返回 null（那一角就留着缺口，不影响其余）。 */
    public static IIcon cornerIcon(int corner) {
        int style = cacheStyle;
        if (style <= 0 || style >= DecorData.STYLE_COUNT) {
            return null;
        }
        if (style == DecorData.STYLE_HAZARD) {
            return CtmEdge.corner(style, corner, cacheFlow, cacheWidth, cacheAlpha, layer == 1);
        }
        return CtmEdge.corner(style, corner, cacheFlow, cacheWidth, 0, false);
    }

    /** 这一遍有没有可用的图集（资源包没带就当没开，渲染器退回满框路径）。 */
    public static boolean ready() {
        return CtmEdge.ready() && MarkIcons.empty() != null;
    }

    /**
     * 第 {@code side} 个面在图标空间里 u+ / v+ 对应的世界方向（单位向量）。
     * <p>只读共享、不拷贝：调用方（{@code MarkIcons}）只读不写。
     * 存在的意义是"判据只留一份"—— 边框和标线的六面掩码必须用同一张表，
     * 否则同一面墙的边框和标线会各自朝一边收口。
     */
    public static int[] uDir(int side) {
        return U[side & 7];
    }

    /** 同 {@link #uDir}，v 轴。 */
    public static int[] vDir(int side) {
        return V[side & 7];
    }

    /**
     * 六面掩码 —— 由 {@link #U} / {@link #V} 和 18 邻缓存算出来。
     * <p>位序 bit0 = v-、bit1 = u+、bit2 = v+、bit3 = u-，置位 = 接续、不画。
     */
    private static int maskOf(int side) {
        int[] u = U[side];
        int[] v = V[side];
        return (nb(-v[0], -v[1], -v[2]) << 0)
                | (nb(u[0], u[1], u[2]) << 1)
                | (nb(v[0], v[1], v[2]) << 2)
                | (nb(-u[0], -u[1], -u[2]) << 3);
    }

    /**
     * 内侧档的六面掩码：置位 = 不画。默认 15（四面全让开），只有"对面是被围死的
     * 空格"的那几条边清零 —— 于是 3×3 里四邻格各画朝中心的一条边。
     * <p>位序仍走 {@link #U} / {@link #V} 那张表，避免侧面 / 底面把方向写反。
     */
    private static int innerMaskOf(int side) {
        int[] u = U[side];
        int[] v = V[side];
        int bits = (hole(-v[0], -v[1], -v[2]) << 0)
                | (hole(u[0], u[1], u[2]) << 1)
                | (hole(v[0], v[1], v[2]) << 2)
                | (hole(-u[0], -u[1], -u[2]) << 3);
        return 15 & ~bits;
    }

    /** 那条边对面是不是被围死的空格（边框层粒度，和 {@code nb()} 同判据）。 */
    private static int hole(int dx, int dy, int dz) {
        return DecorJoin.enclosedEmpty(cacheWorld, cacheX, cacheY, cacheZ,
                dx, dy, dz, true) ? 1 : 0;
    }

    /**
     * 六面的补角掩码：某一角要补 ⟺ <b>两条边都接续</b>且<b>对角那格是空的</b>。
     *
     * <p>为什么就是这个条件：两条边接续说明隔壁两格都在往这个角画带子，
     * 而带子在接续的那一侧齐头收口 —— 收口处那块见方的空白落在本格里。
     * 对角要是也有格子，那块空白本来就在实心面中间，补上去反而多一个斑点。
     */
    private static int cornerMaskOf(int side) {
        int[] u = U[side];
        int[] v = V[side];
        int m = 0;
        if (elbow(-u[0], -u[1], -u[2], -v[0], -v[1], -v[2])) {
            m |= 1;
        }
        if (elbow(u[0], u[1], u[2], -v[0], -v[1], -v[2])) {
            m |= 2;
        }
        if (elbow(u[0], u[1], u[2], v[0], v[1], v[2])) {
            m |= 4;
        }
        if (elbow(-u[0], -u[1], -u[2], v[0], v[1], v[2])) {
            m |= 8;
        }
        return m;
    }

    /** 两条边都接续、对角空 —— 见 {@link #cornerMaskOf}。 */
    private static boolean elbow(int ax, int ay, int az, int bx, int by, int bz) {
        return nb(ax, ay, az) != 0 && nb(bx, by, bz) != 0
                && nb(ax + bx, ay + by, az + bz) == 0;
    }

    private static int nb(int dx, int dy, int dz) {
        return NB[((dy + 1) * 3 + (dz + 1)) * 3 + (dx + 1)];
    }

    /**
     * 算并缓存这一格的样式参数、18 邻接续位、六面掩码与补角闸门。
     * <p>一次 {@code renderStandardBlockWithColorMultiplier} 会问六次 {@code getIcon}，
     * 不缓存就是六次 {@code getTileEntity} + 十八组邻居查询 ×6。
     */
    private static void refresh(IBlockAccess world, int x, int y, int z) {
        if (cacheX == x && cacheY == y && cacheZ == z) {
            return;
        }
        cacheX = x;
        cacheY = y;
        cacheZ = z;
        cacheWorld = world;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof IDecorHost) {
            IDecorHost h = (IDecorHost) te;
            int d = h.decorData();
            int e = h.extraData();
            cacheStyle = DecorData.style(d);
            cacheFlow = DecorExtra.flow(e);
            cacheWidth = DecorExtra.edgeWidth(e);
            cacheAlpha = DecorExtra.hazardAlpha(e);
            cachePos = h.posData();
        } else {
            cacheStyle = DecorData.STYLE_NONE;
            cachePos = DecorPos.OUTER;
            cacheFlow = 0;
            cacheWidth = DecorExtra.EDGE_W_STD;
            cacheAlpha = 0;
        }
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int idx = ((dy + 1) * 3 + (dz + 1)) * 3 + (dx + 1);
                    if (dx == 0 && dy == 0 && dz == 0) {
                        NB[idx] = 0;
                        continue;
                    }
                    // 竖直柱里斜着上下的 8 个永远用不到（见 NB 的说明）
                    if (dy != 0 && dx != 0 && dz != 0) {
                        NB[idx] = 0;
                        continue;
                    }
                    NB[idx] = DecorJoin.hasBorder(world, x + dx, y + dy, z + dz) ? 1 : 0;
                }
            }
        }
        if (cacheStyle <= 0 || cacheStyle >= DecorData.STYLE_COUNT) {
            // 没有边框：掩码全 0 也不会被读到，闸门必须清零 ——
            // 留着上一格的值会让渲染器白白多画一遍别人的补角。
            for (int s = 0; s < 6; s++) {
                cacheMask[s] = 0;
                cacheInnerMask[s] = 15;
                cacheCorner[s] = 0;
            }
            cacheGate[0] = cacheGate[1] = cacheGate[2] = cacheGate[3] = 0;
            return;
        }
        boolean noCorner = DecorPos.noCorner(cachePos);
        int[] g = new int[4];
        for (int s = 0; s < 6; s++) {
            cacheMask[s] = maskOf(s);
            // 内侧档要逐边问"对面是不是被围死的空格"，不能在 transform 里拿掩码瞎猜。
            // 只在玩家真的选了内侧时才查询，外侧 / 居中档零额外世界查询。
            cacheInnerMask[s] = DecorPos.inner(cachePos) ? innerMaskOf(s) : 15;
            // 居中档把带子缩到格心，补角块留在格角会脱节，屏蔽；
            // 内侧档保留：中心那一圈的四个转角靠对角格的补角块闭合。
            int cm = noCorner ? 0 : cornerMaskOf(s);
            cacheCorner[s] = cm;
            for (int k = 0; k < 4; k++) {
                if ((cm & (1 << k)) != 0) {
                    g[k] |= 1 << s;
                }
            }
        }
        cacheGate[0] = g[0];
        cacheGate[1] = g[1];
        cacheGate[2] = g[2];
        cacheGate[3] = g[3];
    }

    /** 换了一格就必须让缓存失效（HandlerMark / HandlerDecor / HandlerCopy 都会调）。 */
    public static void invalidate() {
        cacheX = Integer.MIN_VALUE;
    }

    private BorderIcons() {
    }
}
