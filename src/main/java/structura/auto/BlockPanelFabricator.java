package structura.auto;

import net.minecraft.block.Block;
import net.minecraft.block.ITileEntityProvider;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.texture.IIconRegister;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

import structura.Structura;

/**
 * 装饰板合成台（0.76.0）—— 没有 AE 时的自动化版本。
 *
 * <p>右上角四个槽：目标（配方卡）/ 两种原料 / 产物。够料就自己开工，
 * 顶面进料、底面出料、侧面进出都行，漏斗和管道按 {@link TilePanelFabricator}
 * 的访问规则走。
 *
 * <p>它不做转向：机器是满格立方体，六个面同一张图，转向没有意义（也省了
 * 一个 metadata 语义和一套扳手逻辑）。
 */
public class BlockPanelFabricator extends Block implements ITileEntityProvider {

    public static IIcon ICON;

    public BlockPanelFabricator() {
        super(Material.rock);
        setBlockName(Structura.MODID + ".panel_fabricator");
        setHardness(3.5F);
        setResistance(12.0F);
        setStepSound(Block.soundTypeMetal);
        setCreativeTab(Structura.TAB);
    }

    @Override
    public TileEntity createNewTileEntity(World world, int meta) {
        return new TilePanelFabricator();
    }

    @Override
    public boolean onBlockActivated(World world, int x, int y, int z, EntityPlayer player,
                                    int side, float hx, float hy, float hz) {
        if (world.isRemote) {
            return true;
        }
        player.openGui(Structura.instance, Structura.GUI_FABRICATOR, world, x, y, z);
        return true;
    }

    @Override
    public void registerBlockIcons(IIconRegister reg) {
        ICON = reg.registerIcon(Structura.MODID + ":panel_fabricator");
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
}
