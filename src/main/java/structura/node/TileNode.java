package structura.node;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.AxisAlignedBB;

import structura.Structura;

/**
 * 一个节点桩的数据。
 *
 * <p>组属性（cfg / 颜色 / 序号 / 下一节点 / 是否合法）都是<b>服务端组记录的缓存</b>：
 * 服务端改完记录后用 {@code PacketNodeSync} 推过来，这里只管存和给渲染器读。
 * 这样即使区块卸载再加载，客户端也不会靠"扫邻居"猜自己属于哪一组。
 */
public class TileNode extends TileEntity {

    /** 组 id，0 表示还没初始化（刚放下、等服务器赋值）。 */
    public int gid;
    /** 序号，1 起。 */
    public int seq;
    /** 共享属性位，见 {@link NodeData}。 */
    public int cfg = NodeData.HEIGHT_FIXED;
    public int colA = NodeData.COLOR_A;
    public int colB = NodeData.COLOR_B;

    /**
     * 两层颜色的透明度（0..255）。A = 斜纹/分段/主带，B = 底带。
     * 不进 cfg（17 位已满），跟着 {@code PacketNodeSync} 一起走。
     */
    public int alphaA = NodeData.ALPHA_OPAQUE;
    public int alphaB = NodeData.ALPHA_OPAQUE;

    /** 第二组属性位（0.72.15）：上下双线 / 文字牌 / 高度微调 / 线间距，见 {@link NodeData}。 */
    public int cfg2;
    /** 柱体基色（白件），灰件与斜段由它派生。 */
    public int colNode = NodeData.COLOR_NODE;
    /** 光边颜色；{@link NodeData#COLOR_GLOW_AUTO} = 跟随 A 色自动派生。 */
    public int colGlow = NodeData.COLOR_GLOW_AUTO;
    public int colText = NodeData.COLOR_TEXT;
    /** 文字牌内容。 */
    public String text = "";

    /** 下一个有效节点；-1 表示没有。渲染端据此决定要不要画线。 */
    public int nextX = -1;
    public int nextY = -1;
    public int nextZ = -1;

    /**
     * 是否真的存在下一个节点。
     *
     * <p><b>绝不能拿 {@code nextX >= 0} 当判据</b>：坐标可以为负（本机测试世界就在
     * x≈-1160），负坐标会被误判成"没有下一个"，表现是本体正常、警戒线永远画不出来。
     * 服务端组记录里 next 是下标，{@code NodeSync.apply} 用 {@code n >= 0} 写这个标志；
     * 客户端收包时按"三元组全 -1 才算没有"回推。
     */
    public boolean hasNext;

    public byte err = NodeData.ERR_NONE;

    /** 客户端是否已经收到过一次同步包（用于重进世界时自检）。 */
    public boolean synced;

    /**
     * 最后一次被渲染的帧号（{@link NodeTesr#frame}）。只在客户端用。
     *
     * <p>{@code NodeRedraw} 在 {@code RenderWorldLast} 里拿它和当前帧号比：
     * 不相等就说明这一帧引擎把这个方块实体整个跳过了（视锥剔除 / 区块可见性），
     * 于是按距离补画一遍。默认 0 ≠ 初值 1，所以第一帧会补一次，正好覆盖
     * "区块刚加载、TESR 还没轮到"的空窗。
     */
    public int seenFrame;

    /** 客户端自检请求的次数，避免组数据真的没了时无限发包。 */
    private transient int askTries;

    /** 首个方块实体建出来时写一行 —— 用来区分"TESR 没被调度"和"画失败"。 */
    private static boolean saidBorn;

    public TileNode() {
        super();
        if (!saidBorn) {
            saidBorn = true;
            try {
                java.io.FileWriter w = new java.io.FileWriter("_node.log", true);
                w.write("节点桩方块实体已创建\n");
                w.close();
            } catch (Throwable ignored) {
                // 写不了就算了
            }
            cpw.mods.fml.common.FMLLog.info("[Structura] 节点桩方块实体已创建");
        }
    }

    public int orient() {
        int m = getBlockMetadata();
        return (m < 0 || m > 5) ? 1 : m;
    }

    public boolean valid() {
        return err == NodeData.ERR_NONE;
    }

