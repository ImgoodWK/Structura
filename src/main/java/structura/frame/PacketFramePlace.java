package structura.frame;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/**
 * 客户端请求"把手里这个东西装到某个方块上"。
 *
 * <p><b>为什么不用原版的 C08 使用物品包</b>：原版放方块走 {@code ItemBlock.onItemUse}，
 * 而我们需要知道"点的是哪个方块"才能把它的外观写进容器 —— 这个信息在
 * {@code placeBlockAt} 里已经丢了。更要紧的是，客户端 {@code onItemUse} 的返回值
 * 在 1.7.10 里影响 C08 是否发出，两端行为很难对齐（一条路放两次方块，另一条路一次都不放）。
 * 所以整条链路改成自己的包：客户端只发意图，服务端放一次、写一次数据，客户端等 S23/S35。
 *
 * <h3>为什么带 {@code kind}</h3>
 * 框架（整块容器）和覆板（单面薄片）的<b>放置逻辑完全一样</b>：
 * 取出被点方块的名字、在那一面外侧找一个空位、放一个容器、把名字写进它的方块实体。
 * 唯一的差别是放哪种方块、meta 怎么填。共用一个包，就不必再维护第二套
 * "客户端发意图 / 服务端校验 / 扣物品 / 播音效" 的代码 —— 那种重复最容易漏掉校验。
 */
public class PacketFramePlace implements IMessage {

    /** 整块容器。 */
    public static final int KIND_FRAME = 0;
    /** 单面覆板。 */
    public static final int KIND_FACADE = 1;

    public int x;
    public int y;
    public int z;
    /** 点击的面，0=下 1=上 2=北 3=南 4=西 5=东。 */
    public int side;
    public int kind;

    public PacketFramePlace() {
    }

    public PacketFramePlace(int x, int y, int z, int side, int kind) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
        this.kind = kind;
    }

    public PacketFramePlace(int x, int y, int z, int side) {
        this(x, y, z, side, KIND_FRAME);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        side = buf.readByte();
        kind = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeByte(side);
        buf.writeByte(kind);
    }
}
