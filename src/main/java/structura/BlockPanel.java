package structura;

import net.minecraft.block.material.Material;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import structura.ctm.BorderIcons;
import structura.ctm.MarkIcons;
import structura.ctm.WearIcons;
import structura.render.QuadrantIcon;

/**
 * 无缝大板 —— 一张整图铺在 {@code gx×gz} 格的区域上，整片只有一个图案。
 *
 * <h3>它解决的是什么</h3>
 * 普通建材方块每格都是一块独立的 64× 贴图，铺满一面墙时图案在接缝处硬切，
 * 远看就是"一格一格的砖"。真正的石材墙面需要<b>跨格</b>的大块纹理：
 * 一整块大理石的纹路要连续穿过四格，不是四块一样的大理石拼起来。
 *
 * <h3>怎么做到"按坐标取象限"—— 不需要自定义渲染器</h3>
 * 1.7.10 的 {@link net.minecraft.block.Block} <b>本来就有</b>带坐标的重载：
 * {@link #getIcon(IBlockAccess, int, int, int, int)}。原版 {@code RenderBlocks}
 * 取图标时走的正是它（{@code getBlockIcon(block, access, x, y, z, side)} →
 * {@code block.getIcon(access, x, y, z, side)}），所以只要在这里按 {@code x/y/z}
 * 返回一个 {@link QuadrantIcon}，原版的 {@code renderStandardBlock}（含平滑光照 AO、
 * 逐面亮度、方向明暗）会原样用上，一个字节都不用重写。
 *
 * <p><b>这里踩过一个很大的坑</b>：曾经为它单独写渲染器，在 {@code renderWorldBlock}
 * 里直接调 {@code RenderBlocks.renderFaceXxx}，实机整块<b>纯黑</b>（面内 RGB 1–4，
 * 周边地面 14–26）。原因是 {@code renderFaceXxx} 在 {@code RenderBlocks.enableAO}
 * 为真时会用自己那 12 个 private 的 {@code colorXxxYyy / brightnessXxx} 字段着色，
 * 而那些字段只有 {@code renderStandardBlockWithAmbientOcclusion} 才会填，默认全 0；
 * {@code RenderBlocks} 又是全局单例，{@code enableAO} 会从上个方块继承下来。
 * 后来又改成完全手写 {@code addVertexWithUV}，离线逐字节验证顶点数据全对
 * （颜色 0xFFFFFFFF、亮度 0xF0、UV 跨度 256/8192），实机仍然黑 —— 才回头发现
 * 走 {@code getIcon} 这条路根本不用碰那些状态。绕开原版比用原版贵得多。
 *
 * <h3>为什么没有"归组"，也没有 metadata（0.18.1）</h3>
 * 0.17.0 / 0.18.0 试过用 metadata 记录"本格在一组里的哪一格"、放置时按邻居接组，
 * 好处是能在一张图之外再换图（多一点变化）。这条路被一条简单的事实否掉了：
 *
 * <pre>
 *   相邻两格必须用同一张图（否则图案在格边硬断）
 *   + 墙面是连通的
 *   = 同一张图会沿任意路径传遍整个连通面
 *   = 只要存在第二种变体，就一定有某处接缝是两张图拼的
 * </pre>
 *
 * 所以"变体"和"随便怎么摆都连续"是互斥的。0.17.0 按世界坐标 /2 归组，骑在组界上的
 * 2×2 会裂成两张图（玩家原话："有些地方我放 4 块就不连续了"）；0.18.0 改成按放置顺序
 * 归组 + 26 邻居 + 撞位判满，单独摆的 2×2 能全连续，但离线模拟显示 6×6 的墙仍会分出
 * 5 组、相邻处 7 个象限重复。
 *
 * <p>于是回到最朴素的一条：<b>一张图 + 坐标取象限</b>。任意位置、任意顺序、任意形状
 * （2×2、L 形、10×6 的墙）都连续。代价是固定 {@code gx} 格周期 —— 金箔把图开到
 * 8×8 格（512×512），把周期拉到 8 格，重复才不至于一眼看出。
 *
 * <h3>装饰</h3>
 * 继承 {@link BlockB}，所以染色、边框、流动、印记、红石联动全部自动生效
 * （由 {@code BlockBRenderer} 统一处理）。唯一不同的是边框：面板不用材质自带的
 * 边框层（那需要为每张大图再出 16 张），直接用全局灯条图 ——
 * 白灯条配大板，本来就是"幕墙 + 灯带"的做法。
 */
public class BlockPanel extends BlockB {

    /**
     * 象限的图标缓存。
     * <p>每次 {@code getIcon} 都 new 一个 {@code QuadrantIcon} 会让 AO 版每次取图标
     * （每个面最多两次）都产生垃圾，一个 chunk 上千次调用，必须缓存。
     * {@code base} 换人（含资源重载）就整表重建 —— 重载后同一个 sprite 实例的 UV 是
     * 就地刷新的，所以缓存里的包装对象依然有效。
     */
    private IIcon[][] cells;
    private IIcon cacheProbe;

