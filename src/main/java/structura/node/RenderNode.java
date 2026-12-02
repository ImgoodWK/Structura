package structura.node;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.world.IBlockAccess;

import cpw.mods.fml.client.registry.ISimpleBlockRenderingHandler;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

import structura.StructuraRender;

/**
 * 节点桩的「占位」方块渲染器：<b>一个顶点都不发</b>，只把这一格认领下来。
 *
 * <h3>为什么需要一个什么都不画的 ISBRH</h3>
 * 第一版 {@code getRenderType()} 直接返回 -1（"不进 RenderBlocks"）。理论上 TESR
 * 不受它影响，但 {@code -1} 在本工程里没有任何先例，而 Angelica / celeritas 对
 * {@code renderType < 0} 的方块有它自己的短路逻辑 —— 一旦连这一格的方块实体一起跳过，
 * 画面就是"有碰撞、有选择框、什么都不画"。
 *
 * <p>返回一个真实的 render id 并在 {@code renderWorldBlock} 里返回 {@code true}，
 * 表示"这块我处理了"：区块网格里这一格留空，本体全部由 {@link NodeTesr} 每帧现画。
 * 顺带这里会写一行日志 —— 只有它和 TESR 那行一起出现，才能证明"方块进了渲染管线"。
 */
@SideOnly(Side.CLIENT)
public class RenderNode implements ISimpleBlockRenderingHandler {

    private static boolean said;

    @Override
    public int getRenderId() {
        return StructuraRender.NODE;
    }

    @Override
    public boolean renderWorldBlock(IBlockAccess world, int x, int y, int z, Block block,
                                    int modelId, RenderBlocks renderer) {
        if (!said) {
            said = true;
            String msg = "节点桩 ISBRH 已被调用（本体由 TESR 画，这里只认领格子）";
            cpw.mods.fml.common.FMLLog.info("[Structura] " + msg);
            try {
                java.io.FileWriter w = new java.io.FileWriter("_node.log", true);
                w.write(msg + "\n");
                w.close();
            } catch (Throwable ignored) {
                // 写不了就算了
            }
        }
        // true = 这个方块已经处理过了，别再让 RenderBlocks 画一个实心立方体盖上去
        return true;
    }

    @Override
    public void renderInventoryBlock(Block block, int metadata, int modelId, RenderBlocks renderer) {
        // 物品栏用 2D 图标，见 shouldRender3DInInventory
    }

    @Override
    public boolean shouldRender3DInInventory(int modelId) {
        return false;
    }
}
