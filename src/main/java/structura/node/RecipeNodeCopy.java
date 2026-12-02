package structura.node;

import net.minecraft.init.Items;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

/**
 * 同 id 补货配方：1 个节点 + 2 个铁锭 → 8 个同组号的节点。
 *
 * <p><b>为什么要求"铁锭必须是两个各 1 个的格子"</b>：1.7.10 的
 * {@code SlotCrafting.onPickupFromSlot} 是"每个非空格子各减 1"，
 * 不看配方实际吃多少。如果一个格子里放 2 个铁锭就放行，只会被扣 1 个 ——
 * 等于凭空增殖。所以 {@code matches} 只认"恰好 3 格、各 1 个"。
 *
 * <p>产物 NBT 直接从源节点拷，这样补出来的才能接上原来那条线。
 */
public class RecipeNodeCopy implements IRecipe {

    private final ItemStack icon;

    public RecipeNodeCopy(ItemStack icon) {
        this.icon = icon;
    }

    /** 找到那唯一的节点格子；不满足"1 节点 + 2 铁"就返回 null。 */
    private static ItemStack scan(InventoryCrafting inv) {
        ItemStack node = null;
        int ironSlots = 0;
        int filled = 0;
        for (int i = 0; i < inv.getSizeInventory(); i++) {
            ItemStack s = inv.getStackInSlot(i);
            if (s == null) {
                continue;
            }
            filled++;
            if (s.getItem() instanceof ItemBlockNode) {
                if (node != null || s.stackSize != 1) {
                    return null;
                }
                node = s;
            } else if (s.getItem() == Items.iron_ingot) {
                if (s.stackSize != 1) {
                    return null;
                }
                ironSlots++;
            } else {
                return null;
            }
        }
        if (node == null || ironSlots != 2 || filled != 3) {
            return null;
        }
        return node;
    }

    @Override
    public boolean matches(InventoryCrafting inv, World world) {
        return scan(inv) != null;
    }

    @Override
    public ItemStack getCraftingResult(InventoryCrafting inv) {
        ItemStack src = scan(inv);
        if (src == null) {
            return null;
        }
        ItemStack out = new ItemStack(icon.getItem(), 8);
        NBTTagCompound tag = src.getTagCompound();
        if (tag != null) {
            out.setTagCompound((NBTTagCompound) tag.copy());
        }
        return out;
    }

    @Override
    public int getRecipeSize() {
        return 3;
    }

    @Override
    public ItemStack getRecipeOutput() {
        return new ItemStack(icon.getItem(), 8);
    }
}
