package structura.carve;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

/**
 * 雕刻面的"连接"判定（0.89.0，0.91.8 改为<b>自动</b>）—— 只回答"这个面的四条边哪几条露在外面"。
 *
 * <h3>一个面内的四条边怎么落到世界上</h3>
 * 面坐标 {@code (a,b)} 的轴序照抄 {@link CarveMesh} 的 {@code setBounds}：
 * <pre>
 *   底 / 顶 (side 0,1)   a→x  b→z
 *   北 / 南 (side 2,3)   a→x  b→y
 *   西 / 东 (side 4,5)   a→z  b→y
 * </pre>
 * 于是一条边对应的邻格就是"沿该轴走一格、<b>面朝向不变</b>"的那一格。
 * <b>命名一律用 (a,b) 的正负号，绝不用"上下左右"</b> —— 0.86 就是栽在
 * "b 大 = 世界上方"这条换算上，四壁系数反着调了三个版本。
 *
 * <h3>0.91.8：从"两边都开"改成"自动拼"</h3>
 * 0.89~0.91.7 的口径是"两格都得在<b>雕之前</b>打开连接开关"。它有两个致命后果：
 * <ol>
 *   <li><b>已经雕完的格子拼不上</b> —— 连接是雕刻时写进数据的，玩家发现两格裂着的时候，
 *       唯一办法是全部清掉重雕；</li>
 *   <li><b>玩家根本不认为这是个该操心的事</b> —— 0.91.7 实机反馈"左边两格和右边两格
 *       各自独立"就是四格里只有两格开着：那两格永远拼不上，何况玩家当时以为自己开着。</li>
 * </ol>
 * 现在反过来：<b>相邻的同一面只要都雕过，就自动拼</b>；不想要的人打开"独立"开关
 * （{@link CarveData#separate(int)}，存 {@code extra} 的 bit12~17）。
 *
 * <p>仍然是<b>无状态</b>的：掩码每次渲染现读四邻，拆掉邻格、改开关立刻生效，
 * 不存在"改一格还要通知邻居重算"，也不会出现两格互相引用导致的存档烂账。
 *
 * <h3>边界</h3>
 * 只认<b>同一平面、同一朝向、同一面</b>的邻格。拐角（邻面）不连 ——
 * 那需要另一套"折面"的几何，本版不做。
 */
public final class CarveLink {

    /** a 负侧那条边（面坐标 a 小）。 */
    public static final int E_A_NEG = 1;
    /** a 正侧那条边。 */
    public static final int E_A_POS = 2;
    /** b 负侧那条边。 */
    public static final int E_B_NEG = 4;
    /** b 正侧那条边。 */
    public static final int E_B_POS = 8;

    /** 四边全露 —— 也就是"孤立一格"，和 0.88 完全一致。 */
    public static final int NONE = 0xF;

    /**
     * 诊断计数（0.91.8）：前 24 次判定各打一行，把<b>四邻到底是"没有方块实体 / 没雕 / 没开连接 / 连上"</b>
     * 逐个写出来。
     *
     * <p>玩家报的"左边两格和右边两格各自独立"只能是三种成因之一，靠画面分不出来：
     * <ol>
     *   <li><b>数据</b>：邻格的 {@code link} 位没置（那一格是在连接开关关着时雕的）；</li>
     *   <li><b>实体</b>：邻居方块实体在客户端还没同步到（{@code getTileEntity} 返回 null）；</li>
     *   <li><b>几何</b>：判成"连上"了、但槽壁/纹理仍在格线处留了一道缝。</li>
     * </ol>
     * 这一行直接给出是哪一种 —— 之前七个版本都只能靠玩家截图猜。
     */
    private static int SAID_EXP;

