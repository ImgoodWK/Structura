package structura.node;

import java.util.Random;

import net.minecraft.init.Items;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.world.World;

/**
 * 首批 64 个节点桩的配方：
 * <pre>
 *   铁 铁 铁
 *   铁 萤 铁
 *   铁 红 铁
 * </pre>
 *
 * <p>为什么不用 {@code GameRegistry.addRecipe}：原版有序配方的产物是<b>同一个</b>
 * ItemStack 实例，NBT 会在每次合成时被原样复制 —— 那样全世界所有批次都会是同一个组号。
 * 这里每次 {@code getCraftingResult} 现生成一个随机 gid。
 */
public class RecipeNodeBatch implements IRecipe {

    private static final Random RAND = new Random();

    private final ItemStack icon;

    public RecipeNodeBatch(ItemStack icon) {
        this.icon = icon;
    }

    private static boolean is(ItemStack s, net.minecraft.item.Item item) {
        return s != null && s.getItem() == item;
    }

    @Override
    public boolean matches(InventoryCrafting inv, World world) {
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3; col++) {
                ItemStack s = inv.getStackInRowAndColumn(col, row);
                if (row == 1 && col == 1) {
                    if (!is(s, Items.glowstone_dust)) {
                        return false;
                    }
                } else if (row == 2 && col == 1) {
                    if (!is(s, Items.redstone)) {
                        return false;
                    }
                } else if (!is(s, Items.iron_ingot)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public ItemStack getCraftingResult(InventoryCrafting inv) {
        int gid = RAND.nextInt() & 0x7FFFFFFF;
        if (gid == 0) {
            gid = 1;
        }
        ItemStack out = new ItemStack(icon.getItem(), NodeData.MAX_NODES);
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("gid", gid);
        out.setTagCompound(tag);
        return out;
    }

    @Override
    public int getRecipeSize() {
        return 9;
    }

    @Override
    public ItemStack getRecipeOutput() {
        return new ItemStack(icon.getItem(), NodeData.MAX_NODES);
    }
}
