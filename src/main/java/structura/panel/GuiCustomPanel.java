package structura.panel;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;

import org.lwjgl.opengl.GL11;

import structura.Structura;

/**
 * 定制装饰板的 GUI（0.76.0）。
 *
 * <h3>为什么用原生 Container/GuiContainer</h3>
 * 这个 mod 其它面板（调色台、节点）都是手写 {@code GuiScreen} + 自定义包 ——
 * 它们没有物品槽。这里有真槽位，手写拖放/同步/Shift 点击是一条不该自己重铺的路，
 * 所以第一次把 {@code Container} 用起来。
 *
 * <h3>画法</h3>
 * 不引自己的 GUI 贴图（那要多一套资源、还要按 UI 缩放对齐）：整块用
 * {@code drawRect} 画两层矩形，再把槽位、文字、勾选框摆上去。少即是多。
 */
public class GuiCustomPanel extends GuiContainer {

    private static final int W = 176;
    private static final int H = 200;

    private static final int BTN_APPLY = 0;
    private static final int BTN_CLEAR = 1;

    /** 勾选框位置（GUI 局部坐标）。 */
    private static final int BOX_X = 144;
    private static final int BOX_A = 40;
    private static final int BOX_B = 54;
    private static final int BOX = 10;

    private final ContainerCustomPanel cont;
    private final int tx;
    private final int ty;
    private final int tz;

    private boolean glowA;
    private boolean glowB;
    private GuiButton apply;

    public GuiCustomPanel(ContainerCustomPanel cont, int x, int y, int z) {
        super(cont);
        this.cont = cont;
        this.tx = x;
        this.ty = y;
        this.tz = z;
        this.xSize = W;
        this.ySize = H;
        TileCustomPanel te = te();
        if (te != null) {
            glowA = te.data().glow(0);
            glowB = te.data().glow(1);
        }
    }

    private TileCustomPanel te() {
        if (mc == null || mc.theWorld == null) {
            return null;
        }
        TileEntity t = mc.theWorld.getTileEntity(tx, ty, tz);
        return t instanceof TileCustomPanel ? (TileCustomPanel) t : null;
    }

    @Override
    public void initGui() {
        super.initGui();
        buttonList.clear();
        apply = new GuiButton(BTN_APPLY, guiLeft + 8, guiTop + 72, 76, 18, "写入");
        buttonList.add(apply);
        buttonList.add(new GuiButton(BTN_CLEAR, guiLeft + 92, guiTop + 72, 76, 18, "清空"));
    }

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b == null) {
            return;
        }
        if (b.id == BTN_APPLY) {
            int mask = (glowA ? 1 : 0) | (glowB ? 2 : 0);
            Structura.NET.sendToServer(new PacketPanelApply(tx, ty, tz, mask,
                    PacketPanelApply.ACTION_APPLY));
        } else if (b.id == BTN_CLEAR) {
            Structura.NET.sendToServer(new PacketPanelApply(tx, ty, tz, 0,
                    PacketPanelApply.ACTION_CLEAR));
        }
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) {
        if (button == 0 && inBox(mx, my, BOX_A)) {
            glowA = !glowA;
            return;
        }
        if (button == 0 && inBox(mx, my, BOX_B)) {
            glowB = !glowB;
            return;
        }
        super.mouseClicked(mx, my, button);
    }

    private boolean inBox(int mx, int my, int boxY) {
        int x = guiLeft + BOX_X;
        int y = guiTop + boxY;
        return mx >= x && mx < x + BOX && my >= y && my < y + BOX;
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partial, int mx, int my) {
        GL11.glDisable(GL11.GL_LIGHTING);
        // 外框 + 内芯
        drawRect(guiLeft - 1, guiTop - 1, guiLeft + W + 1, guiTop + H + 1, 0xFF3A4046);
        drawRect(guiLeft, guiTop, guiLeft + W, guiTop + H, 0xF014181C);
        // 两个待写入槽的槽底
        for (int i = 0; i < PanelData.CELLS; i++) {
            int sx = guiLeft + ContainerCustomPanel.SLOT_X + i * ContainerCustomPanel.SLOT_DX - 1;
            int sy = guiTop + ContainerCustomPanel.SLOT_Y - 1;
            drawRect(sx, sy, sx + 18, sy + 18, 0xFF5A6169);
            drawRect(sx + 1, sy + 1, sx + 17, sy + 17, 0xFF0E1114);
        }
        // 勾选框
        drawBox(guiLeft + BOX_X, guiTop + BOX_A, glowA);
        drawBox(guiLeft + BOX_X, guiTop + BOX_B, glowB);
    }

    private void drawBox(int x, int y, boolean on) {
        drawRect(x, y, x + BOX, y + BOX, 0xFF7A838C);
        drawRect(x + 1, y + 1, x + BOX - 1, y + BOX - 1, on ? 0xFF35D06A : 0xFF1A1E22);
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mx, int my) {
        fontRendererObj.drawString("定制装饰板", 8, 6, 0xE8ECEE);
        // 行标签紧挨着勾选框，不要甩到左边 —— 两个槽在 (64,18)/(96,18)，
        // 文字放在 x=10 时玩家得自己猜"格 A"指的是哪个槽。
        fontRendererObj.drawString("A", 96, BOX_A + 1, 0xC8CED2);
        fontRendererObj.drawString("B", 96, BOX_B + 1, 0xC8CED2);
        fontRendererObj.drawString("发光", BOX_X - 34, BOX_A + 1, 0xC8CED2);
        fontRendererObj.drawString("发光", BOX_X - 34, BOX_B + 1, 0xC8CED2);

        TileCustomPanel te = te();
        String line;
        if (te == null) {
            line = "";
        } else {
            line = "已写入：" + describe(te, 0) + "  /  " + describe(te, 1);
        }
        fontRendererObj.drawString(line, 8, 96, 0x9AA3AA);
        fontRendererObj.drawString(StatCollector.translateToLocal("container.inventory"),
                8, ContainerCustomPanel.INV_Y - 11, 0x9AA3AA);
    }

    private static String describe(TileCustomPanel te, int cell) {
        if (!te.data().filled(cell)) {
            return "空";
        }
        ItemStack s = new ItemStack(te.data().block(cell), 1, te.data().meta(cell));
        String n = s.getItem() == null ? te.data().name(cell) : s.getDisplayName();
        return n + (te.data().glow(cell) ? "·亮" : "");
    }
}
