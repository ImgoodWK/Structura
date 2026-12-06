package structura.panel;

import java.util.ArrayList;
import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.ITileEntityProvider;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import structura.BlockHempFace;
import structura.Structura;
import structura.StructuraRender;

/**
 * 定制装饰板（0.76.0）—— 一块能"贴两种材质"的三角形面板。
 *
 * <h3>它是什么</h3>
 * 64×64 一面，沿对角线对分成两块三角格（和汉麻装饰板同一套几何：边框 2px、
 * 45° 倒角 2px、对角缝）。每一格可以从<b>任意方块</b>里挑一种材质贴上去，
 * 并单独勾"发光"。空白板放下去就是中性灰的两格空面板。
 *
 * <h3>为什么必须挂方块实体</h3>
 * 一种材质组合就是一份数据：两格 × (方块 id + meta + 发光位) 远超 4 bit 的
 * metadata 能表达的范围。1.7.10 的 {@code getIcon(int side,int meta)} 又不带坐标，
 * 逐格选材质在方块 API 层面不存在 —— 只能挂在方块实体上，由
 * {@link CustomPanelRenderer} 在拿得到坐标的地方自己发顶点。
 *
 * <h3>代价（要知道）</h3>
 * 它不像普通方块那样能烘进区块网格的一次性几何：每格每帧要按方块实体重新发顶点。
 * 一面 4×3 的墙是 12 格 × 最多 3 个四边形 × 可见面（贴墙时 4 面）= 约 150 个四边形，
 * 比普通方块（每格 6 个）贵 2~3 倍。所以它是<b>装饰件</b>，不适合铺满整面大墙 ——
 * 大面积还是用凿子凿出来的定色板。
 */
public class BlockCustomPanel extends Block implements ITileEntityProvider {

    /** 空白板的图标（也是物品栏里的样子）。 */
    public static IIcon BLANK;

    public BlockCustomPanel() {
        super(Material.rock);
        setBlockName(Structura.MODID + ".custom_panel");
        setHardness(2.5F);
        setResistance(8.0F);
        setStepSound(Block.soundTypeStone);
        setCreativeTab(Structura.TAB);
    }

    @Override
    public int getRenderType() {
        return StructuraRender.CUSTOM;
    }

    // ------------------------------------------------------------ 方块实体
    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TileCustomPanel();
    }

    // ------------------------------------------------------------ 交互
    /**
     * 右键开 GUI。刻意<b>不</b>拦潜行右键：这个方块没有"拿着方块贴上去"的用法，
     * 潜行时开面板反而更顺手。
     */
    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player,
                                    int side, float hx, float hy, float hz) {
        if (world.isRemote) {
            return true;
        }
        player.openGui(Structura.instance, Structura.GUI_CUSTOM_PANEL, world, x, y, z);
        return true;
    }

    // ------------------------------------------------------------ 掉落 / 放置
    /**
     * 挖下来要带上这一块的外观（两格材质 + 发光位），否则一放一挖就退化成空白板。
     * <p>时序是安全的：{@code dropBlockAsItem} 在 {@code setBlockToAir} 之前调，
     * 方块实体这时还在。
     */
    @Override
    public ArrayList<ItemStack> getDrops(World world, int x, int y, int z, int meta, int fortune) {
        ArrayList<ItemStack> out = new ArrayList<ItemStack>();
        ItemStack stack = new ItemStack(this, 1, 0);
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileCustomPanel) {
            ((TileCustomPanel) te).data().applyTo(stack);
        }
        out.add(stack);
        return out;
    }

    @Override
    public void onBlockPlacedBy(World world, int x, int y, int z, EntityLivingBase who, ItemStack stack) {
        super.onBlockPlacedBy(world, x, y, z, who, stack);
        if (world.isRemote || stack == null) {
            return;
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileCustomPanel) {
            TileCustomPanel tp = (TileCustomPanel) te;
            if (stack.hasTagCompound()) {
                tp.data().read(stack.getTagCompound());
            }
            tp.bump();
        }
    }

    @Override
    public int damageDropped(int meta) {
        return 0;
    }

    // ------------------------------------------------------------ 图标
    @Override
    public IIcon getIcon(int side, int meta) {
        return BLANK;
    }

    @Override
    public IIcon getIcon(IBlockAccess world, int x, int y, int z, int side) {
        return BLANK;
    }

    /**
     * 登记空白板 + 所有"发光版"材质。
     *
     * <p>发光版图标的登记放在这里是因为 {@code registerBlockIcons} 是图集构建时
     * 唯一能拿到 {@link IIconRegister} 的地方，而且它对本 mod 的所有方块各调一次 ——
     * 借定制板这一趟把别人家的 {@code _glow} 图也登记掉，比再造一个方块干净。
     *
     * <p>不带"图集重建了要不要重登"的守卫：{@code TextureMap} 的 registerIcons()
     * 只在构造器里跑一次，精灵对象跨资源重载是同一批实例（0.14.1 那段守卫恒假，
     * 反而埋了坑，见 {@code BlockB#registerBlockIcons} 的注释）。
     */
    @Override
    public void registerBlockIcons(IIconRegister reg) {
        BLANK = reg.registerIcon(Structura.MODID + ":custom_panel");
        PanelMaterials.clear();
        for (int i = 0; i < Structura.HEMP_FACES.size(); i++) {
            BlockHempFace b = Structura.HEMP_FACES.get(i);
            String key = Structura.HEMP_FACE_KEYS[i];
            String name = Block.blockRegistry.getNameForObject(b);
            for (int v = 0; v < BlockHempFace.VARIANTS; v++) {
                String tex = key + "_" + BlockHempFace.VARIANT_KEYS[v] + "_glow";
                IIcon icon = reg.registerIcon(Structura.MODID + ":" + tex);
                PanelMaterials.put(name, BlockHempFace.metaOf(v, 0), icon,
                        PanelMaterials.PANEL_INSET);
                // 朝向 1..3 也登记上：材质是按"方块 + meta"存的，玩家放进 GUI 的
                // 那块板可能正好是某个转向的 meta。它们的贴图和朝向 0 一样。
                for (int f = 1; f < BlockHempFace.FACINGS; f++) {
                    PanelMaterials.put(name, BlockHempFace.metaOf(v, f), icon,
                            PanelMaterials.PANEL_INSET);
                }
            }
        }
    }

    // ------------------------------------------------------------ 杂项
    @Override
    public boolean isOpaqueCube() {
        return true;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return true;
    }

    @Override
    public int quantityDropped(Random rnd) {
        return 1;
    }
}
