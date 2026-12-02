package structura.decor;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/**
 * 配置复制笔 → 服务端的请求：把一份"装饰配置"刷到一片范围上。
 *
 * <h3>为什么范围在服务端展开</h3>
 * 一次对角立方体可能是 16×16×16 = 4096 格，把每一格都塞进包里就是几百 KB
 * 外加一次分包风暴。这里只发<b>两个角 + 操作码 + 一份配置</b>（12 个 int），
 * 由服务端循环，顺便在服务端做体积上限校验 —— 客户端那道只是提前提示，
 * 真正拦得住的是这一道。
 *
 * <h3>为什么轴单独给</h3>
 * "对角平面"要固定一个轴：点顶面就是水平面（固定 y），点侧面就是竖直面
 * （固定 x 或 z）。轴在客户端从 {@code side} 换算好再发，服务端不必知道
 * 玩家点的是哪个面。
 */
public class PacketCopy implements IMessage {

    /** 只刷这一格。 */
    public static final int OP_SINGLE = 0;
    /** 两个对角 + 固定轴 → 一个平面矩形。 */
    public static final int OP_PLANE = 1;
    /** 两个对角 → 一个长方体。 */
    public static final int OP_CUBE = 2;

    public int op;
    /** 平面模式要固定的轴：0=x / 1=y / 2=z；其它模式忽略。 */
    public int axis;
    public int x;
    public int y;
    public int z;
    public int x2;
    public int y2;
    public int z2;
    public int d;
    public int e;
    public int m;
    /** 第四组：水膜动不动（{@link DecorFilm}）。不带上它，复制的动态水渍贴出来会是静态的。 */
    public int f;
    /** 第五组：线的位置（{@link DecorPos}）。 */
    public int p;

    public PacketCopy() {
    }

    public static PacketCopy single(int x, int y, int z, int d, int e, int m, int f, int pos) {
        PacketCopy p = new PacketCopy();
        p.op = OP_SINGLE;
        p.x = x;
        p.y = y;
        p.z = z;
        p.x2 = x;
        p.y2 = y;
        p.z2 = z;
        p.d = d;
        p.e = e;
        p.m = m;
        p.f = f;
        p.p = pos;
        return p;
    }

    public static PacketCopy range(int op, int axis,
                                   int x, int y, int z, int x2, int y2, int z2,
                                   int d, int e, int m, int f, int pos) {
        PacketCopy p = new PacketCopy();
        p.op = op;
        p.axis = axis;
        p.x = x;
        p.y = y;
        p.z = z;
        p.x2 = x2;
        p.y2 = y2;
        p.z2 = z2;
        p.d = d;
        p.e = e;
        p.m = m;
        p.f = f;
        p.p = pos;
        return p;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        op = buf.readUnsignedByte();
        axis = buf.readByte();
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        x2 = buf.readInt();
        y2 = buf.readInt();
        z2 = buf.readInt();
        d = buf.readInt();
        e = buf.readInt();
        m = buf.readInt();
        f = buf.readInt();
        p = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(op);
        buf.writeByte(axis);
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeInt(x2);
        buf.writeInt(y2);
        buf.writeInt(z2);
        buf.writeInt(d);
        buf.writeInt(e);
        buf.writeInt(m);
        buf.writeInt(f);
        buf.writeInt(p);
    }
}
