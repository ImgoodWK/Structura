package structura.carve;

import net.minecraft.util.IIcon;
import net.minecraft.client.renderer.texture.IIconRegister;

/**
 * 纯白图标 —— 给"只靠顶点色着色、不要贴图花纹"的那几层当画布（0.91.6）。
 *
 * <h3>为什么需要它</h3>
 * {@code RenderBlocks.renderFaceXxx} <b>一定</b>带 UV、一定乘一张贴图的颜色。
 * 想把"顶点色"原样画到屏幕上（文字笔画就是一整片纯色），就必须让贴图那一项等于 1 ——
 * 也就是一张 16×16 全白、不透明的图。{@code textures/blocks/carve/solid.png}。
 *
 * <h3>为什么登记在 {@link structura.BlockB#registerBlockIcons} 里</h3>
 * 和 {@link CarveShade} 同一个理由：{@code Item#registerIcons} 拿到的是 <b>items 图集</b>，
 * 而渲染时绑的是 {@code locationBlocksTexture}。登记到错的图集 = UV 落到无关位置。
 *
 * <p>这里<b>必须每轮都登记</b>（{@code TextureMap.func_110573_f()} 每轮先 clear 再问），
 * 而且<b>不能用布尔守卫</b>。见 {@code CarveShade#register} 里那段结论。
 */
public final class CarveInk {

    /** 16×16 全白不透明。 */
    private static final String NAME = "structura:carve/solid";

    private static IIcon solid;

    /** UV 退化（精灵没拼进图集）只喊一次。 */
    private static boolean saidBad;

    private CarveInk() {
    }

    /** 每轮纹理加载都会调一次 —— 无条件登记。 */
    public static void register(IIconRegister reg) {
        solid = reg.registerIcon(NAME);
    }

    /**
     * 拿白图标 —— <b>没拼进图集就返回 null</b>。
     *
     * <p>没拼进去的精灵 {@code getMinU/getMaxU} 恒 0，八个顶点采同一个纹素，
     * 整片被涂成那个纹素的颜色。调用方必须在拿不到时退回"用材质图当画布"，
     * 也就是"字是暗一档的料"，而不是"字是一块纯色"。
     */
    public static IIcon solid() {
        IIcon ic = solid;
        if (ic == null) {
            return null;
        }
        // 图找不到时 registerIcon 给的是 missingno（紫黑格子），它的 UV 是满的，
        // 只查 UV 跨度会放过它 —— 那时字会变成一串紫黑花纹。名字里认一下。
        String name = ic.getIconName();
        if (name == null || name.contains("missingno")) {
            if (!saidBad) {
                saidBad = true;
                cpw.mods.fml.common.FMLLog.info("[Structura] 白图标缺失（registerIcon 拿到 "
                        + name + "），文字改用材质图着深色：textures/blocks/carve/solid.png");
            }
            return null;
        }
        if (ic.getMaxU() > ic.getMinU() && ic.getMaxV() >= ic.getMinV()) {
            return ic;
        }
        if (!saidBad) {
            saidBad = true;
            cpw.mods.fml.common.FMLLog.info("[Structura] 白图标没拼进图集，文字改用材质图着深色："
                    + ic.getIconName() + " 尺寸=" + ic.getIconWidth() + "x" + ic.getIconHeight()
                    + " UV=[" + ic.getMinU() + ".." + ic.getMaxU() + "]");
        }
        return null;
    }
}
