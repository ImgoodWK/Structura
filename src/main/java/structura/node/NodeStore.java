package structura.node;

import java.util.HashMap;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.world.World;
import net.minecraft.world.WorldSavedData;

/**
 * 服务端权威的组记录：每组一份，按 seq 顺序存坐标、锚点、共享属性与下一节点。
 *
 * <p>为什么不用"方块实体互相找"：一条 64 个节点的线可以铺到 1500 格外，
 * 中间大部分区块是卸载的。改属性时那些格子读不到，等玩家走回来就会拿旧数据覆盖。
 * 所以权威数据必须放在世界存档里，方块实体只当缓存。
 *
 * <p>锚点按 1/16 格存整数：固定模式判"同高"就是整数相等，不受浮点误差影响。
 */
public class NodeStore extends WorldSavedData {

    public static final String NAME = "structura_nodes";

    public static class Rec {
        public int gid;
        public int cfg = NodeData.HEIGHT_FIXED;
        public int colA = NodeData.COLOR_A;
        public int colB = NodeData.COLOR_B;
        /** 两层颜色的透明度（0..255），渲染端据此决定要不要开混合。 */
        public int alphaA = NodeData.ALPHA_OPAQUE;
        public int alphaB = NodeData.ALPHA_OPAQUE;
        /**
         * 第二组属性位（0.72.15）：上下双线 / 文字牌 / 高度微调 / 双线间距。
         * cfg 的 20 位已经满了，新属性一律进这里，见 {@link NodeData}。
         */
        public int cfg2;
        /** 柱体基色（白件），灰件与斜段由它派生。 */
        public int colNode = NodeData.COLOR_NODE;
        /** 光边颜色；{@link NodeData#COLOR_GLOW_AUTO} 表示跟随 A 色自动派生。 */
        public int colGlow = NodeData.COLOR_GLOW_AUTO;
        public int colText = NodeData.COLOR_TEXT;
        /** 文字牌内容，最多 {@link NodeData#TEXT_MAX} 个字符。 */
        public String text = "";
        public int n;
        public final int[] px = new int[NodeData.MAX_NODES];
        public final int[] py = new int[NodeData.MAX_NODES];
        public final int[] pz = new int[NodeData.MAX_NODES];
        public final int[] ax = new int[NodeData.MAX_NODES];
        public final int[] ay = new int[NodeData.MAX_NODES];
        public final int[] az = new int[NodeData.MAX_NODES];
        public final byte[] err = new byte[NodeData.MAX_NODES];
        public final int[] next = new int[NodeData.MAX_NODES];

        public int capacity() {
            return NodeData.MAX_NODES - n;
        }
    }

    private final HashMap<Integer, Rec> map = new HashMap<Integer, Rec>();

    public NodeStore(String name) {
        super(name);
    }

    public static NodeStore get(World world) {
        NodeStore data = (NodeStore) world.mapStorage.loadData(NodeStore.class, NAME);
        if (data == null) {
            data = new NodeStore(NAME);
            world.mapStorage.setData(NAME, data);
        }
        return data;
    }

    public Rec get(int gid) {
        return map.get(gid);
    }

    public Rec getOrCreate(int gid, int cfg, int colA, int colB) {
        Rec r = map.get(gid);
        if (r == null) {
            r = new Rec();
            r.gid = gid;
            r.cfg = cfg;
            r.colA = colA;
            r.colB = colB;
            map.put(gid, r);
            markDirty();
        }
        return r;
    }

    public int indexOf(Rec r, int x, int y, int z) {
        if (r == null) {
            return -1;
        }
        for (int i = 0; i < r.n; i++) {
            if (r.px[i] == x && r.py[i] == y && r.pz[i] == z) {
                return i;
            }
        }
        return -1;
    }

    /** 追加到末尾；返回下标（seq-1），满 64 返回 -1。 */
    public int append(Rec r, int x, int y, int z, int orient) {
        if (r.n >= NodeData.MAX_NODES) {
            return -1;
        }
        int[] a = NodeData.anchor16(orient, x, y, z);
        int i = r.n++;
        r.px[i] = x;
        r.py[i] = y;
        r.pz[i] = z;
        r.ax[i] = a[0];
        r.ay[i] = a[1];
        r.az[i] = a[2];
        markDirty();
        return i;
    }

    /** 删掉一个并保持后面顺延；返回被删下标。 */
    public int remove(Rec r, int x, int y, int z) {
        int idx = indexOf(r, x, y, z);
        if (idx < 0) {
            return -1;
        }
        for (int i = idx; i < r.n - 1; i++) {
            r.px[i] = r.px[i + 1];
            r.py[i] = r.py[i + 1];
            r.pz[i] = r.pz[i + 1];
            r.ax[i] = r.ax[i + 1];
            r.ay[i] = r.ay[i + 1];
            r.az[i] = r.az[i + 1];
        }
        r.n--;
        markDirty();
        return idx;
    }

