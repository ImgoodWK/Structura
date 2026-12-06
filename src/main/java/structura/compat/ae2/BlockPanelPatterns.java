package structura.compat.ae2;

import java.util.ArrayList;
import java.util.Random;

import net.minecraft.block.Block;
import net.minecraft.block.ITileEntityProvider;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

import structura.Structura;

/**
 * 装饰板样板供应器（0.76.0）—— 接进 ME 网络的那一半。
 *
 * <p>3×9 个格子，每格放一块定制好的装饰板当"样板"。接上网络后，这些板子在
 * 终端里会像接口里的样板一样显示为<b>可合成</b>，下单就从网络里抽两种原料、
 * 当场合成出成品（原料由 AE 的合成 CPU 事先备好并推过来，见
 * {@link TilePanelPatterns#pushPattern}）。
 */
public class BlockPanelPatterns extends Block implements ITileEntityProvider {

    public static IIcon ICON;

    public BlockPanelPatterns() {
        super(Material.iron);
        setBlockName(Structura.MODID + ".panel_patterns");
        setHardness(4.0F);
        setResistance(16.0F);
        setStepSound(Block.soundTypeMetal);
        setCreativeTab(Structura.TAB);
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TilePanelPatterns();
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player,
                                    int side, float hx, float hy, float hz) {
        if (world.isRemote) {
            return true;
        }
        player.openGui(Structura.instance, Structura.GUI_AE_PATTERNS, world, x, y, z);
        return true;
    }

    /**
     * 挖掉要把 27 格里当样板的板子吐回来 —— 那些是玩家自己的东西，
     * 不是"机器的零件"。{@code getDrops} 在 {@code setBlockToAir} 之前调，实体还在。
     */
    @Override
    public ArrayList<ItemStack> getDrops(World world, int x, int y, int z, int meta, int fortune) {
        ArrayList<ItemStack> out = new ArrayList<ItemStack>();
        out.add(new ItemStack(this, 1, 0));
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TilePanelPatterns) {
            TilePanelPatterns tp = (TilePanelPatterns) te;
            for (int i = 0; i < tp.getSizeInventory(); i++) {
                if (tp.getStackInSlot(i) != null) {
                    out.add(tp.getStackInSlot(i).copy());
                }
            }
        }
        return out;
    }

    @Override
    public void registerBlockIcons(IIconRegister reg) {
        ICON = reg.registerIcon(Structura.MODID + ":panel_patterns");
    }

    @Override
    public IIcon getIcon(int side, int meta) {
        return ICON;
    }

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
