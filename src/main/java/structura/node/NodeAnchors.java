package structura.node;

import java.util.HashMap;

import net.minecraft.entity.player.EntityPlayer;

/**
 * 服务端按玩家记的「插入锚点」：下一个节点插到第几位。
 *
 * <p>为什么不进存档：这是一次操作的中间态，断线、换手持物品、点空气都该丢弃；
 * 丢掉之后最坏结果只是新节点接在末尾，不会留下坏数据。
 *
 * <p>键用「维度 + 玩家名」，不持有 EntityPlayer 引用 —— 玩家退出后对象会被回收，
 * 拿着引用既漏内存又可能在别的维度误命中。
 */
public final class NodeAnchors {

    private static final HashMap<String, int[]> MAP = new HashMap<String, int[]>();

    private NodeAnchors() {
    }

    private static String key(EntityPlayer p) {
        return p.worldObj.provider.dimensionId + ":" + p.getCommandSenderName();
    }

    /** 设锚点：下一个同组节点插到 idx（0 起，即插在 idx+1 号之前）。 */
    public static void set(EntityPlayer player, int gid, int idx) {
        if (player == null || gid == 0) {
            return;
        }
        MAP.put(key(player), new int[]{gid, idx});
    }

    /**
     * 取走锚点（取一次就消费掉）。组号不匹配返回 -1 —— 换了另一批节点就按追加算，
     * 免得把不相干的组插出个洞。
     */
    public static int take(EntityPlayer player, int gid) {
        if (player == null) {
            return -1;
        }
        int[] a = MAP.remove(key(player));
        if (a == null || a[0] != gid) {
            return -1;
        }
        return a[1];
    }

    public static void clear(EntityPlayer player) {
        if (player != null) {
            MAP.remove(key(player));
        }
    }

    /** 玩家退出时清一次，避免同一名字重进还带着上次的锚点。 */
    public static void clearAll(String playerName) {
        String suffix = ":" + playerName;
        java.util.Iterator<String> it = MAP.keySet().iterator();
        while (it.hasNext()) {
            if (it.next().endsWith(suffix)) {
                it.remove();
            }
        }
    }
}
