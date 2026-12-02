package structura;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import structura.decor.DecorData;
import structura.decor.TileDecor;
import structura.render.SubIcon;

/**
 * 材质过渡件的渲染器：把一格竖切成 8 条，每条按抖动顺序选 A 或 B 的<b>对应切片</b>。
 *
 * <h3>为什么每条要用 {@link SubIcon}</h3>
 * 如果每条都画完整图标，8 条拼起来是"8 个缩略图"，完全读不出是一块材质。
 * 取子区间之后，相邻条在接缝处图案连得上 —— 整片就是同一块材质被切成了刀口，
 * 交错的部分才显出"两种石材咬合"。
 *
 * <h3>为什么相邻条的侧面不会闪</h3>
 * {@code renderStandardBlock} 在两个条之间会各画一个反向的面（条 i 的 +x、
 * 条 i+1 的 -x），它们在同一平面上。看着像 z-fighting，但两者的法线相反，
 * 背面剔除保证任何视角只有一个通过 —— 所以不会闪，代价是多了一半无用的面。
 * 换成一整块手写顶点能省掉这些面，但那意味着把 6 个方向的 UV 再抄一遍，
 * 收益不抵风险。
 */
public class BlendRenderer implements ISimpleBlockRenderingHandler {

    private final float[] tint = new float[3];

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelID, RenderBlocks rb) {
        if (!(block instanceof BlockBlend)) {
            return;
        }
        BlockBlend bb = (BlockBlend) block;
        IIcon icon = bb.iconA();
        if (icon == null) {
            return;
        }
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setTranslation(-0.5D, -0.5D, -0.5D);
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        t.setNormal(0.0F, -1.0F, 0.0F);
        rb.renderFaceYNeg(block, 0.0D, 0.0D, 0.0D, icon);
        t.setNormal(0.0F, 1.0F, 0.0F);
        rb.renderFaceYPos(block, 0.0D, 0.0D, 0.0D, icon);
        t.setNormal(0.0F, 0.0F, -1.0F);
        rb.renderFaceZNeg(block, 0.0D, 0.0D, 0.0D, icon);
        t.setNormal(0.0F, 0.0F, 1.0F);
        rb.renderFaceZPos(block, 0.0D, 0.0D, 0.0D, icon);
        t.setNormal(-1.0F, 0.0F, 0.0F);
        rb.renderFaceXNeg(block, 0.0D, 0.0D, 0.0D, icon);
        t.setNormal(1.0F, 0.0F, 0.0F);
        rb.renderFaceXPos(block, 0.0D, 0.0D, 0.0D, icon);
        t.setTranslation(0.0D, 0.0D, 0.0D);
        t.draw();
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z,
                                    Block block, int modelId, RenderBlocks rb) {
        if (!(block instanceof BlockBlend)) {
            return false;
        }
        BlockBlend bb = (BlockBlend) block;
        int level = world.getBlockMetadata(x, y, z) % BlockBlend.STEPS;

        IIcon a = bb.iconA();
        IIcon b = bb.iconB();
        if (a == null) {
            return false;
        }
        if (b == null) {
            b = a;
        }

        int data = 0;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileDecor) {
            data = ((TileDecor) te).data();
        }
        DecorData.bodyTint(data, tint);

        float step = 1.0F / BlockBlend.STEPS;
        for (int i = 0; i < BlockBlend.STEPS; i++) {
            boolean useB = level > 0 && BlockBlend.ORDER[i] < level;
            IIcon sub = new SubIcon(useB ? b : a, i * step, (i + 1) * step);
            rb.setRenderBounds(i * step, 0.0D, 0.0D, (i + 1) * step, 1.0D, 1.0D);
            rb.setOverrideBlockTexture(sub);
            rb.renderStandardBlockWithColorMultiplier(block, x, y, z, tint[0], tint[1], tint[2]);
        }
        rb.clearOverrideBlockTexture();
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        return true;
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return StructuraRender.BLEND;
    }
}
