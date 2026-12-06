package structura.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.util.EnumFacing;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.render.model.ModelFace;
import gcewing.architecture.client.render.model.ObjJsonModel;
import gcewing.architecture.client.render.target.IRenderTarget;
import gcewing.architecture.compat.Trans3;
import gcewing.architecture.compat.Vector3;
import structura.ctm.CtmHook;
import structura.ctm.DecorOverlay;

/**
 * 接管 {@code ObjJsonModel.render}：原实现每个面只 {@code setTexture(textures[k])} 一次，
 * 我们在这里按"这一面朝哪 + 邻居接没接上"换成 CTM 变体，其余逐字节照抄。
 * <p>
 * 覆盖到的形状：台阶、楼梯、楼梯内外角，以及所有走模型表的配件（柱子、拱、栏杆…）。
 * 对非 CTM 材质，{@code CtmHook.face} 原样返回，行为和原实现完全一致。
 */
@Mixin(ObjJsonModel.class)
public abstract class ObjJsonModelMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void structura$renderWithCtm(Trans3 t, IRenderTarget renderer, ITexture[] textures, CallbackInfo ci) {
        ObjJsonModel self = (ObjJsonModel) (Object) this;
        ModelFace[] faces = self.faces;
        if (faces == null) {
            return;
        }
        // 没有任何一面用登记过的 CTM 材质、这一格也没装饰 → 原样交给原实现，
        // 避免"全量替换"带来的任何偏差。绝大多数形状（关窗、栏杆、柱子、
        // 以及所有非 CTM 材质且没上装饰的构建）走的就是这条路。
        if (!CtmHook.anyCtm(textures) && !DecorOverlay.active()) {
            return;
        }
        float[] body = new float[3];
        boolean tintBody = DecorOverlay.bodyTint(body);
        for (ModelFace face : faces) {
            int k = face.texture;
            if (k >= textures.length) {
                k = textures.length - 1;
            }
            ITexture tex = textures[k];
            if (tex == null) {
                continue;
            }
            ModelFaceAccessor acc = (ModelFaceAccessor) (Object) face;
            Vector3 fn = acc.structura$normal();
            EnumFacing dir = fn != null ? t.v(fn).facing() : null;
            // 模型表的面用的都是投影槽（1/3），UV 由块内坐标现算，所以这里不走斜面那套手写约定
            ITexture resolved = CtmHook.face(tex, dir, false);
            renderer.setTexture(resolved);
            // 灯条层跟 CTM 变体用同一个朝向：错一格，边框就会画到另外两条边上
            DecorOverlay.begin(dir, false, resolved);
            if (tintBody) {
                renderer.setColor(body[0], body[1], body[2], 1.0D);
            }

            double[][] verts = acc.structura$vertices();
            int[][] tris = acc.structura$triangles();
            for (int[] tri : tris) {
                renderer.beginTriangle();
                for (int i = 0; i < 3; i++) {
                    double[] c = verts[tri[i]];
                    Vector3 p = t.p(c[0], c[1], c[2]);
                    Vector3 n = t.v(c[3], c[4], c[5]);
                    renderer.setNormal(n);
                    renderer.addVertex(p, c[6], c[7]);
                }
                renderer.endFace();
            }
        }
        ci.cancel();
    }
}
