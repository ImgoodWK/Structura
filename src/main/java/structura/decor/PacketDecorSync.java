package structura.decor;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import io.netty.buffer.ByteBuf;

/**
 * 服务端 → 客户端的一格装饰数据（0.38.0）。
 *
 * <h3>为什么不用原版的 {@code S35PacketUpdateTileEntity}</h3>
 * 原版方块实体的描述包本来是"区块同步之后自动补发"的，0.33.0 也照着这条思路
 * 补了 {@code markBlockForUpdate}。但 0.37.0 的端到端自动验收（{@code zzauto}）
 * 把整条链路打了出来，结论是：
 * <pre>
 *   SRV setExtra 16,4,428 0x0 -> 0x60     ← 服务端收到了新数据
 *   SRV desc     16,4,428 e=0x60 [has e]  ← 描述包确实被构造出来、也确实交给 PlayerManager 了
 *   SRV readNBT  16,4,428 e=0x60          ← 退出重进，服务端从磁盘读回来，数据还在
 *   CLT readNBT  —— 一条都没有            ← 客户端从头到尾没收到过
 * </pre>
 * 也就是说：<b>存档是对的，服务端是对的，断在 S35 这一段</b>。
 * 整合包里 Angelica 的 celeritas 地形管线会接管客户端的区块与方块实体
 * （{@code MixinChunk.fillChunk} 自己造空实体、{@code AwaitingDescriptor} 管等待），
 * 原版那条"描述包到了就 readFromNBT"的路被绕过去了，而且它在客户端是不可观测的。
 *
 * <p>所以这里改走<b>自己的通道</b>：数据内容一样，但走 SimpleNetworkWrapper，
 * 不经过任何方块实体的原版同步机制。原版那条留着不删 —— 万一哪天通了，
 * 两边写的是同一份数据，不会打架。
 *
 * <p>字段用"整份快照"而不是增量：一格最多十几个字节，重进世界时一个区块也就
 * 几十格，没必要为省这点流量把编码写复杂。
 */
public class PacketDecorSync implements IMessage {

    public int x;
    public int y;
    public int z;
    public int data;
    public int extra;
    public int mark;
    /** 第四组：水膜动不动，见 {@link DecorFilm}。不带上它，客户端会把动态水渍画成静态的。 */
    public int film;
    /** 第五组：线的位置（外侧 / 居中 / 内侧），见 {@link DecorPos}。 */
    public int pos;
    public String inner = TileDecor.NO_INNER;
    public int innerMeta;
    public String pair = TileDecor.NO_INNER;
    public int pairMeta;

    public PacketDecorSync() {
    }

    public PacketDecorSync(TileDecor te) {
        this.x = te.xCoord;
        this.y = te.yCoord;
        this.z = te.zCoord;
        this.data = te.decorData();
        this.extra = te.extraData();
        this.mark = te.markData();
        this.film = te.filmData();
        this.pos = te.posData();
        this.inner = te.innerName();
        this.innerMeta = te.innerMeta();
        this.pair = te.pairName();
        this.pairMeta = te.pairMeta();
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        data = buf.readInt();
        extra = buf.readInt();
        mark = buf.readInt();
        film = buf.readInt();
        pos = buf.readInt();
        inner = ByteBufUtils.readUTF8String(buf);
        innerMeta = buf.readInt();
        pair = ByteBufUtils.readUTF8String(buf);
        pairMeta = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        buf.writeInt(data);
        buf.writeInt(extra);
        buf.writeInt(mark);
        buf.writeInt(film);
        buf.writeInt(pos);
        ByteBufUtils.writeUTF8String(buf, inner == null ? "" : inner);
        buf.writeInt(innerMeta);
        ByteBufUtils.writeUTF8String(buf, pair == null ? "" : pair);
        buf.writeInt(pairMeta);
    }
}
