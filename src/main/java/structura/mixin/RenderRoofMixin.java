package structura.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import net.minecraft.util.EnumFacing;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.render.RenderRoof;
import gcewing.architecture.client.render.target.IRenderTarget;
import structura.ctm.CtmHook;
import structura.ctm.DecorOverlay;

/**
 * 斜坡（{@code SlopeTileA1..C4} 共 18 个）与屋瓦走的是 {@code RenderRoof} 手写的顶点发射，
 * 不经过模型表，所以要单独接。
 * <p>
 * 它自己把面分成两类：{@code beginOuterFaces}（底面/侧面，投影 UV）和
 * {@code beginInnerFaces}（朝上的斜面主面，UV 是手写的 {@code u=1-x, v=1-z}）。
 * 两类各接管一次 {@code setTexture}，顺便告诉 {@link CtmHook} 用的是哪套 UV 约定——
 * 用错一套，边框就会画到另外两条边上。
 * <p>
 * {@code face} 字段在 {@code normal(n)} 里已经算好了，而 {@code normal} 总是在
 * {@code setTexture} 之前调用，所以这里读到的朝向是对的。
 */
@Mixin(RenderRoof.class)
public abstract class RenderRoofMixin {

    @Shadow
    protected EnumFacing face;

    @Redirect(method = "beginOuterFaces",
            at = @At(value = "INVOKE",
                    target = "Lgcewing/architecture/client/render/target/IRenderTarget;"
                            + "setTexture(Lgcewing/architecture/client/render/ITexture;)V"))
    private void structura$outerTexture(IRenderTarget target, ITexture tex) {
        ITexture resolved = CtmHook.face(tex, face, false);
        DecorOverlay.begin(face, false, resolved);
        target.setTexture(resolved);
    }

    @Redirect(method = "beginInnerFaces",
            at = @At(value = "INVOKE",
                    target = "Lgcewing/architecture/client/render/target/IRenderTarget;"
                            + "setTexture(Lgcewing/architecture/client/render/ITexture;)V"))
    private void structura$innerTexture(IRenderTarget target, ITexture tex) {
        ITexture resolved = CtmHook.face(tex, face, true);
        // 斜面主面的 UV 是 RenderRoof 手写的 u=1-x / v=1-z，灯条得用同一张表
        DecorOverlay.begin(face, true, resolved);
        target.setTexture(resolved);
    }
}
