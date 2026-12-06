package structura.panel;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.World;

import structura.Structura;

/**
 * 定制装饰板的方块实体（0.76.0）：两格材质 + 两个"待写入"槽。
 *
 * <h3>数据只走自家包</h3>
 * 整合包里 Angelica 接管区块之后，原版 {@code S35PacketUpdateTileEntity} 到不了客户端
 * （0.37.0 的端到端验收已经证明过一次，见 {@code PacketDecorSync} 的类注释）。
 * 所以这里的 NBT 只负责存档，客户端那份由 {@link PacketPanelSync} 推：
 * 变更时推给附近玩家，玩家开始看区块时由 {@code Structura#onChunkWatch} 推一次。
 *
 * <h3>为什么槽位在方块实体里</h3>
 * GUI 里那两个"待写入"槽是真实的 {@link IInventory} 槽，这样漏斗/管道也能往里塞
 * —— 玩家可以把一整箱材质接进来，只是写入还得自己点一下（这是有意的：写入会
 * 改方块外观，不该被管道自动触发）。
 */
public class TileCustomPanel extends TileEntity implements IInventory {

    /** 待写入的两个槽：一格一个。 */
    public static final int SLOTS = PanelData.CELLS;

    private final PanelData data = new PanelData();
    private final ItemStack[] in = new ItemStack[SLOTS];

    /** 客户端解析好的图标，按格缓存。数据一变就置脏（见 {@link #bump()}）。 */
    private transient IIcon[] cellIcon;
    private transient IIcon[] cellGlow;
    private transient boolean iconDirty = true;

    public TileCustomPanel() {
    }

    public PanelData data() {
        return data;
    }

    // ------------------------------------------------------------ 图标（客户端）
    /**
     * 这一格用的图标。解析不出来（方块被删了、注册名不存在）返回 null，调用方跳过。
     *
     * @param glow true 拿发光版；该材质没有发光版时返回 null，由渲染器回落到提亮。
     */
    public IIcon icon(int cell, boolean glow) {
        if (cell < 0 || cell >= PanelData.CELLS || !data.filled(cell)) {
            return null;
        }
        if (iconDirty || cellIcon == null) {
            resolveIcons();
        }
        return glow ? cellGlow[cell] : cellIcon[cell];
    }

    /**
     * 这个材质的发光版图标存不存在。
     * <p>不存在就该走"顶点提亮"兜底 —— 不回落的话那格会用一张 missingno（紫黑格子）。
     */
    public boolean hasGlowIcon(int cell) {
        if (cell < 0 || cell >= PanelData.CELLS) {
            return false;
        }
        if (iconDirty || cellGlow == null) {
            resolveIcons();
        }
        return cellGlow[cell] != null;
    }

    private void resolveIcons() {
        if (cellIcon == null) {
            cellIcon = new IIcon[PanelData.CELLS];
            cellGlow = new IIcon[PanelData.CELLS];
        }
        for (int i = 0; i < PanelData.CELLS; i++) {
            cellIcon[i] = null;
            cellGlow[i] = null;
            Block b = data.block(i);
            if (b == null) {
                continue;
            }
            int m = data.meta(i);
            // 面参数只对少数"每面不同图"的方块有意义；统一取北面当代表。
            IIcon ic = null;
            try {
                ic = b.getIcon(2, m);
            } catch (Throwable ignored) {
                // 个别模组的 getIcon 会越界抛异常（meta 是别人给的），当"没图"处理
            }
            if (ic == null) {
                ic = b.getBlockTextureFromSide(2);
            }
            cellIcon[i] = ic;
            String name = data.name(i);
            IIcon g = PanelMaterials.glowIcon(name, m);
            cellGlow[i] = g != null ? g : null;
        }
        iconDirty = false;
    }

    // ------------------------------------------------------------ 写入 / 清空
    /**
     * 把两个槽里的方块写成这一块的外观。
     *
     * <p>材质没换、只改了勾选（发光与否）时<b>不消耗</b>材料：否则玩家每调一次灯就要
     * 再贴两块料，实际上没人受得了。换材质才消耗各 1 个。
     *
     * @return 是否真的写入了（槽位空、方块解析失败都返回 false）
     */
    public boolean apply(boolean glow0, boolean glow1) {
        if (worldObj == null || worldObj.isRemote) {
            return false;
        }
        Block b0 = blockOf(in[0]);
        Block b1 = blockOf(in[1]);
        if (b0 == null || b1 == null) {
            return false;
        }
        boolean same = b0 == data.block(0) && in[0].getItemDamage() == data.meta(0)
                && b1 == data.block(1) && in[1].getItemDamage() == data.meta(1);
        data.set(0, b0, in[0].getItemDamage(), glow0);
        data.set(1, b1, in[1].getItemDamage(), glow1);
        if (!same) {
            shrink(0);
            shrink(1);
        }
        bump();
        return true;
    }

