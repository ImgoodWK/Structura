package structura.auto;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.ISidedInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;

import structura.Structura;
import structura.panel.PanelData;

/**
 * 装饰板合成台（0.76.0）：没装 AE 时的自动化半自动版本。
 *
 * <h3>怎么用</h3>
 * <ul>
 *   <li><b>目标槽</b>（0）：放一块定制好的装饰板，它定义"要做什么"。</li>
 *   <li><b>原料槽</b>（1、2）：放这块板两种材质对应的方块。两格材质一样时，两槽合起来要有 2 个。</li>
 *   <li><b>产物槽</b>（3）：够料就自动出一块，产量 1 / 10 tick。</li>
 * </ul>
 *
 * <h3>为什么目标槽不放进去也没事</h3>
 * 目标只是"配方卡"，<b>永远不消耗</b>，管道也够不到它（见
 * {@link #getAccessibleSlotsFromSide}）—— 免得漏斗顺手把配方抽走、机器突然停摆。
 *
 * <h3>性能</h3>
 * 每 10 tick 才跑一次 {@link #updateEntity} 里的判断，且"产物槽满了 / 原料不够"
 * 这两种最常见的情况都是先比 stack 再动数组，不产生任何对象。
 */
public class TilePanelFabricator extends TileEntity implements ISidedInventory {

    public static final int SLOT_TARGET = 0;
    public static final int SLOT_IN_A = 1;
    public static final int SLOT_IN_B = 2;
    public static final int SLOT_OUT = 3;
    public static final int SLOTS = 4;

    /** 10 tick 一次。1 秒 2 块，比手点快，又不至于一进料就把机器抽干。 */
    private static final int PERIOD = 10;

    private final ItemStack[] inv = new ItemStack[SLOTS];
    private int tick;

    @Override
    public void updateEntity() {
        if (worldObj == null || worldObj.isRemote) {
            return;
        }
        if (++tick < PERIOD) {
            return;
        }
        tick = 0;
        if (craft()) {
            markDirty();
        }
    }

    /** 一次尝试。返回 true = 真的产出了。 */
    private boolean craft() {
        PanelData d = PanelData.of(inv[SLOT_TARGET]);
        if (d.isBlank()) {
            return false;
        }
        Block b0 = d.block(0);
        Block b1 = d.block(1);
        if (b0 == null || b1 == null) {
            return false;
        }
        ItemStack proto = new ItemStack(Structura.CUSTOM_PANEL, 1, 0);
        d.applyTo(proto);

        // 产物槽：空着，或者装着同一块板且还没满
        // 注意不能用 ItemStack.areItemStacksEqual —— 它连 stackSize 一起比，
        // 产物槽里一叠到 2 个就会被判成"不是同一种板"，机器只出 1 块就永久卡住。
        // 用 isItemEqual + areItemStackTagsEqual 只比"东西"和"NBT"，不比数量。
        if (inv[SLOT_OUT] != null) {
            if (!inv[SLOT_OUT].isItemEqual(proto)
                    || !ItemStack.areItemStackTagsEqual(inv[SLOT_OUT], proto)
                    || inv[SLOT_OUT].stackSize >= inv[SLOT_OUT].getMaxStackSize()) {
                return false;
            }
        }

        int m0 = d.meta(0);
        int m1 = d.meta(1);
        boolean same = b0 == b1 && m0 == m1;
        int need = same ? 2 : 1;
        if (count(b0, m0) < need || (same ? false : count(b1, m1) < 1)) {
            return false;
        }
        // 原料够：扣料
        if (same) {
            take(b0, m0, 2);
        } else {
            take(b0, m0, 1);
            take(b1, m1, 1);
        }
        if (inv[SLOT_OUT] == null) {
            inv[SLOT_OUT] = proto;
        } else {
            inv[SLOT_OUT].stackSize++;
        }
        return true;
    }

    private int count(Block b, int meta) {
        int n = 0;
        for (int i = SLOT_IN_A; i <= SLOT_IN_B; i++) {
            if (matches(inv[i], b, meta)) {
                n += inv[i].stackSize;
            }
        }
        return n;
    }

    private void take(Block b, int meta, int n) {
        for (int i = SLOT_IN_A; i <= SLOT_IN_B && n > 0; i++) {
            if (!matches(inv[i], b, meta)) {
                continue;
            }
            int use = Math.min(n, inv[i].stackSize);
            inv[i].stackSize -= use;
            n -= use;
            if (inv[i].stackSize <= 0) {
                inv[i] = null;
            }
        }
    }

