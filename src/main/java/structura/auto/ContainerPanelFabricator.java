package structura.auto;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

import structura.Structura;

/**
 * 装饰板合成台的容器（0.76.0）。四个槽 + 玩家背包。
 *
 * <p>产物槽拒绝手动放入（{@code isItemValid = false}）：它是机器吐出来的地方，
 * 手动塞进去只会变成"喂给下一台机器的原料"，很迷惑。
 */
public class ContainerPanelFabricator extends Container {

    public static final int TARGET_X = 26;
    public static final int IN_A_X = 62;
    public static final int IN_B_X = 80;
    public static final int OUT_X = 134;
    public static final int SLOT_Y = 22;

    public static final int INV_Y = 84;
    public static final int HOTBAR_Y = 142;

    private final TilePanelFabricator te;

    public ContainerPanelFabricator(InventoryPlayer inv, TilePanelFabricator te) {
        this.te = te;
        addSlotToContainer(new Slot(te, TilePanelFabricator.SLOT_TARGET, TARGET_X, SLOT_Y));
        addSlotToContainer(new Slot(te, TilePanelFabricator.SLOT_IN_A, IN_A_X, SLOT_Y));
        addSlotToContainer(new Slot(te, TilePanelFabricator.SLOT_IN_B, IN_B_X, SLOT_Y));
        addSlotToContainer(new Slot(te, TilePanelFabricator.SLOT_OUT, OUT_X, SLOT_Y) {
            @Override
            public boolean isItemValid(ItemStack stack) {
                return false;
            }
        });
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(new Slot(inv, col + row * 9 + 9, 8 + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(inv, col, 8 + col * 18, HOTBAR_Y));
        }
    }

    public TilePanelFabricator te() {
        return te;
    }

    @Override
    public boolean canInteractWith(EntityPlayer player) {
        return te.isUseableByPlayer(player);
    }

    /**
     * Shift 点击：
     * <ul>
     *   <li>从背包点定制板 → 进目标槽（空着才进）；</li>
     *   <li>从背包点方块 → 进两个原料槽；</li>
     *   <li>从产物槽点 → 回背包。</li>
     * </ul>
     */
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
        if (index == TilePanelFabricator.SLOT_OUT) {
            // 产物 → 背包
            if (!mergeItemStack(stack, 4, inventorySlots.size(), true)) {
                return null;
            }
            slot.onSlotChange(stack, stack);
            if (stack.stackSize <= 0) {
                slot.putStack(null);
            }
            return stack;
        }
        if (index < 4) {
            // 机器槽 → 背包
            if (!mergeItemStack(stack, 4, inventorySlots.size(), true)) {
                return null;
            }
            if (stack.stackSize <= 0) {
                slot.putStack(null);
            }
            return stack;
        }
        // 背包 → 机器
        boolean isPanel = stack.getItem() == net.minecraft.item.Item.getItemFromBlock(Structura.CUSTOM_PANEL);
        if (isPanel) {
            Slot t = (Slot) inventorySlots.get(TilePanelFabricator.SLOT_TARGET);
            if (t.getHasStack()) {
                return null;
            }
            t.putStack(stack.splitStack(1));
        } else {
            Slot a = (Slot) inventorySlots.get(TilePanelFabricator.SLOT_IN_A);
            Slot b = (Slot) inventorySlots.get(TilePanelFabricator.SLOT_IN_B);
            Slot target = !a.getHasStack() ? a : (!b.getHasStack() ? b : null);
            if (target == null) {
                return null;
            }
            target.putStack(stack.splitStack(1));
        }
        if (stack.stackSize <= 0) {
            slot.putStack(null);
        }
        return stack;
    }
}