    /** 清空两格，并把拆下来的两种材质还给玩家（背包满了就掉在方块边上，不吞东西）。 */
    public void clearCells(EntityPlayer player) {
        if (worldObj == null || worldObj.isRemote) {
            return;
        }
        for (int i = 0; i < PanelData.CELLS; i++) {
            Block b = data.block(i);
            if (b == null) {
                data.clear(i);
                continue;
            }
            ItemStack back = new ItemStack(b, 1, data.meta(i));
            data.clear(i);
            if (player != null) {
                if (!player.inventory.addItemStackToInventory(back)) {
                    drop(back);
                }
            } else {
                drop(back);
            }
        }
        bump();
    }

    private void drop(ItemStack stack) {
        if (worldObj == null || stack == null) {
            return;
        }
        EntityItem e = new EntityItem(worldObj,
                xCoord + 0.5D, yCoord + 0.5D, zCoord + 0.5D, stack);
        e.delayBeforeCanPickup = 10;
        worldObj.spawnEntityInWorld(e);
    }

    private static Block blockOf(ItemStack stack) {
        if (stack == null || stack.getItem() == null || stack.stackSize <= 0) {
            return null;
        }
        Block b = Block.getBlockFromItem(stack.getItem());
        if (b == null || b == net.minecraft.init.Blocks.air) {
            return null;
        }
        return b;
    }

    private void shrink(int i) {
        if (in[i] == null) {
            return;
        }
        if (--in[i].stackSize <= 0) {
            in[i] = null;
        }
    }

    // ------------------------------------------------------------ 同步
    /** 数据变了：存档标记 + 重画 + 推给附近玩家。 */
    public void bump() {
        iconDirty = true;
        markDirty();
        if (worldObj == null) {
            return;
        }
        if (worldObj.isRemote) {
            return;
        }
        worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        worldObj.markBlockRangeForRenderUpdate(xCoord, yCoord, zCoord, xCoord, yCoord, zCoord);
        pushToNearby();
    }

    /** 由区块观看事件调（玩家进服 / 走远再回来）。见 {@code Structura#onChunkWatch}。 */
    public void pushTo(EntityPlayerMP p) {
        if (p == null || worldObj == null || worldObj.isRemote) {
            return;
        }
        Structura.NET.sendTo(new PacketPanelSync(this), p);
    }

    /**
     * 客户端收包落地。
     * <p>只读数据 + 置脏 + 标重画，<b>不</b>调 {@link #bump()}：那个方法会往网络上推，
     * 客户端推回服务端就成了回环。
     */
    public void applyFromServer(NBTTagCompound tag) {
        if (tag == null) {
            return;
        }
        data.read(tag);
        iconDirty = true;
        if (worldObj != null) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
            worldObj.markBlockRangeForRenderUpdate(xCoord, yCoord, zCoord, xCoord, yCoord, zCoord);
        }
    }

    private void pushToNearby() {
        PacketPanelSync pkt = null;
        List<?> players = worldObj.playerEntities;
        for (int i = 0; i < players.size(); i++) {
            Object o = players.get(i);
            if (!(o instanceof EntityPlayerMP)) {
                continue;
            }
            EntityPlayerMP p = (EntityPlayerMP) o;
            if (p.getDistanceSq(xCoord + 0.5D, yCoord + 0.5D, zCoord + 0.5D) > 64.0D * 64.0D) {
                continue;
            }
            if (pkt == null) {
                pkt = new PacketPanelSync(this);
            }
            Structura.NET.sendTo(pkt, p);
        }
    }

    // ------------------------------------------------------------ NBT
    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        NBTTagCompound d = new NBTTagCompound();
        data.write(d);
        tag.setTag("panel", d);
        for (int i = 0; i < SLOTS; i++) {
            if (in[i] != null) {
                NBTTagCompound s = new NBTTagCompound();
                in[i].writeToNBT(s);
                tag.setTag("in" + i, s);
            }
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        if (tag.hasKey("panel")) {
            data.read(tag.getCompoundTag("panel"));
        }
        for (int i = 0; i < SLOTS; i++) {
            in[i] = tag.hasKey("in" + i) ? ItemStack.loadItemStackFromNBT(tag.getCompoundTag("in" + i)) : null;
        }
        iconDirty = true;
    }

    // ------------------------------------------------------------ IInventory
    @Override
    public int getSizeInventory() {
        return SLOTS;
    }

    @Override
    public ItemStack getStackInSlot(int i) {
        return i >= 0 && i < SLOTS ? in[i] : null;
    }

    @Override
    public ItemStack decrStackSize(int i, int n) {
        if (i < 0 || i >= SLOTS || in[i] == null) {
            return null;
        }
        ItemStack out;
        if (in[i].stackSize <= n) {
            out = in[i];
            in[i] = null;
        } else {
            out = in[i].splitStack(n);
            if (in[i].stackSize <= 0) {
                in[i] = null;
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
        in[i] = stack;
        if (stack != null && stack.stackSize > getInventoryStackLimit()) {
            stack.stackSize = getInventoryStackLimit();
        }
        markDirty();
    }

    @Override
    public String getInventoryName() {
        return "container.structura.custom_panel";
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
        return worldObj != null
                && worldObj.getTileEntity(xCoord, yCoord, zCoord) == this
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
    public boolean isItemValidForSlot(int i, ItemStack stack) {
        return blockOf(stack) != null;
    }

    /** 只给渲染器用：避免每次都穿过 {@link PanelData} 拼字符串。 */
    public World world() {
        return worldObj;
    }
}
