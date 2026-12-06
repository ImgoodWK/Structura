package structura.auto;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.util.StatCollector;

import org.lwjgl.opengl.GL11;

/**
 * 装饰板合成台的界面（0.76.0）。
 *
 * <p>和定制板一样不引 GUI 贴图：两层 {@code drawRect} + 文字。四个槽各配一行小字，
 * 中间画一条从原料到产物的指示带（纯装饰，机器是 10 tick 一拍，没有可展示的进度）。
 */
public class GuiPanelFabricator extends GuiContainer {

    private static final int W = 176;
    private static final int H = 166;

    public GuiPanelFabricator(ContainerPanelFabricator cont) {
        super(cont);
        this.xSize = W;
        this.ySize = H;
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partial, int mx, int my) {
        GL11.glDisable(GL11.GL_LIGHTING);
        drawRect(guiLeft - 1, guiTop - 1, guiLeft + W + 1, guiTop + H + 1, 0xFF3A4046);
        drawRect(guiLeft, guiTop, guiLeft + W, guiTop + H, 0xF014181C);

        drawSlot(ContainerPanelFabricator.TARGET_X, ContainerPanelFabricator.SLOT_Y, 0xFF8A6A2A);
        drawSlot(ContainerPanelFabricator.IN_A_X, ContainerPanelFabricator.SLOT_Y, 0xFF5A6169);
        drawSlot(ContainerPanelFabricator.IN_B_X, ContainerPanelFabricator.SLOT_Y, 0xFF5A6169);
        drawSlot(ContainerPanelFabricator.OUT_X, ContainerPanelFabricator.SLOT_Y, 0xFF2F7A4A);

        // 原料 → 产物 的指示带
        int y = guiTop + ContainerPanelFabricator.SLOT_Y + 7;
        int x0 = guiLeft + ContainerPanelFabricator.IN_B_X + 22;
        int x1 = guiLeft + ContainerPanelFabricator.OUT_X - 6;
        drawRect(x0, y, x1, y + 2, 0xFF35D06A);
        drawRect(x1 - 3, y - 2, x1, y + 4, 0xFF35D06A);
    }

    private void drawSlot(int sx, int sy, int ring) {
        int x = guiLeft + sx - 1;
        int y = guiTop + sy - 1;
        drawRect(x, y, x + 18, y + 18, ring);
        drawRect(x + 1, y + 1, x + 17, y + 17, 0xFF0E1114);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mx, int my) {
        fontRendererObj.drawString("装饰板合成台", 8, 6, 0xE8ECEE);
        fontRendererObj.drawString("目标", ContainerPanelFabricator.TARGET_X - 2, 40, 0xD8B36A);
        fontRendererObj.drawString("原料", ContainerPanelFabricator.IN_A_X - 2, 40, 0xC8CED2);
        fontRendererObj.drawString("产物", ContainerPanelFabricator.OUT_X - 2, 40, 0x7AD8A0);
        fontRendererObj.drawString(StatCollector.translateToLocal("container.inventory"),
                8, H - 92, 0x9AA3AA);
    }
}
