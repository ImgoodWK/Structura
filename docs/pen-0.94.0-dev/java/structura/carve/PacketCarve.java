package structura.carve;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/**
 * 雕刻工具 → 服务端的请求（0.79.0）。
 *
 * <h3>为什么带"面"和"参数"，而不是带一份完整 CarveData</h3>
 * 和 {@link structura.decor.PacketMark} 同一个理由：如果客户端把自己手里那份
 * {@link CarveData} 整个发过去覆盖，就会把<b>别人刚改过的面</b>一起抹掉 ——
 * 一面墙上两个人各雕一面是常态。所以只发"哪一面、雕成什么样"，
 * 服务端读现状、只改那一个字节。
 *
 * <h3>内部材质为什么不在这条包里</h3>
 * 这一轮"内部材质"恒等于被雕的方块自己（自凿自填）—— 服务端直接能从方块上读出来，
 * 多发一个字符串只会让包变长、还多一条"客户端说了算"的口子。
 * 等真出"耗材可换"时再加字段，那时它才真的需要跨端传。
 */
public class PacketCarve implements IMessage {

    /** 在这一面雕上当前形状（{@link #shape} + {@link #trans}）。 */
    public static final int OP_CARVE = 0;
    /** 清掉这一面。 */
    public static final int OP_CLEAR = 1;
    /** 整块六面全清。 */
    public static final int OP_CLEAR_ALL = 2;
    /** 在这一面刻上一个字（0.90.0）。 */
    public static final int OP_TEXT = 3;
    /** 清掉这一面的字（0.90.0）。 */
    public static final int OP_TEXT_CLEAR = 4;

    public int x;
    public int y;
    public int z;
    public int side;
    public int op;
    public int shape;
    public int trans;
    /** 圆角半径档位（0..7），见 {@link CarveShape#radiusPx(int)}。 */
    public int radius;
    /** 遮罩宽度档位（0..7），见 {@link CarveShape#maskPx(int)}。 */
    public int mask;
    /** 连接开关（0.89.0），见 {@link CarveLink}。 */
    public int link;
    /** 形体：{@link CarveShape#RELIEF_RECESS} / {@link CarveShape#RELIEF_RISE}（0.89.0）。 */
    public int relief;
    /** 发光开关（0.89.0）。 */
    public int glow;
    /** 0.90.0：格号（字表行号，见 {@code text.Glyphs}）。-1 = 手上没有字。 */
    public int glyph;
    /** 0.90.0：字号 1..4。 */
    public int tier;

    public PacketCarve() {
    }

    public PacketCarve(int x, int y, int z, int side, int op) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.side = side;
        this.op = op;
    }

    public static PacketCarve carve(int x, int y, int z, int side,
                                    int shape, int trans, int radius, int mask,
                                    int link, int relief, int glow) {
        PacketCarve p = new PacketCarve(x, y, z, side, OP_CARVE);
        p.shape = shape;
        p.trans = trans;
        p.radius = radius;
        p.mask = mask;
        p.link = link;
        p.relief = relief;
        p.glow = glow;
        return p;
    }

    /** 0.90.0：刻一个字。凹/凸与发光、链接都跟着这一下走（和形状一样的语义）。 */
    public static PacketCarve text(int x, int y, int z, int side, int glyph,
                                   int tier, int relief, int glow, int link) {
        PacketCarve p = new PacketCarve(x, y, z, side, OP_TEXT);
        p.glyph = glyph;
        p.tier = tier;
        p.relief = relief;
        p.glow = glow;
        p.link = link;
        return p;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        side = buf.readByte();
        op = buf.readByte();
        shape = buf.readByte();
        trans = buf.readByte();
        radius = buf.readByte();
        mask = buf.readByte();
        link = buf.readByte();
        relief = buf.readByte();
        glow = buf.readByte();
        glyph = buf.readInt();
        tier = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeByte(side);
        buf.writeByte(op);
        buf.writeByte(shape);
        buf.writeByte(trans);
        buf.writeByte(radius);
        buf.writeByte(mask);
        buf.writeByte(link);
        buf.writeByte(relief);
        buf.writeByte(glow);
        buf.writeInt(glyph);
        buf.writeByte(tier);
    }
}
