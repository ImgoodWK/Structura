package structura.node;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;

/**
 * 服务端 → 客户端：整组概况（节点数 / 有效数 / 基准高度）。
 *
 * <p>只给面板顶部那行状态用。方块实体自己只知道"我是第几号、我合不合法"，
 * 数不到全组 —— 何况组可以铺到未加载的区块里。所以由服务端数完直接给。
 */
public class PacketNodeInfo implements IMessage {

    public int gid;
    public int n;
    public int valid;
    /** 基准锚点高度，1/16 格定点。 */
    public int baseY;

    public PacketNodeInfo() {
    }

    public PacketNodeInfo(int gid, int n, int valid, int baseY) {
        this.gid = gid;
        this.n = n;
        this.valid = valid;
        this.baseY = baseY;
    }

    @Override
    public void fromBytes(ByteBuf b) {
        gid = b.readInt();
        n = b.readShort();
        valid = b.readShort();
        baseY = b.readInt();
    }

    @Override
    public void toBytes(ByteBuf b) {
        b.writeInt(gid);
        b.writeShort(n);
        b.writeShort(valid);
        b.writeInt(baseY);
    }

    public static class Handler implements IMessageHandler<PacketNodeInfo, IMessage> {
        @Override
        public IMessage onMessage(PacketNodeInfo m, MessageContext ctx) {
            if (!ctx.side.isClient()) {
                return null;
            }
            NodeFx.setInfo(m.gid, m.n, m.valid, m.baseY);
            return null;
        }
    }
}
