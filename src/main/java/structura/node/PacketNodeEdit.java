package structura.node;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;

/**
 * 客户端 → 服务端：面板底部那两个「编辑」动作。
 *
 * <p>两条都不动方块，只改组记录，然后整组重推：
 * <ul>
 *   <li>{@link #SPLIT} 断开为新组：当前节点及之后全部换新 gid、序号从 1 重排。</li>
 *   <li>{@link #REORDER} 重排编号：按最近邻链重排，修拆改之后线绕来绕去。</li>
 * </ul>
 */
public class PacketNodeEdit implements IMessage {

    public static final byte SPLIT = 1;
    public static final byte REORDER = 2;

    public int x, y, z;
    public byte action;

    public PacketNodeEdit() {
    }

    public PacketNodeEdit(int x, int y, int z, byte action) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.action = action;
    }

    @Override
    public void fromBytes(ByteBuf b) {
        x = b.readInt();
        y = b.readInt();
        z = b.readInt();
        action = b.readByte();
    }

    @Override
    public void toBytes(ByteBuf b) {
        b.writeInt(x);
        b.writeInt(y);
        b.writeInt(z);
        b.writeByte(action);
    }

    public static class Handler implements IMessageHandler<PacketNodeEdit, IMessage> {
        @Override
        public IMessage onMessage(PacketNodeEdit m, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            if (player.getDistanceSq(m.x + 0.5D, m.y + 0.5D, m.z + 0.5D) > 100.0D) {
                return null;
            }
            World world = player.worldObj;
            if (!world.blockExists(m.x, m.y, m.z)) {
                return null;
            }
            TileEntity te = world.getTileEntity(m.x, m.y, m.z);
            if (!(te instanceof TileNode)) {
                return null;
            }
            TileNode node = (TileNode) te;
            NodeStore store = NodeStore.get(world);
            NodeStore.Rec rec = store.get(node.gid);
            if (rec == null) {
                return null;
            }
            int idx = store.indexOf(rec, m.x, m.y, m.z);
            if (idx < 0) {
                return null;
            }
            if (m.action == SPLIT) {
                if (idx == 0) {
                    player.addChatMessage(new ChatComponentText(
                            "§c[节点桩]§r 这是 1 号节点，整组切走等于什么都不做。"));
                    return null;
                }
                NodeStore.Rec tail = store.splitAt(rec, idx, ItemBlockNode.freshGid(world));
                if (tail == null) {
                    return null;
                }
                store.recompute(rec);
                store.recompute(tail);
                NodeSync.pushGroup(world, rec);
                NodeSync.pushGroup(world, tail);
                player.addChatMessage(new ChatComponentText(
                        "§b[节点桩]§r 已拆成两组：#" + String.format("%08X", rec.gid)
                                + "（" + rec.n + " 个）与 #"
                                + String.format("%08X", tail.gid) + "（" + tail.n + " 个）"));
            } else if (m.action == REORDER) {
                store.reorder(rec);
                store.recompute(rec);
                NodeSync.pushGroup(world, rec);
                player.addChatMessage(new ChatComponentText("§b[节点桩]§r 已按空间顺序重排编号。"));
            }
            return null;
        }
    }
}
