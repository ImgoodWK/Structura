package structura;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

/**
 * 表面覆板 —— 贴在任意方块某一面上的 {@code 1/16} 薄片。
 *
 * <h3>它解决的是什么</h3>
 * GTNH 里到处都是"功能正确但外观粗"的机器。你不能拆了它换外壳，也不能给它染色。
 * 覆板不碰那个方块：它占据旁边的空格，只是把自己画成那个方块的样子，
 * 于是<b>一层薄薄的外皮</b>就把整台机器包了进去，机器照常工作。
 *
 * <h3>和框架的区别</h3>
 * 框架是整格容器（六个面都是内嵌材质，把原方块整个包住，原方块没法工作了）；
 * 覆板是单面薄片（只挡一面，其余五面本来也不朝向观众）。
 * 一个是"装进去"，一个是"贴上去"，用途不重叠。
 *
 * <h3>一个方块兼做地面标线</h3>
 * 没有内嵌材质的覆板会画自己的贴图 —— 于是只要注册几个带箭头、警示带图案的
 * 实例，它同时就是地面标线了。薄片铺在地上，alpha 为 0 的像素被 alpha test 丢掉，
 * 只有图案真正落在地面上。不需要第二套方块和第二个渲染器。
 */
public class BlockFacade extends BlockB {

    /** 没有内嵌材质时的兜底贴图（一张中性窄边板）。 */
    public static final String BLANK_TEX = "facade_blank";

    public BlockFacade(String unlocalizedName, String tex) {
        super(unlocalizedName, new String[]{tex}, Material.iron, 2.5F, 10.0F, true, false);
    }

    public BlockFacade(String unlocalizedName) {
        this(unlocalizedName, BLANK_TEX);
    }

    @Override
    public int getRenderType() {
        return StructuraRender.FACADE;
    }

    /** 薄片：不能当实心块参与面剔除，否则被它挡住的那面墙会整面消失。 */
    @Override
    public boolean func_149730_j() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    /**
     * metadata 存的是"薄片贴在哪个方向的外沿"，也就是玩家点中的那个面。
     * <p>不做 {@code side ^ 1}：覆板的可见面朝<b>外</b>，和线脚"贴在墙上"正好相反。
     */
    @Override
    public int onBlockPlaced(World world, int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ, int meta) {
        return side & 7;
    }

    /** 薄片的包围盒，只占贴附方向上的 1/16。 */
    public static float[] bounds(int meta) {
        switch (meta & 7) {
            case 0: return new float[]{0.0F, 0.0F, 0.0F, 1.0F, 0.0625F, 1.0F};
            case 1: return new float[]{0.0F, 0.9375F, 0.0F, 1.0F, 1.0F, 1.0F};
            case 2: return new float[]{0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 0.0625F};
            case 3: return new float[]{0.0F, 0.0F, 0.9375F, 1.0F, 1.0F, 1.0F};
            case 4: return new float[]{0.0F, 0.0F, 0.0F, 0.0625F, 1.0F, 1.0F};
            default: return new float[]{0.9375F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F};
        }
    }

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess world, int x, int y, int z) {
        float[] b = bounds(world.getBlockMetadata(x, y, z));
        setBlockBounds(b[0], b[1], b[2], b[3], b[4], b[5]);
    }

    @Override
    public AxisAlignedBB getCollisionBoundingBoxFromPool(World world, int x, int y, int z) {
        float[] b = bounds(world.getBlockMetadata(x, y, z));
        return AxisAlignedBB.getBoundingBox(
                x + b[0], y + b[1], z + b[2],
                x + b[3], y + b[4], z + b[5]);
    }

    @Override
    public AxisAlignedBB getSelectedBoundingBoxFromPool(World world, int x, int y, int z) {
        return getCollisionBoundingBoxFromPool(world, x, y, z);
    }

    /** 不使用材质自带的边框层（这里不画那种边框），省掉一批不存在的图。 */
    @Override
    protected boolean hasEdgeLayers() {
        return false;
    }
}
