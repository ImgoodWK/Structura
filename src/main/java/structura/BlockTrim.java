package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

/**
 * 建筑线脚 —— 踢脚线、顶角线、压条、护角。
 *
 * <h3>为什么建材 mod 一定要有这个东西</h3>
 * 一面墙从"能用"到"像盖出来的"，差别几乎全在过渡件：地面和墙的交界要有踢脚线，
 * 墙面和天花板的交界要有顶角线，两段材料的接缝要有压条，外露的墙角要有护角。
 * 只堆方块的话，所有面都是硬碰硬的 90°，再好的材质也读作"贴图贴在盒子上"。
 *
 * <h3>为什么一个方块装四种形状</h3>
 * 它们共用同一张<b>中性型材</b>贴图，颜色完全由调色台给 —— 所以不需要
 * "大理石踢脚线"和"不锈钢踢脚线"两个方块，只需要一个踢脚线方块加一次染色。
 * 形状靠方块的<b>实例</b>区分（每个形状注册一个），朝向靠 metadata（0..3 水平四面）。
 *
 * <h3>朝向怎么定的</h3>
 * metadata 记的是<b>墙在哪一侧</b>，不是"线脚朝哪"：
 * {@code meta = side ^ 1}，{@code side} 是玩家点中的那个面。
 * 这样"右键墙面 → 线脚贴着那面墙生成"是自洽的，不用再做一次方向推断。
 */
public class BlockTrim extends BlockB {

    /** 四种形状。下标即注册顺序，也进语言键。 */
    public static final int SHAPE_BASE = 0;
    public static final int SHAPE_CROWN = 1;
    public static final int SHAPE_STRIP = 2;
    public static final int SHAPE_CORNER = 3;
    public static final int SHAPE_COUNT = 4;

    /** 四种形状共用一张型材图（中性灰白，靠调色台出颜色）。 */
    public static final String TEX = "trim_profile";

    private final int shape;

    public BlockTrim(String unlocalizedName, int shape) {
        this(unlocalizedName, shape, TEX);
    }

    /**
     * @param tex 型材贴图前缀。默认那张是中性灰白金属，颜色全靠调色台给；
     *            灯管用另一张自发光贴图，其余逻辑完全一样（都是贴墙的条）。
     */
    public BlockTrim(String unlocalizedName, int shape, String tex) {
        super(unlocalizedName, new String[]{tex}, Material.iron, 4.0F, 16.0F, true, false);
        this.shape = shape;
    }

    public int shape() {
        return shape;
    }

    @Override
    public int getRenderType() {
        return StructuraRender.TRIM;
    }

    /**
     * 玩家点中的面决定线脚贴哪面墙。
     * <p>{@code side ^ 1} 是"对面"：点北面（2）→ 方块在更北处 → 它南侧是墙 → meta 3。
     * 上下两面（0/1）没有墙可贴，退回北。
     */
    @Override
    public int onBlockPlaced(World world, int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ, int meta) {
        if (side >= 2 && side <= 5) {
            return side ^ 1;
        }
        return 2;
    }

    /** metadata 在这里是朝向（2..5），不是变种 —— 掉落必须原样保留，否则一挖就转向。 */
    @Override
    public int damageDropped(int meta) {
        return meta;
    }

    /** 薄片方块：不满一格，不能当实心块参与面剔除，否则贴着它的墙会少一面。 */
    @Override
    public boolean func_149730_j() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        // 每种朝向都能自己摆，但创造栏只列一个默认朝向就够了
        list.add(new ItemStack(item, 1, 2));
    }

    /** 不使用材质自带的边框层（这里不画那种边框），省掉一批不存在的图。 */
    @Override
    protected boolean hasEdgeLayers() {
        return false;
    }
}
