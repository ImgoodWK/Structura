package structura.node;

import java.util.ArrayList;

import net.minecraft.block.Block;
import net.minecraft.block.BlockContainer;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import structura.Structura;
import structura.StructuraClient;

/**
 * 节点桩。一个 1 格高的小立柱，按放置面自动换朝向，串起来自动拉警戒线。
 *
 * <p>整块模型走 TESR（见 {@link NodeTesr}）：ISBRH 在 Angelica 下只认
 * {@code renderFaceXxx} 发出的顶点，自己塞 Tessellator 的方块本体不会落屏。
 * 等几何定型再评估拆回 ISBRH。
 */
public class BlockNode extends BlockContainer {

    public static IIcon BASE;
    public static IIcon POST;
    public static IIcon HEAD;
    public static IIcon LAMP;

    /**
     * 连线用的三张图（0.72.19）。<b>必须注册成方块图标</b>，不能用
     * {@code bindTexture} 单独加载。
     *
     * <p>原因：光影的自发光是从<b>方块图集对应的 specular 图集</b>里读的
     * （labPBR {@code _s} 的 A 通道，254 = 满、255 不生效）。TESR 里用独立贴图时，
     * 光影的 specular 采样器仍然指向图集，UV 0..1 采到的是图集里任意一角，
     * emissive 恒为 0 —— 这就是"柱子灰、线不发光、只有灯环亮"的全部原因。
     * 灯环之所以一直亮，正因为它是唯一走图集的那个件（{@code BlockNode.LAMP}）。
     */
    public static IIcon LINE;
    public static IIcon HAZARD;
    public static IIcon HAZARD_B;

    public BlockNode() {
        super(Material.iron);
        setBlockName("structura.node_post");
        setHardness(2.0F);
        setResistance(12.0F);
        setStepSound(Block.soundTypeMetal);
        setHarvestLevel("pickaxe", 1);
        setBlockBounds(0.28F, 0.0F, 0.28F, 0.72F, 0.84F, 0.72F);
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TileNode();
    }

    @Override
    public int getRenderType() {
        // 画面全部由 TESR 出；这里给一个真实的 render id（客户端是注册到的值，
        // 服务端是 0）—— **不能返回 -1**，那样 Angelica 可能连方块实体一起短路。
        // 对应的 RenderNode 只认领格子，一个顶点都不发。
        return structura.StructuraRender.NODE;
    }

    @Override
    public boolean isOpaqueCube() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    public boolean isSideSolid(IBlockAccess world, int x, int y, int z, net.minecraftforge.common.util.ForgeDirection side) {
        return false;
    }

    @Override
    public void registerBlockIcons(IIconRegister reg) {
        BASE = reg.registerIcon("structura:node_base");
        POST = reg.registerIcon("structura:node_post");
        HEAD = reg.registerIcon("structura:node_head");
        LAMP = reg.registerIcon("structura:node_lamp");
        LINE = reg.registerIcon("structura:node_line");
        HAZARD = reg.registerIcon("structura:node_hazard");
        HAZARD_B = reg.registerIcon("structura:node_hazard_b");
    }

    @Override
    public IIcon getIcon(int side, int meta) {
        return BASE;
    }

    @Override
    public AxisAlignedBB getCollisionBoundingBoxFromPool(World world, int x, int y, int z) {
        // 隐藏模型（cfg bit18）时连碰撞一起去掉：看不见的柱子还挡路，
        // 玩家会当成"空气墙 bug"。射线检测不走这里（走 setBlockBoundsBasedOnState），
        // 所以右键开面板、Shift 拆下来都还正常。
        net.minecraft.tileentity.TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileNode && NodeData.hideBody(((TileNode) te).cfg)) {
            return null;
        }
        int m = world.getBlockMetadata(x, y, z);
        double[] b = NodeData.aabb(m, x, y, z);
        setBlockBounds((float) b[0], (float) b[1], (float) b[2],
                (float) b[3], (float) b[4], (float) b[5]);
        return super.getCollisionBoundingBoxFromPool(world, x, y, z);
    }

    @Override
    public void setBlockBoundsBasedOnState(IBlockAccess world, int x, int y, int z) {
        int m = world.getBlockMetadata(x, y, z);
        double[] b = NodeData.aabb(m, x, y, z);
        setBlockBounds((float) b[0], (float) b[1], (float) b[2],
                (float) b[3], (float) b[4], (float) b[5]);
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player,
                                    int side, float hx, float hy, float hz) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof TileNode)) {
            return false;
        }
        ItemStack held = player.getCurrentEquippedItem();

        // 空手：Shift = 拆下（保 gid 掉落，序号自动顺延），否则开面板。
        // 手持任何物品都放行，让客户端发 C08、服务端走 ItemBlockNode.onItemUse
        // —— 绑组号、设插入点都在那里统一处理。
        if (held == null) {
            if (player.isSneaking()) {
                if (!world.isRemote) {
                    // func_147480_a = destroyBlock：先掉落（getDrops 还能读到 gid），
                    // 再置空 —— 置空时 breakBlock 才把这个节点从组记录里摘掉。
                    world.func_147480_a(x, y, z, true);
                }
                return true;
            }
            if (world.isRemote) {
                StructuraClient.openNodePanel(x, y, z);
            }
            return true;
        }
        return false;
    }

    @Override
    public void breakBlock(World world, int x, int y, int z, Block block, int meta) {
        if (!world.isRemote) {
            TileEntity te = world.getTileEntity(x, y, z);
            if (te instanceof TileNode) {
                TileNode node = (TileNode) te;
                NodeStore store = NodeStore.get(world);
                NodeStore.Rec rec = store.get(node.gid);
                if (rec != null) {
                    int idx = store.remove(rec, x, y, z);
                    if (idx >= 0) {
                        store.recompute(rec);
                        NodeSync.pushGroup(world, rec);
                    }
                }
            }
        }
        super.breakBlock(world, x, y, z, block, meta);
    }

    @Override
    public ArrayList<ItemStack> getDrops(World world, int x, int y, int z, int meta, int fortune) {
        ArrayList<ItemStack> out = new ArrayList<ItemStack>();
        int gid = 0;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileNode) {
            gid = ((TileNode) te).gid;
        }
        ItemStack st = new ItemStack(this, 1);
        if (gid != 0) {
            NBTTagCompound tag = new NBTTagCompound();
            tag.setInteger("gid", gid);
            st.setTagCompound(tag);
        }
        out.add(st);
        return out;
    }
}
