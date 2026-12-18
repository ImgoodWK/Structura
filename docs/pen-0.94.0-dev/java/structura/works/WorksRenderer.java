package structura.works;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.client.registry.RenderingRegistry;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;

public final class WorksRenderer implements ISimpleBlockRenderingHandler {
    public WorksRenderer() {
        if (WorksBlock.renderId<0) WorksBlock.renderId=RenderingRegistry.getNextAvailableRenderId();
    }
    @Override public int getRenderId() { return WorksBlock.renderId; }
    @Override public boolean shouldRender3DInInventory(int id) { return false; }
    @Override public void renderInventoryBlock(Block b,int meta,int id,RenderBlocks rb) {}
    @Override public boolean renderWorldBlock(IBlockAccess world,int x,int y,int z,
            Block b,int id,RenderBlocks rb) {
        TileEntity te=world.getTileEntity(x,y,z);
        return te instanceof WorksTile && WorksMesh.render((WorksTile)te,rb);
    }
}
