package structura.render;

import net.minecraft.util.IIcon;

/**
 * 0.64.0：把"贴在格子边缘"的线图收进格心，画成一个小框（位置档 = 居中）。
 *
 * <h3>为什么用 IIcon 包装而不是再生成一套贴图</h3>
 * 边框 / 警戒线 / 标线的 16 掩码图一千多张，再为"居中"复制一整套既撑图集又拖生成时间。
 * 线图在 64px 贴图里的位置是固定的（外缘内缩 1px、带宽 6px），而
 * {@code getInterpolatedU/V} 正是"面坐标 → 贴图坐标"的唯一入口。在这里做一次
 * <b>绕格心的仿射缩放</b>，就能把四条边的带子一起收进格心，**零新增贴图**。
 *
 * <h3>映射推导</h3>
 * 面坐标 {@code p ∈ [0,16]}（p=0 是贴图 u=0 那条边）。原图一条边的带子落在
 * {@code p ∈ [INSET, INSET+BAND] ≈ [1,7]}，中心 ≈ 4；对边在 [9,15]，中心 ≈ 12。
 * 绕格心 8 做缩放 {@code p' = 8 + (p-8) * K}：
 * <ul>
 *   <li>K=2 → 带子中心 4→0、12→16，两条边压到格子最外缘（更靠外，反了）；</li>
 *   <li>K=0.5 → 带子中心 4→6、12→10，两条边都收进格心，中间留一条窄缝 —— 正是小框。</li>
 * </ul>
 * 取 {@link #K} = 0.5：[1,7] → [5.5,7.5]、[9,15] → [8.5,10.5]，
 * 四条边各向内收，合成一个边长约 5 个面单位（20 贴图像素）的小框，
 * 线宽也减半到 3 面单位 —— 近看是细线框，远看一格一个小方框。
 *
 * <p>K 越小框越小、线越细；K=0 会退化成一条线。0.5 是"明显是个框"和
 * "不糊成一团"之间的折中，可用 {@code -Dstructura.line.centerScale} 调。
 *
 * <h3>自洽性</h3>
 * {@code getMinU() == getInterpolatedU(0)}、{@code getMaxU() == getInterpolatedU(16)}，
 * 避免走 min/max 拼四边形的路径拿到整张图（印记 0.50 的教训）。
 * 顶点按面边读取，UV 缩放对原版 AO / 亮度无影响。
 *
 * <p><b>0.65.0 已作废，不要再用。</b>上面的推导错在把"面坐标 → 原图坐标"当成了
 * "原图坐标 → 面坐标"：实际采样的是原图 [4,12]，而线图中心 32×32 的 alpha
 * 全为 0，实机"中"档什么都不显示。现役实现见 {@link CenterIcons}。
 */
@Deprecated
public final class LinePosIcon implements IIcon {

    /** 绕格心的缩放系数。0.5 = 边缘带子收到格心附近。 */
    public static final double K = parseK();

    private static double parseK() {
        try {
            double v = Double.parseDouble(System.getProperty("structura.line.centerScale", "0.5"));
            return v > 0.05D && v < 1.0D ? v : 0.5D;
        } catch (Exception e) {
            return 0.5D;
        }
    }

    private final IIcon base;
    private final float minU;
    private final float maxU;
    private final float minV;
    private final float maxV;

    public LinePosIcon(IIcon base) {
        this.base = base;
        // p' = 8 + (p-8)*K；p=0 → 8-8K，p=16 → 8+8K
        this.minU = base.getInterpolatedU(8.0D - 8.0D * K);
        this.maxU = base.getInterpolatedU(8.0D + 8.0D * K);
        this.minV = base.getInterpolatedV(8.0D - 8.0D * K);
        this.maxV = base.getInterpolatedV(8.0D + 8.0D * K);
    }

    private float mapU(double p) {
        return base.getInterpolatedU(8.0D + (p - 8.0D) * K);
    }

    private float mapV(double p) {
        return base.getInterpolatedV(8.0D + (p - 8.0D) * K);
    }

    @Override
    public float getInterpolatedU(double p) {
        return mapU(p);
    }

    @Override
    public float getInterpolatedV(double p) {
        return mapV(p);
    }

    @Override
    public float getMinU() {
        return minU;
    }

    @Override
    public float getMaxU() {
        return maxU;
    }

    @Override
    public float getMinV() {
        return minV;
    }

    @Override
    public float getMaxV() {
        return maxV;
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
