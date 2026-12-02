package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

/**
 * 构建块（多层材质 + 几何感知 CTM）。
 * <p>
 * 贴在方块上的是一张"体材质"，而边框和内侧压条由渲染器按几何轮廓现画，
 * 所以方块只要拼在一起，边框就自动连成一条线、体材质的图案也跨块接续。
 * <p>
 * metadata：低 2 位 = 形状（{@link ShapeGeom}），高 2 位 = 朝向。
 */
public class BlockShapeB extends Block {

    /** 客户端 init 时分配；&lt;0 表示尚未分配（专用服务端） */
    public static int RENDER_ID = -1;

    private final String tex;
    private final IIcon[] shapeIcons = new IIcon[ShapeGeom.SHAPES];
    private IIcon body;
    private IIcon edge;
    private IIcon inlay;

    public BlockShapeB(String unlocalizedName, String texPrefix, Material material,
                       float hardness, float resistance) {
        super(material);
        this.tex = texPrefix;
        setBlockName(unlocalizedName);
        setHardness(hardness);
        setResistance(resistance);
        setStepSound(material == Material.iron ? Block.soundTypeMetal : Block.soundTypeStone);
        setCreativeTab(Structura.TAB);
        setLightOpacity(0);
    }

    // ------------------------------------------------------------ 贴图层

    public IIcon body() {
        return body;
    }

    public IIcon edge() {
        return edge;
    }

    public IIcon inlay() {
        return inlay;
    }

    public IIcon shapeIcon(int shape) {
        if (shape < 0 || shape >= shapeIcons.length) {
            shape = 0;
        }
        return shapeIcons[shape];
    }

    public String[] variantNames() {
        return ShapeGeom.SHAPE_KEYS;
    }

    @Override
    public void registerBlockIcons(IIconRegister reg) {
        body = reg.registerIcon(Structura.MODID + ":" + tex);
        edge = reg.registerIcon(Structura.MODID + ":" + tex + "_edge");
        inlay = reg.registerIcon(Structura.MODID + ":" + tex + "_in");
        for (int i = 0; i < ShapeGeom.SHAPES; i++) {
            shapeIcons[i] = reg.registerIcon(Structura.MODID + ":icon_" + tex + "_" + ShapeGeom.SHAPE_KEYS[i]);
        }
    }

    @Override
    public IIcon getIcon(int side, int meta) {
        return body;
    }

    // ------------------------------------------------------------ 状态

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
        return meta & 3;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void getSubBlocks(Item item, CreativeTabs tab, List list) {
        for (int i = 0; i < ShapeGeom.SHAPES; i++) {
            list.add(new ItemStack(item, 1, i));
        }
    }

    // ------------------------------------------------------------ 放置朝向

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase placer, ItemStack stack) {
        int shape = world.getBlockMetadata(x, y, z) & 3;
        int facing = facingFromYaw(placer == null ? 0.0F : placer.rotationYaw);
        world.setBlockMetadataWithNotify(x, y, z, facing * 4 + shape, 2);
        markNeighbors(world, x, y, z);
        super.onBlockPlacedBy(world, x, y, z, placer, stack);
    }

    /** 下坡方向 = 玩家视线方向；facing 与 +X/-Z/-X/+Z 的映射见 ShapeGeom。 */
    private static int facingFromYaw(float yaw) {
        double rad = Math.toRadians(yaw);
        double dx = -Math.sin(rad);
        double dz = Math.cos(rad);
        int dir;
        if (Math.abs(dx) > Math.abs(dz)) {
            dir = dx > 0 ? 0 : 2;
        } else {
            dir = dz > 0 ? 1 : 3;
        }
        return (4 - dir) & 3;
    }

    // ------------------------------------------------------------ 邻居刷新

    @Override
    public void onBlockAdded(World world, int x, int y, int z) {
        super.onBlockAdded(world, x, y, z);
        markNeighbors(world, x, y, z);
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block block, int meta) {
        super.breakBlock(world, x, y, z, block, meta);
        markNeighbors(world, x, y, z);
    }

    /** 边框是否出现取决于邻居，所以六个方向都要重画。 */
    private void markNeighbors(World world, int x, int y, int z) {
        if (world.isRemote) {
            return;
        }
        int[][] off = {{-1, 0, 0}, {1, 0, 0}, {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}};
        for (int[] o : off) {
            int nx = x + o[0], ny = y + o[1], nz = z + o[2];
            if (world.getBlock(nx, ny, nz) instanceof BlockShapeB) {
                world.markBlockForUpdate(nx, ny, nz);
            }
        }
    }

    // ------------------------------------------------------------ 碰撞盒

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess world, int x, int y, int z) {
        setBlockBounds(0.0F, 0.0F, 0.0F, 1.0F, 1.0F, 1.0F);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addCollisionBoxesToList(World world, int x, int y, int z, AxisAlignedBB mask, List list, Entity entity) {
        int meta = world.getBlockMetadata(x, y, z);
        int shape = meta & 3;
        int facing = (meta >> 2) & 3;
        if (shape == 3) {
            addBox(world, x, y, z, mask, list, 0.0, 0.0, 0.0, 0.5, 0.5, 1.0, facing);
            addBox(world, x, y, z, mask, list, 0.5, 0.0, 0.0, 1.0, 1.0, 1.0, facing);
        } else {
            double h = shape == 0 ? 1.0 : (shape == 1 ? 0.5 : 0.25);
            // 斜面用 4 段台阶近似，避免"走得过去但脚下是空的"
            int steps = 4;
            for (int i = 0; i < steps; i++) {
                double x0 = (double) i / steps;
                double x1 = (double) (i + 1) / steps;
                double top = h * (1.0 - x1);
                if (top < 0.002) {
                    continue;
                }
                addBox(world, x, y, z, mask, list, x0, 0.0, 0.0, x1, top, 1.0, facing);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void addBox(World world, int x, int y, int z, AxisAlignedBB mask, List list,
                        double x0, double y0, double z0, double x1, double y1, double z1, int facing) {
        double[] a = ShapeGeom.rotateXZ(x0, z0, facing);
        double[] b = ShapeGeom.rotateXZ(x1, z1, facing);
        double minX = x + Math.min(a[0], b[0]);
        double maxX = x + Math.max(a[0], b[0]);
        double minZ = z + Math.min(a[1], b[1]);
        double maxZ = z + Math.max(a[1], b[1]);
        AxisAlignedBB bb = AxisAlignedBB.getBoundingBox(minX, y + y0, minZ, maxX, y + y1, maxZ);
        if (bb != null && mask.intersectsWith(bb)) {
            list.add(bb);
        }
    }
}
