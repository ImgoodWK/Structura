package structura.decor;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;

/**
 * 接续判据：相邻两格之间那条公共边，能不能连上。
 *
 * <h3>为什么要单独一个类</h3>
 * 0.23.x 之前这套判定在 {@code MarkIcons.hasBorder} 和 {@code BorderIcons.joins} 里
 * <b>各写了一份</b>，而且两份不一样：前者认"任何样式 + 任何标线"，后者只认
 * 警戒线 + 标线。后果就是玩家说的「CTM 只支持一种线条，不能兼容角标、虚线」——
 * 一格虚线挨着一格实线，两边都不认对方，各自收口，接缝处出现双线或断口。
 *
 * <p>判据只该有一份。这里给出两个粒度，两个逐面层各取所需：
 * <ul>
 *   <li>{@link #hasBorder} —— 这一格有没有<b>边框</b>（样式 1~6 任何一种）；</li>
 *   <li>{@link #hasAnyLine} —— 这一格有没有<b>任何</b>线（边框或标线）。</li>
 * </ul>
 *
 * <h3>为什么边框层只看边框、不看标线</h3>
 * 两层同时挨着时不能让"双让"发生 —— 那会在接缝处留下一道谁都不画的缝，
 * 也就是断口。所以定死优先级：<b>边框优先，标线让开</b>。
 * <ul>
 *   <li>标线层用 {@link #hasAnyLine}：旁边只要有东西（边框或标线）就让，
 *       因为边框自己会在那条边上画一笔；</li>
 *   <li>边框层用 {@link #hasBorder}：旁边<b>只有标线</b>时不让 —— 标线已经让了，
 *       这条边正缺一笔，边框补上才是连通的。</li>
 * </ul>
 * 两层都按这个规则跑，接缝处恰好画一次，既不双线也不断口。
 */
public final class DecorJoin {

    /**
     * 这一格有没有边框（样式 1 直线 / 2 虚线 / 3 双线 / 4 内嵌 / 5 角标 / 6 警戒线）。
     * <p>不看线宽、不看颜色、不看流动档：一条边要不要让开只跟"那儿有没有一笔"有关。
     */
    public static boolean hasBorder(IBlockAccess world, int x, int y, int z) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IDecorHost)) {
            return false;
        }
        return DecorData.style(((IDecorHost) te).decorData()) != DecorData.STYLE_NONE;
    }

    /**
     * 这一格有没有任何线 —— 边框，或者标线。
     *
     * <p>标线要分模式看：{@code CTM} 与 {@code 单格} 一定有线；
     * {@code 手动} 只有真的点过边（{@code edges != 0}）才算，
     * 否则一格"开了手动但一条边都没画"的方块会让邻居平白收口。
     */
    public static boolean hasAnyLine(IBlockAccess world, int x, int y, int z) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IDecorHost)) {
            return false;
        }
        IDecorHost h = (IDecorHost) te;
        if (DecorData.style(h.decorData()) != DecorData.STYLE_NONE) {
            return true;
        }
        int m = h.markData();
        if (DecorMark.off(m)) {
            return false;
        }
        return DecorMark.mode(m) != DecorMark.MODE_MANUAL || DecorMark.edges(m) != 0;
    }

    /**
     * 内侧档的逐边判据：{@code (x,y,z)} 朝 {@code (dx,dy,dz)} 那一格是不是
     * "<b>被围死的空格</b>" —— 那格自己没有线，而它的四个正交邻格全都有线。
     *
     * <p>3×3 九格里给外围八格加线时，中心格满足这个条件：四邻格各画朝中心
     * 的一条边，正好围出中心那一格的一圈。八格彼此之间的公共边对面是有线的格，
     * 外轮廓对面是没被围住的空格，两者都不满足，因此不会画。
     *
     * <p>{@code borderOnly=true} 用于边框 / 警戒线层（和 {@link #hasBorder} 同粒度），
     * false 用于标线层（和 {@link #hasAnyLine} 同粒度）。两层各问各的，避免
     * "边框让、标线也让"的断口。
     */
    public static boolean enclosedEmpty(IBlockAccess world, int x, int y, int z,
                                        int dx, int dy, int dz, boolean borderOnly) {
        int tx = x + dx;
        int ty = y + dy;
        int tz = z + dz;
        if (has(world, tx, ty, tz, borderOnly)) {
            return false; // 对面那格自己就有线：这是公共边，不是空腔边缘
        }
        if (dy == 0) {
            // 水平方向：除了本格（= -d）之外，空格的另外三个正交邻格。
            int px = -dz;
            int pz = dx;
            return has(world, tx + dx, ty, tz + dz, borderOnly)
                    && has(world, tx + px, ty, tz + pz, borderOnly)
                    && has(world, tx - px, ty, tz - pz, borderOnly)
                    && has(world, x, y, z, borderOnly);
        }
        // 竖直方向：除了本格（= -dy）之外，空格的另外五个正交邻格。
        return has(world, tx, ty + dy, tz, borderOnly)
                && has(world, tx + 1, ty, tz, borderOnly)
                && has(world, tx - 1, ty, tz, borderOnly)
                && has(world, tx, ty, tz + 1, borderOnly)
                && has(world, tx, ty, tz - 1, borderOnly)
                && has(world, x, y, z, borderOnly);
    }

    private static boolean has(IBlockAccess world, int x, int y, int z, boolean borderOnly) {
        return borderOnly ? hasBorder(world, x, y, z) : hasAnyLine(world, x, y, z);
    }

    private DecorJoin() {
    }
}
