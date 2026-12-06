package structura.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.block.Block;
import net.minecraft.util.IIcon;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.render.ShapeRenderDispatch;
import gcewing.architecture.client.render.target.IRenderTarget;
import gcewing.architecture.client.texture.ArchitectureTexture;
import gcewing.architecture.client.texture.TextureSprite;
import gcewing.architecture.common.tile.TileShape;
import gcewing.architecture.compat.Trans3;
import structura.ctm.CtmHook;
import structura.ctm.DecorOverlay;

/**
 * 两个改动，都在 {@code renderShapeTE} 里：
 * <ul>
 *   <li>头尾把当前 {@code TileShape} 存进 ThreadLocal —— 下游的模型渲染器只拿得到
 *       {@code Trans3} 和纹理，拿不到方块实体，没法查邻居；</li>
 *   <li>把建纹理的那次调用接管：登记过 CTM 的材质换成"待定变体"，
 *       没登记的<b>原样返回</b>，所以对其它所有方块零影响。</li>
 * </ul>
 */
@Mixin(ShapeRenderDispatch.class)
public abstract class ShapeRenderDispatchMixin {

    @Inject(method = "renderShapeTE", at = @At("HEAD"))
    private void structura$pushCtx(TileShape te, IRenderTarget target, Trans3 t, boolean renderBase,
                                   boolean renderSecondary, CallbackInfo ci) {
        CtmHook.push(te);
        // 每换一个方块实体就把灯条层的"上一面朝向"清掉，否则相邻两格的最后一面
        // 和新一格的第一面朝向相同时，会沿用上一格解析出来的灯条纹理
        DecorOverlay.reset();
    }

    @Inject(method = "renderShapeTE", at = @At("RETURN"))
    private void structura$popCtx(TileShape te, IRenderTarget target, Trans3 t, boolean renderBase,
                                  boolean renderSecondary, CallbackInfo ci) {
        CtmHook.pop();
    }

    @Redirect(method = "renderShapeTE",
            at = @At(value = "INVOKE",
                    target = "Lgcewing/architecture/client/texture/ArchitectureTexture;"
                            + "fromSpriteAndBlockPlusMeta(Lnet/minecraft/util/IIcon;"
                            + "Lnet/minecraft/block/Block;I)Lgcewing/architecture/client/texture/TextureSprite;"))
    private static TextureSprite structura$wrapCtm(IIcon icon, Block block, int meta) {
        TextureSprite sprite = ArchitectureTexture.fromSpriteAndBlockPlusMeta(icon, block, meta);
        ITexture wrapped = CtmHook.wrap(sprite);
        return wrapped instanceof TextureSprite ? (TextureSprite) wrapped : sprite;
    }
}
