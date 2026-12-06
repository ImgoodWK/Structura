package structura.compat.ae2;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Slot;
import net.minecraft.inventory.Container;
import net.minecraft.item.ItemStack;

import structura.Structura;

/**
 * AE 样板供应器的容器（0.76.0）：3×9 个标记格 + 玩家背包。
 *
 * <p>标记格每格只收一块定制板（上限 1，见 {@code TilePanelPatterns}）。
 * 这些格子不参与任何管道自动化 —— 它们是"样板"，不是库存。
 */
public class ContainerPanelPatterns extends Container {

    public static final int GRID_X = 8;
    public static final int GRID_Y = 18;
    public static final int COLS = 9;
    public static final int ROWS = 3;

    public static final int INV_Y = 84;
    public static final int HOTBAR_Y = 142;

    private final TilePanelPatterns te;

    public ContainerPanelPatterns(InventoryPlayer inv, TilePanelPatterns te) {
        this.te = te;
        for (int row = 0; row < ROWS; row++) {
            for (int col = 0; col < COLS; col++) {
                int idx = row * COLS + col;
                addSlotToContainer(new Slot(te, idx, GRID_X + col * 18, GRID_Y + row * 18) {
                    @Override
                    public boolean isItemValid(ItemStack stack) {
                        return stack != null && stack.getItem() == net.minecraft.item.Item.getItemFromBlock(
                                Structura.CUSTOM_PANEL);
                    }

                    @Override
                    public int getSlotStackLimit() {
                        return 1;
                    }
                });
            }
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

    public TilePanelPatterns te() {
        return te;
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        return te.isUseableByPlayer(player);
    }

    /** Shift 点击：背包里的板子依次塞进空格子。 */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer player, int index) {
        if (index < 0 || index >= inventorySlots.size()) {
            return null;
        }
        Slot slot = (Slot) inventorySlots.get(index);
        if (slot == null || !slot.getHasStack()) {
            return null;
        }
        ItemStack stack = slot.getStack();
        if (index < 27) {
            if (!mergeItemStack(stack, 27, inventorySlots.size(), true)) {
                return null;
            }
        } else if (!mergeItemStack(stack, 0, 27, false)) {
            return null;
        }
        if (stack.stackSize <= 0) {
            slot.putStack(null);
        } else {
            slot.onSlotChanged();
        }
        return stack;
    }
}