    /** 把某个节点挪到指定下标，后面的顺延（插入用）。 */
    public void insert(Rec r, int idx, int x, int y, int z, int orient) {
        if (r.n >= NodeData.MAX_NODES || idx < 0 || idx > r.n) {
            return;
        }
        int[] a = NodeData.anchor16(orient, x, y, z);
        for (int i = r.n; i > idx; i--) {
            r.px[i] = r.px[i - 1];
            r.py[i] = r.py[i - 1];
            r.pz[i] = r.pz[i - 1];
            r.ax[i] = r.ax[i - 1];
            r.ay[i] = r.ay[i - 1];
            r.az[i] = r.az[i - 1];
        }
        r.px[idx] = x;
        r.py[idx] = y;
        r.pz[idx] = z;
        r.ax[idx] = a[0];
        r.ay[idx] = a[1];
        r.az[idx] = a[2];
        r.n++;
        markDirty();
    }

    /**
     * 重算错误位与下一节点。
     * <p>有效链 = 过滤 err 后按 seq 排序；线只在相邻有效节点之间生成。
     * 所以中间一个高度不符，前后会自动跨接（1-2-4-5）。
     */
    public void recompute(Rec r) {
        if (r == null) {
            return;
        }
        for (int i = 0; i < r.n; i++) {
            r.err[i] = NodeData.ERR_NONE;
            r.next[i] = -1;
        }
        if (r.n == 0) {
            markDirty();
            return;
        }
        if (!NodeData.adaptive(r.cfg)) {
            int base = r.ay[0];
            for (int i = 1; i < r.n; i++) {
                if (r.ay[i] != base) {
                    r.err[i] = NodeData.ERR_HEIGHT;
                }
            }
        }
        double maxSq = NodeData.MAX_LINK * NodeData.MAX_LINK * 256.0D;
        int prev = -1;
        for (int i = 0; i < r.n; i++) {
            if (r.err[i] != NodeData.ERR_NONE) {
                continue;
            }
            if (prev >= 0 && distSq(r, prev, i) > maxSq) {
                r.err[i] = NodeData.ERR_FAR;
                r.err[prev] = NodeData.ERR_FAR;
            }
            prev = i;
        }
        prev = -1;
        int first = -1;
        int last = -1;
        for (int i = 0; i < r.n; i++) {
            if (r.err[i] != NodeData.ERR_NONE) {
                r.next[i] = -1;
                continue;
            }
            if (first < 0) {
                first = i;
            }
            last = i;
            if (prev >= 0 && distSq(r, prev, i) <= maxSq) {
                r.next[prev] = i;
            }
            prev = i;
        }
        // 闭环：最后一个有效节点连回第一个。只有一个有效节点时不闭（会变成自环）。
        if (NodeData.loop(r.cfg) && first >= 0 && last > first
                && distSq(r, last, first) <= maxSq) {
            r.next[last] = first;
        }
        markDirty();
    }

    /** 有效（err=0）节点数量。 */
    public int countValid(Rec r) {
        int c = 0;
        for (int i = 0; i < r.n; i++) {
            if (r.err[i] == NodeData.ERR_NONE) {
                c++;
            }
        }
        return c;
    }

    /**
     * 把下标 idx 及之后的节点切到新组，序号从 1 重排。
     *
     * <p>不搬方块，只搬记录；方块实体的 gid 由 {@code pushGroup(newRec)} 改写。
     * 返回新记录（已登记进 map），idx 非法时返回 null。
     */
    public Rec splitAt(Rec r, int idx, int newGid) {
        if (r == null || idx <= 0 || idx >= r.n || newGid == 0 || newGid == r.gid) {
            return null;
        }
        Rec n = new Rec();
        n.gid = newGid;
        n.cfg = r.cfg;
        n.colA = r.colA;
        n.colB = r.colB;
        n.alphaA = r.alphaA;
        n.alphaB = r.alphaB;
        int k = 0;
        for (int i = idx; i < r.n; i++) {
            n.px[k] = r.px[i];
            n.py[k] = r.py[i];
            n.pz[k] = r.pz[i];
            n.ax[k] = r.ax[i];
            n.ay[k] = r.ay[i];
            n.az[k] = r.az[i];
            k++;
        }
        n.n = k;
        r.n = idx;
        map.put(newGid, n);
        markDirty();
        return n;
    }

