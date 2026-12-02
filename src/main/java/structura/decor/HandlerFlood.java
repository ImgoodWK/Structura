package structura.decor;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

/**
 * 边缘光笔的"铺开"分支。
 *
 * <h3>两条路，按源格有没有印记分</h3>
 * <ul>
 *   <li><b>源格有印记</b> → <b>只铺印记</b>，以源格为中心向外一圈圈淡下去。
 *       目标格自己的边框、颜色、照亮一律不动 —— 铺一片油污不该把旁边那圈灯条洗掉。</li>
 *   <li><b>源格没有印记</b> → 0.16 的老行为：沿<b>连通的同种方块</b>整片复制装饰。
 *       盖一面墙时"这一整片刷成一样"仍然是一个高频动作。</li>
 * </ul>
 *
 * <h3>为什么印记要"淡下去"</h3>
 * 一摊油不会是等浓度的一块方块。中心最脏、往外越来越稀，边缘化掉 ——
 * 这正好也是唯一能在 1.7.10 里做出"一层膜盖在方块上"的办法：
 * 没有混合，只有 alpha test，所以"变淡"只能靠<b>换更稀的那一档图</b>。
 * 于是每一环的浓度各降一档，环与环之间读作渐变而不是同心圆。
 *
 * <h3>轮廓为什么不是正圆</h3>
 * 纯半径算出来是一个圆盘，一眼就是"魔法阵"。这里给每格的半径加一点
 * 确定性哈希抖动（{@link #jitter}），边界就变成逐格咬合的不规则轮廓。
 */
public class HandlerFlood implements IMessageHandler<PacketFlood, IMessage> {

    /** 一次最多刷多少格。 */
    public static final int LIMIT = 96;

    /** 半径上限（格）。9×9 已经是 81 格，再大就不是"铺一摊"而是"改半张地图"。 */
    public static final int MAX_RADIUS = 4;

    /** 往外最多掉几档浓度。低浓度印记铺满 9×9 时外圈不至于直接空掉。 */
    private static final int MAX_FADE = 3;

    /** 六个方向。 */
    private static final int[][] DIRS = {
            {0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}
    };

    @Override
    public IMessage onMessage(PacketFlood msg, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().playerEntity;
        if (player == null) {
            return null;
        }
        if (player.getDistanceSq(msg.x + 0.5D, msg.y + 0.5D, msg.z + 0.5D) > HandlerDecor.MAX_DIST_SQ) {
            return null;
        }
        World world = player.worldObj;
        if (!world.blockExists(msg.x, msg.y, msg.z)) {
            return null;
        }
        TileEntity src = world.getTileEntity(msg.x, msg.y, msg.z);
        if (!(src instanceof IDecorHost)) {
            return null;
        }
        IDecorHost host = (IDecorHost) src;
        int data = host.decorData();
        int extra = host.extraData();

        // 低三位用于写回（{@code withWear} 只认 0..7），判断"有没有印记"必须看有效类型 ——
        // 焦痕的有效类型是 8、低三位是 0，拿三位判会把整个页面当成"没刷"。
        int type = DecorExtra.wear(extra);
        int eff = DecorExtra.effTypeOf(extra, host.filmData());
        int base = DecorExtra.wearStrength(extra);
        // 第四组：源格的水膜形态 + 涂鸦的荧光位，铺开一片的时候要一起带过去。
        //
        // 动态位只在"源格真是动态水渍"时置 —— 别的类型身上挂着它没有意义（0.56.0 起
        // 渲染器根本不再读）。荧光位反过来：它只在涂鸦上有意义，但也必须照抄，
        // 否则"从一面荧光涂鸦刷出去一片，只有原来那格亮"—— 和动态水渍当年
        // 踩的是同一个坑。
        // 类型页必须跟着一起铺：漏了它就是"从一片焦痕刷出去，只有源格是焦痕、
        // 周围全变成锈斑"—— 因为写回去的低三位在页 0 里是另一个图案。
        int film = DecorFilm.pageBits(DecorFilm.page(host.filmData()));
        if (DecorFilm.waves(eff, host.filmData())) {
            film |= DecorFilm.DYNAMIC;
        }
        if (DecorFilm.paintGlow(eff, host.filmData())) {
            film |= DecorFilm.GLOW;
        }
        if (eff != DecorExtra.WEAR_NONE && base > 0) {
            if (msg.radius <= 0) {
                spreadStainConnected(world, msg, type, base, film);
            } else {
                spreadStainRadial(world, msg, type, base, film);
            }
        } else {
            spreadDecor(world, msg, data, extra, host.filmData());
        }
        return null;
    }