    /** 每个面的 a 轴方向（世界坐标里走一格）。 */
    private static final int[][] AXIS_A = {
            {1, 0, 0}, {1, 0, 0}, {1, 0, 0}, {1, 0, 0}, {0, 0, 1}, {0, 0, 1},
    };
    /** 每个面的 b 轴方向。 */
    private static final int[][] AXIS_B = {
            {0, 0, 1}, {0, 0, 1}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0}, {0, 1, 0},
    };

    /** 面内 a 轴对应的世界方向 —— 大字拼接（{@link CarveText}）也按这张表走。 */
    public static int[] axisA(int side) {
        return AXIS_A[side < 0 || side > 5 ? 0 : side];
    }

    public static int[] axisB(int side) {
        return AXIS_B[side < 0 || side > 5 ? 0 : side];
    }

    private CarveLink() {
    }

    /**
     * 这一面有哪几条边<b>露在合并区外</b>（置位 = 露 = 要画带和圆角）。
     *
     * @return 4 位掩码；没开连接、没雕、数据为空一律返回 {@link #NONE}
     */
    public static int exposure(IBlockAccess world, int x, int y, int z,
                               int side, CarveData cd) {
        int m = NONE;
        if (cd != null && side >= 0 && side < 6 && cd.face(side) != 0 && !cd.separate(side) && (cd.style(side)&7)==0) {
            m = 0;
            if (!neighbourLinked(world, x, y, z, side, AXIS_A[side], -1)) {
                m |= E_A_NEG;
            }
            if (!neighbourLinked(world, x, y, z, side, AXIS_A[side], 1)) {
                m |= E_A_POS;
            }
            if (!neighbourLinked(world, x, y, z, side, AXIS_B[side], -1)) {
                m |= E_B_NEG;
            }
            if (!neighbourLinked(world, x, y, z, side, AXIS_B[side], 1)) {
                m |= E_B_POS;
            }
        }
        note(world, x, y, z, side, cd, m);
        return m;
    }

    /** 前 {@link #SAID_EXP} 次判定各打一行（0.91.8）—— 四邻逐个说清是哪一种"没连"。 */
    private static void note(IBlockAccess world, int x, int y, int z, int side,
                             CarveData cd, int m) {
        if (SAID_EXP >= 24) {
            return;
        }
        SAID_EXP++;
        cpw.mods.fml.common.FMLLog.info("[Structura] 连接判定 @(" + x + "," + y + "," + z
                + ") side=" + side
                + " 自=" + (cd == null ? "无数据" : (cd.face(side) == 0 ? "没雕" : "雕"))
                + " 独立位=" + (cd == null ? "-" : stateName(cd.separateState(side)))
                + " a-=" + tell(world, x, y, z, side, AXIS_A[side], -1)
                + " a+=" + tell(world, x, y, z, side, AXIS_A[side], 1)
                + " b-=" + tell(world, x, y, z, side, AXIS_B[side], -1)
                + " b+=" + tell(world, x, y, z, side, AXIS_B[side], 1)
                + " ⇒ 露边=" + m);
    }

    /** 一个邻居的四种状态，压成三个字符给日志看。 */
    private static String tell(IBlockAccess world, int x, int y, int z,
                               int side, int[] axis, int sgn) {
        int nx = x + axis[0] * sgn;
        int ny = y + axis[1] * sgn;
        int nz = z + axis[2] * sgn;
        if (world instanceof World && !((World) world).blockExists(nx, ny, nz)) {
            return "未载";
        }
        TileEntity te = world.getTileEntity(nx, ny, nz);
        if (!(te instanceof ICarveHost)) {
            return "无TE";
        }
        CarveData n = ((ICarveHost) te).carveData();
        if (n == null || n.face(side) == 0) {
            return "没雕";
        }
        // 老残留（只有低位、没有有效位）按"连"处理 —— 日志里单独标出来，
        // 免得下次又被"看着像独立、其实已经忽略"骗一遍。
        int st = n.separateState(side);
        return st == 1 ? "独立" : (st == 2 ? "老残留=连" : "连");
    }

    /** {@link CarveData#separateState} 的可读名（诊断日志用）。 */
    private static String stateName(int st) {
        return st == 1 ? "独立" : (st == 2 ? "老残留(按连处理)" : "无");
    }

    /**
     * 沿 {@code axis} 走 {@code sgn} 格那一格，在<b>同一个面</b>上有没有也雕过、且没有要求独立。
     */
    private static boolean neighbourLinked(IBlockAccess world, int x, int y, int z,
                                           int side, int[] axis, int sgn) {
        int nx = x + axis[0] * sgn;
        int ny = y + axis[1] * sgn;
        int nz = z + axis[2] * sgn;
        // IBlockAccess 上没有 blockExists（那是 World 的方法）。渲染器传进来的
        // 实际上都是 World，但这里不能假设 —— 目标在没加载的区块时直接当"没连"。
        if (world instanceof World && !((World) world).blockExists(nx, ny, nz)) {
            return false;
        }
        TileEntity te = world.getTileEntity(nx, ny, nz);
        if (!(te instanceof ICarveHost)) {
            return false;
        }
        CarveData n = ((ICarveHost) te).carveData();
        return n != null && n.face(side) != 0 && !n.separate(side) && (n.style(side)&7)==0;
    }

    /**
     * 某个象限朝哪两条边 —— 象限序号 0=左下 1=右下 2=左上 3=右上（(a,b) 正负）。
     *
     * @return {@code {aSign, bSign}}，-1 = 朝 a/b 小的一侧
     */
    public static int aSign(int corner) {
        return (corner & 1) == 0 ? -1 : 1;
    }

    public static int bSign(int corner) {
        return (corner & 2) == 0 ? -1 : 1;
    }

    /** 这个象限所属的那两条边在 {@code exposure} 里的位。 */
    public static int edgeA(int corner) {
        return aSign(corner) < 0 ? E_A_NEG : E_A_POS;
    }

    public static int edgeB(int corner) {
        return bSign(corner) < 0 ? E_B_NEG : E_B_POS;
    }
}