    /**
     * 按最近邻链重排（第一个节点不动，当锚）。
     * 用于拆改之后 seq 与空间顺序对不上、线绕来绕去的情况。
     */
    public void reorder(Rec r) {
        if (r == null || r.n < 3) {
            return;
        }
        boolean[] used = new boolean[r.n];
        int[] ord = new int[r.n];
        ord[0] = 0;
        used[0] = true;
        for (int k = 1; k < r.n; k++) {
            int best = -1;
            double bd = Double.MAX_VALUE;
            for (int i = 0; i < r.n; i++) {
                if (used[i]) {
                    continue;
                }
                double d = distSq(r, ord[k - 1], i);
                if (d < bd) {
                    bd = d;
                    best = i;
                }
            }
            if (best < 0) {
                break;
            }
            ord[k] = best;
            used[best] = true;
        }
        int[] px = new int[r.n], py = new int[r.n], pz = new int[r.n];
        int[] ax = new int[r.n], ay = new int[r.n], az = new int[r.n];
        for (int k = 0; k < r.n; k++) {
            int i = ord[k];
            px[k] = r.px[i];
            py[k] = r.py[i];
            pz[k] = r.pz[i];
            ax[k] = r.ax[i];
            ay[k] = r.ay[i];
            az[k] = r.az[i];
        }
        System.arraycopy(px, 0, r.px, 0, r.n);
        System.arraycopy(py, 0, r.py, 0, r.n);
        System.arraycopy(pz, 0, r.pz, 0, r.n);
        System.arraycopy(ax, 0, r.ax, 0, r.n);
        System.arraycopy(ay, 0, r.ay, 0, r.n);
        System.arraycopy(az, 0, r.az, 0, r.n);
        markDirty();
    }

    /** 锚点距离，单位是 1/16 格的平方。 */
    private static double distSq(Rec r, int a, int b) {
        double dx = r.ax[a] - r.ax[b];
        double dy = r.ay[a] - r.ay[b];
        double dz = r.az[a] - r.az[b];
        return dx * dx + dy * dy + dz * dz;
    }

    @Override
    public void writeToNBT(NBTTagCompound root) {
        NBTTagList list = new NBTTagList();
        for (Rec r : map.values()) {
            NBTTagCompound c = new NBTTagCompound();
            c.setInteger("gid", r.gid);
            c.setInteger("cfg", r.cfg);
            c.setInteger("colA", r.colA);
            c.setInteger("colB", r.colB);
            c.setInteger("alA", r.alphaA);
            c.setInteger("alB", r.alphaB);
            c.setInteger("cfg2", r.cfg2);
            c.setInteger("colN", r.colNode);
            c.setInteger("colG", r.colGlow);
            c.setInteger("colT", r.colText);
            c.setString("txt", r.text == null ? "" : r.text);
            c.setInteger("n", r.n);
            c.setIntArray("pos", pack(r.px, r.py, r.pz, r.n));
            c.setIntArray("anc", pack(r.ax, r.ay, r.az, r.n));
            list.appendTag(c);
        }
        root.setTag("groups", list);
    }

    @Override
    public void readFromNBT(NBTTagCompound root) {
        map.clear();
        NBTTagList list = root.getTagList("groups", 10);
        for (int k = 0; k < list.tagCount(); k++) {
            NBTTagCompound c = list.getCompoundTagAt(k);
            Rec r = new Rec();
            r.gid = c.getInteger("gid");
            r.cfg = c.getInteger("cfg");
            r.colA = c.hasKey("colA") ? c.getInteger("colA") : NodeData.COLOR_A;
            r.colB = c.hasKey("colB") ? c.getInteger("colB") : NodeData.COLOR_B;
            r.alphaA = c.hasKey("alA") ? c.getInteger("alA") : NodeData.ALPHA_OPAQUE;
            r.alphaB = c.hasKey("alB") ? c.getInteger("alB") : NodeData.ALPHA_OPAQUE;
            r.cfg2 = c.hasKey("cfg2") ? c.getInteger("cfg2") & NodeData.CFG2_MASK : 0;
            r.colNode = c.hasKey("colN") ? c.getInteger("colN") & 0xFFFFFF : NodeData.COLOR_NODE;
            r.colGlow = c.hasKey("colG") ? c.getInteger("colG") & 0xFFFFFF : NodeData.COLOR_GLOW_AUTO;
            r.colText = c.hasKey("colT") ? c.getInteger("colT") & 0xFFFFFF : NodeData.COLOR_TEXT;
            r.text = c.hasKey("txt") ? c.getString("txt") : "";
            r.n = Math.min(c.getInteger("n"), NodeData.MAX_NODES);
            int[] pos = c.getIntArray("pos");
            int[] anc = c.getIntArray("anc");
            for (int i = 0; i < r.n; i++) {
                r.px[i] = pos[i * 3];
                r.py[i] = pos[i * 3 + 1];
                r.pz[i] = pos[i * 3 + 2];
                r.ax[i] = anc[i * 3];
                r.ay[i] = anc[i * 3 + 1];
                r.az[i] = anc[i * 3 + 2];
            }
            map.put(r.gid, r);
        }
    }

    private static int[] pack(int[] a, int[] b, int[] c, int n) {
        int[] out = new int[n * 3];
        for (int i = 0; i < n; i++) {
            out[i * 3] = a[i];
            out[i * 3 + 1] = b[i];
            out[i * 3 + 2] = c[i];
        }
        return out;
    }
}
