package structura.decor;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/**
 * 客户端改完调色台，把这一格的新状态发给服务端。服务端只做校验 + 落盘 + 触发同步。
 *
 * <p>带四个 int：{@code data} 是颜色/样式那一组（{@link DecorData}），
 * {@code extra} 是流动/红石/印记那一组（{@link DecorExtra}），
 * {@code film} 是水膜动不动（{@link DecorFilm}），
 * {@code pos} 是线画在哪一侧（{@link DecorPos}）。分几路而不是拼成一个 long：
 * 这几组状态各自独立变化，合起来只会让位运算更容易写错。
 *
 * <p>0.64.0 加 {@code pos} 时保留了旧构造器：它们默认外侧，方便
 * "只改颜色、不动线位置"的旧调用点不必知道第五组状态的存在。
 */
public class PacketDecor implements IMessage {

    public int x;
    public int y;
    public int z;
    public int data;
    public int extra;
    /** 第四组：水膜动不动，见 {@link DecorFilm}。 */
    public int film;
    /** 第五组：线位置（外侧 / 居中 / 内侧），见 {@link DecorPos}。 */
    public int pos;

    public PacketDecor() {
    }

    public PacketDecor(int x, int y, int z, int data, int extra, int film, int pos) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.data = data;
        this.extra = extra;
        this.film = film;
        this.pos = DecorPos.of(pos);
    }

    /** 不带线位置的构造：等价于"外侧"。 */
    public PacketDecor(int x, int y, int z, int data, int extra, int film) {
        this(x, y, z, data, extra, film, DecorPos.OUTER);
    }

    /** 不带水膜形态的旧式构造：等价于"静态水渍 + 外侧"。 */
    public PacketDecor(int x, int y, int z, int data, int extra) {
        this(x, y, z, data, extra, DecorFilm.STILL, DecorPos.OUTER);
    }

    /** 只改装饰、不动第二组状态（清除操作用这个）。 */
    public PacketDecor(int x, int y, int z, int data) {
        this(x, y, z, data, 0, DecorFilm.STILL, DecorPos.OUTER);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        data = buf.readInt();
        extra = buf.readInt();
        film = buf.readInt();
        pos = DecorPos.of(buf.readInt());
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeInt(data);
        buf.writeInt(extra);
        buf.writeInt(film);
        buf.writeInt(pos);
    }
}