    /** 整图跨几格（横向）。大板 4、金箔 8。 */
    private final int gx;
    /** 整图跨几格（纵向）。与 {@link #gx} 分开存：2×1 的组会被一个 n 错算成 2×2。 */
    private final int gz;

    public BlockPanel(String unlocalizedName, String[] texs, Material material,
                      float hardness, float resistance, boolean metalSound) {
        this(unlocalizedName, texs, material, hardness, resistance, metalSound,
             QuadrantIcon.N, QuadrantIcon.N);
    }

    public BlockPanel(String unlocalizedName, String[] texs, Material material,
                      float hardness, float resistance, boolean metalSound,
                      int groupX, int groupZ) {
        super(unlocalizedName, texs, material, hardness, resistance, metalSound, false);
        this.gx = groupX <= 0 ? QuadrantIcon.N : groupX;
        this.gz = groupZ <= 0 ? QuadrantIcon.N : groupZ;
    }

    /** 不使用材质自带的边框层（这里不画那种边框），省掉一批不存在的图。 */
    @Override
    protected boolean hasEdgeLayers() {
        return false;
    }

    /**
     * 带坐标的图标 —— 大板的全部秘密就在这一处。
     *
     * <p>象限必须按该面的<b>两个切向轴</b>取，不能一律用 {@code (x, z)}：
     * <ul>
     *   <li>顶 / 底：u = x、v = z</li>
     *   <li>南 / 北：u = x、v = y</li>
     *   <li>东 / 西：u = z、v = y</li>
     * </ul>
     * 用错轴的话，竖直墙面上的纹理会沿高度方向重复，一眼就看出是拼的。
     */
    @Override
    public IIcon getIcon(IBlockAccess world, int x, int y, int z, int side) {
        if (world == null) {
            // 某些预览/物品栏路径会传 null（BlockRenderer6343 一类），退回无坐标版
            return getIcon(side, 0);
        }
        // ---- 三个"逐面"叠层：标线 / 边框 / 印记 ----
        //
        // 0.25.0 修的 bug：这里原先直接往下走"取象限"，把叠层那一遍也当成了主体。
        // 后果是给大板/金箔设边框样式或画标线时，画出来的是一块<b>被染色的大板纹理</b>
        // （象限图铺满六面，看不出任何线），而玩家只会觉得"点了没反应"。
        //
        // 0.46.1 补上<b>印记</b>那一路 —— 同一个坑，第二次踩：
        // 0.25.0 只补了标线和边框，印记那一遍仍然落到下面"取象限"，
        // 于是大板上的水渍/锈迹画出来是<b>整面的大板纹理</b>：
        // 每一格都被一块满格的图盖住（用户原话"印记变成全部覆盖"），
        // 而 16 掩码的拼接轮廓<b>一个都没用上</b>（"边缘那种拼接随机没了"）。
        // 判据只有一份：{@code WearIcons.active()} 与 {@code BlockB} 里完全一致。
        //
        // 顺序与 BlockB 一致：标线优先（三者不会同时打开，渲染器是分遍画的）。
        if (MarkIcons.active) {
            return MarkIcons.iconFor(world, x, y, z, side);
        }
        if (BorderIcons.active) {
            return BorderIcons.iconFor(world, x, y, z, side);
        }
        if (WearIcons.active()) {
            IIcon w = WearIcons.activeIcon(world, x, y, z, side);
            if (w != null) {
                return w;
            }
        }
        int meta;
        try {
            meta = world.getBlockMetadata(x, y, z);
        } catch (Throwable ignored) {
            return getIcon(side, 0);
        }
        int tu;
        int tv;
        switch (side) {
            case 0:
            case 1:
                tu = x;
                tv = z;
                break;
            case 2:
            case 3:
                tu = x;
                tv = y;
                break;
            default:
                tu = z;
                tv = y;
                break;
        }
        int v = variantOf(meta);
        IIcon base = getIcon(side, v);
        if (base == null) {
            return null;
        }
        return cell(base, v, mod(tu, gx), mod(tv, gz));
    }

    private static int mod(int a, int b) {
        int m = a % b;
        return m < 0 ? m + b : m;
    }

    /**
     * 象限图标缓存。资源重载换了 sprite 实例时整表重建。
     * <p><b>探针必须是固定的那一张</b>（变体 0 的基准图），不能拿"当前这张"：
     * 变体逐组变化时，用当前 base 当探针会导致每次取图标都判定"变了"、
     * 重建整张表 —— 一个 chunk 上千次调用，全是垃圾。
     */
    private IIcon cell(IIcon base, int v, int cx, int cz) {
        IIcon probe = getIcon(0, 0);
        if (cells == null || cacheProbe != probe) {
            cacheProbe = probe;
            cells = new IIcon[Math.max(1, variantCount())][];
        }
        IIcon[] row = cells[v];
        if (row == null) {
            row = new IIcon[gx * gz];
            cells[v] = row;
        }
        int k = cx + cz * gx;
        IIcon icon = row[k];
        if (icon == null) {
            icon = new QuadrantIcon(base, gx, gz, cx, cz);
            row[k] = icon;
        }
        return icon;
    }
}