    /**
     * 渲染包围盒：从本格一直包到下一个节点。
     *
     * <p>渲染剔除是拿这个盒子跟视锥求交。只返回自己那一格时，节点本格刚刚滑出
     * 屏幕、而连线还有一大截在画面里，整条线会跟着被剔掉 —— 就是玩家说的
     * "有节点超出屏幕，图案就少一块"。把盒子撑到连线的另一端，这类误剔就没了。
     * 整条都真的在屏幕外时仍然会被剔，那一份由 {@link NodeRedraw} 按距离补画。
     */
    @Override
    public AxisAlignedBB getRenderBoundingBox() {
        double ax = xCoord + 0.5D;
        double ay = yCoord + 0.5D;
        double az = zCoord + 0.5D;
        double bx = ax;
        double by = ay;
        double bz = az;
        if (hasNext) {
            bx = nextX + 0.5D;
            by = nextY + 0.5D;
            bz = nextZ + 0.5D;
        }
        // 再外扩一格：连线是沿锚点走的，斜走/悬垂时中点可能略微出界
        return AxisAlignedBB.getBoundingBox(
                Math.min(ax, bx) - 1.0D, Math.min(ay, by) - 1.0D, Math.min(az, bz) - 1.0D,
                Math.max(ax, bx) + 1.0D, Math.max(ay, by) + 1.0D, Math.max(az, bz) + 1.0D);
    }

    public void apply(PacketNodeSync m) {
        gid = m.gid;
        seq = m.seq;
        cfg = m.cfg;
        colA = m.colA;
        colB = m.colB;
        alphaA = m.alphaA;
        alphaB = m.alphaB;
        cfg2 = m.cfg2;
        colNode = m.colNode;
        colGlow = m.colGlow;
        colText = m.colText;
        text = m.text == null ? "" : m.text;
        nextX = m.nextX;
        nextY = m.nextY;
        nextZ = m.nextZ;
        hasNext = !(nextX == -1 && nextY == -1 && nextZ == -1);
        err = m.err;
        synced = true;
    }

    @Override
    public void updateEntity() {
        if (worldObj == null) {
            return;
        }
        long now = worldObj.getTotalWorldTime();
        if (!worldObj.isRemote) {
            // 服务端：区块读回来时先把序号/属性从组记录校正一次
            if (!synced && gid != 0 && now % 20 == 0) {
                NodeSync.rebind(worldObj, this);
            }
            return;
        }
        // 客户端：放置包可能比方块实体先到，没收到就每 2 秒问一次，最多 10 次
        if (!synced && askTries < 10 && now % 40 == 20) {
            askTries++;
            Structura.NET.sendToServer(new PacketNodeAsk(xCoord, yCoord, zCoord));
        }
    }

    @Override
    public void writeToNBT(NBTTagCompound n) {
        super.writeToNBT(n);
        n.setInteger("gid", gid);
        n.setInteger("seq", seq);
        n.setInteger("cfg", cfg);
        n.setInteger("colA", colA);
        n.setInteger("colB", colB);
        n.setInteger("alA", alphaA);
        n.setInteger("alB", alphaB);
        n.setInteger("cfg2", cfg2);
        n.setInteger("colN", colNode);
        n.setInteger("colG", colGlow);
        n.setInteger("colT", colText);
        n.setString("txt", text == null ? "" : text);
        n.setInteger("nx", nextX);
        n.setInteger("ny", nextY);
        n.setInteger("nz", nextZ);
        n.setByte("hn", (byte) (hasNext ? 1 : 0));
        n.setByte("err", err);
    }

    @Override
    public void readFromNBT(NBTTagCompound n) {
        super.readFromNBT(n);
        gid = n.getInteger("gid");
        seq = n.getInteger("seq");
        cfg = n.hasKey("cfg") ? n.getInteger("cfg") : NodeData.HEIGHT_FIXED;
        colA = n.hasKey("colA") ? n.getInteger("colA") : NodeData.COLOR_A;
        colB = n.hasKey("colB") ? n.getInteger("colB") : NodeData.COLOR_B;
        alphaA = n.hasKey("alA") ? n.getInteger("alA") : NodeData.ALPHA_OPAQUE;
        alphaB = n.hasKey("alB") ? n.getInteger("alB") : NodeData.ALPHA_OPAQUE;
        cfg2 = n.hasKey("cfg2") ? n.getInteger("cfg2") : 0;
        colNode = n.hasKey("colN") ? n.getInteger("colN") : NodeData.COLOR_NODE;
        colGlow = n.hasKey("colG") ? n.getInteger("colG") : NodeData.COLOR_GLOW_AUTO;
        colText = n.hasKey("colT") ? n.getInteger("colT") : NodeData.COLOR_TEXT;
        text = n.hasKey("txt") ? n.getString("txt") : "";
        nextX = n.hasKey("nx") ? n.getInteger("nx") : -1;
        nextY = n.hasKey("ny") ? n.getInteger("ny") : -1;
        nextZ = n.hasKey("nz") ? n.getInteger("nz") : -1;
        // 旧存档没有 hn：y 在 1.7.10 里恒 >= 0，拿它当回退判据是安全的
        hasNext = n.hasKey("hn") ? n.getByte("hn") != 0 : nextY >= 0;
        err = n.hasKey("err") ? n.getByte("err") : NodeData.ERR_NONE;
    }
}
