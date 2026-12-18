package structura.carve;

import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.util.IIcon;

import structura.Structura;

/**
 * 法线凹 / 凸用的中性灰膜。
 *
 * <p>光影按反照图的名字去找同目录的 {@code _n}。耗材的图标带着自己的法线，
 * 换不掉，所以这一层必须是自己的图：反照图是中性灰，凹凸写在配套法线里。
 * 登记必须走方块图集，和 {@link CarveInk} 同一个理由。
 *
 * <p>遮罩 8 档、圆角半径 8 档，凹凸各一套。直角时半径下标按 0 取。
 * 贴图由 {@code gen_carve_norm.py} 生成，改坡度要重跑脚本。
 */
public final class CarveNorm {

    /** 遮罩档 × 半径档。 */
    private static final IIcon[] RECESS = new IIcon[CarveShape.MASK_COUNT * CarveShape.RADIUS_COUNT];
    private static final IIcon[] RISE = new IIcon[CarveShape.MASK_COUNT * CarveShape.RADIUS_COUNT];

    private CarveNorm() {
    }

    /** 每轮纹理加载都登记。图集每轮先清空再问，不能用布尔守卫。 */
    public static void register(IIconRegister reg) {
        String base = Structura.MODID + ":carve/";
        for (int mask = 0; mask < CarveShape.MASK_COUNT; mask++) {
            for (int radius = 0; radius < CarveShape.RADIUS_COUNT; radius++) {
                int i = index(mask, radius);
                RECESS[i] = reg.registerIcon(base + name(false, mask, radius));
                RISE[i] = reg.registerIcon(base + name(true, mask, radius));
            }
        }
    }

    /**
     * 这一档的膜。没拼进图集就返回 null，调用方只画耗材、不盖空图。
     */
    public static IIcon film(boolean rise, int maskIdx, int radiusIdx) {
        IIcon[] table = rise ? RISE : RECESS;
        int i = index(maskIdx, radiusIdx);
        IIcon ic = table[i];
        if (ic == null) {
            return null;
        }
        String name = ic.getIconName();
        if (name == null || name.contains("missingno")) {
            return null;
        }
        if (ic.getMaxU() <= ic.getMinU()) {
            return null;
        }
        return ic;
    }

    private static int index(int maskIdx, int radiusIdx) {
        int m = maskIdx & 7;
        int r = radiusIdx & 7;
        return m * CarveShape.RADIUS_COUNT + r;
    }

    /** {@code norm_r} 凹、{@code norm_p} 凸，后面是遮罩像素和半径像素。 */
    static String name(boolean rise, int maskIdx, int radiusIdx) {
        return (rise ? "norm_p_" : "norm_r_")
                + CarveShape.maskPx(maskIdx) + "_"
                + CarveShape.radiusPx(radiusIdx);
    }
}
