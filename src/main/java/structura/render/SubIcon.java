package structura.render;

import net.minecraft.util.IIcon;

/**
 * 只取一张图标里的某个矩形子区间 —— 过渡带的"切片"。
 *
 * <h3>为什么不用整张图</h3>
 * 把一面墙竖切成 8 条，每条都用完整图标的话，每一条显示的都是"整块材质的缩略图"，
 * 拼起来读作"8 个压缩的材质条"，不像同一块材质。取子区间之后，
 * 条与条之间接得上 —— 整片就是<b>一块完整的材质</b>被切成了刀口。
 *
 * <p>这样交错选 A / B 的切片时，看起来就是"两种石材的纹路在交界处互相咬合"，
 * 而不是"左边贴一张小的、右边贴一张小的"。
 */
public final class SubIcon implements IIcon {

    private final IIcon base;
    private final float su0;
    private final float su1;
    private final float sv0;
    private final float sv1;

    /**
     * @param u0 0..1 区间的起点（沿图标宽度）
     * @param u1 0..1 区间的终点
     */
    public SubIcon(IIcon base, float u0, float u1) {
        this(base, u0, u1, 0.0F, 1.0F);
    }

    public SubIcon(IIcon base, float u0, float u1, float v0, float v1) {
        this.base = base;
        this.su0 = u0;
        this.su1 = u1;
        this.sv0 = v0;
        this.sv1 = v1;
    }

    private float mapU(double p) {
        double t = p * 0.0625D;                      // 0..16 -> 0..1
        t = su0 + t * (su1 - su0);
        return base.getMinU() + (float) t * (base.getMaxU() - base.getMinU());
    }

    private float mapV(double p) {
        double t = p * 0.0625D;
        t = sv0 + t * (sv1 - sv0);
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

    // 边界必须和 getInterpolatedU 自洽（0.50.0 在 QuadrantIcon 上栽过一次：
    // 两套口径不一致时，走 min/max 拼四边形的那条路会取到**整张图**）。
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
