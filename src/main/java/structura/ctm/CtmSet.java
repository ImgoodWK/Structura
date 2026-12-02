package structura.ctm;

import net.minecraft.block.Block;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.texture.ITiledTexture;
import gcewing.architecture.client.texture.TextureSprite;

/**
 * "待定变体"的纹理：在 {@code ShapeRenderDispatch} 建纹理那一刻换上。
 * 用哪一个变体要等真正画某一面才知道（取决于那一面的朝向和邻居接续），
 * 所以它先把 16 个变体揣着，{@link CtmHook#face} 到时候再换成具体的 {@link CtmTexture}。
 * <p>
 * 它继承 {@code TextureSprite} 有实际好处：{@code ShapeRenderDispatch} 里那个调用点的
 * 返回类型就是 {@code TextureSprite}，替换时类型对得上，不用去动它的局部变量。
 * <p>
 * 没被换掉之前它<b>完全等价于原纹理</b>（所有取值都转发给 {@code orig}）——
 * 这样遇到我们不认识的渲染器（窗户、栏杆、屋顶配件）时，外观和改动前一致。
 */
public final class CtmSet extends TextureSprite {

    public final IIcon[] variants;
    public final ITexture orig;

    public CtmSet(IIcon[] variants, ITexture orig) {
        this(iconOf(orig), variants, orig);
    }

    private CtmSet(IIcon icon, IIcon[] variants, ITexture orig) {
        super(icon);
        this.variants = variants;
        this.orig = orig;
    }

    private static IIcon iconOf(ITexture tex) {
        return tex instanceof TextureSprite ? ((TextureSprite) tex).icon : null;
    }

    /** mask &lt; 0 表示没算出连通性，保持原样。 */
    public ITexture resolve(int mask) {
        if (mask < 0 || icon == null) {
            return this;
        }
        return new CtmTexture(variants[mask & 15], orig);
    }

    // ---- 全部转发给原纹理，保证"换之前=没换"

    @Override
    public ResourceLocation location() {
        return orig.location();
    }

    @Override
    public int tintIndex() {
        return orig.tintIndex();
    }

    @Override
    public double red() {
        return orig.red();
    }

    @Override
    public double green() {
        return orig.green();
    }

    @Override
    public double blue() {
        return orig.blue();
    }

    @Override
    public double interpolateU(double u) {
        return orig.interpolateU(u);
    }

    @Override
    public double interpolateV(double v) {
        return orig.interpolateV(v);
    }

    @Override
    public boolean isEmissive() {
        return orig.isEmissive();
    }

    @Override
    public boolean isProjected() {
        return orig.isProjected();
    }

    @Override
    public boolean isSolid() {
        return orig.isSolid();
    }

    @Override
    public ITexture tinted(int index) {
        return new CtmSet(icon, variants, orig.tinted(index));
    }

    @Override
    public ITexture colored(double r, double g, double b) {
        return new CtmSet(icon, variants, orig.colored(r, g, b));
    }

    @Override
    public ITexture projected() {
        return new CtmSet(icon, variants, orig.projected());
    }

    @Override
    public ITexture emissive() {
        return new CtmSet(icon, variants, orig.emissive());
    }

    @Override
    public ITiledTexture tiled(int rows, int cols) {
        return orig.tiled(rows, cols);
    }

    @Override
    public Block baseBlock() {
        return orig.baseBlock();
    }

    @Override
    public int baseMeta() {
        return orig.baseMeta();
    }

    @Override
    public String toString() {
        return "CtmSet(" + (baseBlock() == null ? "?" : baseBlock().getUnlocalizedName()) + "/"
                + baseMeta() + ")";
    }
}
