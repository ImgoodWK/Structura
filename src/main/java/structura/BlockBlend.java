package structura;

import net.minecraft.block.material.Material;
import net.minecraft.util.IIcon;

/**
 * 材质过渡件 —— 两种材质交界处的一条渐变带。
 *
 * <h3>为什么需要它</h3>
 * 建筑里最扎眼的缺陷是"材料硬切换"：这半面是大理石、那半面是拉丝钢，
 * 中间一条笔直的缝。真实的做法是让两种材料在交界处<b>咬合</b>——
 * 拉毛、勾缝、或者干脆做成渐变。这个方块就是那条咬合带。
 *
 * <h3>为什么不装方块实体</h3>
 * 试过"运行时随便挑两种材质配对"，但需要方块实体、需要同步、还要一条
 * "怎么指定第二种材质"的交互，代价远大于收益。改成<b>铸造时就定死一对</b>：
 * 一种过渡就是一个方块，{@code metadata} 只管"过渡到第几档"（0..7）。
 * 用哪对材质不够，注册表里加一行就有 —— 而常见搭配本来就那几种。
 *
 * <h3>八档是怎么长出来的</h3>
 * 竖直切成 8 条，每条按一张固定的抖动顺序表决定用 A 还是 B。相邻条交错，
 * 分界线因此是<b>锯齿状</b>的而不是一条直线 —— 这正是"咬合"的观感。
 * 档位越高，B 占的条越多。
 */
public class BlockBlend extends BlockB {

    /** 8 条带子的抖动顺序：把"谁先变成 B"打散，避免整体从左往右推。 */
    public static final int[] ORDER = {0, 4, 2, 6, 1, 5, 3, 7};

    /** 档位数。 */
    public static final int STEPS = 8;

    public BlockBlend(String unlocalizedName, String texA, String texB,
                      Material material, float hardness, float resistance, boolean metalSound) {
        super(unlocalizedName, new String[]{texA, texB}, material, hardness, resistance, metalSound, false);
    }

    @Override
    public int getRenderType() {
        return StructuraRender.BLEND;
    }

    /** A 材质（档位 0 的一面）。 */
    public IIcon iconA() {
        return icons0();
    }

    /** B 材质（档位 7 的一面）。 */
    public IIcon iconB() {
        return icons1();
    }

    private IIcon icons0() {
        IIcon[] all = variantIcons();
        return all != null && all.length > 0 ? all[0] : null;
    }

    private IIcon icons1() {
        IIcon[] all = variantIcons();
        return all != null && all.length > 1 ? all[1] : null;
    }

    /** metadata 是过渡档位，不是变种 —— 掉落要原样保留。 */
    @Override
    public int damageDropped(int meta) {
        return meta % STEPS;
    }

    @Override
    public IIcon getIcon(int side, int meta) {
        IIcon a = iconA();
        return a != null ? a : super.getIcon(side, meta);
    }

    @Override
    public boolean func_149730_j() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    /** 创造栏列出全部 8 档，直接能挑到想要的分界位置。 */
    @Override
    @SuppressWarnings("unchecked")
    public void getSubBlocks(net.minecraft.item.Item item,
                             net.minecraft.creativetab.CreativeTabs tab,
                             java.util.List list) {
        for (int i = 0; i < STEPS; i++) {
            list.add(new net.minecraft.item.ItemStack(item, 1, i));
        }
    }

    /** 不使用材质自带的边框层（这里不画那种边框），省掉一批不存在的图。 */
    @Override
    protected boolean hasEdgeLayers() {
        return false;
    }
}