    private static boolean matches(ItemStack s, Block b, int meta) {
        if (s == null || s.getItem() == null || s.stackSize <= 0) {
            return false;
        }
        return Block.getBlockFromItem(s.getItem()) == b && s.getItemDamage() == meta;
    }

    // ------------------------------------------------------------ NBT
    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        for (int i = 0; i < SLOTS; i++) {
            if (inv[i] != null) {
                NBTTagCompound s = new NBTTagCompound();
                inv[i].writeToNBT(s);
                tag.setTag("s" + i, s);
            }
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        for (int i = 0; i < SLOTS; i++) {
            inv[i] = tag.hasKey("s" + i) ? ItemStack.loadItemStackFromNBT(tag.getCompoundTag("s" + i)) : null;
        }
    }

    // ------------------------------------------------------------ IInventory
    @Override
    public int getSizeInventory() {
        return SLOTS;
    }

    @Override
    public ItemStack getStackInSlot(int i) {
        return i >= 0 && i < SLOTS ? inv[i] : null;
    }

    @Override
    public ItemStack decrStackSize(int i, int n) {
        if (i < 0 || i >= SLOTS || inv[i] == null) {
            return null;
        }
        ItemStack out;
        if (inv[i].stackSize <= n) {
            out = inv[i];
            inv[i] = null;
        } else {
            out = inv[i].splitStack(n);
            if (inv[i].stackSize <= 0) {
                inv[i] = null;
            }
        }
        markDirty();
        return out;
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int i) {
        return null;
    }

    @Override
    public void setInventorySlotContents(int i, ItemStack stack) {
        if (i < 0 || i >= SLOTS) {
            return;
        }
        inv[i] = stack;
        if (stack != null && stack.stackSize > getInventoryStackLimit()) {
            stack.stackSize = getInventoryStackLimit();
        }
        markDirty();
    }

    @Override
    public String getInventoryName() {
        return "container.structura.fabricator";
    }

    @Override
    public boolean hasCustomInventoryName() {
        return false;
    }

    @Override
    public int getInventoryStackLimit() {
        return 64;
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer p) {
        return worldObj != null && worldObj.getTileEntity(xCoord, yCoord, zCoord) == this
                && p.getDistanceSq(xCoord + 0.5D, yCoord + 0.5D, zCoord + 0.5D) <= 64.0D;
    }

    @Override
    public void openInventory() {
    }

    @Override
    public void closeInventory() {
        markDirty();
    }

    @Override
    public boolean isItemValidForSlot(int slot, ItemStack stack) {
        if (slot == SLOT_TARGET) {
            // 目标槽只收定制板
            return stack != null && stack.getItem() == net.minecraft.item.Item.getItemFromBlock(Structura.CUSTOM_PANEL);
        }
        if (slot == SLOT_OUT) {
            return false;
        }
        // 原料槽：只收方块（工具/粉塞进来没有意义）
        if (stack == null) {
            return false;
        }
        Block b = Block.getBlockFromItem(stack.getItem());
        return b != null && b != net.minecraft.init.Blocks.air;
    }

    // ------------------------------------------------------------ 管道 / 漏斗
    /**
     * 顶面只进料、底面只出料、侧面进出都可以，<b>目标槽谁都够不到</b>。
     * 这条访问规则同时管住了 {@code ISidedInventory} 的插入/抽出口径，
     * 漏斗、GT 管道、BC 管道、抽入机都按它走。
     */
    @Override
    public int[] getAccessibleSlotsFromSide(int side) {
        if (side == 1) {
            return new int[]{SLOT_IN_A, SLOT_IN_B};
        }
        if (side == 0) {
            return new int[]{SLOT_OUT};
        }
        return new int[]{SLOT_IN_A, SLOT_IN_B, SLOT_OUT};
    }

    @Override
    public boolean canInsertItem(int slot, ItemStack stack, int side) {
        return slot != SLOT_TARGET && slot != SLOT_OUT && isItemValidForSlot(slot, stack);
    }

    @Override
    public boolean canExtractItem(int slot, ItemStack stack, int side) {
        return slot == SLOT_OUT;
    }
}
