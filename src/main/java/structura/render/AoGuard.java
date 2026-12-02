package structura.render;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;

/**
 * 让 {@code renderFaceYNeg/YPos/ZNeg/ZPos/XNeg/XPos} 回到"不自己着色"的那条分支。
 *
 * <h3>为什么必须要有这个东西</h3>
 * 1.7.10 的 {@code RenderBlocks.renderFaceXxx} 在发每个顶点之前会自己设颜色和亮度，
 * 分两支（{@code javap -c RenderBlocks} 的 {@code renderFaceYPos} 偏移 606 起）：
 *
 * <pre>
 * if (this.enableAO) {                              // 字段是 private，外部改不了
 *     t.setColorOpaque_F(colorRedTopLeft, colorGreenTopLeft, colorBlueTopLeft);
 *     t.setBrightness(brightnessTopLeft);          // 四个角各一套，共 12 个字段
 * } else {
 *     // 什么都不设 —— 交给调用方，正是我们要的
 * }
 * </pre>
 *
 * 那 12 个 {@code colorXxxYyy} / {@code brightnessXxx} 字段<b>只有
 * {@code renderStandardBlockWithAmbientOcclusion} 才会填</b>，默认值是
 * {@code 0.0F} / {@code 0}。而 {@code RenderBlocks} 是<b>全局单例</b>，
 * {@code enableAO} 一旦被上一个方块设成 {@code true} 就会一直留着。
 *
 * <p>于是自己手写顶点的渲染器（大板、框架）只要直接调 {@code renderFaceXxx}，
 * 外面那些 {@code setColorOpaque_F} / {@code setBrightness} 就<b>全部被覆盖成
 * (0,0,0) + 亮度 0</b> —— 方块画出来是纯黑一片。实机上的说法是
 * "这个方块是黑的什么都没有"。
 *
 * <h3>为什么用退化体积</h3>
 * 唯一能从外部把 {@code enableAO} 设回 {@code false} 的公开入口是
 * {@code renderStandardBlockWithColorMultiplier}（字节码偏移 0–2 就是
 * {@code putfield enableAO, 0}）。但它一画就是六个面，没法只借它的副作用。
 *
 * <p>所以这里把 render bounds 压成全零再调它一次：六个面的顶点全部重合，
 * 面积为 0，屏幕上不会有任何像素，纯粹为了那一条 {@code putfield}。
 * 代价是每方块 24 个退化顶点，可以忽略。
 *
 * <h3>调用约定</h3>
 * 必须在<b>设颜色/亮度之前</b>调用，且之后要把 bounds 重新设回自己要的范围 ——
 * 本方法退出时已经重置成满格 {@code 0..1}。
 * 只能在 {@code renderWorldBlock} 里用（{@code renderInventoryBlock} 时
 * {@code blockAccess} 是 null，{@code getBlockIcon} 会 NPE）。
 */
public final class AoGuard {

    private AoGuard() {
    }

    /** 关掉 {@code enableAO}，并把 bounds 重置回满格。 */
    public static void off(RenderBlocks rb, Block block, int x, int y, int z) {
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D);
        rb.renderStandardBlockWithColorMultiplier(block, x, y, z, 1.0F, 1.0F, 1.0F);
        rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
    }
}
