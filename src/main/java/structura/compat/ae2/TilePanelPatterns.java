package structura.compat.ae2;

import java.util.ArrayList;
import java.util.List;

import appeng.api.AEApi;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingProviderHelper;
import appeng.api.networking.events.MENetworkCraftingPatternChange;
import appeng.api.networking.security.MachineSource;
import appeng.api.networking.storage.IStorageGrid;
import appeng.api.storage.StorageChannel;
import appeng.api.storage.data.IAEItemStack;
import appeng.api.util.AECableType;
import appeng.api.util.DimensionalCoord;
import appeng.me.helpers.AENetworkProxy;
import appeng.me.helpers.IGridProxyable;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.ForgeDirection;

import structura.Structura;
import structura.panel.PanelData;

/**
 * AE 样板供应器（0.76.0）：把 3×9 格里的装饰板变成"网络里可合成的物品"。
 *
 * <h3>它怎么变成"可合成"</h3>
 * AE 的 {@code CraftingGridCache} 会遍历网络上所有实现 {@link ICraftingProvider}
 * 的机器，调 {@link #provideCrafting} 收样板。所以这里只要把每一块标记板包成
 * 一个 {@link PanelPattern} 交上去即可 —— 不需要写任何 GUI 侧的"假样板"。
 * 样板变了要往网络上发 {@link MENetworkCraftingPatternChange}，否则缓存不会刷新
 * （表现就是"格子里的板子换了，终端里还是旧的"）。
 *
 * <h3>下单之后发生了什么</h3>
 * AE 的合成 CPU 从网络里抽走原料、把原料塞进一个 {@link InventoryCrafting}，
 * 然后调 {@link #pushPattern}。这里的做法是<b>当场结算</b>：把推来的原料清空、
 * 生成成品、用 {@code IStorageGrid.postAlterationOfStoredItems} 直接写回网络存储。
 * 中间不落地成实体、不占内部缓存，所以没有"机器卡住"这种状态 ——
 * {@link #isBusy()} 恒 false。
 *
 * <h3>代价与限制</h3>
 * <ul>
 *   <li>要 1 个频道（{@code GridFlags.REQUIRE_CHANNEL}）：没频道时 AE 不会把它当
 *       合成设备，终端里也就不会显示可合成 —— 这是 AE 的规矩，不是 bug。</li>
 *   <li>样板是"目标板 + 它的两种材质"，不是任意 3×3 配方。想做别的形状，
 *       得另写一套 {@code ICraftingPatternDetails}。</li>
 *   <li>只写物品、不写流体。</li>
 * </ul>
 */
