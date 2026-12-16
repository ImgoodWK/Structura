package structura.agent;

import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.item.ItemStack;

/** Simulate all deductions or refunds before writing the world. Never spill items or touch armor. */
final class Materials {
    private final InventoryPlayer inventory;
    private final ItemStack[] before, after;

    Materials(InventoryPlayer inventory) {
        this.inventory = inventory;
        before = new ItemStack[inventory.mainInventory.length];
        after = new ItemStack[before.length];
        for (int i = 0; i < before.length; i++) {
            before[i] = ItemStack.copyItemStack(inventory.mainInventory[i]);
            after[i] = ItemStack.copyItemStack(before[i]);
        }
    }

    private static boolean same(ItemStack stack, ItemStack unit) {
        return stack != null && stack.isItemEqual(unit) && ItemStack.areItemStackTagsEqual(stack,unit);
    }

    boolean reserve(ItemStack unit) {
        if (unit.getItem() == null) return false;
        for (int i = 0; i < after.length; i++) {
            if (!same(after[i],unit) || after[i].stackSize < 1) continue;
            if (--after[i].stackSize == 0) after[i] = null;
            return true;
        }
        return false;
    }

    void refund(ItemStack unit) {
        for (ItemStack stack : after) {
            if (same(stack,unit) && stack.stackSize < Math.min(inventory.getInventoryStackLimit(),stack.getMaxStackSize())) {
                stack.stackSize++;
                return;
            }
        }
        for (int i = 0; i < after.length; i++) {
            if (after[i] != null) continue;
            after[i] = unit.copy();
            return;
        }
        throw new IllegalArgumentException("Make room for all refunded materials first");
    }

    void commit() {
        for (int i = 0; i < before.length; i++)
            if (!ItemStack.areItemStacksEqual(before[i],inventory.mainInventory[i]))
                throw new IllegalStateException("Inventory changed during placement");
        for (int i = 0; i < after.length; i++)
            if (!ItemStack.areItemStacksEqual(before[i],after[i])) inventory.mainInventory[i] = after[i];
        inventory.markDirty();
    }
}
