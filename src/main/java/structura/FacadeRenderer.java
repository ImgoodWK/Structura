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

/**
 * 覆板的渲染器 —— 一个 {@code 1/16} 厚的盒子。
 *
 * <h3>为什么可以直接用 {@code renderStandardBlockWithColorMultiplier}</h3>
 * 因为薄片只有<b>一个</b>可见面，而这个面用的图标是固定的（内嵌方块朝外的那个面，
 * 或者覆板自己的图案）。原版这套 API 支持非满格方块，{@code setRenderBounds}
 * 之后它会自动只画该画的面、并按 bounds 摆顶点 —— 不需要手写六个面。
 *
 * <p>唯一的坑是图标：{@code block.getIcon(side, meta)} 拿到的是覆板自己的贴图，
 * 不是里面那层的。用 {@code setOverrideBlockTexture} 顶掉它，
 * 一个方块实体查询 + 一次换纹理就够了。
 *
 * <h3>贴图拿不到时</h3>
 * 有些方块（纯 TESR 的、贴图在私有图集的）{@code getIcon} 会返回 null 或抛异常。
 * 那时退回覆板自己的兜底图案 —— 总比整片透明好，至少能看出"这里贴了东西"。
 */
public class FacadeRenderer implements ISimpleBlockRenderingHandler {

    private final float[] tint = new float[3];

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelID, RenderBlocks rb) {
        IIcon icon = block.getIcon(2, meta);
        if (icon == null) {
            return;
        }
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.setTranslation(-0.5D, -0.5D, -0.5D);
        // 物品栏里画成"一片立着的薄板"，而不是满格方块 —— 一眼看出它是贴片
        rb.setRenderBounds(0.0D, 0.0D, 0.4375D, 1.0D, 1.0D, 0.5D);
        t.setNormal(0.0F, 0.0F, -1.0F);
        rb.renderFaceZNeg(block, 0.0D, 0.0D, 0.0D, icon);
        t.setNormal(0.0F, 0.0F, 1.0F);
        rb.renderFaceZPos(block, 0.0D, 0.0D, 0.0D, icon);
        t.setNormal(0.0F, 1.0F, 0.0F);
        rb.renderFaceYPos(block, 0.0D, 0.0D, 0.0D, icon);
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        t.setTranslation(0.0D, 0.0D, 0.0D);
        t.draw();
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z,
                                    Block block, int modelId, RenderBlocks rb) {
        if (!(block instanceof BlockFacade)) {
            return false;
        }
        int meta = world.getBlockMetadata(x, y, z);

        int data = 0;
        Block inner = null;
        int innerMeta = 0;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileDecor) {
            TileDecor td = (TileDecor) te;
            data = td.data();
            inner = td.innerBlock();
            innerMeta = td.innerMeta();
        }

        IIcon icon = null;
        float cr = 1.0F;
        float cg = 1.0F;
        float cb = 1.0F;
        if (inner != null) {
            icon = safeIcon(inner, meta, innerMeta);
            int c = safeColor(inner, innerMeta);
            cr = ((c >> 16) & 0xFF) / 255.0F;
            cg = ((c >> 8) & 0xFF) / 255.0F;
            cb = (c & 0xFF) / 255.0F;
        }
        if (icon == null) {
            icon = block.getIcon(meta, 0);      // 兜底：覆板自己的图案
            cr = cg = cb = 1.0F;
        }
        if (icon == null) {
            return false;
        }

        DecorData.bodyTint(data, tint);
        float[] b = BlockFacade.bounds(meta);
        rb.setRenderBounds(b[0], b[1], b[2], b[3], b[4], b[5]);
        rb.setOverrideBlockTexture(icon);
        rb.renderStandardBlockWithColorMultiplier(block, x, y, z,
                tint[0] * cr, tint[1] * cg, tint[2] * cb);
        rb.clearOverrideBlockTexture();
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        return true;
    }

    /** 内嵌方块拿不到图标不该拖垮整块渲染 —— 六面里坏一面就退回兜底图案。 */
    private IIcon safeIcon(Block inner, int side, int meta) {
        try {
            return inner.getIcon(side, meta);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private int safeColor(Block inner, int meta) {
        try {
            return inner.getRenderColor(meta);
        } catch (Throwable ignored) {
            return 0xFFFFFF;
        }
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return StructuraRender.FACADE;
    }
}
