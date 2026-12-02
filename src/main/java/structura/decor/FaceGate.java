package structura.decor;

/**
 * 只画某几个面的闸门 —— 给"同一张贴图要按面取不同格子"的叠层用（印记）。
 *
 * <h3>为什么需要这么一层</h3>
 * 1.7.10 的 {@code RenderBlocks.renderStandardBlockWithColorMultiplier} 是"一次画六个面、
 * 六面共用同一个 {@code overrideBlockTexture}"。而印记要做到跨格连续，四个侧面和顶底面
 * 必须用<b>不同的格子</b>（侧面 u 轴是 x 或 z、v 轴是 y；顶底 u=x、v=z）。
 *
 * <p>想分面就只能自己发顶点 —— 但 0.14.4 已经证明"绕开原版手写顶点"在大板上是纯黑，
 * 那条路不走第二遍。这里换个思路：<b>不动顶点，只让原版少画几面</b>。
 * {@code renderStandardBlockWithColorMultiplier} 每个面开画前都会问
 * {@code block.shouldSideBeRendered(...)}，所以让方块在这个方法里查一下闸门，
 * 就能"同一张贴图 + 原版路径"分两遍画完：先四个侧面，再两个顶底面。
 *
 * <h3>为什么是 static 而不是 ThreadLocal</h3>
 * 渲染是同步的，闸门只在 {@code renderWorldBlock} 里"设 → 画 → 立刻复位"，
 * 中间没有任何回调会跑到别的方块去。用 try/finally 保证异常时也会复位 ——
 * 一旦漏复位，全世界方块都会缺面，那种 bug 比黑屏还难查。
 */
public final class FaceGate {

    /** 不拦（默认）。 */
    public static final int OFF = 0;
    /** 只放顶底：bit0 = YNeg，bit1 = YPos。 */
    public static final int CAPS = 0x03;
    /** 只放四个侧面：bit2..bit5。 */
    public static final int SIDES = 0x3C;

    /** 0 = 不拦；其他值按位只放对应面。 */
    public static int mask = OFF;

    private FaceGate() {
    }
}
