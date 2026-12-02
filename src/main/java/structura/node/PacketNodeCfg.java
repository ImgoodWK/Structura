package structura.node;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 客户端 → 服务端：改整组属性。
 *
 * <p>一次发整份（cfg + cfg2 + A/B 色 + 节点色 + 光边色 + 文字色 + 文字内容），
 * 不做增量 —— 面板上每点一下按钮就是一次，几十个字节而已，省下来的复杂度不值得。
 */
public class PacketNodeCfg implements IMessage {

    public int x, y, z;
    public int gid, cfg, colA, colB, alphaA, alphaB;
    public int cfg2;
    public int colNode = NodeData.COLOR_NODE;
    public int colGlow = NodeData.COLOR_GLOW_AUTO;
    public int colText = NodeData.COLOR_TEXT;
    public String text = "";

    public PacketNodeCfg() {
    }

    public PacketNodeCfg(int x, int y, int z, int gid, int cfg, int colA, int colB,
                         int alphaA, int alphaB, int cfg2,
                         int colNode, int colGlow, int colText, String text) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.gid = gid;
        this.cfg = cfg;
        this.colA = colA;
        this.colB = colB;
        this.alphaA = alphaA;
        this.alphaB = alphaB;
        this.cfg2 = cfg2;
        this.colNode = colNode;
        this.colGlow = colGlow;
        this.colText = colText;
        this.text = text == null ? "" : text;
    }

    @Override
    public void fromBytes(ByteBuf b) {
        x = b.readInt();
        y = b.readInt();
        z = b.readInt();
        gid = b.readInt();
        cfg = b.readInt();
        colA = b.readInt();
        colB = b.readInt();
        alphaA = b.readUnsignedShort();
        alphaB = b.readUnsignedShort();
        cfg2 = b.readInt();
        colNode = b.readInt();
        colGlow = b.readInt();
        colText = b.readInt();
        text = PacketNodeSync.readText(b);
    }

    @Override
    public void toBytes(ByteBuf b) {
        b.writeInt(x);
        b.writeInt(y);
        b.writeInt(z);
        b.writeInt(gid);
        b.writeInt(cfg);
        b.writeInt(colA);
        b.writeInt(colB);
        b.writeShort(alphaA);
        b.writeShort(alphaB);
        b.writeInt(cfg2);
        b.writeInt(colNode);
        b.writeInt(colGlow);
        b.writeInt(colText);
        PacketNodeSync.writeText(b, text);
    }

    public static class Handler implements IMessageHandler<PacketNodeCfg, IMessage> {
        private static final double MAX_DIST_SQ = 100.0D;

        @Override
        public IMessage onMessage(PacketNodeCfg m, MessageContext ctx) {
            EntityPlayerMP player = ctx.getServerHandler().playerEntity;
            if (player == null) {
                return null;
            }
            if (player.getDistanceSq(m.x + 0.5D, m.y + 0.5D, m.z + 0.5D) > MAX_DIST_SQ) {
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
            if (node.gid != m.gid || node.gid == 0) {
                return null;
            }
            NodeStore store = NodeStore.get(world);
            NodeStore.Rec rec = store.get(node.gid);
            if (rec == null) {
                return null;
            }
            rec.cfg = m.cfg & NodeData.CFG_MASK;
            rec.cfg2 = m.cfg2 & NodeData.CFG2_MASK;
            rec.colA = m.colA & 0xFFFFFF;
            rec.colB = m.colB & 0xFFFFFF;
            rec.alphaA = m.alphaA & 0xFF;
            rec.alphaB = m.alphaB & 0xFF;
            rec.colNode = m.colNode & 0xFFFFFF;
            rec.colGlow = m.colGlow & 0xFFFFFF;
            rec.colText = m.colText & 0xFFFFFF;
            // 文字在服务端再截一次：客户端可以随便发，但它要进存档
            String t = m.text == null ? "" : m.text;
            rec.text = t.length() > NodeData.TEXT_MAX ? t.substring(0, NodeData.TEXT_MAX) : t;
            store.recompute(rec);
            NodeSync.pushGroup(world, rec);
            return null;
        }
    }
}
