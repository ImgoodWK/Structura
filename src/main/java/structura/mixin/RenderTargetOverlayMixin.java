package structura.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.util.EnumFacing;

import gcewing.architecture.client.render.ITexture;
import gcewing.architecture.client.render.target.RenderTargetBase;
import gcewing.architecture.compat.Vector3;
import structura.ctm.DecorOverlay;

/**
 * 灯条层的注入点：在 {@code RenderTargetBase} 上"录一遍、重放一遍"。
 *
 * <ul>
 *   <li>{@code addVertex} 头 —— 把这一面的 {@code (位置, u, v)} 记下来；</li>
 *   <li>{@code endFace} 头 —— 这一面 AC 已经写进 Tessellator 了，把同一批顶点
 *       换成灯条纹理再写一次。</li>
 * </ul>
 *
 * <p><b>为什么不重算几何</b>：AC 的模型表和 {@code RenderRoof} 是两套完全不同的
 * 顶点发射器，重算等于把它们各抄一遍，抄错一个面就是穿帮。重放同一个顶点列表，
 * 位置和 UV 都天然一致，边框不可能错位。
 *
 * <p><b>为什么重放不会破坏计数</b>：{@code endFace} 一进来 {@code vertexCount}
 * 就已经等于 {@code verticesPerFace}。重放时把 {@code verticesPerFace} 设成
 * {@code n + 1}（比要写的顶点数多一个），这样 {@code addUVVertex} 内部
 * "写满就 endFace" 的分支就不会被触发，写完之后再把两个计数恢复成原值，
 * 让原来的 {@code endFace} 正常收尾。
 */
@Mixin(RenderTargetBase.class)
public abstract class RenderTargetOverlayMixin {

    @Shadow protected ITexture texture;
    @Shadow protected EnumFacing face;
    @Shadow protected float red;
    @Shadow protected float green;
    @Shadow protected float blue;
    @Shadow protected float alpha;
    @Shadow protected int vertexCount;
    @Shadow protected int verticesPerFace;

    @Shadow public abstract void addVertex(Vector3 p, double u, double v);

    /** 复用一个可变向量，避免每顶点一次分配（这条路径每帧几千次）。 */
    @Unique private Vector3 structura$p;

    @Inject(method = "setNormal", at = @At("TAIL"))
    private void structura$onNormal(Vector3 n, CallbackInfo ci) {
        DecorOverlay.onNormal(face, texture);
    }

    @Inject(method = "addVertex", at = @At("HEAD"))
    private void structura$record(Vector3 p, double u, double v, CallbackInfo ci) {
        if (!DecorOverlay.replaying()) {
            DecorOverlay.record(p.x, p.y, p.z, u, v);
        }
    }

    @Inject(method = "endFace", at = @At("HEAD"))
    private void structura$edgePass(CallbackInfo ci) {
        if (DecorOverlay.replaying()) {
            return;
        }
        int n = vertexCount;
        ITexture edge = DecorOverlay.edge();
        ITexture edge2 = DecorOverlay.edge2();
        ITexture wear = DecorOverlay.wear();
        if (n <= 0 || (edge == null && wear == null && edge2 == null)) {
            DecorOverlay.clear();
            return;
        }
        DecorOverlay.padTo(n);
        if (DecorOverlay.size() < n) {
            DecorOverlay.clear();
            return;
        }

        if (structura$p == null) {
            structura$p = new Vector3(0.0D, 0.0D, 0.0D);
        }

        ITexture savedTex = texture;
        float sr = red, sg = green, sb = blue, sa = alpha;
        int savedPer = verticesPerFace;

        // 两层同一批顶点各重放一次。顺序不能反：印记盖在灯条上，
        // 反过来灯条会从锈迹里透出来，看起来像"脏了还在发光的线"。
        if (edge != null) {
            structura$replay(n, edge, DecorOverlay.tint());
        }
        // 警戒线第二色：紧跟着第一色画，两层像素互补、不重叠
        if (edge2 != null) {
            structura$replay(n, edge2, DecorOverlay.tint2());
        }
        if (wear != null) {
            structura$replay(n, wear, DecorOverlay.wearTint());
        }

        texture = savedTex;
        red = sr;
        green = sg;
        blue = sb;
        alpha = sa;
        verticesPerFace = savedPer;
        vertexCount = n;
        DecorOverlay.setReplaying(false);
        DecorOverlay.clear();
    }

    /** 把记下的 {@code n} 个顶点换成 {@code tex} 再写一遍。调用方负责恢复外层状态。 */
    @Unique
    private void structura$replay(int n, ITexture tex, float[] tint) {
        DecorOverlay.setReplaying(true);
        texture = tex;
        red = tint[0];
        green = tint[1];
        blue = tint[2];
        alpha = 1.0F;
        vertexCount = 0;
        verticesPerFace = n + 1;      // 多一个，避免内部"写满即 endFace"分支
        for (int k = 0; k < n; k++) {
            double[] v = DecorOverlay.vertex(k);
            structura$p.x = v[0];
            structura$p.y = v[1];
            structura$p.z = v[2];
            addVertex(structura$p, v[3], v[4]);
        }
        DecorOverlay.setReplaying(false);
    }
}
