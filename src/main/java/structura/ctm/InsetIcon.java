package structura.ctm;

import net.minecraft.util.IIcon;

/**
 * 把一张瓦片的 UV 往里缩<b>半个像素</b>再交给渲染器的包装（0.45.0）。
 *
 * <h3>为什么必须缩</h3>
 * 方块图集是紧凑排布的：每张瓦片的 UV 范围就是它在图集里那块矩形，边界值
 * （{@code getInterpolatedU(0)} 和 {@code getInterpolatedU(16)}）正好落在两块瓦片
 * <b>共用的那条像素缝上</b>。渲染时：
 * <ul>
 *   <li>{@code GL_NEAREST} 取 {@code floor(u*宽)}，落在自家第一列 —— 侥幸没事；</li>
 *   <li>{@code GL_LINEAR} 会同时取到<b>隔壁那块瓦片</b>的边缘像素，各占一半权重。</li>
 * </ul>
 * 印记瓦片的边缘本来是<b>半透明甚至全透明</b>的（水渍就是"中间一摊、边上淡出"），
 * 于是这一条缝上出现的是<b>隔壁贴图的颜色</b> —— 表现就是每格方块四边各一道亮边。
 * 一格四道边，整片铺开就是一张网格；某几行恰好看得清，就是用户画出来的那几条长线。
 *
 * <h3>为什么是半个像素</h3>
 * 取半个像素正好落在自家第一/最后一列像素的<b>中心</b>，双线性插值权重 100% 归自己；
 * 再往里就明显偏图了（一格 64px 缩半个像素 = 0.8%，肉眼看不出来）。
 *
 * <h3>为什么包装而不是改数值</h3>
 * UV 是渲染器（{@code RenderBlocks}、本项目几个自己发顶点的渲染器）在绘制时
 * 逐顶点问图标要的，改不到它们的公式；换一个 {@code IIcon} 回去，它们照样走
 * {@code getInterpolatedU} / {@code getMinU ... getMaxV}，自动就是缩过的。
 * 每条属性都原样转发，所以动画帧、尺寸、名字、图集跨度全都不受影响。
 */
public final class InsetIcon implements IIcon {

    /** 半像素（以 0..16 的瓦片坐标为标尺）。 */
    private static final double HALF = 0.5D;

    private final IIcon base;
    /** 两个方向各自的缩进量（0..16 标尺）—— 非正方形瓦片要分开算。 */
    private final double insetU;
    private final double insetV;

    private InsetIcon(IIcon base) {
        this.base = base;
        // 图集里瓦片的实际像素尺寸：64px 的图缩 0.125（= 16/64*0.5），32px 的缩 0.25。
        double w = Math.max(1, base.getIconWidth());
        double h = Math.max(1, base.getIconHeight());
        this.insetU = HALF * 16.0D / w;
        this.insetV = HALF * 16.0D / h;
    }

    public static IIcon wrap(IIcon icon) {
        return icon == null || icon instanceof InsetIcon ? icon : new InsetIcon(icon);
    }

    /** 被包住的原图标 —— 需要拿它去比对/做别的用途时用。 */
    public IIcon unwrap() {
        return base;
    }

    @Override
    public int getIconWidth() {
        return base.getIconWidth();
    }

    @Override
    public int getIconHeight() {
        return base.getIconHeight();
    }

    /** 0..16 的入参，缩到 [inset, 16-inset] 再问原图标。 */
    @Override
    public float getInterpolatedU(double d) {
        return base.getInterpolatedU(insetU + d * (16.0D - 2.0D * insetU) / 16.0D);
    }

    @Override
    public float getInterpolatedV(double d) {
        return base.getInterpolatedV(insetV + d * (16.0D - 2.0D * insetV) / 16.0D);
    }

    @Override
    public float getMinU() {
        return base.getInterpolatedU(insetU);
    }

    @Override
    public float getMaxU() {
        return base.getInterpolatedU(16.0D - insetU);
    }

    @Override
    public float getMinV() {
        return base.getInterpolatedV(insetV);
    }

    @Override
    public float getMaxV() {
        return base.getInterpolatedV(16.0D - insetV);
    }

    @Override
    public String getIconName() {
        return base.getIconName();
    }
}
