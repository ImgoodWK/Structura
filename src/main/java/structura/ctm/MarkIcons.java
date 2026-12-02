package structura.ctm;

import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import structura.decor.DecorJoin;
import structura.decor.DecorMark;
import structura.decor.DecorPos;
import structura.decor.IDecorHost;
import structura.render.CenterIcons;
import net.minecraft.tileentity.TileEntity;

/**
 * 标线层：{@code [线宽][16 掩码]}。
 *
 * <h3>为什么是 16 张图而不是 4 张</h3>
 * 参考图里那些 L 形、T 形、十字形看着像三种图案，其实是<b>四条边各自开关</b>的
 * 16 种组合。一张图只能画一种组合，所以必需 16 张 —— 撑大没别的办法。
 * 好在每张只有一圈 3px 的带子，48 张 64×64 加起来才 0.2M 像素。
 *
 * <h3>位序和 {@code ctm_edge} 完全一致</h3>
 * {@code bit0 = v-}、{@code bit1 = u+}、{@code bit2 = v+}、{@code bit3 = u-}，
 * 且<b>位为 1 表示接续、不画</b>。沿用同一套的好处是：生成器、判定、渲染三处
 * 用同一组数字，不用在心里做第二次换算（换算是这类 bug 的主要来源）。
 *
 * <h3>为什么按面返回图标，而不是换 override</h3>
 * {@code renderStandardBlockWithColorMultiplier} 一次画六个面、六面共用一张
 * {@code overrideBlockTexture}。而标线的掩码<b>每个面都不一样</b>（顶面看水平邻居、
 * 北面看上下左右）。分面就只有两条路：自己发顶点（大板上已证明会黑），
 * 或者让原版按面去问 {@code Block.getIcon(IBlockAccess, x, y, z, side)} ——
 * 选后者，第二遍<b>清掉 override</b> 就行，一遍画完六面，零额外绘制。
 *
 * <h3>{@link #active} 为什么是静态字段</h3>
 * 渲染是同步的，只在 {@code BlockBRenderer} 的标线那一遍里"开 → 画 → 立刻关"。
 * 用 try/finally 保证异常也复位：漏复位会让<b>所有</b>建材的图标变成标线图，
 * 整个世界变成一片白框 —— 比黑屏还难查。
 */
public final class MarkIcons {

    /** [线宽][掩码]。没有的那档回退到标准线宽。 */
    private static final IIcon[][] ICONS =
            new IIcon[DecorMark.WIDTH_COUNT][16];

    /**
     * 全透明图。某个面不该画标线时用它顶掉，<b>不能返回 null</b> ——
     * {@code RenderBlocks.getIconSafe} 会把 null 换成 missingno，整面紫黑格子。
     */
    private static IIcon empty;

    /** 渲染期开关。只有 {@code BlockBRenderer} 会在标线那一遍里打开。 */
    public static boolean active;

    /**
     * 当前方块已经算过的结果，按坐标做一格缓存。
     * <p>必要：一次 {@code renderStandardBlockWithColorMultiplier} 会问
     * <b>六次</b> {@code getIcon}，不缓存就是六次 {@code getTileEntity} + 六组邻居查询。
     * 一个 chunk 四千格，乘以几十个 chunk，立刻就能看出卡顿。
     */
    private static int cacheX = Integer.MIN_VALUE;
    private static int cacheY;
    private static int cacheZ;
    private static int cacheMark;
    /** 第五组：线画在哪一侧（外侧 / 居中 / 内侧），见 {@link DecorPos}。 */
    private static int cachePos;
    /** 水平四向是否有同组 CTM 标线：bit0=北 bit1=东 bit2=南 bit3=西。 */
    private static int cacheHoriz;
    /** 垂直两向：bit0=下 bit1=上。 */
    private static int cacheVert;
    /** 内侧档专用：六个面各自的 4 位掩码，只有贴着"被围死空格"的边留 0（画）。 */
    private static final int[] cacheInnerMask = new int[6];

    public static void attach(int width, int mask, IIcon icon) {
        if (width < 0 || width >= ICONS.length || mask < 0 || mask > 15) {
            return;
        }
        ICONS[width][mask] = icon;
    }

