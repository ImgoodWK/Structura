package structura;

/**
 * 渲染 id 的落脚点。
 * <p>
 * 放在这里而不是 {@link StructuraClient}，是因为 {@code Block.getRenderType()} 在
 * <b>服务端也会被调到</b>（方块初始化、碰撞盒判断等），而服务端不能碰任何
 * {@code net.minecraft.client.*} 的类。默认 0 = 走原版标准渲染，客户端 init 之后
 * 才换成真正注册到的 id。
 */
public final class StructuraRender {

    /** 0 表示"没有自定义渲染器"，交给原版 {@code RenderBlocks}。 */
    public static int DECOR = 0;

    /** 框架方块：六个面画的是内嵌方块的图标，没法走原版标准渲染。 */
    public static int FRAME = 0;

    /** 无缝大板：按世界坐标取大图的某一象限。 */
    public static int PANEL = 0;

    /** 线脚：四种形状 × 四个朝向的贴墙条。 */
    public static int TRIM = 0;

    /** 表面覆板：贴在单个面上的 1/16 薄片。 */
    public static int FACADE = 0;

    /** 材质过渡：A→B 的分段渐变。 */
    public static int BLEND = 0;

    /** 定制装饰板：一个面要画两半不同贴图，原版标准渲染做不到。 */
    public static int CUSTOM = 0;

    /**
     * 节点桩：什么都不画，只认领格子（本体走 TESR）。
     * <b>不能返回 -1</b> —— 见 {@code RenderNode} 的类注释。
     */
    public static int NODE = 0;

    /**
     * 汉麻装饰面：六个面手写顶点，只为把四个侧面的 UV 统一成"从外面看 u 向右"，
     * 顺带丢掉原版标准渲染的顶点 AO。见 {@code HempFaceRenderer} 的类注释。
     */
    public static int HEMP = 0;

    private StructuraRender() {
    }
}