    // ------------------------------------------------------------ 印记：按半径
    /**
     * 以源格为中心铺一格球，逐环降一档浓度。
     * <p>按环外层循环而不是按坐标顺序：格数上限 {@link #LIMIT} 被撞到时，
     * 先写进去的一定是中心那几环 —— 反过来会出现"外圈脏了、中心没铺到"。
     */
    private static void spreadStainRadial(World world, PacketFlood msg, int type, int base,
                                          int film) {
        int r = Math.min(MAX_RADIUS, msg.radius);
        int r2 = r * r + 1;                     // +1：把轴向的整格也算进来
        int written = 0;
        // 环数一直排到 r：浓度 5 + 半径 4 时正好铺出 5/4/3/2/1 五圈渐变。
        // 强度不够（base - ring < 1）的环在内层被跳过。
        for (int ring = 0; ring <= r + 1 && written < LIMIT; ring++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        int d2 = dx * dx + dy * dy + dz * dz;
                        if (d2 > r2) {
                            continue;
                        }
                        int x = msg.x + dx;
                        int y = msg.y + dy;
                        int z = msg.z + dz;
                        // 抖动后仍属于哪一环，就只在这一轮处理 —— 每格的抖动是确定性的，
                        // 两轮扫到同一格时算出来的 ring 一样，不会漏也不会重。
                        if (ringOf(d2, x, y, z) != ring) {
                            continue;
                        }
                        int s = base - ring;
                        if (s < 1) {
                            continue;
                        }
                        if (!world.blockExists(x, y, z)) {
                            continue;
                        }
                        if (applyStain(world, x, y, z, type, s, film)) {
                            written++;
                        }
                    }
                }
            }
        }
    }

    /** 逐格算"第几环"：真实距离 + 最多 ±0.42 格的抖动，边界就咬成不规则轮廓。 */
    private static int ringOf(int d2, int x, int y, int z) {
        double d = Math.sqrt((double) d2) + 0.85 * (jitter(x, y, z) - 0.5);
        int ring = (int) Math.floor(d);
        return ring < 0 ? 0 : ring;
    }

    /**
     * 确定性哈希 → 0..1。
     * <p>不能用 {@code world.rand}：那会让同一次点击在客户端预测/服务端执行时算出不同形状，
     * 也没法在"按环扫"时把同一格稳定地归到同一环。
     */
    private static float jitter(int x, int y, int z) {
        int h = x * 0x8DA6B343 + y * 0xD8163841 + z * 0xCB1AB31F;
        h ^= h >>> 13;
        h *= 0x5BD1E995;
        h ^= h >>> 15;
        return (h & 0xFFFF) / 65535.0F;
    }

    // ------------------------------------------------------------ 印记：整片
    /** 半径 0：沿连通的同种方块走，按到源格的步数淡下去。 */
    private static void spreadStainConnected(World world, PacketFlood msg, int type, int base,
                                             int film) {
        Block srcBlock = world.getBlock(msg.x, msg.y, msg.z);
        int srcMeta = world.getBlockMetadata(msg.x, msg.y, msg.z);

        ArrayDeque<int[]> queue = new ArrayDeque<int[]>();
        Set<Long> seen = new HashSet<Long>();
        queue.add(new int[]{msg.x, msg.y, msg.z, 0});
        seen.add(key(msg.x, msg.y, msg.z));

        int applied = 0;
        while (!queue.isEmpty() && applied < LIMIT) {
            int[] p = queue.poll();
            int fade = Math.min(MAX_FADE, p[3] >> 1);       // 每两格掉一档
            int s = base - fade;
            if (s >= 1 && applyStain(world, p[0], p[1], p[2], type, s, film)) {
                applied++;
            }
            for (int[] d : DIRS) {
                int nx = p[0] + d[0];
                int ny = p[1] + d[1];
                int nz = p[2] + d[2];
                if (ny < 0 || ny > 255) {
                    continue;
                }
                long k = key(nx, ny, nz);
                if (seen.contains(k)) {
                    continue;
                }
                if (!world.blockExists(nx, ny, nz)) {
                    continue;
                }
                Block b = world.getBlock(nx, ny, nz);
                if (b != srcBlock || world.getBlockMetadata(nx, ny, nz) != srcMeta) {
                    continue;
                }
                if (!(world.getTileEntity(nx, ny, nz) instanceof IDecorHost)) {
                    continue;
                }
                seen.add(k);
                queue.add(new int[]{nx, ny, nz, p[3] + 1});
            }
        }
    }

    /**
     * 只改印记那几位，其余位原样带走。
     * <p>这是"铺印记"和"复制装饰"的分界线：目标格格自己的边框样式、颜色、
     * 照亮、流动态都不能因为旁边落了一摊油就变样。
     */
    private static boolean applyStain(World world, int x, int y, int z, int type, int strength,
                                      int film) {
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IDecorHost)) {
            return false;
        }
        IDecorHost host = (IDecorHost) te;
        int before = host.extraData();
        int after = DecorExtra.withWearStrength(DecorExtra.withWear(before, type), strength);
        if (after == before) {
            return false;                       // 已经是这一档了，别白标一次脏
        }
        // film 必须显式带上：DecorOps.apply 的短重载会把它归零，
        // 那样"往动态水渍上刷一笔"会把那格改成静态的。
        return DecorOps.apply(world, x, y, z, host.decorData(), after, film);
    }

    // ------------------------------------------------------------ 整片复制（老行为）
    /**
     * 沿连通的同种方块复制<b>整份装饰</b>。
     * <p>只沿"同一个 Block 实例 + 同一个 metadata"的邻居走：这样一面墙、
     * 一整排踢脚线、一整个框架阵列各自成片，不会顺着地板一路刷到隔壁房间去。
     */
    private static void spreadDecor(World world, PacketFlood msg, int data, int extra, int film) {
        Block srcBlock = world.getBlock(msg.x, msg.y, msg.z);
        int srcMeta = world.getBlockMetadata(msg.x, msg.y, msg.z);

        // ---- 先收集，后写入 ----
        // 写的时候可能会换方块实例（"照亮"那条路），边遍历边改会让洪泛走偏。
        ArrayDeque<int[]> queue = new ArrayDeque<int[]>();
        Set<Long> seen = new HashSet<Long>();
        queue.add(new int[]{msg.x, msg.y, msg.z});
        seen.add(key(msg.x, msg.y, msg.z));

        int applied = 0;
        while (!queue.isEmpty() && applied < LIMIT) {
            int[] p = queue.poll();
            if (!(p[0] == msg.x && p[1] == msg.y && p[2] == msg.z)) {
                TileEntity te = world.getTileEntity(p[0], p[1], p[2]);
                if (!(te instanceof IDecorHost)) {
                    continue;
                }
                DecorOps.apply(world, p[0], p[1], p[2], data, extra, film);
                applied++;
            }
            for (int[] d : DIRS) {
                int nx = p[0] + d[0];
                int ny = p[1] + d[1];
                int nz = p[2] + d[2];
                if (ny < 0 || ny > 255) {
                    continue;
                }
                long k = key(nx, ny, nz);
                if (seen.contains(k)) {
                    continue;
                }
                if (!world.blockExists(nx, ny, nz)) {
                    continue;
                }
                Block b = world.getBlock(nx, ny, nz);
                if (b != srcBlock || world.getBlockMetadata(nx, ny, nz) != srcMeta) {
                    continue;
                }
                if (!(world.getTileEntity(nx, ny, nz) instanceof IDecorHost)) {
                    continue;
                }
                seen.add(k);
                queue.add(new int[]{nx, ny, nz});
            }
        }
    }

    /**
     * 坐标打包成 key：x/z 各 24 位、y 12 位，共 60 位，塞进 long 不会溢出。
     * 用位打包而不是字符串——洪泛会查几百次 key，拼字符串是这里最贵的一步。
     */
    private static long key(int x, int y, int z) {
        return ((long) x & 0xFFFFFFL)
                | (((long) y & 0xFFFL) << 24)
                | (((long) z & 0xFFFFFFL) << 36);
    }
}