    public static void attachEmpty(IIcon icon) {
        empty = icon;
    }

    public static IIcon empty() {
        return empty;
    }

    /** 取图。要的线宽没登记就退回标准档（资源包只带一档时也能跑）。 */
    public static IIcon icon(int width, int mask) {
        int w = (width >= 0 && width < ICONS.length) ? width : DecorMark.WIDTH_STD;
        int m = mask & 15;
        IIcon icon = ICONS[w][m];
        if (icon != null) {
            return icon;
        }
        return ICONS[DecorMark.WIDTH_STD][m];
    }

    public static boolean ready() {
        return ICONS[DecorMark.WIDTH_STD][0] != null;
    }

    /**
     * 这一格当前的标线数据；0 表示没有。
     * <p>用接口而不是 {@code TileDecor}：这样建筑师工艺的构建也能被问到
     * （虽然那边暂时不画标线，但判定逻辑不该假设宿主只有一种）。
     */
    public static int markAt(IBlockAccess world, int x, int y, int z) {
        if (world == null) {
            return 0;
        }
        TileEntity te = world.getTileEntity(x, y, z);
        return (te instanceof IDecorHost) ? ((IDecorHost) te).markData() : 0;
    }

    /**
     * 渲染期按面取图标 —— {@code BlockB.getIcon(IBlockAccess, ...)} 在
     * {@link #active} 时唯一会走的路。
     *
     * <p>把"读方块实体 + 看邻居 + 选档 + 选图"整条链子包在这里，是为了让缓存真正有效：
     * 六个面连续调用时只有第一次会查 {@code getTileEntity} 和四个邻居，
     * 之后命中 {@link #cacheX} 直接返回。
     */
    public static IIcon iconFor(IBlockAccess world, int x, int y, int z, int side) {
        refresh(world, x, y, z);
        int mark = cacheMark;
        if (DecorMark.off(mark)) {
            return empty;
        }
        // icon() 在"某档线宽缺这一张掩码"时会回退，回退也失败才返回 null。
        // 必须在这里兜住：null 会被 getIconSafe 换成 missingno，整面紫黑。
        int f = side & 7;
        int mask = DecorPos.transform(cachePos, maskOf(side, mark),
                cacheInnerMask[f], DecorMark.mode(mark) == DecorMark.MODE_CTM);
        IIcon ic = icon(DecorMark.width(mark), mask);
        if (ic == null) {
            return empty;
        }
        // 居中档：掩码照旧，换成派生的小框图。UV 缩放采到原图透明中心，已作废。
        return DecorPos.center(cachePos) ? CenterIcons.of(ic) : ic;
    }

    /**
     * 掩码那一半，剥出来给 {@link #iconFor} 用（已经 refresh 过，不再查世界）。
     *
     * <p><b>0.25.0：手动模式扩到六面，CTM 的六面表改为共享 {@link BorderIcons#uDir}。</b>
     * 原来 CTM 这里是六行写死的 {@code pack4(hor(...), ...)}，其中底、北、南三个面
     * 的 u 轴方向是反的 —— 一整面东西向长墙看不出来（两边都接续、两个 bit 都置位），
     * 但端头和拐角会把线画在对面那一侧。现在和边框共用同一张 UV 表，两边永远一致。
     */
    private static int maskOf(int side, int mark) {
        int mode = DecorMark.mode(mark);
        if (mode == DecorMark.MODE_SINGLE) {
            return 0;
        }
        if (mode == DecorMark.MODE_MANUAL) {
            // 手动位本来就按<b>图标空间</b>存：0=v- 上缘 / 1=u+ 右缘 / 2=v+ 下缘 / 3=u- 左缘，
            // 而贴图掩码是同一套位序、语义相反（置位 = 接续、不画）。所以六个面一个式子就够。
            // <p>
            // 也不再需要"底面镜像"那一次 swapU：原版底面的 UV 与顶面一致（u 沿 +x、v 沿 +z，
            // 见 BorderIcons.U 的推导表），当年那次交换是按"从下往上看会左右反"推的 ——
            // 那是玩家视角的镜像，不是 UV 的镜像。
            return DecorMark.maskOfEdges(mark);
        }
        if (mode != DecorMark.MODE_CTM) {
            return 15;
        }
        int[] u = BorderIcons.uDir(side);
        int[] v = BorderIcons.vDir(side);
        return pack4(line(-v[0], -v[1], -v[2]), line(u[0], u[1], u[2]),
                line(v[0], v[1], v[2]), line(-u[0], -u[1], -u[2]));
    }

