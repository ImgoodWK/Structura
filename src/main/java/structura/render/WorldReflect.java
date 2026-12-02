package structura.render;

import net.minecraft.block.Block;
import net.minecraft.world.EnumSkyBlock;
import net.minecraft.world.World;

import structura.BlockB;

/**
 * 水面反射的<b>内容采样</b> —— 沿反射向量在体素世界里走一条射线，把"撞到的东西"当颜色取回来。
 *
 * <h3>为什么要走这条路（0.53.0）</h3>
 * 0.52.x 的反射是 {@link SkyReflect#env} 一条<b>竖直渐变</b>：天顶冷、地平线亮、叠点噪声。
 * 数学上没错，实机上没用 —— 玩家原话"反光效果还是太差了"。原因很清楚：
 * <b>渐变里没有"东西"</b>。一面镜子的说服力全在"映出了什么"：
 * 远处平台的暗边、柱子的一道白、天上一块云、太阳那一点刺眼——
 * 这些内容的<b>明暗差</b>才是"镜面"，一条亮带永远只是一条亮带。
 *
 * <h3>和油渍的差别（这是这一版真正的出发点）</h3>
 * 油渍是不透明层，走 {@code ISBRH → 区块网格 → 地形 gbuffer}，
 * 光影会拿它的贴图/法线/平滑度去算真实的直射光、天光、雾和色调映射 ——
 * 它的"湿"是<b>光影算出来的</b>。
 * 水渍为了逐像素半透明必须走 TESR（见 {@code TileDecorRenderer} 的类注释），
 * 那条路光影只当"一张带光照的贴图"，没有材质通道，给不了任何反射。
 * 所以水面的反射<b>只能我们自己画</b>；既然要自己画，就得自己把"映着什么"也算出来 ——
 * 这就是这个类存在的全部理由。
 *
 * <h3>为什么射线只要 11 格</h3>
 * 反射的可信度由<b>命中率</b>决定：超过十来格还没撞到东西，基本就是天空了，
 * 再走下去只是白花 CPU。而且每格每帧有 36 个顶点要采（6×6），
 * 步长 0.45 × 25 步是"看得出轮廓、又不至于把渲染线程拖住"的折中。
 * 近处的格子才走这条射线（见调用点 {@code PROBE_RANGE}），远处仍然只取天空。
 *
 * <p>命中颜色用 {@code getMapColor} / {@code BlockB.colorMultiplier}：
 * 拿不到逐像素贴图，但"这面墙是灰的、这块木头是棕的"已经完全够糊出一层倒影了。
 * 亮度用该点的天光/块光查表 —— 于是暗处的倒影真的是暗的，
 * 这一点是 0.52 那条常量亮带<b>永远做不到</b>的。
 */
public final class WorldReflect {

    /** 起点离水面多远 —— 太近会打到水渍自己那一格，太远会在水膜和方块之间漏掉东西。 */
    private static final double START = 0.10D;

    /** 步长。<b>必须小于 1</b>：超过一格就会整格整格地穿过去，柱子会时有时无。 */
    private static final double STEP = 0.45D;

    /** 最远打多少格（调用方也能用它当"走不走射线"的判据）。 */
    public static final double LEN = 11.0D;

    /** 步数上限（{@code LEN / STEP} 取整再加一点余量），防止参数改动后死循环。 */
    private static final int MAX_STEPS = 26;

    /** 命中色整体压暗一点 —— 水会吸收一部分，倒影本来就不该和原物一样亮。 */
    private static final float HIT_GAIN = 0.92F;

    /** 天空那一路在暗处的下限（室内/夜里反射不该是"发光的天空"）。 */
    private static final float SKY_FLOOR = 0.42F;

    private WorldReflect() {
    }

    /**
     * 采一条反射射线。
     *
     * @param world      世界
     * @param ox oy oz   水面上的起点（世界坐标，已经含高度场位移）
     * @param rx ry rz    反射方向（单位向量）
     * @param len        最多走多远；传 0 就是"只取天空"（远处格子的省 CPU 路径）
     * @param localLight 这一格自身的亮度（0..1），天空那一路用它压暗
     * @param day        世界亮度（1 正午 / 0 深夜），交给 {@link SkyReflect}
     * @param sec        世界时间，云要按它漂
     * @param out        输出 RGB，0..1
     */
    public static void sample(World world, double ox, double oy, double oz,
                              double rx, double ry, double rz, double len,
                              float localLight, float day, double sec, float[] out) {
        try {
            if (ray(world, ox, oy, oz, rx, ry, rz, len, day, sec, out)) {
                return;
            }
        } catch (Throwable t) {
            // 渲染线程上抛什么都可能带走整帧；而且 World.getBlock 在区块没加载时
            // 会走"崩溃报告"那条路 —— 反射是装饰，不值得拿客户端换。
            if (!saidBoom) {
                saidBoom = true;
                cpw.mods.fml.common.FMLLog.info("[Structura] 反射射线异常，本帧退回纯天空：" + t);
            }
        }
        // 一路没撞到（或出了异常）：这条射线看到的是天。夜里/室内按本格亮度压一压，
        // 免得黑屋子里地上一滩"发光的天空"。
        SkyReflect.env(rx, ry, rz, day, sec, out);
        float f = SKY_FLOOR + (1.0F - SKY_FLOOR) * localLight;
        out[0] *= f;
        out[1] *= f;
        out[2] *= f;
    }