public class TilePanelPatterns extends TileEntity
        implements IGridProxyable, appeng.api.networking.security.IActionHost,
        ICraftingProvider, net.minecraft.inventory.ISidedInventory {

    public static final int SLOTS = 27;

    private final ItemStack[] inv = new ItemStack[SLOTS];
    private final AENetworkProxy proxy;
    private final MachineSource source;
    private boolean ready;

    public TilePanelPatterns() {
        this.proxy = new AENetworkProxy(this, "proxy",
                Structura.AE_PATTERNS == null ? null : new ItemStack(Structura.AE_PATTERNS), true);
        this.proxy.setFlags(GridFlags.REQUIRE_CHANNEL);
        // 待机功耗：AE 里没有功耗的东西会被当成"不要电"，反而让玩家以为坏了。
        // 0.5 AE/t 是个装饰性设备的量级。
        this.proxy.setIdlePowerUsage(0.5D);
        this.source = new MachineSource(this);
    }

    // ------------------------------------------------------------ 网格
    @Override
    public AENetworkProxy getProxy() {
        return proxy;
    }

    @Override
    public DimensionalCoord getLocation() {
        return new DimensionalCoord(this);
    }

    @Override
    public void gridChanged() {
        // 网络重连：样板缓存会自己重建，这里不用做额外的事
    }

    @Override
    public IGridNode getGridNode(ForgeDirection dir) {
        return proxy.getNode();
    }

    /**
     * {@link appeng.api.networking.security.IActionHost} 的口子。
     * {@code MachineSource} 要它来记账"是谁动了网络"，写回成品时必须带一个来源，
     * 不然 AE 的存储网格会拒绝这次变更（或者记成"未知来源"）。
     */
    @Override
    public IGridNode getActionableNode() {
        return proxy.getNode();
    }

    @Override
    public AECableType getCableConnectionType(ForgeDirection dir) {
        return AECableType.SMART;
    }

    @Override
    public void securityBreak() {
        if (worldObj != null) {
            worldObj.func_147480_a(xCoord, yCoord, zCoord, true);
        }
    }

    @Override
    public void validate() {
        super.validate();
        proxy.validate();
    }

    @Override
    public void invalidate() {
        super.invalidate();
        proxy.invalidate();
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        proxy.onChunkUnload();
    }

    @Override
    public void updateEntity() {
        if (!ready && worldObj != null) {
            proxy.onReady();
            ready = true;
        }
    }

    // ------------------------------------------------------------ 样板
    @Override
    public void provideCrafting(ICraftingProviderHelper helper) {
        for (int i = 0; i < SLOTS; i++) {
            if (inv[i] == null) {
                continue;
            }
            PanelData d = PanelData.of(inv[i]);
            if (d.isBlank() || d.block(0) == null || d.block(1) == null) {
                continue;
            }
            helper.addCraftingOption(this, new PanelPattern(inv[i], d));
        }
    }

    @Override
    public boolean isBusy() {
        // 当场结算，没有"正在合成"这个状态
        return false;
    }

    /**
     * AE 把原料推过来了：清空它给的合成格（原料就此消耗），把成品写回网络。
     * <p>返回 true 表示"接住了"，CPU 那边就会认为这一步完成。
     */
    @Override
    public boolean pushPattern(ICraftingPatternDetails details, InventoryCrafting crafting) {
        if (!(details instanceof PanelPattern) || worldObj == null || worldObj.isRemote) {
            return false;
        }
        PanelPattern p = (PanelPattern) details;
        // 原料已经在 details 里被记账过了；这里把它们从合成格里抹掉，避免被重复取用
        if (crafting != null) {
            for (int i = 0; i < crafting.getSizeInventory(); i++) {
                crafting.setInventorySlotContents(i, null);
            }
        }
        pushOut(p.outputStack());
        return true;
    }

    /** 把成品塞回网络；网络不可用（掉线/没电）时掉在方块边上，不吞东西。 */
    private void pushOut(ItemStack out) {
        if (out == null) {
            return;
        }
        try {
            IStorageGrid st = proxy.getStorage();
            IAEItemStack ae = AEApi.instance().storage().createItemStack(out);
            ae.setStackSize(out.stackSize);
            List<IAEItemStack> one = new ArrayList<IAEItemStack>(1);
            one.add(ae);
            st.postAlterationOfStoredItems(StorageChannel.ITEMS, one, source);
            return;
        } catch (Throwable ignored) {
            // GridAccessException / 没有存储：走下面的兜底
        }
        EntityItem e = new EntityItem(worldObj, xCoord + 0.5D, yCoord + 1.2D, zCoord + 0.5D, out.copy());
        e.delayBeforeCanPickup = 5;
        worldObj.spawnEntityInWorld(e);
    }

    /** 格子变了：让 AE 重收一遍样板。不发这个事件，终端里会一直显示旧板子。 */
    private void notifyPatterns() {
        if (worldObj == null || worldObj.isRemote) {
            return;
        }
        try {
            IGridNode node = proxy.getNode();
            if (node != null && node.getGrid() != null) {
                node.getGrid().postEvent(new MENetworkCraftingPatternChange(this, node));
            }
        } catch (Throwable ignored) {
            // 没有网格（没接上线）时什么都不用做
        }
    }

    // ------------------------------------------------------------ NBT
    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        proxy.writeToNBT(tag);
        for (int i = 0; i < SLOTS; i++) {
            if (inv[i] != null) {
                NBTTagCompound s = new NBTTagCompound();
                inv[i].writeToNBT(s);
                tag.setTag("p" + i, s);
            }
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        proxy.readFromNBT(tag);
        for (int i = 0; i < SLOTS; i++) {
            inv[i] = tag.hasKey("p" + i) ? ItemStack.loadItemStackFromNBT(tag.getCompoundTag("p" + i)) : null;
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
        notifyPatterns();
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
        markDirty();
        notifyPatterns();
    }

    @Override
    public String getInventoryName() {
        return "container.structura.panel_patterns";
    }

    @Override
    public boolean hasCustomInventoryName() {
        return false;
    }

    @Override
    public int getInventoryStackLimit() {
        // 一格一块：一个格子就是一个样板，堆叠没有意义，还会让"标记"变得含糊
        return 1;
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
        return stack != null
                && stack.getItem() == net.minecraft.item.Item.getItemFromBlock(Structura.CUSTOM_PANEL);
    }

    @Override
    public int[] getAccessibleSlotsFromSide(int side) {
        return new int[0];
    }

    @Override
    public boolean canInsertItem(int slot, ItemStack stack, int side) {
        return false;
    }

    @Override
    public boolean canExtractItem(int slot, ItemStack stack, int side) {
        return false;
    }
}