    /**
     * 沿世界方向 {@code (dx,dy,dz)} 那一侧有没有接续 —— 与 {@code BorderIcons#maskOf}
     * 的 {@code nb(...)} 同构，只是这边查的是"水平四向 / 垂直两向"两个位图。
     */
    private static int line(int dx, int dy, int dz) {
        if (dy < 0) {
            return vert(0);
        }
        if (dy > 0) {
            return vert(1);
        }
        if (dz < 0) {
            return hor(0);
        }
        if (dx > 0) {
            return hor(1);
        }
        if (dz > 0) {
            return hor(2);
        }
        if (dx < 0) {
            return hor(3);
        }
        return 0;
    }

    /** 水平邻居位：0 北 / 1 东 / 2 南 / 3 西。 */
    private static int hor(int i) {
        return (cacheHoriz >>> i) & 1;
    }

    /** 垂直邻居位：0 下 / 1 上 —— 只有侧面的上下两条边用得到。 */
    private static int vert(int i) {
        return (cacheVert >>> i) & 1;
    }

    /**
     * 内侧档的六面掩码：置位 = 不画，只有对面是被围死的空格才清零。
     * <p>和 {@link BorderIcons#innerMaskOf} 同一套 U/V 表、同一个判据，只是这里
     * 用标线层的粒度（{@code hasAnyLine}）问邻格。
     */
    private static int innerMaskOf(IBlockAccess world, int side) {
        int[] u = BorderIcons.uDir(side);
        int[] v = BorderIcons.vDir(side);
        int bits = (hole(world, -v[0], -v[1], -v[2]) << 0)
                | (hole(world, u[0], u[1], u[2]) << 1)
                | (hole(world, v[0], v[1], v[2]) << 2)
                | (hole(world, -u[0], -u[1], -u[2]) << 3);
        return 15 & ~bits;
    }

    private static int hole(IBlockAccess world, int dx, int dy, int dz) {
        return DecorJoin.enclosedEmpty(world, cacheX, cacheY, cacheZ,
                dx, dy, dz, false) ? 1 : 0;
    }

    /** 四个 0/1 组成一个掩码，第一个参数落在最低位。 */
    private static int pack4(int b0, int b1, int b2, int b3) {
        return (b0 & 1) | ((b1 & 1) << 1) | ((b2 & 1) << 2) | ((b3 & 1) << 3);
    }

