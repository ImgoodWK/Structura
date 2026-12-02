package structura.ctm;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import net.minecraft.block.Block;
import net.minecraft.util.IIcon;

/**
 * CTM 材质登记表：哪些材质方块可以被建筑师工艺当作"带边框的连通材质"来铺。
 * <p>
 * 每个 (方块, meta) 对应 16 个变体图标（4 位连通掩码）。位序是<b>贴图空间</b>的，
 * 不是世界方向：
 * <pre>
 *   bit0 = v-（贴图上方 / 图像第一行）
 *   bit1 = u+（贴图右侧）
 *   bit2 = v+（贴图下方）
 *   bit3 = u-（贴图左侧）
 * </pre>
 * 位置位 = 该侧"接续"，变体图里那一侧<b>不画</b>边框；清零 = 断开，画边框。
 * 贴图空间的侧怎么对应世界方向，见 {@link CtmHook} 里的两张表。
 */
public final class CtmRegistry {

    /** 有 CTM 变体图的材质名。由 gen_ctm_variants.py 生成，两边必须一致。 */
    private static final Set<String> NAMES = new HashSet<String>();

    static {
        NAMES.add("brushed_steel");
        NAMES.add("concrete");
        NAMES.add("carbon_panel");
        NAMES.add("marble");
    }

    /** Block -> [meta] -> 16 个变体 */
    private static final Map<Block, IIcon[][]> ICONS = new HashMap<Block, IIcon[][]>();

    public static boolean enabled(String texName) {
        return NAMES.contains(texName);
    }

    public static Set<String> names() {
        return NAMES;
    }

    public static void attach(Block block, int meta, IIcon[] variants) {
        if (variants == null || variants.length != 16) {
            return;
        }
        IIcon[][] all = ICONS.get(block);
        if (all == null || all.length <= meta) {
            IIcon[][] grown = new IIcon[meta + 1][];
            if (all != null) {
                System.arraycopy(all, 0, grown, 0, all.length);
            }
            all = grown;
            ICONS.put(block, all);
        }
        all[meta] = variants;
    }

    /** 没登记就是 null —— 调用方据此原样放过，行为不变。 */
    public static IIcon[] variants(Block block, int meta) {
        if (block == null) {
            return null;
        }
        IIcon[][] all = ICONS.get(block);
        if (all == null || meta < 0 || meta >= all.length) {
            return null;
        }
        return all[meta];
    }

    public static boolean has(Block block, int meta) {
        return variants(block, meta) != null;
    }

    private CtmRegistry() {}
}
