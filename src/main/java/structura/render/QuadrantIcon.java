package structura.render;

import net.minecraft.util.IIcon;

/**
 * 把一张大图切成 4×4 的象限，按世界坐标取其中一格 —— 无缝大板的实现。
 *
 * <h3>要解决的是什么</h3>
 * 一张 64× 材质铺满一面墙，每一格都是同一块图案，接缝处图案会硬切，
 * 远看就是"一格一格的砖"。真正的大面积墙面需要<b>跨格图案</b>：
 * 一张 256×256 的图按 4×4 铺在 4×4 格的区域上，整片只有一个图案。
 *
 * <h3>怎么拿到坐标 —— 用 getIcon 的带坐标重载，不要写渲染器</h3>
 * {@code Block.getIcon(side, meta)} 确实不带坐标，但 1.7.10 还有
 * {@code Block.getIcon(IBlockAccess world, int x, int y, int z, int side)}
 * （srg {@code func_149673_e}），原版 {@code RenderBlocks.getBlockIcon(block, access, x, y, z, side)}
 * 走的正是它。所以只要方块覆写这个重载、按 {@code x/y/z} 返回对应的
 * {@link QuadrantIcon}，原版 {@code renderStandardBlock}（含 AO、逐面亮度、方向明暗）
 * 就会原样用上 —— <b>不需要任何自定义渲染器</b>。
 *
 * <p><b>这一段以前写的是"只能自定义渲染器"，那是错的，代价是四级版本。</b>
 * 0.14.0～0.14.4 自建 {@code ISimpleBlockRenderingHandler} 直接调
 * {@code RenderBlocks.renderFaceXxx}，实机整块纯黑：{@code renderFaceXxx} 在
 * {@code RenderBlocks.enableAO} 为真时会用自己那 12 个 private 的
 * {@code colorXxxYyy/brightnessXxx} 着色，而它们只有
 * {@code renderStandardBlockWithAmbientOcclusion} 才填。改成完全手写
 * {@code addVertexWithUV} 仍然黑。正解是"根本别绕开原版"。
 *
 * <h3>缓存</h3>
 * 调方每次 {@code getIcon} 都 new 一个本类会让 AO 版（每面最多取两次图标）产生大量垃圾，
 * 调用方必须按 {@code (base, qx, qz)} 缓存实例。
 *
 * <h3>镜像而不是循环</h3>
 * {@code (x & 3, z & 3)} 直接取象限，相邻的 4×4 区块各自完整重复一次。
 * 试过"每格随机取象限"想让重复感更弱，结果是图案在接缝处乱掉 ——
 * 大板的价值恰恰在于"一块完整的大理石"，不是拼花。
 */
public final class QuadrantIcon implements IIcon {

    /** 一张图切成几格。4 = 256×256 的图铺 4×4 格（大板）。 */
    public static final int N = 4;

    private final IIcon base;
    private final int qx;
    private final int qz;
    /**
     * 这张图横/纵向各切几格。
     * <p>大板是 4×4、印记是 5×5（正方形）、金箔是 8×8；但横向和纵向格数<b>可以不同</b>
     * （早先的 2×1 组就用上了），所以必须分开存 —— 一个 n 只能表达正方形，
     * 2×1 的组会被错算成 2×2，箔的褶皱在 y 方向被压扁一半。
     */
    private final int nx;
    private final int nz;

    public QuadrantIcon(IIcon base, int qx, int qz) {
        this(base, N, N, qx, qz);
    }

    public QuadrantIcon(IIcon base, int n, int qx, int qz) {
        this(base, n, n, qx, qz);
    }

    public QuadrantIcon(IIcon base, int nx, int nz, int qx, int qz) {
        this.base = base;
        this.nx = nx <= 0 ? N : nx;
        this.nz = nz <= 0 ? N : nz;
        this.qx = ((qx % this.nx) + this.nx) % this.nx;
        this.qz = ((qz % this.nz) + this.nz) % this.nz;
    }

    /** 横向几格 —— 调用方按它取模，别写死 4。 */
    public int grid() {
        return nx;
    }

    /** 纵向几格。正方形切割时与 {@link #grid()} 相同。 */
    public int gridZ() {
        return nz;
    }

    private float mapU(double p) {
        double t = p * 0.0625D;                         // 0..16 -> 0..1
        t = (t + qx) / nx;                              // 落到这一象限
        return base.getMinU() + (float) t * (base.getMaxU() - base.getMinU());
    }

    private float mapV(double p) {
        double t = p * 0.0625D;
        t = (t + qz) / nz;
        return base.getMinV() + (float) t * (base.getMaxV() - base.getMinV());
    }

    @Override
    public float getInterpolatedU(double p) {
        return mapU(p);
    }

    @Override
    public float getInterpolatedV(double p) {
        return mapV(p);
    }

    /**
     * 边界必须和 {@link #getInterpolatedU} 自洽 —— {@code getMinU() == getInterpolatedU(0)}、
     * {@code getMaxU() == getInterpolatedU(16)}。
     *
     * <p><b>0.50.0 修的就是这里。</b>原来这四个方法直接返回 {@code base} 的边界，
     * 于是同一个图标有两套 UV 说法：走 {@code getInterpolatedU} 的路径（原版
     * {@code renderFaceXxx}）正确显示子块，而任何直接用 {@code getMinU/getMaxU}
     * 拼四边形的路径（TESR 的水膜、{@code PanelRenderer}、{@code InsetIcon} 的换算）
     * 拿到的是<b>整张大图</b> —— 320² 缩到一格，每个方块长得一模一样，
     * 实机表现就是"水渍完全不随机、每格固定、没有一片水面的感觉"。
     *
     * <p>大板 / 金箔也走这个类，它们一直正常是因为只走原版面渲染；改成自洽后
     * 那两条路径的取值不变（本来就没用到 min/max），不会掉东西。
     */
    @Override
    public float getMinU() {
        return mapU(0.0D);
    }

    @Override
    public float getMaxU() {
        return mapU(16.0D);
    }

    @Override
    public float getMinV() {
        return mapV(0.0D);
    }

    @Override
    public float getMaxV() {
        return mapV(16.0D);
    }

    @Override
    public int getIconWidth() {
        return base.getIconWidth();
    }

    @Override
    public int getIconHeight() {
        return base.getIconHeight();
    }

    @Override
    public String getIconName() {
        return base.getIconName();
    }
}
