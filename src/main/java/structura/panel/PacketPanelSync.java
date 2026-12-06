package structura.panel;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import io.netty.buffer.ByteBuf;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 服务端 → 客户端：一块定制板的两格数据（0.76.0）。
 *
 * <h3>为什么又造一个包，不跟 {@code PacketDecorSync} 共用</h3>
 * 那个包带的是"装饰那五组"的字段，定制板要的是"两格 × (方块名 + meta + 发光)"，
 * 塞进去只能借字段 —— 而"借字段"正是这个工程反复踩过的坑（见 MEMORY 里那条
 * "每加一组走全链路，绝不借别的字段"）。数据长度也很小，一个包两个短字符串。
 *
 * <h3>客户端拿不到方块实体时先压着</h3>
 * 服务端在玩家开始看区块时就推包，而客户端的方块实体要等区块填完才建 ——
 * 差几 tick 是常态。所以拿不到实体时进待处理表，由 {@link Ticker} 每 10 tick 重试。
 */
public class PacketPanelSync implements IMessage {

    private static final int MAX_PENDING = 512;

    private static final Map<String, PacketPanelSync> PENDING =
            new LinkedHashMap<String, PacketPanelSync>() {
                private static final long serialVersionUID = 1L;

                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PacketPanelSync> eldest) {
                    return size() > MAX_PENDING;
                }
            };

    public int x;
    public int y;
    public int z;
    public NBTTagCompound data;

    public PacketPanelSync() {
    }

    public PacketPanelSync(TileCustomPanel te) {
        this.x = te.xCoord;
        this.y = te.yCoord;
        this.z = te.zCoord;
        this.data = new NBTTagCompound();
        te.data().write(this.data);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        x = buf.readInt();
        y = buf.readInt();
        z = buf.readInt();
        data = ByteBufUtils.readTag(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(x);
        buf.writeInt(y);
        buf.writeInt(z);
        ByteBufUtils.writeTag(buf, data);
    }

    private static String key(World world, int x, int y, int z) {
        int dim = world != null && world.provider != null ? world.provider.dimensionId : 0;
        return dim + ":" + x + ":" + y + ":" + z;
    }

    private static boolean apply(World world, PacketPanelSync msg) {
        if (world == null) {
            return false;
        }
        TileEntity te = world.getTileEntity(msg.x, msg.y, msg.z);
        if (!(te instanceof TileCustomPanel)) {
            return false;
        }
        ((TileCustomPanel) te).applyFromServer(msg.data);
        return true;
    }

    public static class Handler implements IMessageHandler<PacketPanelSync, IMessage> {

        @Override
        public IMessage onMessage(final PacketPanelSync msg, MessageContext ctx) {
            final Minecraft mc = Minecraft.getMinecraft();
            if (mc == null) {
                return null;
            }
            // 网络线程不能碰世界，回主线程
            mc.func_152344_a(new Runnable() {
                @Override
                public void run() {
                    if (mc.theWorld == null || !apply(mc.theWorld, msg)) {
                        if (mc.theWorld != null) {
                            PENDING.put(key(mc.theWorld, msg.x, msg.y, msg.z), msg);
                        }
                    }
                }
            });
            return null;
        }
    }

    /** 客户端每 10 tick 把还没落地的包再试一次。换世界时清空。 */
    public static class Ticker {

        private int ticks;
        private World lastWorld;

        @SubscribeEvent
        public void tick(TickEvent.ClientTickEvent e) {
            if (e.phase != TickEvent.Phase.END) {
                return;
            }
            Minecraft mc = Minecraft.getMinecraft();
            if (mc == null) {
                return;
            }
            if (mc.theWorld != lastWorld) {
                lastWorld = mc.theWorld;
                PENDING.clear();
                return;
            }
            if (++ticks % 10 != 0 || PENDING.isEmpty() || mc.theWorld == null) {
                return;
            }
            Iterator<Map.Entry<String, PacketPanelSync>> it = PENDING.entrySet().iterator();
            while (it.hasNext()) {
                PacketPanelSync p = it.next().getValue();
                if (apply(mc.theWorld, p)) {
                    it.remove();
                }
            }
        }
    }
}
