package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

/**
 * 管路 / 线缆方块：几何 CTM。
 * <p>
 * metadata 不存连接状态——连接由渲染器每帧按六邻接现算，所以拐弯、三通、十字、
 * 上下穿墙全都是同一个方块，摆出来自动成形，不需要为每种拓扑准备贴图。
 * <p>
 * 形状 = 中心枢纽（6x6x6 px 立方）+ 每个相通方向一根 6x6 短管，短管正好抵到方块边界，
 * 相邻两块的短管拼接成一根连续的管。暴露的端头用 {@code _cap} 贴图画封头。
 */
public class BlockCable extends Block {

    /** 客户端 init 时分配；&lt;0 表示尚未分配（专用服务端） */
    public static int RENDER_ID = -1;

    /** 管半径（半宽）= 3/16，即 6px 粗。 */
    public static final double C0 = 0.3125;
    public static final double C1 = 0.6875;

    private final String shortName;
    private final boolean conduit;
    private IIcon surface;
    private IIcon cap;

    public BlockCable(String unlocalizedName, String shortName, Material material,
                      float hardness, float resistance) {
        this(unlocalizedName, shortName, material, hardness, resistance, false);
    }

    /**
     * @param conduit 能量管。它的贴图横向铺 4 格（每格 16px），渲染器按 4 格一循环取 U，
     *                脉冲才会跨方块连续流动，而不是每节各自原地晃一下。
     */
    public BlockCable(String unlocalizedName, String shortName, Material material,
                      float hardness, float resistance, boolean conduit) {
        super(material);
        this.shortName = shortName;
        this.conduit = conduit;
        setBlockName(unlocalizedName);
        setHardness(hardness);
        setResistance(resistance);
        setStepSound(material == Material.iron ? Block.soundTypeMetal : Block.soundTypeStone);
        setCreativeTab(Structura.TAB);
        setLightOpacity(0);
    }

    /** setLightLevel 在 Block 里是 protected，这里开放一个链式入口。 */
    public BlockCable withLight(float level) {
        setLightLevel(level);
        return this;
    }

    /** 能量管：贴图横向铺 4 格，渲染器按 4 格一循环取 U。 */
    public boolean conduit() {
        return conduit;
    }

    /** 六邻接位掩码：bit0 -X, 1 +X, 2 -Y, 3 +Y, 4 -Z, 5 +Z。 */
    public static int mask(IBlockAccess world, int x, int y, int z, Block self) {
        int m = 0;
        if (world.getBlock(x - 1, y, z) == self) {
            m |= 1;
        }
        if (world.getBlock(x + 1, y, z) == self) {
            m |= 2;
        }
        if (world.getBlock(x, y - 1, z) == self) {
            m |= 4;
        }
        if (world.getBlock(x, y + 1, z) == self) {
            m |= 8;
        }
        if (world.getBlock(x, y, z - 1) == self) {
            m |= 16;
        }
        if (world.getBlock(x, y, z + 1) == self) {
            m |= 32;
        }
        return m;
    }

    // ------------------------------------------------------------ 贴图层

    public IIcon surface() {
        return surface;
    }

    public IIcon cap() {
        return cap;
    }

    @Override
    public void registerBlockIcons(IIconRegister reg) {
        surface = reg.registerIcon(Structura.MODID + ":" + shortName);
        cap = reg.registerIcon(Structura.MODID + ":" + shortName + "_cap");
    }

    /** 自定义渲染 id 的方块在物品栏里走平面图标，这里给封头贴图正好是一根管的截面。 */
    @Override
    public IIcon getIcon(int side, int meta) {
        return cap;
    }

    // ------------------------------------------------------------ 渲染类型

    @Override
    public boolean func_149730_j() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    public int getRenderType() {
        return RENDER_ID < 0 ? 0 : RENDER_ID;
    }

    @Override
    public int getRenderBlockPass() {
        return 0;
    }

    @Override
    public int damageDropped(int meta) {
        return 0;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        list.add(new ItemStack(item, 1, 0));
    }

    // ------------------------------------------------------------ 包围与碰撞

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess world, int x, int y, int z) {
        int m = mask(world, x, y, z, this);
        setBlockBounds((m & 1) != 0 ? 0.0F : (float) C0,
                (m & 4) != 0 ? 0.0F : (float) C0,
                (m & 16) != 0 ? 0.0F : (float) C0,
                (m & 2) != 0 ? 1.0F : (float) C1,
                (m & 8) != 0 ? 1.0F : (float) C1,
                (m & 32) != 0 ? 1.0F : (float) C1);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addCollisionBoxesToList(World world, int x, int y, int z,
                                        AxisAlignedBB mask, List list, Entity entity) {
        int m = mask(world, x, y, z, this);
        add(world, x, y, z, mask, list, C0, C0, C0, C1, C1, C1);
        if ((m & 1) != 0) {
            add(world, x, y, z, mask, list, 0.0, C0, C0, C0, C1, C1);
        }
        if ((m & 2) != 0) {
            add(world, x, y, z, mask, list, C1, C0, C0, 1.0, C1, C1);
        }
        if ((m & 4) != 0) {
            add(world, x, y, z, mask, list, C0, 0.0, C0, C1, C0, C1);
        }
        if ((m & 8) != 0) {
            add(world, x, y, z, mask, list, C0, C1, C0, C1, 1.0, C1);
        }
        if ((m & 16) != 0) {
            add(world, x, y, z, mask, list, C0, C0, 0.0, C1, C1, C0);
        }
        if ((m & 32) != 0) {
            add(world, x, y, z, mask, list, C0, C0, C1, C1, C1, 1.0);
        }
    }

    @SuppressWarnings("unchecked")
    private void add(World world, int x, int y, int z, AxisAlignedBB mask, List list,
                     double x0, double y0, double z0, double x1, double y1, double z1) {
        AxisAlignedBB bb = AxisAlignedBB.getBoundingBox(x + x0, y + y0, z + z0, x + x1, y + y1, z + z1);
        if (bb != null && mask.intersectsWith(bb)) {
            list.add(bb);
        }
    }

    // ------------------------------------------------------------ 邻居刷新

    @Override
    public void onBlockAdded(World world, int x, int y, int z) {
        super.onBlockAdded(world, x, y, z);
        touch(world, x, y, z);
    }

    @Override
    public void onNeighborBlockChange(World world, int x, int y, int z, Block neighbor) {
        touch(world, x, y, z);
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block block, int meta) {
        super.breakBlock(world, x, y, z, block, meta);
        touch(world, x, y, z);
    }

    /** 连接状态是现算的，所以只需让自己和相邻管路重画一遍。 */
    private void touch(World world, int x, int y, int z) {
        world.markBlockForUpdate(x, y, z);
        int[][] off = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
        for (int[] o : off) {
            int nx = x + o[0], ny = y + o[1], nz = z + o[2];
            if (world.getBlock(nx, ny, nz) instanceof BlockCable) {
                world.markBlockForUpdate(nx, ny, nz);
            }
        }
    }
}