    /**
     * 算并缓存"这一格周围有没有可以接上的边"。
     *
     * <p><b>0.23.0 起不再是"只认 CTM 标线"</b>。原来只认 {@code MODE_CTM}，
     * 于是标线走到一格「角标 / 警戒线 / 单格」旁边就自己收口，两格之间留一道
     * 双线或断口 —— 玩家原话是"CTM 只能配一种线条，不能兼容角标警戒线"。
     * 现在只要邻居那条边上有东西（任何样式的边框、任何模式的标线），就算接续：
     * 边框自己会画那一笔，标线让开才是对的。
     */
    private static void refresh(IBlockAccess world, int x, int y, int z) {
        if (cacheX == x && cacheY == y && cacheZ == z) {
            return;
        }
        cacheX = x;
        cacheY = y;
        cacheZ = z;
        cacheMark = markAt(world, x, y, z);
        cachePos = DecorPos.OUTER;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof IDecorHost) {
            cachePos = ((IDecorHost) te).posData();
        }
        int h = 0;
        if (hasBorder(world, x, y, z - 1)) h |= 1;      // 北
        if (hasBorder(world, x + 1, y, z)) h |= 2;      // 东
        if (hasBorder(world, x, y, z + 1)) h |= 4;      // 南
        if (hasBorder(world, x - 1, y, z)) h |= 8;      // 西
        cacheHoriz = h;
        int v = 0;
        if (hasBorder(world, x, y - 1, z)) v |= 1;      // 下
        if (hasBorder(world, x, y + 1, z)) v |= 2;      // 上
        cacheVert = v;
        for (int s = 0; s < 6; s++) {
            cacheInnerMask[s] = 15;
        }
        // 单格 / 手动标线不参与连通判定，innerMask 也用不上；只有 CTM 档才查询。
        if (DecorPos.inner(cachePos)
                && DecorMark.mode(cacheMark) == DecorMark.MODE_CTM) {
            for (int s = 0; s < 6; s++) {
                cacheInnerMask[s] = innerMaskOf(world, s);
            }
        }
    }

    /**
     * 这一格在那条边上"有没有东西" —— 判据在 {@link DecorJoin#hasAnyLine}，
     * 边框层和标线层共用同一份，不许在这里再写一遍。
     *
     * <p>标线用"任何线都算"的粒度是有意的：边框自己会在那条边上画一笔，
     * 标线让开才不会双线；反过来边框那边的粒度是 {@link DecorJoin#hasBorder}，
     * 旁边只有标线时它<b>不让</b>，负责补上那缺的一笔。两边的分工写在 DecorJoin 里。
     */
    private static boolean hasBorder(IBlockAccess world, int x, int y, int z) {
        return DecorJoin.hasAnyLine(world, x, y, z);
    }

    /**
     * 给工具用的诊断：这一格顶面的掩码，以及四个方向各自接上了什么。
     * <p>存在的理由很实在 —— 「这格没线」有三种完全不同的成因
     * （没有数据 / 掩码 15 四边全接续 / 图缺失），肉眼分不出来，
     * 点一下就把答案打在聊天栏里。
     */
    public static String describe(IBlockAccess world, int x, int y, int z) {
        return describe(world, x, y, z, false);
    }

    /**
     * 假设这一格<b>马上要变成 CTM</b>，算出来它会画什么。
     * <p>工具点完那一瞬间数据还在路上（包要回服务端才算数），用这一版
     * 才能告诉玩家"你这一下之后会看到几条边"。
     */
    public static String describeNew(IBlockAccess world, int x, int y, int z) {
        return describe(world, x, y, z, true);
    }

    private static String describe(IBlockAccess world, int x, int y, int z, boolean assumeCtm) {
        int mark = markAt(world, x, y, z);
        if (!assumeCtm && DecorMark.off(mark)) {
            return "无标线数据";
        }
        int mode = assumeCtm ? DecorMark.MODE_CTM : DecorMark.mode(mark);
        String name = mode == DecorMark.MODE_CTM ? "CTM"
                : (mode == DecorMark.MODE_SINGLE ? "单格" : "手动");
        if (mode != DecorMark.MODE_CTM) {
            return name + "（不参与连通判定）";
        }
        int m = 0;
        StringBuilder dirs = new StringBuilder();
        String[] names = {"北", "东", "南", "西"};
        int[] dx = {0, 1, 0, -1};
        int[] dz = {-1, 0, 1, 0};
        for (int i = 0; i < 4; i++) {
            if (hasBorder(world, x + dx[i], y, z + dz[i])) {
                m |= 1 << i;
                if (dirs.length() > 0) {
                    dirs.append(' ');
                }
                dirs.append(names[i]);
            }
        }
        String tail = m == 15 ? "· 四边全接续，本格不画线（这就是「没有线」的成因）"
                : (dirs.length() == 0 ? "· 四邻皆空，满框" : "· 接续 " + dirs);
        return name + " 顶面掩码 " + m + " " + tail;
    }

    /** 换了一格就必须让缓存失效 —— 否则拿着上一格的邻居位去画这一格。 */
    public static void invalidate() {
        cacheX = Integer.MIN_VALUE;
    }

    private MarkIcons() {
    }
}
