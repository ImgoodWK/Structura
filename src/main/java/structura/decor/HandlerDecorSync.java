package structura.decor;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import net.minecraft.client.Minecraft;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 客户端收 {@link PacketDecorSync}：写进本地的方块实体，并触发一次重绘。
 *
 * <h3>为什么要缓存重试</h3>
 * 服务端在玩家开始看这个区块时就把数据推过来了，但"玩家开始看区块"和
 * "客户端的方块实体已经建好"并不是同一 tick 的事 —— 整合包里区块填充是
 * 分批的（Angelica 还在渲染线程上做事）。包先到、实体后建，直接写就会
 * NPE 或静默丢弃。所以拿不到实体时先存着，由客户端 tick 每 10 tick 重试一次，
 * 最多留 512 条（一个区块顶多几十格装饰，够用）。
 */
public class HandlerDecorSync implements IMessageHandler<PacketDecorSync, IMessage> {

    private static final int MAX_PENDING = 512;

    private static final Map<Long, PacketDecorSync> PENDING =
            new LinkedHashMap<Long, PacketDecorSync>() {
                private static final long serialVersionUID = 1L;

                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, PacketDecorSync> eldest) {
                    return size() > MAX_PENDING;
                }
            };

    @Override
    public IMessage onMessage(final PacketDecorSync msg, MessageContext ctx) {
        // SimpleNetworkWrapper 的 onMessage 跑在网络线程上，碰世界必须回主线程。
        final Minecraft mc = Minecraft.getMinecraft();
        if (mc == null) {
            return null;
        }
        mc.func_152344_a(new Runnable() {
            @Override
            public void run() {
                if (mc.theWorld == null || !apply(mc.theWorld, msg)) {
                    cache(msg);
                }
            }
        });
        return null;
    }

    private static void cache(PacketDecorSync msg) {
        PENDING.put(key(msg.x, msg.y, msg.z), msg);
    }

    private static boolean apply(World world, PacketDecorSync msg) {
        TileEntity te = world.getTileEntity(msg.x, msg.y, msg.z);
        if (!(te instanceof TileDecor)) {
            return false;
        }
        ((TileDecor) te).applySync(msg);
        return true;
    }

    /** 客户端 tick 调用。返回还压着多少条。 */
    public static int retry(World world) {
        if (PENDING.isEmpty() || world == null) {
            return PENDING.size();
        }
        Iterator<Map.Entry<Long, PacketDecorSync>> it = PENDING.entrySet().iterator();
        while (it.hasNext()) {
            if (apply(world, it.next().getValue())) {
                it.remove();
            }
        }
        return PENDING.size();
    }

    public static void clear() {
        PENDING.clear();
    }

    private static long key(int x, int y, int z) {
        return ((long) x & 0xFFFFFFL) | (((long) y & 0xFFFL) << 24) | (((long) z & 0xFFFFFFL) << 36);
    }
}
