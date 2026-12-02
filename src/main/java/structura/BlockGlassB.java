package structura;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.world.IBlockAccess;

/**
 * 半透明玻璃方块。
 * <p>
 * 与 {@link BlockB} 只差渲染通道：不遮挡相邻面、不阻断光照、
 * 走 translucent pass 以便 albedo 的 alpha 真正参与混合。
 * 同一张图里框架（alpha=255）与玻璃体（alpha≈172）可以共存。
 */
public class BlockGlassB extends BlockB {

    public BlockGlassB(String unlocalizedName, String[] texNames,
                       float hardness, float resistance) {
        super(unlocalizedName, texNames, Material.glass, hardness, resistance, false, false);
        setLightOpacity(0);
        setStepSound(Block.soundTypeGlass);
    }

    @Override
    public boolean func_149730_j() {
        return false;
    }

    @Override
    public boolean renderAsNormalBlock() {
        return false;
    }

    @Override
    public int getRenderBlockPass() {
        return 1;
    }

    @Override
    public boolean shouldSideBeRendered(IBlockAccess world, int x, int y, int z, int side) {
        Block nb = world.getBlock(x, y, z);
        if (nb == this) {
            return false;
        }
        return super.shouldSideBeRendered(world, x, y, z, side);
    }
}
