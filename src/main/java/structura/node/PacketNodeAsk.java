package structura.node;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import structura.Structura;

/**
 * 客户端 → 服务端：这一格还没收到组数据，补一份。
 *
 * <p>为什么需要：放置时服务端先 {@code setBlock} 再发 {@code PacketNodeSync}，
 * 两个包走同一条连接但处理顺序不保证 —— 客户端可能先收到同步包、那时方块实体还没建出来，
 * 于是 {@code getTileEntity} 拿到 null，包被丢掉。此后这一格就一直是默认值：
 * gid=0、没有线、灯是青的。没有这个请求，现象是"偶尔有一个桩不连线，重进世界才好"。
 */
public class PacketNodeAsk implements IMessage {

    public int x, y, z;

    public PacketNodeAsk() {
    }

    public PacketNodeAsk(int x, int y, int z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    @Override
    public void fromBytes(ByteBuf b) {
        x = b.readInt();
        y = b.readInt();
        z = b.readInt();
    }

    @Override
    public void toBytes(ByteBuf b) {
        b.writeInt(x);
        b.writeInt(y);
        b.writeInt(z);
    }

    public static class Handler implements IMessageHandler<PacketNodeAsk, IMessage> {
        @Override
        public IMessage onMessage(PacketNodeAsk m, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            if (player.getDistanceSq(m.x + 0.5D, m.y + 0.5D, m.z + 0.5D) > 4096.0D) {
                return null;
            }
            World world = player.worldObj;
            if (!world.blockExists(m.x, m.y, m.z)) {
                return null;
            }
            TileEntity te = world.getTileEntity(m.x, m.y, m.z);
            if (te instanceof TileNode) {
                TileNode node = (TileNode) te;
                NodeSync.rebind(world, node);
                NodeSync.sendTo(world, node, player);
                // 顺手把整组概况给回去 —— 面板顶部那行要用，方块实体自己数不到全组
                NodeStore.Rec rec = NodeStore.get(world).get(node.gid);
                if (rec != null) {
                    NodeStore store = NodeStore.get(world);
                    int baseY = rec.n > 0 ? rec.ay[0] : 0;
                    Structura.NET.sendTo(new PacketNodeInfo(rec.gid, rec.n,
                            store.countValid(rec), baseY), player);
                }
            }
            return null;
        }
    }
}