    /** 异常只报一次。 */
    private static boolean saidBoom;

    /**
     * 真正走射线的那一段 —— {@code true} 表示撞到了东西并把颜色写进了 {@code out}。
     */
    private static boolean ray(World world, double ox, double oy, double oz,
                               double rx, double ry, double rz, double len,
                               float day, double sec, float[] out) {
        double dist = START;
        for (int i = 0; i < MAX_STEPS && dist < len; i++, dist += STEP) {
            int bx = (int) Math.floor(ox + rx * dist);
            int by = (int) Math.floor(oy + ry * dist);
            int bz = (int) Math.floor(oz + rz * dist);
            // **必须先问区块在不在**：World.getBlock 在区块未加载时会拿 null 去解引用，
            // 那条路最后生成的是崩溃报告 —— 一次"看远一点"就能让客户端直接消失。
            if (!world.blockExists(bx, by, bz)) {
                continue;
            }
            Block b = world.getBlock(bx, by, bz);
            if (b == null || !b.getMaterial().isOpaque()) {
                // 空气 / 水 / 玻璃 / 树叶：继续走。玻璃算"没撞到"是对的 ——
                // 倒影穿过玻璃看到的是后面的东西，这在 11 格里自然就发生了。
                continue;
            }
            int rgb = colorOf(world, b, bx, by, bz);
            float lum = light(world, bx, by, bz);
            // 越远越化进天空色：既是雾，也是"模糊的反射"本身。
            // 用平方让近处的轮廓保持清楚，远处才糊开。
            double span = len > 1.0D ? len : LEN;
            double k = dist / span;
            float mix = (float) (k * k * 0.85D);
            SkyReflect.env(rx, ry, rz, day, sec, out);
            float r = ((rgb >> 16) & 0xFF) / 255.0F * lum * HIT_GAIN;
            float g = ((rgb >> 8) & 0xFF) / 255.0F * lum * HIT_GAIN;
            float bl = (rgb & 0xFF) / 255.0F * lum * HIT_GAIN;
            out[0] = r + (out[0] - r) * mix;
            out[1] = g + (out[1] - g) * mix;
            out[2] = bl + (out[2] - bl) * mix;
            return true;
        }
        return false;
    }

    /**
     * 被撞到的那一格该是什么颜色。
     *
     * <p>自己这一批建材方块必须走 {@code colorMultiplier}：它们的"颜色"是装饰数据里
     * 的染色，{@code getMapColor} 对所有建材都返回同一个石灰灰 —— 一面白墙和一面
     * 深蓝墙映出来会一模一样，那比不反射还假。
     */
    private static int colorOf(World world, Block b, int x, int y, int z) {
        try {
            if (b instanceof BlockB) {
                int tint = ((BlockB) b).colorMultiplier(world, x, y, z);
                // 0xFFFFFF 有两种含义：真的白，或者"这一格没染色"（建材的默认值）。
                // 后者按白色去反射会把一整面黑砖墙映成白的 —— 比不反射更离谱，
                // 所以这种情况退回 getMapColor 的石灰灰。
                if ((tint & 0xFFFFFF) == 0xFFFFFF) {
                    return b.getMapColor(world.getBlockMetadata(x, y, z)).colorValue;
                }
                return tint;
            }
            return b.getMapColor(world.getBlockMetadata(x, y, z)).colorValue;
        } catch (Throwable t) {
            // 有的 mod 方块在没世界数据时会在 getMapColor 里抛 —— 反射不值得崩游戏
            return 0x808080;
        }
    }

    /**
     * 该点的亮度（0.05..1.0）。
     *
     * <p>直接用原版那张光照曲线：{@code b = (1-f)/(f*3+1) * 0.95 + 0.05}，{@code f = 1 - l/15}。
     * 不调 {@code getLightBrightnessTable()} —— 那条要经过 {@code WorldProvider}，
     * 在渲染线程上多一次虚调用不值得，公式本身是公开且稳定的。
     */
    public static float light(World world, int x, int y, int z) {
        int sky = world.getSavedLightValue(EnumSkyBlock.Sky, x, y, z)
                - world.calculateSkylightSubtracted(1.0F);
        int block = world.getBlockLightValue(x, y, z);
        int l = Math.max(sky, block);
        if (l < 0) {
            l = 0;
        } else if (l > 15) {
            l = 15;
        }
        float f = 1.0F - l / 15.0F;
        return (1.0F - f) / (f * 3.0F + 1.0F) * 0.95F + 0.05F;
    }
}
