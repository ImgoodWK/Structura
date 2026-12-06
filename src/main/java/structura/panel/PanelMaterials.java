package structura.panel;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.util.IIcon;

/**
 * 定制板的"材质表"——哪些方块能真发光、材质本体要不要从边上裁一圈（0.76.0）。
 *
 * <h3>为什么发光要单独一张图标</h3>
 * labPBR 的自发光写在 {@code _s} 贴图的 alpha 里，而 {@code _s} 是<b>按图标名
 * 一对一</b>配上去的（{@code foo.png} ↔ {@code foo_s.png}）。同一个 albedo 不可能
 * 既配哑光 {@code _s} 又配自发光 {@code _s}，所以发光版必须另存一个名字
 * （{@code foo_glow.png} / {@code foo_glow_s.png}）。图集里多占一格，这是硬代价。
 *
 * <p>没登记发光图标的材质，GUI 里勾了"发光"只走顶点提亮兜底 —— 看着亮，但没有
 * bloom，夜里也不真的照亮周围。这条要在 tooltip 里说明，见 {@link ItemBlockCustomPanel}。
 *
 * <h3>inset 是干嘛的</h3>
 * 汉麻装饰板自己就带一圈边框，把它整张贴进格子里会出现"框里套框"。所以给这类
 * 带边框的材质记一个 inset（4px = 0.0625 UV），取样时从四周各裁掉这么多。
 * 普通建材/原版方块 inset = 0，等于整张铺满。
 */
public final class PanelMaterials {

    /** 键：{@code 方块注册名|meta}。 */
    private static final Map<String, IIcon> GLOW = new HashMap<String, IIcon>();
    private static final Map<String, Float> INSET = new HashMap<String, Float>();

    /** 汉麻装饰板自带 2px 框 + 2px 倒角，取样时要让过去。 */
    public static final float PANEL_INSET = 4.0F / 64.0F;

    private PanelMaterials() {
    }

    private static String key(String blockName, int meta) {
        return (blockName == null ? "" : blockName) + "|" + meta;
    }

    public static void put(String blockName, int meta, IIcon glowIcon, float inset) {
        String k = key(blockName, meta);
        if (glowIcon != null) {
            GLOW.put(k, glowIcon);
        }
        INSET.put(k, Float.valueOf(inset));
    }

    /** 发光图标；没有就是 null（= 该材质不支持真发光）。 */
    public static IIcon glowIcon(String blockName, int meta) {
        return GLOW.get(key(blockName, meta));
    }

    /** 取样内缩（UV 单位）。没登记的材质按 0 处理。 */
    public static float inset(String blockName, int meta) {
        Float f = INSET.get(key(blockName, meta));
        return f == null ? 0.0F : f.floatValue();
    }

    /** 资源重载时图集换了实例，必须重登。由 {@link BlockCustomPanel#registerBlockIcons} 调。 */
    public static void clear() {
        GLOW.clear();
        INSET.clear();
    }
}
