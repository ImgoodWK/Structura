package structura.node;

/**
 * 客户端专用的临时视觉状态：插入锚点、整组高亮、组概况缓存。
 *
 * <p>这些都<b>只是画面</b>，不进存档、不同步：
 * <ul>
 *   <li>插入锚点：玩家 Shift+右键节点时本地立刻记下，放下节点后清掉。
 *       真正插到第几位由服务端按 {@link NodeAnchors} 决定，客户端不参与。</li>
 *   <li>整组高亮：手持节点右键空气触发，3 秒后自动失效。</li>
 *   <li>组概况（节点数 / 有效数 / 基准高度）：由 {@code PacketNodeInfo} 填，
 *       面板打开时读一次。</li>
 * </ul>
 * 用 {@code currentTimeMillis} 而不是世界时间：这些是界面效果，暂停时也该按真实时间衰减。
 */
public final class NodeFx {

    /** 高亮持续时长。 */
    private static final long HL_MS = 3000L;
    /** 插入锚点最多保留 30 秒，防止忘了取消。 */
    private static final long ANCHOR_MS = 30000L;

    public static int hlGid;
    private static long hlUntil;

    public static int anchorX = Integer.MIN_VALUE;
    public static int anchorY;
    public static int anchorZ;
    private static long anchorUntil;

    /** 组概况，由服务端下发（只对当前打开面板的组有意义）。 */
    public static int infoGid;
    public static int infoN;
    public static int infoValid;
    public static int infoBaseY;

    private NodeFx() {
    }

    public static void highlight(int gid) {
        hlGid = gid;
        hlUntil = System.currentTimeMillis() + HL_MS;
    }

    public static boolean highlighted(int gid) {
        return gid != 0 && gid == hlGid && System.currentTimeMillis() < hlUntil;
    }

    public static void setAnchor(int x, int y, int z) {
        anchorX = x;
        anchorY = y;
        anchorZ = z;
        anchorUntil = System.currentTimeMillis() + ANCHOR_MS;
    }

    public static boolean isAnchor(int x, int y, int z) {
        return anchorX == x && anchorY == y && anchorZ == z
                && System.currentTimeMillis() < anchorUntil;
    }

    public static boolean hasAnchor() {
        return anchorX != Integer.MIN_VALUE && System.currentTimeMillis() < anchorUntil;
    }

    public static void clearAnchor() {
        anchorX = Integer.MIN_VALUE;
    }

    public static void setInfo(int gid, int n, int valid, int baseY) {
        infoGid = gid;
        infoN = n;
        infoValid = valid;
        infoBaseY = baseY;
    }
}
