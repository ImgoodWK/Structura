package structura.carve;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.InventoryPlayer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;

/**
 * 雕刻面板的容器（0.80.0）：4 个耗材槽 + 玩家背包 36 格。
 *
 * <h3>为什么这个容器不绑方块实体</h3>
 * 面板属于<b>手里那把笔</b>，不属于世界里的某一格。所以 {@code openGui} 的坐标传
 * {@code 0,0,0}，容器自己在构造时找一次工具（{@link InventoryCarve#tool}）。
 * 代价是"打开面板的这一刻手上必须有一把笔"—— 这条由发包那一侧保证。
 *
 * <h3>槽位坐标</h3>
 * 这里画的坐标和 {@link GuiCarve} 里描的格子必须一致，所以常量放在这里、
 * 由 GUI 直接引用，两边不各写一份（定制板当年就是两边各写一份，改一处忘另一处）。
 */
public class ContainerCarve extends Container {

    /** 耗材槽：x 起点、间距、y。 */
    public static final int MAT_X = 8;
    public static final int MAT_DX = 22;
    /**
     * 四个整宽按钮（形状 / 过渡 / 弧度 / 遮罩）+ 一行三个半宽开关（连接 / 形体 / 发光）之后。
     * <p>0.89.0：多了一行开关，整体下移 22。面板 228 → 246。
     */
    public static final int MAT_Y = 130;

    /** 玩家背包三行 y / 快捷栏 y。 */
    public static final int INV_Y = 164;
    public static final int HOTBAR_Y = 222;

    private final EntityPlayer player;
    private final InventoryCarve bag;

    public ContainerCarve(InventoryPlayer pinv, EntityPlayer player) {
        this.player = player;
        this.bag = new InventoryCarve(player);
        // 0.91.8：把玩家背包里所有雕刻笔的"连接"位迁成"独立"（位不变，语义翻了）。
        // 只在服务端写 —— 客户端写 NBT 会被下一次同步覆盖。失败就算了，
        // 这个迁移只影响"升级后新雕的格子会不会独立"，不影响已经雕好的。
        if (player != null && player.worldObj != null && !player.worldObj.isRemote) {
            try {
                for (int i = 0; i < player.inventory.getSizeInventory(); i++) {
                    CarveCfg.migrate(player.inventory.getStackInSlot(i));
                }
            } catch (Throwable ignored) {
                // 背包读不到就算了
            }
        }
        for (int i = 0; i < InventoryCarve.SLOTS; i++) {
            final int idx = i;
            addSlotToContainer(new Slot(bag, i, MAT_X + i * MAT_DX, MAT_Y) {
                @Override
                public boolean isItemValid(ItemStack stack) {
                    // 创造模式下也别放工具/杂物的口子
                    return bag.isItemValidForSlot(idx, stack);
                }

                @Override
                public int getSlotStackLimit() {
                    return 64;
                }
            });
        }
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlotToContainer(new Slot(pinv, col + row * 9 + 9, 8 + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlotToContainer(new Slot(pinv, col, 8 + col * 18, HOTBAR_Y));
        }
    }

    public InventoryCarve bag() {
        return bag;
    }

    /**
     * 手上（或背包里）还有笔才允许交互。
     * <p>返回 false 时服务端会关掉面板 —— 这正是"把笔丢出去，面板自己关掉"想要的行为。
     */
    @Override
    public boolean canInteractWith(EntityPlayer p) {
        return InventoryCarve.tool(p) != null;
    }

    /**
     * Shift 点击：背包 ↔ 耗材槽。
     * <p>耗材槽之间不合并 —— 4 个槽是"4 种料"，把它们合并成一种就失去分槽的意义了。
     */
    @Override
    public ItemStack transferStackInSlot(EntityPlayer p, int index) {
        Slot slot = index >= 0 && index < inventorySlots.size() ? (Slot) inventorySlots.get(index) : null;
        if (slot == null || !slot.getHasStack()) {
            return null;
        }
        ItemStack stack = slot.getStack();
        ItemStack copy = stack.copy();
        if (index < InventoryCarve.SLOTS) {
            // 料槽 -> 背包
            if (!mergeItemStack(stack, InventoryCarve.SLOTS, inventorySlots.size(), true)) {
                return null;
            }
        } else {
            // 背包 -> 料槽：只找空槽，不做同种合并（4 个槽是 4 种料）
            if (!bag.isItemValidForSlot(0, stack)) {
                return null;
            }
            int target = -1;
            for (int i = 0; i < InventoryCarve.SLOTS; i++) {
                if (bag.getStackInSlot(i) == null) {
                    target = i;
                    break;
                }
            }
            if (target < 0) {
                return null;
            }
            int want = Math.min(stack.stackSize, bag.getInventoryStackLimit());
            ItemStack put = stack.copy();
            put.stackSize = want;
            bag.setInventorySlotContents(target, put);
            stack.stackSize -= want;
        }
        if (stack.stackSize == 0) {
            slot.putStack(null);
        } else {
            slot.onSlotChanged();
        }
        return stack.stackSize == copy.stackSize ? null : copy;
    }

    @Override
    public void onContainerClosed(EntityPlayer p) {
        super.onContainerClosed(p);
        // 关面板时把缓存落一次：玩家可能刚把料塞进去、包还没发出去就按了 E
        bag.closeInventory();
    }
}
