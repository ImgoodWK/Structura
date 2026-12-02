package structura.ctm;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.texture.ITiledTexture;
import gcewing.architecture.client.texture.TextureSprite;

/**
 * 选中变体之后的纹理视图：和 {@code TextureSprite} 一样把块面内 0..1 的坐标映射进
 * 某个图标（{@code icon.getInterpolatedU(u * 16)}），只是这个图标是<b>变体</b>而不是原图。
 * <p>
 * 元数据一律从原纹理抄过来：{@code baseBlock / baseMeta} 是光影下 Angelica 做 PBR
 * 材质覆盖的键（{@code setShaderMaterialOverride}），断掉会变色；{@code isProjected}
 * 决定渲染器要不要按世界坐标现算 UV，丢掉就等于把投影塌成模型 UV。
 */
public final class CtmTexture extends TextureSprite {

    private final ITexture orig;
    private final boolean solid;

    public CtmTexture(IIcon variant, ITexture orig) {
        super(variant);
        this.orig = orig;
        this.solid = orig.isSolid();
        this.tintIndex = orig.tintIndex();
        this.red = orig.red();
        this.green = orig.green();
        this.blue = orig.blue();
        this.isEmissive = orig.isEmissive();
        this.isProjected = orig.isProjected();
        this.baseBlock = orig.baseBlock();
        this.baseMeta = orig.baseMeta();
        this.location = orig.location() != null ? orig.location() : TextureMap.locationBlocksTexture;
    }

    public ITexture original() {
        return orig;
    }

    @Override
    public boolean isSolid() {
        return solid;
    }

    @Override
    public ResourceLocation location() {
        return location;
    }

    @Override
    public ITexture projected() {
        return new CtmTexture(icon, orig.projected());
    }

    @Override
    public ITexture emissive() {
        return new CtmTexture(icon, orig.emissive());
    }

    @Override
    public ITexture colored(double r, double g, double b) {
        return new CtmTexture(icon, orig.colored(r, g, b));
    }

    @Override
    public ITiledTexture tiled(int rows, int cols) {
        return orig.tiled(rows, cols);
    }

    @Override
    public String toString() {
        return "CtmTexture(" + icon.getIconName() + ")";
    }
}
