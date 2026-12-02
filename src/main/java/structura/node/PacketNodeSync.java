package structura.node;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 服务端 → 客户端：一个节点的组快照。
 *
 * <p>和 0.37 起装饰数据走同一条思路 —— 原版 S35 在 Angelica 接管区块后到不了客户端，
 * 所以组属性、序号、下一节点、红灯状态全部自己推。
 * 一个节点约 40 字节，改一次整组最多 64 个包，比每帧同步省得多。
 */
public class PacketNodeSync implements IMessage {

    public int x, y, z;
    public int gid, seq, cfg, colA, colB;
    public int alphaA = NodeData.ALPHA_OPAQUE;
    public int alphaB = NodeData.ALPHA_OPAQUE;
    /** 0.72.15 起：第二组属性位与三种颜色 + 文字牌内容。 */
    public int cfg2;
    public int colNode = NodeData.COLOR_NODE;
    public int colGlow = NodeData.COLOR_GLOW_AUTO;
    public int colText = NodeData.COLOR_TEXT;
    public String text = "";
    public int nextX = -1, nextY = -1, nextZ = -1;
    public byte err;

    public PacketNodeSync() {
    }

    public PacketNodeSync(int x, int y, int z, int gid, int seq, int cfg, int colA, int colB,
                          int alphaA, int alphaB, int nx, int ny, int nz, byte err) {
        this(x, y, z, gid, seq, cfg, colA, colB, alphaA, alphaB, 0,
                NodeData.COLOR_NODE, NodeData.COLOR_GLOW_AUTO, NodeData.COLOR_TEXT, "",
                nx, ny, nz, err);
    }

    public PacketNodeSync(int x, int y, int z, int gid, int seq, int cfg, int colA, int colB,
                          int alphaA, int alphaB, int cfg2, int colNode, int colGlow,
                          int colText, String text, int nx, int ny, int nz, byte err) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.gid = gid;
        this.seq = seq;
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
        this.nextX = nx;
        this.nextY = ny;
        this.nextZ = nz;
        this.err = err;
    }

    @Override
    public void fromBytes(ByteBuf b) {
        x = b.readInt();
        y = b.readInt();
        z = b.readInt();
        gid = b.readInt();
        seq = b.readInt();
        cfg = b.readInt();
        colA = b.readInt();
        colB = b.readInt();
        alphaA = b.readUnsignedShort();
        alphaB = b.readUnsignedShort();
        cfg2 = b.readInt();
        colNode = b.readInt();
        colGlow = b.readInt();
        colText = b.readInt();
        text = readText(b);
        nextX = b.readInt();
        nextY = b.readInt();
        nextZ = b.readInt();
        err = b.readByte();
    }

    @Override
    public void toBytes(ByteBuf b) {
        b.writeInt(x);
        b.writeInt(y);
        b.writeInt(z);
        b.writeInt(gid);
        b.writeInt(seq);
        b.writeInt(cfg);
        b.writeInt(colA);
        b.writeInt(colB);
        b.writeShort(alphaA);
        b.writeShort(alphaB);
        b.writeInt(cfg2);
        b.writeInt(colNode);
        b.writeInt(colGlow);
        b.writeInt(colText);
        writeText(b, text);
        b.writeInt(nextX);
        b.writeInt(nextY);
        b.writeInt(nextZ);
        b.writeByte(err);
    }

    /** UTF-8 + 两字节长度前缀。不用 writeCharSequence：1.7.10 带的 netty 版本不统一。 */
    static void writeText(ByteBuf b, String s) {
        byte[] raw;
        try {
            raw = (s == null ? "" : s).getBytes("UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            raw = new byte[0];
        }
        if (raw.length > 512) {
            byte[] cut = new byte[512];
            System.arraycopy(raw, 0, cut, 0, 512);
            raw = cut;
        }
        b.writeShort(raw.length);
        b.writeBytes(raw);
    }

    static String readText(ByteBuf b) {
        int len = b.readUnsignedShort();
        if (len <= 0) {
            return "";
        }
        byte[] raw = new byte[len];
        b.readBytes(raw);
        try {
            return new String(raw, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }

    public static class Handler implements IMessageHandler<PacketNodeSync, IMessage> {
        @Override
        public IMessage onMessage(PacketNodeSync m, MessageContext ctx) {
            if (!ctx.side.isClient()) {
                return null;
            }
            net.minecraft.world.World world = net.minecraft.client.Minecraft.getMinecraft().theWorld;
            if (world == null) {
                return null;
            }
            TileEntity te = world.getTileEntity(m.x, m.y, m.z);
            if (te instanceof TileNode) {
                ((TileNode) te).apply(m);
            }
            return null;
        }
    }
}
