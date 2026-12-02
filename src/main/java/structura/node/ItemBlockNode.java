package structura.node;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.world.World;

/**
 * 节点桩的物品形态：负责带组号放置、绑定组号、设插入点。
 *
 * <p>放置只在服务端执行（客户端直接返回 true）。这样不必为了一次放置
 * 再写一个自定义包，代价是客户端没有"预放置"的即时反馈 —— 对装饰方块可以接受。
 *
 * <p><b>三个动作都在这个类里，不在方块的 {@code onBlockActivated} 里</b>：
 * 客户端右键方块时若 {@code onBlockActivated} 返回 true，就不会发 C08 包，
 * 服务端根本收不到这次点击（0.71 踩过）。
 */
public class ItemBlockNode extends ItemBlock {

    public ItemBlockNode(Block block) {
        super(block);
        setMaxStackSize(64);
    }

    /** 没有 NBT 时给一个不重复的组号。 */
    public static int freshGid(World world) {
        NodeStore store = NodeStore.get(world);
        for (int i = 0; i < 64; i++) {
            int gid = world.rand.nextInt() & 0x7FFFFFFF;
            if (gid != 0 && store.get(gid) == null) {
                return gid;
            }
        }
        return (int) (System.nanoTime() & 0x7FFFFFFF) | 1;
    }

    private static int gidOf(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        return tag == null ? 0 : tag.getInteger("gid");
    }

    private static void bind(ItemStack stack, int gid) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
        }
        tag.setInteger("gid", gid);
        stack.setTagCompound(tag);
    }

    /**
     * 客户端会用这个方法判断"这个面能不能放"，不能放就不发右键包。
     * 点在节点上时我们只想绑组号 / 设插入点，必须让它通过。
     */
    @Override
    public boolean func_150936_a(World world, int x, int y, int z, int side,
                                 EntityPlayer player, ItemStack stack) {
        if (world.getBlock(x, y, z) instanceof BlockNode) {
            return true;
        }
        return super.func_150936_a(world, x, y, z, side, player, stack);
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world,
                             int x, int y, int z, int side, float hx, float hy, float hz) {
        if (stack.stackSize <= 0) {
            return false;
        }
        boolean onNode = world.getBlock(x, y, z) instanceof BlockNode;

        if (world.isRemote) {
            // 客户端只做视觉预测：Shift 点节点 = 亮紫环。真正的第几位由服务端算。
            if (onNode && player.isSneaking()) {
                NodeFx.setAnchor(x, y, z);
            }
            return true;
        }

        if (onNode) {
            TileEntity target = world.getTileEntity(x, y, z);
            if (target instanceof TileNode && ((TileNode) target).gid != 0) {
                TileNode tn = (TileNode) target;
                if (player.isSneaking()) {
                    // Shift + 右键 = 设插入点：下一个节点插到它之前
                    NodeStore store = NodeStore.get(world);
                    NodeStore.Rec rec = store.get(tn.gid);
                    int idx = rec == null ? -1 : store.indexOf(rec, x, y, z);
                    if (idx >= 0) {
                        NodeAnchors.set(player, tn.gid, idx);
                        player.addChatMessage(new ChatComponentText(
                                "§b[节点桩]§r 插入点：第 " + (idx + 1) + " 号之前"
                                        + "（再放一个节点即成第 " + (idx + 1) + " 号）"));
                    }
                    return true;
                }
                bind(stack, tn.gid);
                player.addChatMessage(new ChatComponentText(
                        "§b[节点桩]§r 手上 " + stack.stackSize + " 个已绑定到组 #"
                                + String.format("%08X", tn.gid)));
                return true;
            }
        }

        Block block = Block.getBlockFromItem(this);
        int px = x, py = y, pz = z;
        if (!world.getBlock(x, y, z).isReplaceable(world, x, y, z)) {
            switch (side) {
                case 0:
                    py--;
                    break;
                case 1:
                    py++;
                    break;
                case 2:
                    pz--;
                    break;
                case 3:
                    pz++;
                    break;
                case 4:
                    px--;
                    break;
                default:
                    px++;
                    break;
            }
        }
        if (py < 0 || py > 255 || !world.blockExists(px, py, pz)) {
            return false;
        }
        if (!player.canPlayerEdit(px, py, pz, side, stack)) {
            return false;
        }
        if (!block.canPlaceBlockAt(world, px, py, pz)) {
            return false;
        }

        int gid = gidOf(stack);
        if (gid == 0) {
            gid = freshGid(world);
            bind(stack, gid);
        }

        NodeStore store = NodeStore.get(world);
        NodeStore.Rec rec = store.getOrCreate(gid, NodeData.HEIGHT_FIXED,
                NodeData.COLOR_A, NodeData.COLOR_B);
        int anchor = NodeAnchors.take(player, gid);
        boolean insert = anchor >= 0 && anchor <= rec.n;
        if (!insert && rec.n >= NodeData.MAX_NODES) {
            player.addChatMessage(new ChatComponentText(
                    "§c[节点桩]§r 这一组已经有 64 个了，先拆几个再加。"));
            return false;
        }

        if (!world.setBlock(px, py, pz, block, side & 7, 3)) {
            return false;
        }
        int idx;
        if (insert) {
            store.insert(rec, anchor, px, py, pz, side & 7);
            idx = anchor;
        } else {
            idx = store.append(rec, px, py, pz, side & 7);
        }
        if (idx < 0 || !(world.getTileEntity(px, py, pz) instanceof TileNode)) {
            world.setBlockToAir(px, py, pz);
            return false;
        }
        store.recompute(rec);
        NodeSync.pushGroup(world, rec);
        stack.stackSize--;
        if (insert) {
            player.addChatMessage(new ChatComponentText(
                    "§b[节点桩]§r 已插入为第 " + (idx + 1) + " 号。"));
        }
        return true;
    }

    /**
     * 右键空气：Shift = 取消插入点，否则高亮整组 3 秒（找"这一组还有哪几个"）。
     */
    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote) {
            if (player.isSneaking()) {
                NodeFx.clearAnchor();
            } else {
                NodeFx.highlight(gidOf(stack));
            }
        } else if (player.isSneaking()) {
            NodeAnchors.clear(player);
        }
        return stack;
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        int gid = gidOf(stack);
        if (gid == 0) {
            list.add(EnumChatFormatting.GRAY + "未绑定组号（放下时自动生成）");
        } else {
            list.add(EnumChatFormatting.AQUA + "组 #" + String.format("%08X", gid));
            list.add(EnumChatFormatting.GRAY + "右键节点 = 绑定同组");
            list.add(EnumChatFormatting.GRAY + "Shift+右键节点 = 插入到它之前");
            list.add(EnumChatFormatting.GRAY + "右键空气 = 高亮整组 3 秒");
        }
    }
}
