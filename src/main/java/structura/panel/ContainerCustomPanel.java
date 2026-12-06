package structura.panel;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

/**
 * 定制装饰板的容器（0.76.0）：两个"待写入"槽 + 玩家背包。
 *
 * <p>玩家背包那 36 格是标准摆法，坐标和 {@link GuiCustomPanel} 里画的格子必须一致；
 * 两边都写在常量里，改一处就要改另一处。
 */
public class ContainerCustomPanel extends Container {

    /** 两个待写入槽的位置（GUI 局部坐标）。 */
    public static final int SLOT_X = 64;
    public static final int SLOT_Y = 18;
    public static final int SLOT_DX = 32;

    /** 玩家背包起始 y / 快捷栏 y。 */
    public static final int INV_Y = 120;
    public static final int HOTBAR_Y = 178;

    private final TileCustomPanel panel;

    public ContainerCustomPanel(InventoryPlayer inv, TileCustomPanel panel) {
        this.panel = panel;
        for (int i = 0; i < PanelData.CELLS; i++) {
            addSlotToContainer(new Slot(panel, i, SLOT_X + i * SLOT_DX, SLOT_Y) {
                @Override
                public boolean isItemValid(ItemStack stack) {
                    // 只收"能解析成方块"的东西：书、工具塞进来没有意义
                    return panel.isItemValidForSlot(0, stack);
                }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(new Slot(inv, col + row * 9 + 9, 8 + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(inv, col, 8 + col * 18, HOTBAR_Y));
        }
    }

    public TileCustomPanel panel() {
        return panel;
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        return panel.isUseableByPlayer(player);
    }

    /**
     * Shift 点击：从背包快速放进两个空槽。
     * <p>只处理"背包 → 待写入槽"这一个方向；反方向不接（那两个槽本来就是要被消耗的，
     * 手点到背包就够了）。
     */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        Slot slot = index >= 0 && index < inventorySlots.size() ? (Slot) inventorySlots.get(index) : null;
        if (slot == null || !slot.getHasStack()) {
            return null;
        }
        if (index < PanelData.CELLS) {
            return null;
        }
        ItemStack stack = slot.getStack();
        if (!panel.isItemValidForSlot(0, stack)) {
            return null;
        }
        for (int i = 0; i < PanelData.CELLS; i++) {
            Slot target = (Slot) inventorySlots.get(i);
            if (!target.getHasStack()) {
                target.putStack(stack.splitStack(1));
                if (stack.stackSize <= 0) {
                    slot.putStack(null);
                }
                return stack;
            }
        }
        return null;
    }
}
