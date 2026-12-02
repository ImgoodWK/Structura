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
 * 线脚的渲染器 —— 四种形状 × 四个朝向，全是轴对齐的盒子。
 *
 * <h3>为什么用 {@code setRenderBounds} + {@code renderStandardBlockWithColorMultiplier}</h3>
 * 线脚是"贴墙的条"，几何就是几个 AABB。原版这套 API 本来就支持非满格方块，
 * 拿它画比手写六个面省事得多，而且 UV 会按 bounds 自动拉伸 —— 对于中性型材
 * 那种几乎没有图案的贴图，拉伸完全看不出来。
 *
 * <h3>朝向</h3>
 * metadata 记的是<b>墙在哪一侧</b>（见 {@link BlockTrim}），所以盒子表按
 * {@code [形状][墙朝向]} 直接列出来，不做矩阵旋转 —— 十六个盒子写死了比
 * 旋转函数更好核对，也不会因为一个符号错了就整面墙的线脚都长在对面。
 */
public class TrimRenderer implements ISimpleBlockRenderingHandler {

    /** 墙朝向 2..5 在表里的下标。 */
    private static final int META_MIN = 2;
    private static final int META_MAX = 5;

    /** {@code [形状 * 4 + (meta - 2)] = {minX,minY,minZ,maxX,maxY,maxZ}}。 */
    private static final float[][] BOX = new float[BlockTrim.SHAPE_COUNT * 4][];

    static {
        // ---- 踢脚线：贴地，高 4/16、厚 2/16 ----
        put(BlockTrim.SHAPE_BASE, 2, 0.0F, 0.0F, 0.0F, 1.0F, 0.25F, 0.125F);
        put(BlockTrim.SHAPE_BASE, 3, 0.0F, 0.0F, 0.875F, 1.0F, 0.25F, 1.0F);
        put(BlockTrim.SHAPE_BASE, 4, 0.0F, 0.0F, 0.0F, 0.125F, 0.25F, 1.0F);
        put(BlockTrim.SHAPE_BASE, 5, 0.875F, 0.0F, 0.0F, 1.0F, 0.25F, 1.0F);

        // ---- 顶角线：贴顶，高 4/16、厚 3/16（外挑多一点，投影更明显）----
        put(BlockTrim.SHAPE_CROWN, 2, 0.0F, 0.75F, 0.0F, 1.0F, 1.0F, 0.1875F);
        put(BlockTrim.SHAPE_CROWN, 3, 0.0F, 0.75F, 0.8125F, 1.0F, 1.0F, 1.0F);
        put(BlockTrim.SHAPE_CROWN, 4, 0.0F, 0.75F, 0.0F, 0.1875F, 1.0F, 1.0F);
        put(BlockTrim.SHAPE_CROWN, 5, 0.8125F, 0.75F, 0.0F, 1.0F, 1.0F, 1.0F);

        // ---- 压条：腰线高度的一窄条，厚 1/16 ----
        put(BlockTrim.SHAPE_STRIP, 2, 0.0F, 0.4375F, 0.0F, 1.0F, 0.5625F, 0.0625F);
        put(BlockTrim.SHAPE_STRIP, 3, 0.0F, 0.4375F, 0.9375F, 1.0F, 0.5625F, 1.0F);
        put(BlockTrim.SHAPE_STRIP, 4, 0.0F, 0.4375F, 0.0F, 0.0625F, 0.5625F, 1.0F);
        put(BlockTrim.SHAPE_STRIP, 5, 0.9375F, 0.4375F, 0.0F, 1.0F, 0.5625F, 1.0F);

        // ---- 护角：全高、2/16 见方的竖条，用来包内转角 ----
        put(BlockTrim.SHAPE_CORNER, 2, 0.0F, 0.0F, 0.0F, 0.125F, 1.0F, 0.125F);
        put(BlockTrim.SHAPE_CORNER, 3, 0.875F, 0.0F, 0.875F, 1.0F, 1.0F, 1.0F);
        put(BlockTrim.SHAPE_CORNER, 4, 0.0F, 0.0F, 0.0F, 0.125F, 1.0F, 0.125F);
        put(BlockTrim.SHAPE_CORNER, 5, 0.875F, 0.0F, 0.875F, 1.0F, 1.0F, 1.0F);
    }

    private static void put(int shape, int meta, float x0, float y0, float z0,
                            float x1, float y1, float z1) {
        BOX[shape * 4 + (meta - META_MIN)] = new float[]{x0, y0, z0, x1, y1, z1};
    }

    private final float[] tint = new float[3];

    @Override
    public void renderInventoryBlock(Block block, int meta, int modelID, RenderBlocks rb) {
        // 物品栏里画成"一段贴墙的直角料"，让人一眼看出这是型材而不是方块
        IIcon icon = block.getIcon(2, 0);
        if (icon == null) {
            return;
        }
        Tessellator t = Tessellator.instance;
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 0.25D, 0.125D);
        t.startDrawingQuads();
        t.setTranslation(-0.5D, -0.5D, -0.5D);
        t.setColorOpaque_F(0.92F, 0.92F, 0.95F);
        rb.renderFaceYNeg(block, 0.0D, 0.0D, 0.0D, icon);
        rb.renderFaceYPos(block, 0.0D, 0.0D, 0.0D, icon);
        rb.renderFaceZNeg(block, 0.0D, 0.0D, 0.0D, icon);
        rb.renderFaceZPos(block, 0.0D, 0.0D, 0.0D, icon);
        rb.renderFaceXNeg(block, 0.0D, 0.0D, 0.0D, icon);
        rb.renderFaceXPos(block, 0.0D, 0.0D, 0.0D, icon);
        t.setTranslation(0.0D, 0.0D, 0.0D);
        t.draw();
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z,
                                    Block block, int modelId, RenderBlocks rb) {
        if (!(block instanceof BlockTrim)) {
            return false;
        }
        int shape = ((BlockTrim) block).shape();
        int meta = world.getBlockMetadata(x, y, z);
        if (meta < META_MIN || meta > META_MAX) {
            meta = 2;
        }
        float[] b = BOX[shape * 4 + (meta - META_MIN)];
        if (b == null) {
            return true;
        }

        int data = 0;
        TileEntity te = world.getTileEntity(x, y, z);
        if (te instanceof TileDecor) {
            data = ((TileDecor) te).data();
        }
        // 线脚本身就是型材，整条都用装饰色（没有"只染边框"这回事）。
        // data == 0 时 edgeTint 出白 —— 乘白就是型材原色。
        DecorData.edgeTint(data, tint);

        rb.setRenderBounds(b[0], b[1], b[2], b[3], b[4], b[5]);
        rb.renderStandardBlockWithColorMultiplier(block, x, y, z, tint[0], tint[1], tint[2]);
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        return true;
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return true;
    }

    @Override
    public int getRenderId() {
        return StructuraRender.TRIM;
    }
}
