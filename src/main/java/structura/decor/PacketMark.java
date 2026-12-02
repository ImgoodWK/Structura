package structura.decor;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/**
 * 标线笔 → 服务端的请求。
 *
 * <h3>为什么不复用 {@link PacketDecor}</h3>
 * 那条包带的是"整份 data + 整份 extra"，服务端会用它们<b>覆盖</b>掉现有状态。
 * 标线笔只关心第三组，如果挤进同一个包，就得让客户端把另外两组也读出来一起发 ——
 * 客户端手里那份可能还是旧的（隔壁玩家刚改过颜色），一发就把人家的改动抹了。
 * 单独一条包，服务端只动 {@code mark}，两边互不干扰。
 *
 * <h3>为什么带的是"操作"而不是"结果值"</h3>
 * 手动模式要"翻转点到的那条边"，而翻转必须基于<b>服务端当前的值</b> ——
 * 客户端算好再发，两个人同时点会有一次丢失。所以这里只发 {@link #op} 和
 * {@link #arg}，由 {@link HandlerMark} 在服务端读现状再算。
 */
public class PacketMark implements IMessage {

    /**
     * 一步到位：模式 = {@code arg}，顺带把颜色和线宽设成 {@link #rgb} / {@link #width}。
     * <p>合成一条包，是因为原先"设模式 + 设颜色 + 循环线宽"要发三条 ——
     * 三条包在同一个 tick 到达服务端，中间任意一条被丢弃（丢包、距离校验失败）
     * 就会留下"模式对了但颜色是黑的"这种半截状态。
     */
    public static final int OP_APPLY = 0;
    /** 只把模式设成 {@code arg}，颜色和线宽不动。 */
    public static final int OP_SET_MODE = 6;
    /** 翻转手动模式下的第 {@code arg} 条边。 */
    public static final int OP_TOGGLE_EDGE = 1;
    /** 手动模式下把四条边全部设成 {@code arg}（1 = 全画，0 = 全清）。 */
    public static final int OP_ALL_EDGES = 2;
    /** 整格清空 —— 回到"这块没有标线"。 */
    public static final int OP_CLEAR = 3;
    /** 换成"下一个线宽档"。 */
    public static final int OP_CYCLE_WIDTH = 4;
    /** 把颜色设成 {@code arg}（0xRRGGBB）。 */
    public static final int OP_SET_RGB = 5;

    public int x;
    public int y;
    public int z;
    public int op;
    public int arg;
    /** 仅 {@link #OP_APPLY} / {@link #OP_SET_RGB} 用；-1 表示"不改"。 */
    public int rgb = -1;
    /** 仅 {@link #OP_APPLY} 用；-1 表示"不改"。 */
    public int width = -1;

    public PacketMark() {
    }

    public PacketMark(int x, int y, int z, int op, int arg) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.op = op;
        this.arg = arg;
    }

    public static PacketMark apply(int x, int y, int z, int mode, int rgb, int width) {
        PacketMark m = new PacketMark(x, y, z, OP_APPLY, mode);
        m.rgb = rgb;
        m.width = width;
        return m;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        op = buf.readUnsignedByte();
        arg = buf.readInt();
        rgb = buf.readInt();
        width = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeByte(op);
        buf.writeInt(arg);
        buf.writeInt(rgb);
        buf.writeInt(width);
    }
}
