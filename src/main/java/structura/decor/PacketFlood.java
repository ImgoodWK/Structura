package structura.decor;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/**
 * 客户端请求"从这一格出发，把印记铺到周围"。
 *
 * <p>只带一个坐标 + 一个半径：<b>铺哪些格由服务端自己算</b>。让客户端把几百个坐标
 * 打包发上来，等于给了它"在任意位置写任意数据"的能力；而"以这一格为中心算一圈"
 * 这件事完全可以在服务端算出来，不需要信任客户端。
 *
 * <p><b>半径 0 表示"沿连通的同种方块整片铺"</b>（0.16 的老行为，靠洪泛找边界）；
 * 1..4 表示"以该格为中心的球半径"。两种都从同一个坐标出发，
 * 所以不需要第二条包 —— 换的只是服务端怎么划定范围。
 */
public class PacketFlood implements IMessage {

    public int x;
    public int y;
    public int z;

    /** 铺开半径（格）；0 = 沿连通的同种方块整片铺。 */
    public int radius;

    public PacketFlood() {
    }

    public PacketFlood(int x, int y, int z) {
        this(x, y, z, 0);
    }

    public PacketFlood(int x, int y, int z, int radius) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        radius = buf.readUnsignedByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeByte(radius & 0xFF);
    }
}
