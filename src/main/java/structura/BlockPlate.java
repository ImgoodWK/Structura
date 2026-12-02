package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * 金属框蜂窝板：板面是压铸铝蜂窝，四周用一条亮银型材收边。
 * <p>
 * 两个变体只差「框画多勤」：
 * <ul>
 * <li>{@code perBlock = true} —— 每格都画满一圈框，格子分得很清楚；</li>
 * <li>{@code perBlock = false} —— 几何 CTM，按六邻接现算，只在真正的外轮廓上画框，
 * 拼成大平面/大立方体时内部拼缝完全消失。</li>
 * </ul>
 * 连接状态不写 metadata，由 {@link RenderPlate} 每帧现算，所以永远不会状态不同步。
 */
public class BlockPlate extends Block {

    /** 客户端 init 时分配；&lt;0 表示尚未分配（专用服务端） */
    public static int RENDER_ID = -1;

    /** 两种变体共用同一张型材贴图 */
    public static final String FRAME_TEX = "plate_frame";

    private final String shortName;
    private final boolean perBlock;
    private IIcon surface;
    private IIcon frame;

    /**
     * @param shortName 板面贴图前缀
     * @param perBlock  true = 每格都画框，false = 只在外轮廓画框
     */
    public BlockPlate(String unlocalizedName, String shortName, boolean perBlock) {
        super(Material.iron);
        this.shortName = shortName;
        this.perBlock = perBlock;
        setBlockName(unlocalizedName);
        setHardness(5.0F);
        setResistance(24.0F);
        setStepSound(Block.soundTypeMetal);
        setCreativeTab(Structura.TAB);
    }

    public boolean perBlock() {
        return perBlock;
    }

    public IIcon frameIcon() {
        return frame;
    }

    @Override
    public void registerBlockIcons(IIconRegister reg) {
        surface = reg.registerIcon(Structura.MODID + ":" + shortName);
        frame = reg.registerIcon(Structura.MODID + ":" + FRAME_TEX);
    }

    @Override
    public IIcon getIcon(int side, int meta) {
        return surface;
    }

    /**
     * 必须报「不透明白」：原版 {@link Block#shouldSideBeRendered} 是靠邻居的
     * {@code func_149730_j()}（原版 isOpaqueCube） 来剔除共享面的，这里若返回 false，相邻两块都会把
     * 边界上的那一面画出来，深度完全相同 → z-fighting。
     */
    @Override
    public boolean func_149730_j() {
        return true;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return true;
    }

    @Override
    public int getRenderType() {
        return RENDER_ID < 0 ? 0 : RENDER_ID;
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

    /** 同族（任意变体）都算连着，两种板混搭时框不会突然断掉。 */
    public static boolean isPlate(IBlockAccess w, int x, int y, int z) {
        return w.getBlock(x, y, z) instanceof BlockPlate;
    }
}
