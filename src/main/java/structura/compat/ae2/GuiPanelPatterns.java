package structura.compat.ae2;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.util.StatCollector;

import org.lwjgl.opengl.GL11;

/**
 * AE 样板供应器的界面（0.76.0）：3×9 的标记格。
 *
 * <p>格子按 18px 铺满 176 宽，和原版样板终端一个密度。每格上限 1，
 * 所以它更像"一排样板槽"而不是仓库。顶上那行字顺带把"要接频道"这件事说出来 ——
 * 没频道时 AE 不认它是合成设备，玩家第一反应总是"机器坏了"。
 */
public class GuiPanelPatterns extends GuiContainer {

    private static final int W = 176;
    private static final int H = 166;

    public GuiPanelPatterns(ContainerPanelPatterns cont) {
        super(cont);
        this.xSize = W;
        this.ySize = H;
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partial, int mx, int my) {
        GL11.glDisable(GL11.GL_LIGHTING);
        drawRect(guiLeft - 1, guiTop - 1, guiLeft + W + 1, guiTop + H + 1, 0xFF3A4046);
        drawRect(guiLeft, guiTop, guiLeft + W, guiTop + H, 0xF014181C);
        for (int row = 0; row < ContainerPanelPatterns.ROWS; row++) {
            for (int col = 0; col < ContainerPanelPatterns.COLS; col++) {
                int x = guiLeft + ContainerPanelPatterns.GRID_X + col * 18 - 1;
                int y = guiTop + ContainerPanelPatterns.GRID_Y + row * 18 - 1;
                drawRect(x, y, x + 18, y + 18, 0xFF2F6E4A);
                drawRect(x + 1, y + 1, x + 17, y + 17, 0xFF0E1114);
            }
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mx, int my) {
        fontRendererObj.drawString("AE 样板供应器", 8, 5, 0xE8ECEE);
        fontRendererObj.drawString("3×9 · 每格一块板（要接频道）", 84, 5, 0x7FB08F);
        fontRendererObj.drawString(StatCollector.translateToLocal("container.inventory"),
                8, H - 92, 0x9AA3AA);
    }
}
