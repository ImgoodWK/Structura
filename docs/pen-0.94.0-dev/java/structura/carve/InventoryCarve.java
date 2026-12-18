package structura.carve;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.StatCollector;

/**
 * 雕刻工具的耗材袋（0.80.0）：<b>4 格</b>，存在工具物品自己的 NBT 里。
 *
 * <h3>为什么不是"再做一个背包方块"</h3>
 * 耗材是"跟着这把笔走的"：换一把笔就该换一套料，掉在包里的 4 格料也跟着物品走。
 * 做成方块反而要玩家每次搬货，和"手上活"这个定位相反。
 *
 * <h3>为什么每次读写都现找工具，而不是构造时存一个 ItemStack</h3>
 * 面板开着的时候玩家可以合法地换快捷栏（虽然会关掉面板，但 {@code Container}
 * 的构造和 tick 之间仍有空档）。存下来的那个 {@code ItemStack} 一旦被丢出/塞进箱子，
 * 往它身上写的 NBT 就是<b>凭空多出来的一份</b>，外观上完全看不出来。
 * 现找的代价是遍历 36 格，一 tick 最多几次 —— 不值得为它省。
 *
 * <h3>为什么客户端不写</h3>
 * 面板上的搬运是服务端的 {@code Container.slotClick} 执行的；客户端那半边
 * 收到 {@code S2FPacketSetSlot} 后也会走到 {@link #setInventorySlotContents}，
 * 如果照写，"客户端写的这一份"会被服务端下一次同步覆盖 —— 中间那几帧是真值，
 * 之后就莫名其妙地退回去。所以 {@link #flush()} 里有一道 {@code isRemote} 判断。
 */
public class InventoryCarve implements IInventory {

    /** 料槽数。和 {@code CarveCfg} 里 sel 的 2 位对应。 */
    public static final int SLOTS = 4;

    /** NBT 键：料槽列表。 */
    static final String KEY = "mat";

    private final EntityPlayer player;
    private final ItemStack[] slots = new ItemStack[SLOTS];

    public InventoryCarve(EntityPlayer player) {
        this.player = player;
        load();
    }

    // ------------------------------------------------------------ 找工具

    /**
     * 找"要读写哪把笔"：<b>手上那一格</b>，不做背包遍历。
     *
     * <p>0.80.0 初版是"遍历背包找第一把"，看似更宽容，实际上有个真实的坑：
     * 面板开着的时候玩家滚一下快捷栏，{@code flush()} 就会把上一位的料写进<b>另一把笔</b>。
     * 只认当前格之后这件事根本不会发生 —— 滚走的那一瞬间
     * {@code Container.canInteractWith} 变 false，服务端直接把面板关掉。
     */
    public static ItemStack tool(EntityPlayer player) {
        if (player == null || player.inventory == null) {
            return null;
        }
        InventoryPlayer inv = player.inventory;
        int sel = inv.currentItem;
        if (sel < 0 || sel >= inv.mainInventory.length) {
            return null;
        }
        ItemStack held = inv.mainInventory[sel];
        return held != null && held.getItem() instanceof ItemCarveTool ? held : null;
    }

    // ------------------------------------------------------------ NBT 读写

    private void load() {
        for (int i = 0; i < SLOTS; i++) {
            slots[i] = null;
        }
        ItemStack stack = tool(player);
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        if (tag == null || !tag.hasKey(KEY)) {
            return;
        }
        NBTTagList list = tag.getTagList(KEY, 10);
        for (int i = 0; i < list.tagCount(); i++) {
            NBTTagCompound c = list.getCompoundTagAt(i);
            int idx = c.getByte("Slot") & 3;
            ItemStack s = ItemStack.loadItemStackFromNBT(c);
            if (s != null) {
                slots[idx] = s;
            }
        }
    }

    /** 把 4 格写回工具 NBT。客户端直接跳过（见类注释）。 */
    public void flush() {
        if (player == null || player.worldObj == null || player.worldObj.isRemote) {
            return;
        }
        ItemStack stack = tool(player);
        if (stack == null) {
            return;
        }
        NBTTagCompound tag = CarveCfg.tagOf(stack);
        if (!any()) {
            // 全空就把键删掉，别在 NBT 里留一个空列表：物品 tooltip / 合成台复制
            // 都会照抄 NBT，空列表会让"看起来有料"的判断复杂化。
            tag.removeTag(KEY);
            return;
        }
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < SLOTS; i++) {
            if (slots[i] == null) {
                continue;
            }
            NBTTagCompound c = new NBTTagCompound();
            c.setByte("Slot", (byte) i);
            // 写副本：直接把活对象写进去，之后它在背包里被改动，NBT 会跟着"自己变"
            slots[i].writeToNBT(c);
            list.appendTag(c);
        }
        tag.setTag(KEY, list);
    }

    private boolean any() {
        for (int i = 0; i < SLOTS; i++) {
            if (slots[i] != null) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ IInventory

    @Override
    public int getSizeInventory() {
        return SLOTS;
    }

    @Override
    public ItemStack getStackInSlot(int i) {
        return i >= 0 && i < SLOTS ? slots[i] : null;
    }

    @Override
    public ItemStack decrStackSize(int i, int n) {
        if (i < 0 || i >= SLOTS || slots[i] == null) {
            return null;
        }
        ItemStack s = slots[i];
        if (s.stackSize <= n) {
            slots[i] = null;
            flush();
            return s;
        }
        ItemStack out = s.splitStack(n);
        flush();
        return out;
    }

    @Override
    public ItemStack getStackInSlotOnClosing(int i) {
        if (i < 0 || i >= SLOTS) {
            return null;
        }
        ItemStack s = slots[i];
        slots[i] = null;
        return s;
    }

    @Override
    public void setInventorySlotContents(int i, ItemStack stack) {
        if (i < 0 || i >= SLOTS) {
            return;
        }
        slots[i] = stack;
        if (stack != null && stack.stackSize > getInventoryStackLimit()) {
            stack.stackSize = getInventoryStackLimit();
        }
        flush();
    }

    @Override
    public String getInventoryName() {
        return StatCollector.translateToLocal("structura.carve.gui.mat");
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
    public void markDirty() {
        flush();
    }

    @Override
    public boolean isUseableByPlayer(EntityPlayer p) {
        return tool(p) != null;
    }

    @Override
    public void openInventory() {
    }

    @Override
    public void closeInventory() {
        flush();
    }

    /**
     * 只收"能当洞底"的东西：方块。工具、书、食物塞进来没有意义，
     * 而且 {@link CarveMesh} 拿不到图标会画成黑白格。
     */
    @Override
    public boolean isItemValidForSlot(int i, ItemStack stack) {
        if (stack == null || !(stack.getItem() instanceof ItemBlock)) {
            return false;
        }
        Block b = Block.getBlockFromItem(stack.getItem());
        return b != null && b.getRenderType() >= 0;
    }
}
