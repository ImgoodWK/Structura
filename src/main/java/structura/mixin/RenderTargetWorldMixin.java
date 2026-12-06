package structura.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import gcewing.architecture.client.render.target.RenderTargetWorld;
import gcewing.architecture.compat.Vector3;
import structura.ctm.DecorOverlay;

/**
 * 让灯条那一遍满亮。
 * <p>
 * AC 的 {@code brLightVertex} 本来就有一条"发光材质"的快捷分支：
 * {@code if (emissive) { setLight(1.0F, 240); return; }}。问题在于我们重放时
 * 是<b>直接改 {@code texture} 字段</b>（绕开 {@code setTexture} 是为了避免每面两次
 * 光影材质覆盖），所以 {@code emissive} 这个缓存字段不会被更新。
 * <p>
 * 与其去改那个字段（它只在 {@code setTexture} 里维护，两处写容易不同步），
 * 不如在 {@code lightVertex} 头按重放标志直接走同一条快捷路径 ——
 * 用的还是 AC 自己的 {@code setLight}，亮度值和它认的发光材质完全一样。
 */
@Mixin(RenderTargetWorld.class)
public abstract class RenderTargetWorldMixin {

    @Shadow protected abstract void setLight(float shade, int light);

    @Inject(method = "lightVertex", at = @At("HEAD"), cancellable = true)
    private void structura$edgeIsEmissive(Vector3 p, CallbackInfo ci) {
        if (DecorOverlay.replaying()) {
            setLight(1.0F, 240);
            ci.cancel();
        }
    }
}
