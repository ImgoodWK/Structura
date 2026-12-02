package structura.render;

import java.util.Map;
import java.util.WeakHashMap;

import net.minecraft.util.IIcon;

/**
 * 位置档"居中"用的贴图查表：原图 IIcon → 派生出的居中版 IIcon。
 *
 * <h3>为什么不再用 LinePosIcon 缩放 UV</h3>
 * 边框 / 标线的线带只画在 64px 图的四边，中心 32×32 全透明（实测 alpha 全 0）。
 * {@code LinePosIcon} 把面坐标缩到 [4,12] 采的正是那块透明区，所以 0.64.x 的
 * "中"档什么都不显示。仿射 UV 只能取原图的一段连续区间，没法同时把四条边
 * 搬到格心 —— 必须另出一套图（见 {@code gen_center_textures.py}）。
 *
 * <h3>怎么派生</h3>
 * 原图整张缩到 32×32 再贴回 64×64 正中的透明画布。线带于是落在小框四边，
 * 16 掩码语义、样式、动画帧、警戒线透明度档全部原样保留，只是位置挪了。
 *
 * <p>登记在 {@link structura.BlockB#registerBlockIcons} 里和原图成对完成，
 * 用 WeakHashMap 避免阻止 IIcon 被回收。找不到派生图时回退原图 —— 最坏是
 * 画成外侧，不会 missingno 或紫黑。
 */
public final class CenterIcons {

    private static final Map<IIcon, IIcon> CENTER =
            new WeakHashMap<IIcon, IIcon>();

    public static void put(IIcon base, IIcon centered) {
        if (base != null && centered != null) {
            CENTER.put(base, centered);
        }
    }

    /** 取居中版；没登记过就原样返回（外侧画法），绝不返回 null。 */
    public static IIcon of(IIcon base) {
        if (base == null) {
            return null;
        }
        IIcon c = CENTER.get(base);
        return c != null ? c : base;
    }

    private CenterIcons() {
    }
}
