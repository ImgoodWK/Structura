package structura.node;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;

import org.lwjgl.opengl.GL11;

import structura.render.GlFilm;
import structura.render.Glsm;

/**
 * 节点桩的渲染：本体 + 头灯 + 连线 + 序号牌 + 高亮环，全部每帧现画。
 *
 * <p>为什么整块都走 TESR：ISBRH 的 {@code renderWorldBlock} 在 Angelica 下是
 * <b>建网格</b>，自己往 Tessellator 塞的顶点不会落屏（0.40 之前的教训）。
 *
 * <h3>连线的几何原则</h3>
 * <ul>
 *   <li>先按走线方式求一条折线（{@link #route}），再按<b>世界弧长</b>铺 UV。
 *       绝不用"每段 0..1"，否则长段与短段的条纹密度不一致、接缝处错位。</li>
 *   <li>每段画一组「十字截面」的两片带子（各自正反两面），任何角度看都实心，
 *       不依赖单面朝向，也不需要开背面剔除。</li>
 *   <li>虚线、双色分段、箭头都是<b>按弧长切几何</b>，不靠贴图透明 ——
 *       TESR 里动 alpha test / 混合是 0.61 踩过的坑，这里一律不碰。</li>
 * </ul>
 *
 * <h3>亮度</h3>
 * 不调 {@code Tessellator.setBrightness}（{@code hasBrightness} 是粘的，见
 * {@code GlFilm.clearBrightness} 的注释），统一清标志 + 顶点色，并临时关固定管线光照。
 */
public class NodeTesr extends TileEntitySpecialRenderer {

    /**
     * 纯白遮罩图，<b>现在只服务纯色几何</b>：序号牌底板、高亮描边、插入锚点环。
     *
     * <p>这三处要的只是"一块能吃顶点色的白"，跟连线不是一回事 —— 连线要自发光，
     * 已经改走方块图集（{@link BlockNode#LINE} 等），这里是 {@code bindTexture}
     * 单独加载的那份。两条路并存没有冲突：光影只认图集那条，纯色件本来就不该发光。
     */
    private static final ResourceLocation SOLID =
            new ResourceLocation("structura:textures/blocks/node_line.png");

    /**
     * 一张纯色/径向渐变图，现在只剩一个用途：**文字牌底板**。
     *
     * <p>底板要一块纯色矩形，但一个 Tessellator 批次只能用一张纹理；把这张图的 UV
     * 四个角全压在同一处采样，等于"不换纹理也能画纯色块"（见 {@code drawMarquee}）。
     * 它以前还兼灯晕的径向渐变，0.72.17 灯晕整层删除后只剩这一个用途，
     * 所以贴图内容本身不再重要 —— 只要中心那一像素是中性色即可。
     */
    private static final ResourceLocation GLOW =
            new ResourceLocation("structura:textures/blocks/node_glow.png");

    /** 内部绘制模式：整条素带 / 双色分段 / 虚线 / 双轨 / 箭头。 */
    private static final int M_SOLID = 100;
    private static final int M_SEG = 101;
    private static final int M_DASH = 102;
    private static final int M_RAIL = 103;
    private static final int M_ARROW = 104;

    /** 七段数码管掩码：bit0 上 / 1 左上 / 2 右上 / 3 中 / 4 左下 / 5 右下 / 6 下。 */
    private static final byte[] DIGIT = {
            0x77, 0x24, 0x5D, 0x6D, 0x2E, 0x6B, 0x7B, 0x25, 0x7F, 0x6F
    };

    /** 超过这个距离（格）只画本体，不画线与序号牌。 */
    private static final double DETAIL_SQ = 64.0D * 64.0D;

    /**
     * 完全不再绘制的距离（格）—— <b>按格子消失，不是按屏幕消失</b>。
     *
     * <p>引擎（Angelica 的区块可见性 + 原版的方块实体剔除）会先把"不在视锥里"的
     * 方块实体整批跳过，表现是"视角一转，屏幕外那头的连线整条没了"。这跟距离无关，
     * 而是它根本没被调用。{@link NodeRedraw} 在 {@code RenderWorldLast} 里把
     * "本帧没被调用、但还在这个半径内"的节点补画一遍，于是剔除规则就只剩这一条。
     */
    public static final double RENDER = 128.0D;
    private static final double RENDER_SQ = RENDER * RENDER;

    /**
     * 当前帧号。TESR 每画一个节点就把 {@code node.seenFrame} 写成它，
     * {@link NodeRedraw} 用"seenFrame != frame"找出这一帧被引擎漏掉的节点。
     * 初值 1：{@code seenFrame} 默认 0，第一帧所有节点都会被当成"没画过"补一次。
     */
    public static int frame = 1;

    /**
     * 墙面正反两个朝向各自离中轴的距离（格）。
     *
     * <p>0.8mm：肉眼绝对看不出来，但足以让"关掉背面剔除"的 pass 里两个面不再共面。
     */
    private static final double SEP = 0.0008D;
    /** 叠层（斜纹压在实底上、箭头压在底带上）再额外拉开 3.2mm。 */
    private static final double SEP_OVER = 0.0032D;

    /** 节点配色：白机身 / 灰结构件 / 青灯。灯色按状态取 {@code NodeData.LAMP_*}。 */
    private static final float[] C_GREY = {0.70F, 0.72F, 0.76F};
    private static final float[] C_WHITE = {0.97F, 0.97F, 1.0F};
    private static final float[] C_HEAD = {0.90F, 0.92F, 0.96F};

    /**
     * 纹理世界尺度：<b>1 个 UV 单位等于多少格</b>。
     *
     * <p>U 和 V 必须同用这一个尺度。0.72.2 及以前 U 按"格"算、V 写死 {@code 0..1}，
     * 于是竖向纹理密度是横向的 {@code 1/带宽} 倍（带宽 0.125 格时差 8 倍），
     * 斜纹在墙上被压扁、沿线路方向被拉长 —— 就是玩家说的"图案拉伸了"。
     *
     * <p>1.0 = 一格铺满一整张 64px 图（64× 材质下 1 texel = 1/64 格）。
     * 带宽 0.125 格时竖向只取图片的 1/8 高度，这段正好自洽，沿长度每 1 格拼接一次；
     * 带宽变宽时竖向取到的内容同比变多，图案整体等比缩放，不会变形。
     */
    private static final double UV_UNIT = 1.0D;

    /** 一个 texel 对应的格数（供注释与将来调密度用）。 */
    private static final float UV_K = (float) (1.0D / UV_UNIT);

    // ---------------------------------------------------------------- 诊断
    //
    // 这一版第一次上机时"放了四个节点什么都没有"。0.72 是照 0.71 骨架重写的
    // 渲染器，**漏掉了 TileDecorRenderer 早就踩过的两个 Tessellator 状态坑**：
    //   1. 进来时全局 Tessellator 可能已经在绘制中（Angelica 借用它收几何），
    //      startDrawingQuads() 直接抛 Already tessellating!；
    //   2. 一个顶点都没发就 draw() 会抛 Not tessellating!。
    // 两条都会把 renderTileEntityAt 从中间打断 —— 表现就是"方块有碰撞、有选择框，
    // 但一个像素都不画"。所以这里统一走 start/finish，并把首次调用与异常写日志：
    // 只有这一行能区分"没被调度"和"被调度但画失败"。

    /**
     * 探针开关：true 时在本体之后额外画一个 1×1×1 的纯品红实心块（<b>不贴图</b>）。
     *
     * <p>它是"几何到底有没有落到屏幕上"的唯一分界线：
     * 连这个都看不见，就说明问题在 Tessellator → 驱动的这一段（坐标 / 深度 / 剔除），
     * 和贴图、UV、顶点色全无关系。
     */
    public static boolean probeFill;

    private static boolean saidEnter;
    private static boolean saidNoIcon;
    private static boolean saidBusy;
    private static boolean saidDrawn;
    private static boolean saidPart;
    private static boolean saidLink;
    private static boolean saidLayer;
    private static boolean saidCond;
    private static boolean saidBodyFail;
    private static boolean saidPad;
    private static boolean saidLm;

    /**
     * 连线 / 文字牌绘制期间被顶到全亮之前，{@code GL_TEXTURE1} 上的光照坐标。
     *
     * <p><b>为什么必须动 lightmap</b>：{@link GlFilm#beginNoLight()} 关的是
     * {@code GL_LIGHTING}，那是"法线 × 光源"那一路。方块实体还有**第二条亮度来源**——
     * lightmap（{@code GL_TEXTURE1} 上的那张 16×16 光照贴图），MC 在渲染世界物体时
     * 把它设成**玩家所在位置**的亮度。于是：
     * <ul>
     *   <li>白天玩家站在亮处 → lightmap 接近全亮 → 线看着"发光"；</li>
     *   <li>夜里玩家站在暗处 → 整条线被按暗光照乘一遍 → 看着就是"没光"；</li>
     *   <li>顶点不带 lightmap 坐标时取的是<b>当前坐标状态</b>，所以它跟视角无关、
     *       只跟"玩家站在哪"有关 —— 这正是"换个角度有时像发光有时不像"的来源之一
     *       （另一部分是雾是平面墙，掠射角会变窄）。</li>
     * </ul>
     * 自发光物体的标准写法就是把这一批的 lightmap 顶到 (240, 240) 全亮，
     * 画完再放回"玩家位置的亮度"，别把后面所有 TESR 都带成全亮。
     */
    /**
     * 一次绘制期间的 GL 状态快照。
     *
     * <h3>为什么不能"用完设成固定值"</h3>
     * 0.72.13 及以前每个绘制点都是这么收尾的：{@code enableCull()} /
     * {@code enableAlphaTest()} / {@code enableFog()} / {@code depthMask(true)} /
     * {@code disableBlend()}。那等于<b>假设原状态就是开的/关的</b>。TESR 里恰好成立，
     * 但状态是全局的 —— 画完 TESR 紧接着画 GUI，而界面要的是
     * 「剔除关、alpha test 关、混合开」。多开的每一条都会在界面上咬掉一块：
     * 剔除 → 顺时针的槽位四边形被当背面；alpha test → 图标边缘被啃。
     * 玩家截图里「UI 莫名其妙变色」就是这里的泄漏。
     *
     * <h3>用法</h3>
     * <pre>
     *   Gl st = Gl.take();
     *   st.fullBright();          // 可选：自发光
     *   ...改状态、发顶点、finish(t)...
     *   st.restore();             // 逐条还原成**进入前的值**
     * </pre>
     *
     * <p>它是<b>局部对象</b>，不是静态字段，所以 begin/end 嵌套也不会串值
     * （原来的 {@code savedLmU / savedLighting} 都是静态的，嵌套一层就丢外层）。
     */
    private static final class Gl {
        private final boolean blend;
        private final boolean cull;
        private final boolean alphaTest;
        private final boolean fog;
        private final boolean depthMask;
        private final int lmU;
        private final int lmV;

        private Gl(boolean blend, boolean cull, boolean alphaTest, boolean fog,
                   boolean depthMask, int lmU, int lmV) {
            this.blend = blend;
            this.cull = cull;
            this.alphaTest = alphaTest;
            this.fog = fog;
            this.depthMask = depthMask;
            this.lmU = lmU;
            this.lmV = lmV;
        }

        static Gl take() {
            int br = 0xF000F0;
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null && mc.thePlayer != null) {
                br = mc.thePlayer.getBrightnessForRender(1.0F);
            }
            // lightmap 没有 getter，就取"玩家位置亮度" —— TESR 这一遍它本来就是那个值
            return new Gl(Glsm.blendEnabled(), Glsm.cullEnabled(), Glsm.alphaTestEnabled(),
                    Glsm.fogEnabled(), Glsm.depthMaskEnabled(), br % 65536, br / 65536);
        }

        /**
         * 自发光三件套之二：lightmap 顶到全亮。
         *
         * <p>{@code GL_TEXTURE1} 那张光照图是 MC 按<b>玩家所在位置</b>设的。
         * 顶点不带 lightmap 坐标时取当前状态，于是整条线被玩家脚下的光照乘一遍
         * —— 白天在亮处"像发光"、夜里在暗处"没光"、换个地方又变。
         */
        void fullBright() {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240.0F, 240.0F);
            // 自检：这两个字段就是 setLightmapTextureCoords 刚写进去的值。
            // 日志里不是 240/240，说明这条调用被 Angelica 的兼容层改写/丢弃了，
            // 那"夜里不亮"就是它，别再往几何和颜色上找。
            if (!saidLm) {
                saidLm = true;
                say("自发光 lightmap=" + OpenGlHelper.lastBrightnessX + "/"
                        + OpenGlHelper.lastBrightnessY + "（240/240 = 顶满成功）");
            }
        }

        void restore() {
            OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit,
                    (float) lmU, (float) lmV);
            if (cull) {
                Glsm.enableCull();
            } else {
                Glsm.disableCull();
            }
            if (alphaTest) {
                Glsm.enableAlphaTest();
            } else {
                Glsm.disableAlphaTest();
            }
            if (fog) {
                Glsm.enableFog();
            } else {
                Glsm.disableFog();
            }
            Glsm.depthMask(depthMask);
            if (blend) {
                Glsm.enableBlend();
            } else {
                Glsm.disableBlend();
            }
            // 最后一条：setLightmapTextureCoords 可能把活动单元留在 TEXTURE1。
            // 只要它还停在那儿，后面每次 bindTexture(图集) 都绑到第二单元，
            // 而采样用的 TEXTURE0 还是旧图 —— 屏幕上就是图标变成一片模糊灰绿。
            Glsm.useTextureUnit0();
        }
    }
    private static final java.util.HashMap<String, String> lastState =
            new java.util.HashMap<String, String>();
    private static int stateLogs;
    private static int frames;

    /** 成功提交过几何的帧数。0 = 这条路根本没通。 */
    public static int drawnFrames() {
        return frames;
    }

    /** 诊断计数：drawLink 被进入的次数 / 真正把顶点发出去过的次数。 */
    public static int linkCalls;
    public static int linkDrawn;

    /** drawBody 抛异常的次数（以前这里没有兜底，一抛整格就静默消失）。 */
    public static int bodyFails;

    /** 诊断：try 块进入次数 / 三个条件同时成立的次数。 */
    public static int tryEntered;
    public static int guardPassed;
    private static int selfReports;

    /** 探针每轮开跑前清零：客户端不重启时，上一轮的数会让本轮结论失真。 */
    public static void resetCounters() {
        linkCalls = 0;
        linkDrawn = 0;
        bodyFails = 0;
        tryEntered = 0;
        guardPassed = 0;
        selfReports = 0;
        stateLogs = 0;
        lastState.clear();
        saidEnter = false;
        saidLink = false;
        saidBodyFail = false;
        saidPart = false;
        saidCond = false;
        saidPad = false;
    }

    private static void say(String msg) {
        cpw.mods.fml.common.FMLLog.info("[Structura] " + msg);
        try {
            java.io.FileWriter w = new java.io.FileWriter("_node.log", true);
            w.write(msg + "\n");
            w.close();
        } catch (Throwable ignored) {
            // 写不了就算了，FMLLog 那行还在
        }
    }

    /**
     * 开一个新批次 —— <b>不假设进来时 Tessellator 是干净的</b>。
     *
     * <p>{@code TileDecorRenderer.startQuads} 是同一个东西：0.42.0 就因为在 TESR 里
     * 直接 {@code startDrawingQuads()} 崩过 {@code IllegalStateException: Already
     * tessellating!}。撞上了就把对方已经攒好的顶点先 {@code draw()} 出去（那是别人的
     * 几何，丢掉比画错糟得多），再开自己的。
     *
     * @return false 表示这次真的开不出来，调用方应直接返回、别再发顶点
     */
    private static boolean start(Tessellator t) {
        try {
            t.startDrawingQuads();
        } catch (IllegalStateException e) {
            if (!saidBusy) {
                saidBusy = true;
                say("TESR 进来时 Tessellator 已在绘制中（" + e.getMessage()
                        + "），已代为收尾再开新批次");
            }
            try {
                t.draw();
            } catch (Throwable ignored) {
                // 连收尾都失败，只能再试一次
            }
            try {
                t.startDrawingQuads();
            } catch (Throwable again) {
                return false;
            }
        }
        GlFilm.clearBrightness(t);
        return true;
    }

    /**
     * 收尾 + 复位偏移，并返回这一批实际交给驱动的**顶点数**。
     *
     * <p>返回值是唯一能区分"没发光"两种原因的探针：
     * <ul>
     *   <li>0 → 这一批一个顶点都没发出去（几何/批次问题）；</li>
     *   <li>&gt;0 但屏幕没变化 → 顶点到了驱动，是混合/材质没生效。</li>
     * </ul>
     */
    private static int finish(Tessellator t) {
        int n = 0;
        try {
            n = t.draw();
            if (!saidDrawn) {
                saidDrawn = true;
                say("首次 draw 成功 —— 几何已经交给驱动");
            }
        } catch (Throwable e) {
            if (!saidDrawn) {
                saidDrawn = true;
                say("首次 draw 失败：" + e);
            }
            // Not tessellating! —— 这一遍一个顶点都没发，不是错误
        } finally {
            // 偏移是 Tessellator 上的状态，漏了会让后面所有几何跟着平移
            t.setTranslation(0.0D, 0.0D, 0.0D);
        }
        return n;
    }

    @Override
    public void renderTileEntityAt(TileEntity tile, double dx, double dy, double dz, float partial) {
        if (tile instanceof TileNode) {
            render((TileNode) tile, dx, dy, dz, partial);
        }
    }

    /**
     * 真正的绘制入口 —— <b>静态</b>，这样 {@link NodeRedraw} 的补画能复用同一套几何，
     * 不用再造一个 TESR 实例（那样两条路线的状态迟早会分叉）。
     */
    public static void render(TileNode node, double dx, double dy, double dz, float partial) {
        // 先落帧号：哪怕下面某一段抛异常，这一帧也算"引擎已经调度过了"，
        // 否则补画会和失败的这一遍叠在一起，问题更难看出来。
        node.seenFrame = frame;
        if (!(dx * dx + dy * dy + dz * dz <= RENDER_SQ)) {
            return;
        }
        World world = node.getWorldObj();
        if (world == null) {
            return;
        }
        int x = node.xCoord;
        int y = node.yCoord;
        int z = node.zCoord;
        if (!saidEnter) {
            saidEnter = true;
            say("节点桩 TESR 已被调用。首格 " + x + "," + y + "," + z
                    + " gid=" + String.format("%08X", node.gid)
                    + " seq=" + node.seq + " err=" + node.err
                    + " orient=" + node.orient()
                    + " next=" + node.nextX + "," + node.nextY + "," + node.nextZ
                    + " cfg=" + Integer.toHexString(node.cfg));
        }
        int o = node.orient();
        // 0.50 起 —— 本体的贴图本身只有 65~83 的深灰，乘 0.35 在暗处等于全黑
        float light = 0.50F + 0.50F * world.getLightBrightness(x, y, z);
        float time = world.getTotalWorldTime() + partial;
        boolean near = dx * dx + dy * dy + dz * dz < DETAIL_SQ;

        // 隐藏模型（cfg bit18）：只停柱体、顶面印记、灯晕；连线/序号牌/高亮照旧。
        // 用途是"只留一张线网"——走线密的时候柱体会把线挡掉。
        boolean hideBody = NodeData.hideBody(node.cfg);

        try {
            if (!hideBody) {
                drawBody(node, x, y, z, dx, dy, dz, o, light);
            }
        } catch (Throwable e) {
            bodyFails++;
            if (!saidBodyFail) {
                saidBodyFail = true;
                say("本体绘制抛异常：" + e);
                java.io.StringWriter sw = new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(sw));
                say(sw.toString());
            }
        }

        try {
            if (!hideBody) {
                drawTopPad(node, x, y, z);
            }
        } catch (Throwable e) {
            if (!saidPad) {
                saidPad = true;
                say("顶面印记绘制抛异常：" + e);
            }
        }

        // 每一段单独兜异常：这一段抛出去会把后面所有节点一起带走，
        // 而异常在渲染线程上只会表现为"这一格什么都没有"，看不出是哪一行。
        // 每个坐标的**状态变化**都记一次（最多 16 条）：这样能看到
        // "gid 从 0 变成有值"那一刻，near / valid / links 到底是不是真。
        String key = x + "," + y + "," + z;
        double d2 = dx * dx + dy * dy + dz * dz;
        // d2 每帧都在动，放进 key 会瞬间烧掉全部配额 —— 只用语义字段判变化
        String state = node.gid + "/" + node.nextX + "/" + node.hasNext + "/" + near
                + "/" + node.err;
        if (!state.equals(lastState.get(key)) && stateLogs < 16) {
            lastState.put(key, state);
            stateLogs++;
            say("渲染器 " + key + " 实例=" + System.identityHashCode(node)
                    + " gid=" + String.format("%08X", node.gid)
                    + " seq=" + node.seq + " nextX=" + node.nextX
                    + " hasNext=" + node.hasNext
                    + " err=" + node.err + " cfg=0x" + Integer.toHexString(node.cfg)
                    + " synced=" + node.synced
                    + " near=" + near + " d2=" + String.format("%.2f", d2)
                    + " valid=" + node.valid()
                    + " links=" + NodeData.links(node.cfg)
                    + " gp=" + guardPassed);
        }
        try {
            tryEntered++;
            if (near) {
                if (node.valid() && NodeData.links(node.cfg) && node.hasNext) {
                    guardPassed++;
                    drawLink(node, world, dx, dy, dz, time);
                }
                if (NodeData.num(node.cfg)) {
                    drawPlate(node, dx, dy, dz);
                }
            }
            if (NodeFx.highlighted(node.gid)) {
                drawOutline(node, dx, dy, dz);
            }
            if (NodeFx.isAnchor(x, y, z)) {
                drawAnchorRing(node, dx, dy, dz);
            }
            // 每 600 帧打一次：原来在 frames>200 的头 3 帧连打三行，
            // 那时候同步包还没到，看到的全是 gid=0，等于没测。
            if (frames % 600 == 0 && selfReports < 8) {
                selfReports++;
                say("自检 try=" + tryEntered + " guard=" + guardPassed
                        + " linkCalls=" + linkCalls + " linkDrawn=" + linkDrawn
                        + " 亮度档=" + NodeData.glow(node.cfg)
                        + " hasNext=" + node.hasNext + " near=" + near
                        + " frames=" + frames);
            }
        } catch (Throwable e) {
            if (!saidPart) {
                saidPart = true;
                say("附加层绘制抛异常（线/序号/高亮）：" + e);
                java.io.StringWriter sw = new java.io.StringWriter();
                e.printStackTrace(new java.io.PrintWriter(sw));
                say(sw.toString());
            }
        }
    }

    // ---------------------------------------------------------------- 本体

    private static void drawBody(TileNode node, int x, int y, int z, double dx, double dy, double dz,
                          int o, float light) {
        if (BlockNode.BASE == null || BlockNode.POST == null || BlockNode.HEAD == null
                || BlockNode.LAMP == null) {
            if (!saidNoIcon) {
                saidNoIcon = true;
                say("方块图标还没注册（BASE=" + BlockNode.BASE + " POST=" + BlockNode.POST
                        + " HEAD=" + BlockNode.HEAD + " LAMP=" + BlockNode.LAMP
                        + "），本体画不出来");
            }
            return;
        }
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        // 灯环颜色：默认按节点状态（正常青 / 非法红）。0.72.17 起「光边色」这个
        // 玩家可调的颜色改指**灯环本体**（灯晕已整层删除，那个字段正好空出来）。
        // 灯环是本体几何，不是向外散开的光 —— 它一直是自发光材质（不乘 light）。
        int lamp = node.valid() ? NodeData.LAMP_OK : NodeData.LAMP_BAD;
        float lr = ((lamp >> 16) & 0xFF) / 255.0F;
        float lg = ((lamp >> 8) & 0xFF) / 255.0F;
        float lb = (lamp & 0xFF) / 255.0F;
        if (node.colGlow != NodeData.COLOR_GLOW_AUTO) {
            float[] lc = rgb(node.colGlow);
            lr = lc[0];
            lg = lc[1];
            lb = lc[2];
        }
        // 灯灭（cfg bit19）：灯环退化成普通灰件（吃环境光）。
        // 这样柱子还在、结构线还在，但没有任何"点着"的迹象 —— 适合只想要结构柱的场合。
        boolean lampOff = NodeData.lampOff(node.cfg);
        // 灯灭时灯环画成腰箍那样的灰件。灯环批在主体 try 之后画，所以这几个值
        // 必须在这里先算好（try 里的 gr/gg/gb 出不了作用域）。
        float[] cnOut = rgb(node.colNode);
        float ogr = cnOut[0] * 0.72F * light;
        float ogg = cnOut[1] * 0.74F * light;
        float ogb = cnOut[2] * 0.79F * light;
        Tessellator t = Tessellator.instance;
        if (!start(t)) {
            return;
        }
        t.setTranslation(dx - x, dy - y, dz - z);
        boolean noLight = GlFilm.beginNoLight();
        try {
            // ---------------------------------------------------------- 模型
            //
            // 硬表面：白机身 + 灰结构件 + 青色灯，所有转角只有 90° 与 45°。
            // 45° 只出现在两处收口（基座上沿、头上沿），靠 frustum 的
            // "内缩量 = 高度" 保证棱线正好 45°，不是随手削一刀。
            // 坐标全部按 1/16 格写，方便对着设计图核对。
            // 顶点色乘上世界光照，暗处自然压暗；灯不乘，保持自发光。
            //
            // 0.72.15：柱体基色可调（colNode）。出厂 0xFFFFFF 时与原来的
            // 白 0.97 / 灰 0.70 / 斜段 0.90 基本一致；玩家换色后灰件与斜段按比例跟随，
            // 不会出现"机身改成红了、结构件还是蓝的"这种半截换色。
            float[] cn = rgb(node.colNode);
            float gr = cn[0] * 0.72F * light;
            float gg = cn[1] * 0.74F * light;
            float gb = cn[2] * 0.79F * light;
            float wr = cn[0] * light;
            float wg = cn[1] * light;
            float wb = cn[2] * light;
            float hr = cn[0] * 0.93F * light;
            float hg = cn[1] * 0.95F * light;
            float hb = cn[2] * 0.98F * light;

            // ---------------------------------------------------------- B 型：极细柱
            //
            // 按参考图 B 拆的 8 段，坐标全部是 1/16 格，总高 15/16。
            // 高度分配：柱身 10.25/16（68%）、底座 2.25/16（15%）、顶部 2.5/16（17%）。
            // **柱身占比是这张脸的全部**：底座和顶一胖，整根立刻从"警示柱"变成"塔"。
            //
            // 柱身 4/16 是 16 格方块里细柱的下限（栅栏也是 4/16），再细就只剩 2~3 像素。
            // 4/16 宽挖不出真槽，竖缝画在 node_post 贴图上（中央 1 像素嵌板槽，两端留边）。
            //
            // 灯环 5/16 只比柱身宽 1/16，与腰箍同宽 —— 三圈横线共用同一个外径，
            // 节奏才统一。白帽收到 3/16，所以俯视仍有一圈 1 像素的青色灯边可认。
            // 45° 只出现在两处：锥座 7/16→4/16（内缩 1.5 = 高 1.5）、
            // 白帽斜段 3/16→1.5/16（内缩 0.75 = 高 0.75）。

            // 1 底板（灰，7/16）
            boxColored(t, o, x, y, z, 0.28125D, 0.71875D, 0.28125D, 0.71875D, 0.0D, 0.046875D,
                    BlockNode.BASE, gr, gg, gb);
            // 2 锥座 45° 收：7/16 → 4/16，内缩 1.5/16 = 高度 1.5/16
            frustum(t, o, x, y, z,
                    0.28125D, 0.28125D, 0.71875D, 0.71875D, 0.046875D,
                    0.375D, 0.375D, 0.625D, 0.625D, 0.140625D,
                    BlockNode.BASE, gr, gg, gb);
            // 3 柱下段（白 4/16）
            boxColored(t, o, x, y, z, 0.375D, 0.625D, 0.375D, 0.625D, 0.140625D, 0.453125D,
                    BlockNode.POST, wr, wg, wb);
            // 4 腰箍（灰，5/16，0.75/16 高）
            boxColored(t, o, x, y, z, 0.34375D, 0.65625D, 0.34375D, 0.65625D,
                    0.453125D, 0.5D, BlockNode.BASE, gr, gg, gb);
            // 5 柱上段（白 4/16）
            boxColored(t, o, x, y, z, 0.375D, 0.625D, 0.375D, 0.625D, 0.5D, 0.78125D,
                    BlockNode.POST, wr, wg, wb);
            // 6 灯环（青，5/16）**不在这批里画** —— 见 drawLampRing()。
            // 灯是自发光件，要顶 lightmap；而柱体必须跟环境明暗，两者不能同批。
            // （灯灭时由那个方法画成和腰箍一样的灰件）
            // 7 白帽直段（白，3/16，1/16 高）—— 从灯檐往里收 1/16，压出一圈阴影
            boxColored(t, o, x, y, z, 0.40625D, 0.59375D, 0.40625D, 0.59375D,
                    0.828125D, 0.890625D, BlockNode.HEAD, hr, hg, hb);
            // 8 白帽斜段 45°：3/16 → 1.5/16，内缩 0.75/16 = 高度 0.75/16
            frustum(t, o, x, y, z,
                    0.40625D, 0.40625D, 0.59375D, 0.59375D, 0.890625D,
                    0.453125D, 0.453125D, 0.546875D, 0.546875D, 0.9375D,
                    BlockNode.HEAD, hr, hg, hb);
        } finally {
            // **先 draw 再还原光照**：状态是在 finish(t) 那一刻被 Angelica 收进
            // "保留网格"的材质的，先 endNoLight 等于把本体也记成"有光照"。
            finish(t);
            GlFilm.endNoLight(noLight);
            frames++;
        }
        // 灯环自成一个批次（自发光）。0.72.17 之前这圈"看起来亮"有一半靠外面的
        // 灯晕公告板；光晕删掉后若不顶 lightmap，夜里它会被玩家所在位置的亮度乘暗
        // —— 玩家会直接说"你把灯也删了"。
        // 灯灭不是"不画"，而是画成灰结构件（否则柱子上会少一圈，模型缺一块）。
        if (lampOff) {
            drawLampRing(o, x, y, z, dx, dy, dz, ogr, ogg, ogb, false);
        } else {
            drawLampRing(o, x, y, z, dx, dy, dz, lr, lg, lb, true);
        }
        if (probeFill) {
            drawFill(o, x, y, z, dx, dy, dz);
        }
    }

    /**
     * 灯环本体：**自发光，单独一批顶 lightmap**。
     *
     * <p>为什么拆批：柱体（白机身 + 灰结构件）必须乘世界光照，暗处才会暗；灯环必须不乘。
     * lightmap 是批次级状态，一批只能取一种，所以只能是两批。
     *
     * <p>这不违反"节点不许向外发光"：画的仍是灯环**本体**（5/16 外径、0.75/16 高），
     * 几何没超出柱子轮廓，也没有任何半透明叠加层 —— 只是把它的颜色固定在满亮度。
     */
    private static void drawLampRing(int o, int x, int y, int z,
                                     double dx, double dy, double dz,
                                     float lr, float lg, float lb, boolean lit) {
        Tessellator t = Tessellator.instance;
        if (!start(t)) {
            return;
        }
        Gl st = Gl.take();
        // lit=false（节点灯灭）：当灰结构件画，**吃环境光**，不顶 lightmap。
        boolean noLight = lit && GlFilm.beginNoLight();
        if (lit) {
            st.fullBright();
            Glsm.disableFog();
        }
        t.setTranslation(dx - x, dy - y, dz - z);
        try {
            boxColored(t, o, x, y, z, 0.34375D, 0.65625D, 0.34375D, 0.65625D,
                    0.78125D, 0.828125D, BlockNode.LAMP, lr, lg, lb);
        } finally {
            // 先 draw 再还原（见 drawBody 的注释）
            finish(t);
            st.restore();
            GlFilm.endNoLight(noLight);
        }
    }

    /**
     * 诊断用实心块：整格 1×1×1，纯品红，<b>不带 UV</b>（整批不采样图集）。
     *
     * <p>和本体走完全相同的坐标与平移，只是不贴图、颜色拉满。看得见它就说明
     * "顶点 → 驱动 → 屏幕"这条路是通的，问题只剩贴图/UV/颜色；看不见就是这条路本身断了。
     */
    private static void drawFill(int o, int bx, int by, int bz,
                                 double dx, double dy, double dz) {
        Tessellator t = Tessellator.instance;
        if (!start(t)) {
            return;
        }
        t.setTranslation(dx - bx, dy - by, dz - bz);
        try {
            t.setColorOpaque_F(1.0F, 0.0F, 1.0F);
            double e = 0.02D;
            double a = e;
            double b = 1.0D - e;
            axNormal(t, o, 2, 1.0D);
            quadN(t, o, bx, by, bz, a, a, b, b, a, b, b, b, b, a, b, b);
            axNormal(t, o, 2, -1.0D);
            quadN(t, o, bx, by, bz, a, b, a, b, b, a, b, a, a, a, a, a);
            axNormal(t, o, 0, 1.0D);
            quadN(t, o, bx, by, bz, b, a, a, b, b, a, b, b, b, b, a, b);
            axNormal(t, o, 0, -1.0D);
            quadN(t, o, bx, by, bz, a, a, b, a, b, b, a, b, a, a, a, a);
            axNormal(t, o, 1, 1.0D);
            quadN(t, o, bx, by, bz, a, b, a, a, b, b, b, b, b, b, b, a);
            axNormal(t, o, 1, -1.0D);
            quadN(t, o, bx, by, bz, a, a, b, a, a, a, b, a, a, b, a, b);
        } finally {
            finish(t);
        }
    }

    private static void quadN(Tessellator t, int o, int bx, int by, int bz,
                              double ua, double va, double wa,
                              double ub, double vb, double wb,
                              double uc, double vc, double wc,
                              double ud, double vd, double wd) {
        addN(t, o, bx, by, bz, ua, va, wa);
        addN(t, o, bx, by, bz, ub, vb, wb);
        addN(t, o, bx, by, bz, uc, vc, wc);
        addN(t, o, bx, by, bz, ud, vd, wd);
    }

    private static void addN(Tessellator t, int o, int bx, int by, int bz,
                             double u, double v, double w) {
        t.addVertex(
                bx + NodeData.ORG[o][0] + NodeData.U[o][0] * u + NodeData.V[o][0] * v + NodeData.W[o][0] * w,
                by + NodeData.ORG[o][1] + NodeData.U[o][1] * u + NodeData.V[o][1] * v + NodeData.W[o][1] * w,
                bz + NodeData.ORG[o][2] + NodeData.U[o][2] * u + NodeData.V[o][2] * v + NodeData.W[o][2] * w);
    }

    // ---------------------------------------------------------------- 文字牌

    private static final ResourceLocation FONT_ASCII =
            new ResourceLocation("textures/font/ascii.png");

    /** 非 ASCII 字符所在的 unicode 纹理页（每页 256 字符、16×16 格，每格 16px）。 */
    private static ResourceLocation unicodePage(int page) {
        return new ResourceLocation("textures/font/unicode_page_"
                + String.format("%02x", page & 0xFF) + ".png");
    }

    /** 按纹理页排序：一个 Tessellator 批次只能用一张贴图，换页就得另起一批。 */
    private static final Comparator<double[]> PAGE_ORDER = new Comparator<double[]>() {
        @Override
        public int compare(double[] a, double[] b) {
            int pa = (int) a[0];
            int pb = (int) b[0];
            return pa < pb ? -1 : (pa > pb ? 1 : 0);
        }
    };

    /**
     * 连线中点上的文字牌（0.72.15）。
     *
     * <h3>为什么自己发字符四边形</h3>
     * TESR 里没有 2D 叠加层，{@code FontRenderer.drawString} 画的是屏幕坐标。
     * 所以只借它的字符宽度（{@code getCharWidth}）与 MC 自带的两套字体图
     * （ASCII 128×128、unicode 页 256×256），在 billboard 平面上自己铺四边形 ——
     * 字号、颜色、朝向都由这里定，中英文同一套逻辑。
     *
     * <h3>两种滚动</h3>
     * <ul>
     *   <li><b>左右</b>：整串按"内容 + 空白"循环左移。内容比牌窄时，空白间隔后
     *       会再出现一次同样的内容，"短内容也能一直滚"。</li>
     *   <li><b>上下</b>：按分隔符切成若干段（{@code |} / {@code ;} / {@code /}，
     *       也可以关掉），每段停留一会儿，切换时旧段上移出、新段从下移入。
     *       <b>分隔符只在上下模式生效</b>；左右模式里它不显示。</li>
     * </ul>
     */
    private static void drawMarquee(TileNode node, TileNode other,
                                    double dx, double dy, double dz, float time) {
        String txt = node.text == null ? "" : node.text;
        if (txt.length() == 0) {
            return;
        }
        FontRenderer fr = Minecraft.getMinecraft().fontRenderer;
        if (fr == null) {
            return;
        }
        char sep = NodeData.sepChar(node.cfg2);
        int mode = NodeData.textMode(node.cfg2);
        float sc = NodeData.textScale(node.cfg2);
        // 1 个字体像素 = 多少格。0.03 时 8px 字 ≈ 0.24 格高（32× 材质下约 8px）。
        double px = 0.030D * sc;
        double halfW = 1.20D * sc;
        double halfH = 0.17D * sc;
        double speed = NodeData.textSpeed(node.cfg2);
        double sec = time * 0.05D;

        // ---- 中点与相机基向量（相机在 TESR 坐标系原点，视线就是中心点本身）
        double[] a = NodeData.anchor(node.orient(), node.xCoord, node.yCoord, node.zCoord);
        double[] b = NodeData.anchor(other.orient(), other.xCoord, other.yCoord, other.zCoord);
        double off = NodeData.posOffset(node.cfg, node.cfg2);
        a[1] += off;
        b[1] += off;
        Path path = new Path(route(NodeData.route(node.cfg), a, b));
        double[] mid = path.at(path.len * 0.5D);
        // 抬到线以上（0.72.17）。文字牌原来的中心和线**同高**，黄黑斜纹从字后面
        // 直接穿过去，实机截图里就是"字糊在线上"，读不出来。抬 0.24 格（跟缩放档
        // 联动）让牌底刚好离开线带（带宽 0.125 格的一半 = 0.0625）。
        // 双线模式下两条线各自偏离中轴 gap/2，再补这一段。
        mid[1] += 0.24D * sc
                + (NodeData.dual(node.cfg2) ? NodeData.dualGap(node.cfg2) * 0.5D : 0.0D);
        double cx = mid[0] + (dx - node.xCoord);
        double cy = mid[1] + (dy - node.yCoord);
        double cz = mid[2] + (dz - node.zCoord);
        double len = Math.sqrt(cx * cx + cy * cy + cz * cz);
        if (len < 1.0E-4D) {
            return;
        }
        double vx = cx / len;
        double vy = cy / len;
        double vz = cz / len;
        double rx = vz;
        double rz = -vx;
        double rl = Math.sqrt(rx * rx + rz * rz);
        if (rl < 1.0E-4D) {
            rx = 1.0D;
            rz = 0.0D;
            rl = 1.0D;
        }
        rx /= rl;
        rz /= rl;
        // up = cross(right, forward)：这一步用的是"cross(世界上方, forward)"那个中间量，
        // 它给出的其实是**屏幕左**。所以 up 要先用它算完，再把 right 取反 ——
        // 顺序颠倒会把整块牌变成 180° 旋转。
        double ux = vy * rz;
        double uy = vz * rx - vx * rz;
        double uz = -vy * rx;
        // 真正的屏幕右方向是 cross(forward, up)，符号与上面相反。0.72.17 之前一直用错，
        // 实机上 "GTNH" 读起来像 "HTNG"（字形左右镜像 + 顺序反）。
        rx = -rx;
        rz = -rz;
        // 朝相机推 2cm：牌和连线本来共面，不推就是 z-fighting
        cx -= vx * 0.02D;
        cy -= vy * 0.02D;
        cz -= vz * 0.02D;

        // ---- 收集字形（本地坐标：x 向右、y 向上，原点是牌心）
        List<double[]> gl = new ArrayList<double[]>();
        double yTop = 0.10D * sc;
        if (mode == NodeData.MODE_FLIP) {
            List<String> segs = splitSegments(txt, sep);
            int n = segs.size();
            double dwell = 2.4D;
            double flip = 0.30D;
            double tt = sec % (n * dwell);
            int idx = Math.min(n - 1, (int) (tt / dwell));
            double local = tt - idx * dwell;
            double slot = halfH * 2.4D;
            if (local < flip && n > 1) {
                double p = local / flip;
                String prev = segs.get((idx + n - 1) % n);
                String cur = segs.get(idx);
                // 旧段继续往上走、新段从下面顶上来：两段同向，才像"轮播"
                collectLine(gl, prev, -lineWidth(prev, fr, px, sep) * 0.5D,
                        yTop + p * slot, fr, px, sep);
                collectLine(gl, cur, -lineWidth(cur, fr, px, sep) * 0.5D,
                        yTop - (1.0D - p) * slot, fr, px, sep);
            } else {
                String cur = segs.get(idx);
                collectLine(gl, cur, -lineWidth(cur, fr, px, sep) * 0.5D, yTop, fr, px, sep);
            }
        } else {
            double textW = lineWidth(txt, fr, px, sep);
            // 空白间隔：短内容滚完这一份之后能明确看出"断一下再重来"
            double cycle = textW + halfW * 1.3D;
            if (cycle < halfW * 2.4D) {
                cycle = halfW * 2.4D;
            }
            double x0 = halfW - (sec * speed) % cycle;
            while (x0 > -halfW) {
                x0 -= cycle;
            }
            for (double base = x0; base < halfW; base += cycle) {
                collectLine(gl, txt, base, yTop, fr, px, sep);
            }
        }
        if (gl.isEmpty()) {
            return;
        }
        Collections.sort(gl, PAGE_ORDER);

        // ---- 绘制：自发光三件套（关光照 / 顶 lightmap / 关雾）一个都不能少
        float[] tc = rgb(node.colText);
        // 文字牌与连线共用「线恒亮」开关：关光照 + lightmap 顶满 + 关雾，三条缺一
        // 文字就会随世界亮度变暗（夜里只剩一团模糊的暗影）。
        boolean selfLit = !NodeData.hazFlat(node.cfg);
        Gl st = Gl.take();
        boolean noLight = selfLit && GlFilm.beginNoLight();
        if (selfLit) {
            st.fullBright();
            Glsm.disableFog();
        }
        Glsm.enableBlend();
        Glsm.blendFunc(Glsm.SRC_ALPHA, Glsm.ONE_MINUS_SRC_ALPHA);
        Glsm.depthMask(false);
        // 牌面绕序跟着相机走，太阳从哪边看都可能被判成背面
        Glsm.disableCull();
        Glsm.disableAlphaTest();
        Tessellator t = Tessellator.instance;
        int curPage = Integer.MIN_VALUE;
        boolean open = false;
        // 底板：借用 GLOW 贴图**中心那一点**（UV 四个角全压在同一处，采样恒定），
        // 得到一个纯色矩形 —— 不用在同一批里关纹理，Angelica 的 GLSM 就不会因为
        // 纹理开关失配而把这一批丢掉。
        if (NodeData.textBack(node.cfg2)) {
            Minecraft.getMinecraft().getTextureManager().bindTexture(GLOW);
            if (start(t)) {
                t.setTranslation(0.0D, 0.0D, 0.0D);
                t.setColorRGBA_F(0.05F, 0.05F, 0.06F, 0.58F);
                t.setNormal(0.0F, 1.0F, 0.0F);
                double bw = halfW * 1.05D;
                double bh = halfH * 1.20D;
                fontVertex(t, cx, cy, cz, rx, rz, ux, uy, uz, -bw, bh, 0.5D, 0.5D);
                fontVertex(t, cx, cy, cz, rx, rz, ux, uy, uz, bw, bh, 0.5D, 0.5D);
                fontVertex(t, cx, cy, cz, rx, rz, ux, uy, uz, bw, -bh, 0.5D, 0.5D);
                fontVertex(t, cx, cy, cz, rx, rz, ux, uy, uz, -bw, -bh, 0.5D, 0.5D);
                finish(t);
            }
        }
        try {
            for (double[] g : gl) {
                int page = (int) g[0];
                if (page != curPage) {
                    if (open) {
                        finish(t);
                    }
                    Minecraft.getMinecraft().getTextureManager()
                            .bindTexture(page < 0 ? FONT_ASCII : unicodePage(page));
                    open = start(t);
                    if (!open) {
                        break;
                    }
                    t.setTranslation(0.0D, 0.0D, 0.0D);
                    curPage = page;
                }
                // 暗影：右下 1px 的深色。牌子常贴在亮墙上，纯亮字会糊掉。
                emitGlyph(t, g, cx, cy, cz, rx, rz, ux, uy, uz, halfW, halfH, px,
                        tc[0] * 0.12F, tc[1] * 0.12F, tc[2] * 0.12F, 0.85F,
                        px * 0.9D, -px * 0.9D);
                emitGlyph(t, g, cx, cy, cz, rx, rz, ux, uy, uz, halfW, halfH, px,
                        tc[0], tc[1], tc[2], 1.0F, 0.0D, 0.0D);
            }
        } finally {
            if (open) {
                finish(t);
            }
            st.restore();
            GlFilm.endNoLight(noLight);
        }
    }

    /** 某段文字的宽度（格）。分隔符不占位 —— 它在上下模式里只是记号。 */
    private static double lineWidth(String s, FontRenderer fr, double px, char sep) {
        double w = 0.0D;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (sep != 0 && c == sep) {
                continue;
            }
            w += charW(fr, c) * px;
        }
        return w;
    }

    /**
     * 字符宽度（<b>几何像素</b>，行高 8 的那一套）。
     *
     * <p>非 ASCII 固定 8：MC 的 unicode 页是 16×16 的格子，渲染时整体缩到 8 高，
     * 所以中文在游戏里就是 8×8 的方块字 —— 和英文同宽。按 16 算会让中文字距
     * 变成两倍、整行读不成句（离线示意抓到的）。
     *
     * <p>ASCII 用 {@code getCharWidth}：宽 0 的字符（控制符、部分扩展）按 4 兜底，
     * 否则整行会叠在一起。
     */
    private static int charW(FontRenderer fr, char c) {
        if (c < 32) {
            return 0;
        }
        if (c >= 256) {
            return 8;
        }
        int w = fr.getCharWidth(c);
        return w <= 0 ? 4 : Math.min(8, w);
    }

    /** 把一行字符摊平成「页 / 字符 / 左端 / 顶端 / 宽」，页 −1 表示 ASCII 图。 */
    private static void collectLine(List<double[]> out, String s, double xLeft, double yTop,
                                    FontRenderer fr, double px, char sep) {
        double x = xLeft;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (sep != 0 && c == sep) {
                continue;
            }
            int w = charW(fr, c);
            if (w <= 0) {
                continue;
            }
            out.add(new double[]{c < 256 ? -1 : ((c >> 8) & 0xFF), c, x, yTop, w});
            x += w * px;
        }
    }

    /** 按分隔符切段；分隔符为 0 时整串一段。空段丢掉。 */
    private static List<String> splitSegments(String txt, char sep) {
        List<String> out = new ArrayList<String>();
        if (sep == 0) {
            out.add(txt);
            return out;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < txt.length(); i++) {
            char c = txt.charAt(i);
            if (c == sep) {
                if (sb.length() > 0) {
                    out.add(sb.toString());
                    sb.setLength(0);
                }
            } else {
                sb.append(c);
            }
        }
        if (sb.length() > 0) {
            out.add(sb.toString());
        }
        if (out.isEmpty()) {
            out.add("");
        }
        return out;
    }

    /**
     * 一个字符（含牌内裁剪）。
     *
     * <p>裁剪必须在<b>本地坐标</b>里做、UV 同步插值：滚动到边缘的字符若整块丢弃，
     * 会看到字"一顿一顿"地进出；按 x 裁剪才是平滑滑出画面。
     */
    private static void emitGlyph(Tessellator t, double[] g,
                                  double cx, double cy, double cz,
                                  double rx, double rz,
                                  double ux, double uy, double uz,
                                  double halfW, double halfH, double px,
                                  float r, float gg, float b, float a,
                                  double offX, double offY) {
        char ch = (char) g[1];
        double x0 = g[2] + offX;
        double yTop = g[3] + offY;
        int w = (int) g[4];
        double x1 = x0 + w * px;
        double y0 = yTop - 8.0D * px;

        double cl = Math.max(x0, -halfW);
        double cr = Math.min(x1, halfW);
        double cb = Math.max(y0, -halfH);
        double ct = Math.min(yTop, halfH);
        if (cl >= cr || cb >= ct) {
            return;
        }
        double uA;
        double uB;
        double vA;
        double vB;
        if ((int) g[0] < 0) {
            // ascii.png：128×128，16×16 格、每格 8px
            double u0 = (ch % 16) * 8.0D / 128.0D;
            double v0 = (ch / 16) * 8.0D / 128.0D;
            uA = u0;
            uB = u0 + w / 128.0D;
            vA = v0;
            vB = v0 + 8.0D / 128.0D;
        } else {
            // unicode_page：256×256，16×16 格、每格 16px。
            // **UV 取整格**：格子 16px 对应几何 8px（MC 就是这么缩的），
            // 若按 w/256 只取半格，汉字会被裁掉右边一半。
            int cell = ch & 0xFF;
            double u0 = (cell % 16) * 16.0D / 256.0D;
            double v0 = (cell / 16) * 16.0D / 256.0D;
            uA = u0;
            uB = u0 + 16.0D / 256.0D;
            vA = v0;
            vB = v0 + 16.0D / 256.0D;
        }
        double dxs = x1 - x0;
        double dys = yTop - y0;
        double uu0 = uA + (uB - uA) * (cl - x0) / dxs;
        double uu1 = uA + (uB - uA) * (cr - x0) / dxs;
        // y 越大 v 越小（纹理 v 向下）
        double vvTop = vA + (vB - vA) * (yTop - ct) / dys;
        double vvBot = vA + (vB - vA) * (yTop - cb) / dys;

        t.setColorRGBA_F(r, gg, b, a);
        t.setNormal(0.0F, 1.0F, 0.0F);
        fontVertex(t, cx, cy, cz, rx, rz, ux, uy, uz, cl, ct, uu0, vvTop);
        fontVertex(t, cx, cy, cz, rx, rz, ux, uy, uz, cr, ct, uu1, vvTop);
        fontVertex(t, cx, cy, cz, rx, rz, ux, uy, uz, cr, cb, uu1, vvBot);
        fontVertex(t, cx, cy, cz, rx, rz, ux, uy, uz, cl, cb, uu0, vvBot);
    }

    private static void fontVertex(Tessellator t, double cx, double cy, double cz,
                                   double rx, double rz,
                                   double ux, double uy, double uz,
                                   double lx, double ly, double u, double v) {
        // right 的 y 分量恒为 0（水平），所以只看 rx/rz
        t.addVertexWithUV(cx + rx * lx + ux * ly,
                cy + uy * ly,
                cz + rz * lx + uz * ly, (float) u, (float) v);
    }

    // ---------------------------------------------------------------- 顶面印记

    /**
     * 顶面居中一块：以节点为圆心的一小方印记，<b>跟着节点走，节点之间不连</b>。
     *
     * <p>外框 B 色、内芯 A 色，两层台阶；贴在灯帽顶（0.86）上方，比灯帽小一圈 ——
     * 从上面看是"灯帽中间一块图案"，边缘那圈灯色还留着，所以灯的正常/非法状态
     * 俯视时依然能认出来。
     *
     * <p><b>这里必须用不透明方块、不能用连线那套贴图四边形</b>：`node_line` 的
     * 空白处是 alpha=0，TESR 这一遍 alpha test 开着，画出来只剩几块碎斑（0.72.2
     * 第一次实机就是这样）。方块走图集、走 `boxColored`，边缘天然是实心的。
     */
    private static void drawTopPad(TileNode node, int x, int y, int z) {
        if (BlockNode.LAMP == null) {
            return;
        }
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        Tessellator t = Tessellator.instance;
        if (!start(t)) {
            return;
        }
        // 自己算绝对坐标，不吃上一批的平移
        t.setTranslation(0.0D, 0.0D, 0.0D);
        boolean noLight = GlFilm.beginNoLight();
        try {
            float[] a = rgb(node.colA);
            float[] b = rgb(node.colB);
            int o = node.orient();
            // 白帽顶只有 1.5/16（见方 2 像素），印记必须比它再小一圈，
            // 同尺寸就是两个共面的面，远处一直闪。这里只放 1/16 的 A 色芯，
            // B 色那圈不画了 —— 尺寸再往上加就只剩碎斑。
            boxColored(t, o, x, y, z, 0.46875D, 0.53125D, 0.46875D, 0.53125D,
                    0.9375D, 0.9415D, BlockNode.LAMP, a[0], a[1], a[2]);
        } finally {
            finish(t);
            GlFilm.endNoLight(noLight);
        }
    }

    // ---------------------------------------------------------------- 连线

    private static void drawLink(TileNode node, World world, double dx, double dy, double dz, float time) {
        linkCalls++;
        TileEntity te = world.getTileEntity(node.nextX, node.nextY, node.nextZ);
        if (!(te instanceof TileNode)) {
            if (!saidLink) {
                saidLink = true;
                say("连线跳过：下一格 " + node.nextX + "," + node.nextY + "," + node.nextZ
                        + " 不是节点（" + te + "）");
            }
            return;
        }
        TileNode other = (TileNode) te;

        // 上下双线（cfg2 bit0）：基准高度 ±gap 各画一条，中间空着 —— 线槽上下沿的形。
        // 两条各自完整（图案 + 光晕），不是"把一条加粗"，所以走的是同一套 emitLink。
        if (NodeData.dual(node.cfg2)) {
            double gap = NodeData.dualGap(node.cfg2);
            emitLink(node, other, dx, dy, dz, time, gap);
            emitLink(node, other, dx, dy, dz, time, -gap);
        } else {
            emitLink(node, other, dx, dy, dz, time, 0.0D);
        }
        // 文字牌每段只有一块（双线时挂在基准高度），所以放在循环外面。
        if (NodeData.textOn(node.cfg2)) {
            drawMarquee(node, other, dx, dy, dz, time);
        }
        linkDrawn++;
    }

    /**
     * 画一段连线（<b>一条</b>）。{@code extraOff} 是双线时第二条的高度偏移，单线传 0。
     */
    private static void emitLink(TileNode node, TileNode other,
                                 double dx, double dy, double dz, float time, double extraOff) {
        double[] a = NodeData.anchor(node.orient(), node.xCoord, node.yCoord, node.zCoord);
        double[] b = NodeData.anchor(other.orient(), other.xCoord, other.yCoord, other.zCoord);
        // 0.72.15：位置档（上/中/下）+ 高度微调（cfg2，每步 1/32 格）+ 双线偏移
        double off = NodeData.posOffset(node.cfg, node.cfg2) + extraOff;
        a[1] += off;
        b[1] += off;

        Path path = new Path(route(NodeData.route(node.cfg), a, b));
        if (path.len < 0.06D) {
            if (!saidLink) {
                saidLink = true;
                say("连线跳过：路径太短 len=" + path.len);
            }
            return;
        }
        if (!saidLink) {
            saidLink = true;
            say("连线绘制：a=(" + fmt(a) + ") b=(" + fmt(b) + ") len=" + path.len
                    + " style=" + NodeData.style(node.cfg)
                    + " half=" + NodeData.lineHalf(node.cfg)
                    + " posOff=" + NodeData.posOffset(node.cfg)
                    + " route=" + NodeData.route(node.cfg)
                    + " 段数=" + path.count);
        }

        int style = NodeData.style(node.cfg);
        float half = NodeData.lineHalf(node.cfg);
        // 0.72.17：**线外不再有任何光晕**。以前这里除了线体还会再叠 1 层白芯 + 3 层
        // 软边光带（最宽 5.2 倍带宽），那是玩家看到的"莫名其妙发光"—— 尤其站在节点
        // 旁边时，整片地面被一圈圈半透明色带糊住。整段已删除，cfg 的发光档不再驱动
        // 任何额外几何，只作为**顶点色亮度乘数**（见 brightness()），不随时间变化。
        float glow = brightness(node.cfg);
        // 自发光开关（cfg bit17 反向：置位 = 不恒亮）。默认恒亮 —— 图案与文字的
        // 亮度只由顶点色决定，跟时间/天气/玩家所在亮度/雾都无关。
        boolean selfLit = !NodeData.hazFlat(node.cfg);
        float[] ca = rgb(node.colA);
        float[] cb = rgb(node.colB);
        double ox = dx - node.xCoord;
        double oy = dy - node.yCoord;
        double oz = dz - node.zCoord;

        switch (style) {
            case NodeData.STYLE_HAZARD:
                // 两种颜色现在是**互斥的两块面积**：B 用 node_hazard_b（条纹处留空），
                // A 用 node_hazard（条纹处实心）。两张图逐像素互补，合起来才是一条满带。
                //
                // 0.72.5 以前 B 是用 node_line 铺满的实底、A 只是盖上去 —— 于是把 A 的
                // 透明度拖到 0，整条线就塌成 B 的纯色，斜纹没了。玩家要的是"斜纹处透出
                // 背景"，那就只能让 B 在斜纹位置**不画**。
                //
                // **不能再靠 half × 1.02 错开**：那样只放大带宽、面心不动，
                // 两层还是同一个平面，远处照样闪。改成沿法线各让 3.2mm。
                if (node.alphaB > 0) {
                    layer(BlockNode.HAZARD_B, path, ox, oy, oz, M_SOLID, cb, null, half, glow,
                            time, SEP, node.alphaB, node.alphaB, selfLit);
                }
                if (node.alphaA > 0) {
                    layer(BlockNode.HAZARD, path, ox, oy, oz, M_SOLID, ca, null, half, glow,
                            time, SEP_OVER, node.alphaA, node.alphaA, selfLit);
                }
                break;
            case NodeData.STYLE_SEG:
                layer(BlockNode.LINE, path, ox, oy, oz, M_SEG, ca, cb, half, glow, time, SEP,
                        node.alphaA, node.alphaB, selfLit);
                break;
            case NodeData.STYLE_DASH:
                layer(BlockNode.LINE, path, ox, oy, oz, M_DASH, ca, null, half, glow, time, SEP,
                        node.alphaA, node.alphaA, selfLit);
                break;
            case NodeData.STYLE_RAIL:
                layer(BlockNode.LINE, path, ox, oy, oz, M_RAIL, ca, null, half, glow, time, SEP,
                        node.alphaA, node.alphaA, selfLit);
                break;
            case NodeData.STYLE_GLOW:
                layer(BlockNode.LINE, path, ox, oy, oz, M_SOLID, ca, null, half * 1.2F,
                        Math.max(glow, 0.92F), time, SEP, node.alphaA, node.alphaA, selfLit);
                break;
            case NodeData.STYLE_ARROW:
                layer(BlockNode.LINE, path, ox, oy, oz, M_SOLID, ca, null, half * 0.72F, glow,
                        time, SEP, node.alphaA, node.alphaA, selfLit);
                layer(BlockNode.LINE, path, ox, oy, oz, M_ARROW, cb, null, half, glow, time,
                        SEP_OVER, node.alphaB, node.alphaB, selfLit);
                break;
            default:
                break;
        }
    }

    private static void layer(IIcon icon, Path path, double ox, double oy, double oz,
                       int mode, float[] c1, float[] c2, float half, float glow, float time,
                       double sep, int alpha, int alpha2, boolean selfLit) {
        if (alpha <= 0 && alpha2 <= 0) {
            return;
        }
        if (icon == null) {
            if (!saidLayer) {
                saidLayer = true;
                say("连线图层：图标还没注册（LINE=" + BlockNode.LINE + " HAZARD="
                        + BlockNode.HAZARD + " HAZARD_B=" + BlockNode.HAZARD_B + "），线画不出来");
            }
            return;
        }
        // 0.72.19：改绑**方块图集**，不再 bindTexture 独立贴图 —— 只有走图集的 UV，
        // 光影的 specular（labPBR `_s`）才采得到，纹素才会被当成自发光。
        Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        Tessellator t = Tessellator.instance;
        if (!start(t)) {
            if (!saidLayer) {
                saidLayer = true;
                say("连线图层：开不出新批次，mode=" + mode);
            }
            return;
        }
        t.setTranslation(ox, oy, oz);
        Gl st = Gl.take();
        // 自发光三件套（受「线恒亮」开关控制，默认开）：
        //   1) 关固定管线光照 —— 否则顶点色被再乘一遍环境光；
        //   2) lightmap 顶到 240,240 —— MC 是按**玩家所在位置**设这张图的，不顶就是
        //      "白天在亮处像发光、夜里在暗处没光、换个地方又变"；
        //   3) 关雾 —— 雾按到相机的距离插值，远处那条线会被雾抹淡。
        // 三条都做，图案亮度就与时间/天气/维度/水深无关，是真正的"一直亮"。
        boolean noLight = selfLit && GlFilm.beginNoLight();
        if (selfLit) {
            st.fullBright();
            Glsm.disableFog();
        }
        // 半透明只能在 TESR 里做：ISBRH 那一路开混合是无效的。
        // 保持 depthMask 不动 —— 墙面正反两面错开 0.8mm，先画的近面写入深度，
        // 远面被深度测试挡掉，正好避免"两层叠加变亮"。
        boolean blend = alpha < NodeData.ALPHA_OPAQUE || alpha2 < NodeData.ALPHA_OPAQUE;
        if (blend) {
            Glsm.enableBlend();
            Glsm.blendFunc(Glsm.SRC_ALPHA, Glsm.ONE_MINUS_SRC_ALPHA);
        }
        float a = alpha >= NodeData.ALPHA_OPAQUE ? 1.0F : alpha / 255.0F;
        float a2 = alpha2 >= NodeData.ALPHA_OPAQUE ? 1.0F : alpha2 / 255.0F;
        try {
            switch (mode) {
                case M_SEG:
                    segBand(t, path, half, c1, c2, glow, sep, a, a2, icon);
                    break;
                case M_DASH:
                    dashBand(t, path, half, c1, glow, sep, a, icon);
                    break;
                case M_RAIL:
                    railBand(t, path, half, c1, glow, sep, a, icon);
                    break;
                case M_ARROW:
                    arrowBand(t, path, half, c1, glow, time, sep, a, icon);
                    break;
                default:
                    solidBand(t, path, half, c1, glow, sep, a, icon);
                    break;
            }
        } finally {
            // 同上：先 draw 再关混合。反过来的话 alpha<255 从来没生效过 ——
            // 顶点 alpha 只是顶点数据，混合开关才是"要不要用它"的那个开关。
            finish(t);
            st.restore();
            GlFilm.endNoLight(noLight);
        }
    }

    /** 一条素带：按折线的每一段铺，U 取累计弧长。 */
    private static void solidBand(Tessellator t, Path p, float half, float[] c, float glow,
                                  double sep, float a, IIcon icon) {
        for (int i = 0; i < p.count - 1; i++) {
            double[] p0 = p.point(i);
            double[] p1 = p.point(i + 1);
            double[] d = dir(p0, p1);
            if (d == null) {
                continue;
            }
            wall(t, p0, p1, up(d), half, (float) p.cum[i], (float) p.cum[i + 1],
                    c[0] * glow, c[1] * glow, c[2] * glow, sep, a, icon);
        }
    }

    /** 双色分段：每 4px（0.25 格）换一次颜色。 */
    private static void segBand(Tessellator t, Path p, float half, float[] c1, float[] c2,
                                float glow, double sep, float a1, float a2, IIcon icon) {
        double step = 0.25D;
        int k = 0;
        for (double s0 = 0.0D; s0 < p.len - 1e-6D; s0 += step, k++) {
            double s1 = Math.min(p.len, s0 + step);
            double[] p0 = p.at(s0);
            double[] p1 = p.at(s1);
            double[] d = dir(p0, p1);
            if (d == null) {
                continue;
            }
            boolean first = (k & 1) == 0;
            float[] c = first ? c1 : c2;
            wall(t, p0, p1, up(d), half, (float) s0, (float) s1,
                    c[0] * glow, c[1] * glow, c[2] * glow, sep, first ? a1 : a2, icon);
        }
    }

    /** 虚线段：6px 实 / 6px 空（0.375 格），纯几何断开，不用贴图透明。 */
    private static void dashBand(Tessellator t, Path p, float half, float[] c, float glow,
                                 double sep, float a, IIcon icon) {
        double period = 0.75D;
        for (double s0 = 0.0D; s0 < p.len - 1e-6D; s0 += period) {
            double s1 = Math.min(p.len, s0 + period * 0.5D);
            double[] p0 = p.at(s0);
            double[] p1 = p.at(s1);
            double[] d = dir(p0, p1);
            if (d == null) {
                continue;
            }
            wall(t, p0, p1, up(d), half, (float) s0, (float) s1,
                    c[0] * glow, c[1] * glow, c[2] * glow, sep, a, icon);
        }
    }

    /** 双轨：两条细线，**上下**分开（墙面是竖直的，所以沿竖直方向错开才看得出来）。 */
    private static void railBand(Tessellator t, Path p, float half, float[] c, float glow,
                                 double sep, float a, IIcon icon) {
        float thin = Math.max(0.012F, half * 0.34F);
        float gap = Math.max(0.05F, half * 1.5F);
        float r = c[0] * glow;
        float g = c[1] * glow;
        float b = c[2] * glow;
        for (int i = 0; i < p.count - 1; i++) {
            double[] p0 = p.point(i);
            double[] p1 = p.point(i + 1);
            double[] d = dir(p0, p1);
            if (d == null) {
                continue;
            }
            double[] h = up(d);
            for (int k = -1; k <= 1; k += 2) {
                double[] q0 = shift(p0, h, gap * k);
                double[] q1 = shift(p1, h, gap * k);
                // 0.72.19：U 原来写死 0 → 累计弧长，等于把整张贴图从头到尾拉一遍。
                // 收窄成"本段弧长"后与其它线型一致，自发光纹素也跟着按格重复。
                wall(t, q0, q1, h, thin, (float) p.cum[i], (float) p.cum[i + 1],
                        r, g, b, sep, a, icon);
            }
        }
    }

    /** 箭头流向：A 色底带 + B 色人字纹，纹样随时间沿弧长平移。 */
    private static void arrowBand(Tessellator t, Path p, float half, float[] c, float glow,
                                  float time, double sep, float a, IIcon icon) {
        double period = 0.75D;
        double phase = ((time / 20.0D) * 0.8D) % period;
        float r = c[0] * glow;
        float g = c[1] * glow;
        float b = c[2] * glow;
        float w = Math.max(0.012F, half * 0.4F);
        float hgt = icon.getMaxV() - icon.getMinV();
        for (double s = phase; s < p.len; s += period) {
            double[] q = p.at(s);
            double[] d = p.dirAt(s);
            if (d == null) {
                continue;
            }
            double[] h = up(d);
            double[] tip = shift(q, d, 0.06D);
            double[] l = shift(shift(q, d, -0.09D), h, half);
            double[] rr = shift(shift(q, d, -0.09D), h, -half);
            // 人字纹只吃顶点色（LINE 是纯白遮罩）。U 取满一个图标的宽度，
            // V 取带宽 —— 换算方式和墙一致，进图集后不会变形。
            float u0 = icon.getMinU();
            float u1 = icon.getMaxU();
            float v0 = icon.getMinV();
            float v1 = icon.getMinV() + 2.0F * w * UV_K * hgt;
            quad(t, l, tip, h[0] * w, h[1] * w, h[2] * w, u0, u1, v0, v1, r, g, b, sep, a);
            quad(t, rr, tip, h[0] * w, h[1] * w, h[2] * w, u0, u1, v0, v1, r, g, b, sep, a);
        }
    }

    /**
     * 线体/图案的**亮度档**（cfg bit12-13）→ 顶点色乘数。
     *
     * <p>0.72.17 起这个档位的含义完全变了：以前它驱动"向外散开的光晕"、还会呼吸/脉冲，
     * 现在只乘一次顶点色，<b>不随时间变化、不产生任何额外几何</b>。
     * 线之所以"夜里也亮"，靠的是 {@code layer()} 里的自发光三件套
     * （关光照 / lightmap 顶满 / 关雾），跟这个档位无关 —— 档位只是"灯管更白一点"。
     *
     * <p>乘数取 &gt;1 时颜色会向白饱和：0.2 的深色乘 1.55 是 0.31（变亮但仍深），
     * 0.8 的亮色乘 1.55 才逼近白。所以高档在深色图案上只提亮、不洗色。
     */
    private static float brightness(int cfg) {
        switch (NodeData.glow(cfg)) {
            case NodeData.GLOW_ON:
                return 1.15F;
            case NodeData.GLOW_BREATH:
                return 1.32F;
            case NodeData.GLOW_PULSE:
                return 1.55F;
            default:
                return 1.0F;
        }
    }

    // ---------------------------------------------------------------- 走线

    /**
     * 两锚点之间求折线。
     * <ul>
     *   <li>直连：一条线，异形模式下自然带俯仰角。</li>
     *   <li>直角：先沿水平主导轴、再沿另一水平轴、最后竖直 —— 三段都是正交折线。</li>
     *   <li>悬垂：二次贝塞尔，下垂量 = min(0.25, 0.12 × 跨距)，16 段。</li>
     * </ul>
     */
    private static double[][] route(int mode, double[] a, double[] b) {
        if (mode == NodeData.ROUTE_ELBOW) {
            double dx = b[0] - a[0];
            double dz = b[2] - a[2];
            if (Math.abs(dx) >= Math.abs(dz)) {
                return new double[][]{
                        {a[0], a[1], a[2]},
                        {b[0], a[1], a[2]},
                        {b[0], a[1], b[2]},
                        {b[0], b[1], b[2]}
                };
            }
            return new double[][]{
                    {a[0], a[1], a[2]},
                    {a[0], a[1], b[2]},
                    {b[0], a[1], b[2]},
                    {b[0], b[1], b[2]}
            };
        }
        if (mode == NodeData.ROUTE_SAG) {
            double dx = b[0] - a[0];
            double dy = b[1] - a[1];
            double dz = b[2] - a[2];
            double span = Math.sqrt(dx * dx + dy * dy + dz * dz);
            double sag = Math.min(0.25D, 0.12D * span);
            double cx = (a[0] + b[0]) * 0.5D;
            double cy = (a[1] + b[1]) * 0.5D - sag;
            double cz = (a[2] + b[2]) * 0.5D;
            int steps = 16;
            double[][] out = new double[steps + 1][];
            for (int i = 0; i <= steps; i++) {
                double t = i / (double) steps;
                double u = 1.0D - t;
                out[i] = new double[]{
                        u * u * a[0] + 2.0D * u * t * cx + t * t * b[0],
                        u * u * a[1] + 2.0D * u * t * cy + t * t * b[1],
                        u * u * a[2] + 2.0D * u * t * cz + t * t * b[2]
                };
            }
            return out;
        }
        return new double[][]{{a[0], a[1], a[2]}, {b[0], b[1], b[2]}};
    }

    /** 折线 + 累计弧长。所有线型都按这里的 s 铺 UV / 切段。 */
    private static final class Path {
        final int count;
        final double[] px;
        final double[] py;
        final double[] pz;
        final double[] cum;
        final double len;

        Path(double[][] pts) {
            count = pts.length;
            px = new double[count];
            py = new double[count];
            pz = new double[count];
            cum = new double[count];
            for (int i = 0; i < count; i++) {
                px[i] = pts[i][0];
                py[i] = pts[i][1];
                pz[i] = pts[i][2];
                if (i > 0) {
                    double dx = px[i] - px[i - 1];
                    double dy = py[i] - py[i - 1];
                    double dz = pz[i] - pz[i - 1];
                    cum[i] = cum[i - 1] + Math.sqrt(dx * dx + dy * dy + dz * dz);
                }
            }
            len = count == 0 ? 0.0D : cum[count - 1];
        }

        double[] point(int i) {
            return new double[]{px[i], py[i], pz[i]};
        }

        double[] at(double s) {
            if (count == 0) {
                return new double[]{0, 0, 0};
            }
            if (count == 1 || s <= 0.0D) {
                return point(0);
            }
            if (s >= len) {
                return point(count - 1);
            }
            int i = 0;
            while (i < count - 2 && cum[i + 1] < s) {
                i++;
            }
            double seg = cum[i + 1] - cum[i];
            double f = seg < 1e-9D ? 0.0D : (s - cum[i]) / seg;
            return new double[]{
                    px[i] + (px[i + 1] - px[i]) * f,
                    py[i] + (py[i + 1] - py[i]) * f,
                    pz[i] + (pz[i + 1] - pz[i]) * f
            };
        }

        double[] dirAt(double s) {
            double[] a = at(Math.max(0.0D, s - 0.01D));
            double[] b = at(Math.min(len, s + 0.01D));
            return dir(a, b);
        }
    }

    // ---------------------------------------------------------------- 序号牌

    private static void drawPlate(TileNode node, double dx, double dy, double dz) {
        int o = node.orient();
        double[] c = NodeData.anchor(o, node.xCoord, node.yCoord, node.zCoord);
        c[0] += NodeData.W[o][0] * 0.16D;
        c[1] += NodeData.W[o][1] * 0.16D;
        c[2] += NodeData.W[o][2] * 0.16D;
        RenderManager rm = RenderManager.instance;
        double fx = rm.viewerPosX - c[0];
        double fy = rm.viewerPosY - c[1];
        double fz = rm.viewerPosZ - c[2];
        double fl = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (fl < 0.4D) {
            return;
        }
        fx /= fl;
        fy /= fl;
        fz /= fl;
        // right = (-fz, 0, fx)；直视上下时退化，退回世界 X 轴
        double rx = -fz;
        double rz = fx;
        double rl = Math.sqrt(rx * rx + rz * rz);
        if (rl < 1e-4D) {
            rx = 1.0D;
            rz = 0.0D;
            rl = 1.0D;
        }
        rx /= rl;
        rz /= rl;
        double ry = 0.0D;
        // up = right × forward
        double ux = ry * fz - rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy - ry * fx;
        double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (ul < 1e-4D) {
            return;
        }
        ux /= ul;
        uy /= ul;
        uz /= ul;

        // 往相机方向挪一点，避免和头部共面闪
        double[] orig = {c[0] + fx * 0.012D, c[1] + fy * 0.012D, c[2] + fz * 0.012D};
        double[] r = {rx, ry, rz};
        double[] u = {ux, uy, uz};

        Tessellator t = Tessellator.instance;
        Minecraft.getMinecraft().getTextureManager().bindTexture(SOLID);
        if (!start(t)) {
            return;
        }
        t.setTranslation(dx - node.xCoord, dy - node.yCoord, dz - node.zCoord);
        boolean noLight = GlFilm.beginNoLight();
        try {
            bbQuad(t, orig, r, u, -0.125D, -0.078D, 0.125D, 0.078D, 0.06F, 0.06F, 0.06F);
            int seq = node.seq;
            if (seq < 1) {
                seq = 1;
            }
            if (seq > 99) {
                seq = 99;
            }
            String s = String.valueOf(seq);
            double dw = 0.072D;
            double dh = 0.106D;
            double gap = 0.026D;
            double total = s.length() * dw + (s.length() - 1) * gap;
            double x0 = -total * 0.5D;
            for (int i = 0; i < s.length(); i++) {
                digit(t, orig, r, u, s.charAt(i) - '0', x0 + i * (dw + gap), -dh * 0.5D,
                        dw, dh);
            }
        } finally {
            GlFilm.endNoLight(noLight);
            finish(t);
        }
    }

    private static void digit(Tessellator t, double[] o, double[] r, double[] u,
                              int d, double x, double y, double w, double h) {
        int m = DIGIT[d < 0 || d > 9 ? 0 : d];
        double th = w * 0.2D;
        float cr = 0.90F;
        float cg = 0.92F;
        float cb = 0.90F;
        segRect(t, o, r, u, m, 0, x, y + h - th, x + w, y + h, cr, cg, cb);
        segRect(t, o, r, u, m, 1, x, y + h * 0.5D, x + th, y + h, cr, cg, cb);
        segRect(t, o, r, u, m, 2, x + w - th, y + h * 0.5D, x + w, y + h, cr, cg, cb);
        segRect(t, o, r, u, m, 3, x, y + h * 0.5D - th * 0.5D, x + w, y + h * 0.5D + th * 0.5D,
                cr, cg, cb);
        segRect(t, o, r, u, m, 4, x, y, x + th, y + h * 0.5D, cr, cg, cb);
        segRect(t, o, r, u, m, 5, x + w - th, y, x + w, y + h * 0.5D, cr, cg, cb);
        segRect(t, o, r, u, m, 6, x, y, x + w, y + th, cr, cg, cb);
    }

    private static void segRect(Tessellator t, double[] o, double[] r, double[] u,
                                int mask, int bit, double x0, double y0, double x1, double y1,
                                float cr, float cg, float cb) {
        if ((mask & (1 << bit)) == 0) {
            return;
        }
        bbQuad(t, o, r, u, x0, y0, x1, y1, cr, cg, cb);
    }

    /** 面向相机的四边形（billboard）。 */
    private static void bbQuad(Tessellator t, double[] o, double[] r, double[] u,
                               double x0, double y0, double x1, double y1,
                               float cr, float cg, float cb) {
        t.setColorOpaque_F(cr, cg, cb);
        bb(t, o, r, u, x0, y0, 0.0F, 0.0F);
        bb(t, o, r, u, x1, y0, 1.0F, 0.0F);
        bb(t, o, r, u, x1, y1, 1.0F, 1.0F);
        bb(t, o, r, u, x0, y1, 0.0F, 1.0F);
    }

    private static void bb(Tessellator t, double[] o, double[] r, double[] u,
                           double x, double y, float tu, float tv) {
        t.addVertexWithUV(
                o[0] + r[0] * x + u[0] * y,
                o[1] + r[1] * x + u[1] * y,
                o[2] + r[2] * x + u[2] * y,
                tu, tv);
    }

    // ---------------------------------------------------------------- 高亮 / 插入锚点

    private static void drawOutline(TileNode node, double dx, double dy, double dz) {
        double[] b = NodeData.aabb(node.orient(), node.xCoord, node.yCoord, node.zCoord);
        double e = 0.02D;
        double x0 = node.xCoord + b[0] - e;
        double y0 = node.yCoord + b[1] - e;
        double z0 = node.zCoord + b[2] - e;
        double x1 = node.xCoord + b[3] + e;
        double y1 = node.yCoord + b[4] + e;
        double z1 = node.zCoord + b[5] + e;

        Tessellator t = Tessellator.instance;
        Minecraft.getMinecraft().getTextureManager().bindTexture(SOLID);
        if (!start(t)) {
            return;
        }
        t.setTranslation(dx - node.xCoord, dy - node.yCoord, dz - node.zCoord);
        boolean noLight = GlFilm.beginNoLight();
        try {
            float[] c = {0.62F, 1.0F, 0.92F};
            float w = 0.012F;
            double[][] p = {
                    {x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1},
                    {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}
            };
            int[][] e2 = {
                    {0, 1}, {1, 2}, {2, 3}, {3, 0},
                    {4, 5}, {5, 6}, {6, 7}, {7, 4},
                    {0, 4}, {1, 5}, {2, 6}, {3, 7}
            };
            for (int[] edge : e2) {
                edge(t, p[edge[0]], p[edge[1]], w, c);
            }
        } finally {
            GlFilm.endNoLight(noLight);
            finish(t);
        }
    }

    /** 插入锚点：头灯外两圈紫环（两个平面各一圈，侧看也看得见）。 */
    private static void drawAnchorRing(TileNode node, double dx, double dy, double dz) {
        int o = node.orient();
        double[] a = NodeData.anchor(o, node.xCoord, node.yCoord, node.zCoord);
        Tessellator t = Tessellator.instance;
        Minecraft.getMinecraft().getTextureManager().bindTexture(SOLID);
        if (!start(t)) {
            return;
        }
        t.setTranslation(dx - node.xCoord, dy - node.yCoord, dz - node.zCoord);
        boolean noLight = GlFilm.beginNoLight();
        try {
            float r = 0.88F;
            float g = 0.52F;
            float b = 1.0F;
            ring(t, a, o, 0, 1, r, g, b);
            ring(t, a, o, 0, 2, r, g, b);
        } finally {
            GlFilm.endNoLight(noLight);
            finish(t);
        }
    }

    private static void ring(Tessellator t, double[] c, int o, int ai, int bi,
                             float r, float g, float b) {
        int seg = 18;
        double rad = 0.40D;
        double th = 0.018D;
        // 环所在的平面由两根基向量张成：0=U 1=V 2=W。
        // 两圈（U/V 与 U/W）互相垂直，从哪个方向看都能看见紫环。
        double[] e1 = axis(o, ai);
        double[] e2 = axis(o, bi);
        for (int i = 0; i < seg; i++) {
            double t0 = i * Math.PI * 2.0D / seg;
            double t1 = (i + 1) * Math.PI * 2.0D / seg;
            double[] p0 = {
                    c[0] + (e1[0] * Math.cos(t0) + e2[0] * Math.sin(t0)) * rad,
                    c[1] + (e1[1] * Math.cos(t0) + e2[1] * Math.sin(t0)) * rad,
                    c[2] + (e1[2] * Math.cos(t0) + e2[2] * Math.sin(t0)) * rad
            };
            double[] p1 = {
                    c[0] + (e1[0] * Math.cos(t1) + e2[0] * Math.sin(t1)) * rad,
                    c[1] + (e1[1] * Math.cos(t1) + e2[1] * Math.sin(t1)) * rad,
                    c[2] + (e1[2] * Math.cos(t1) + e2[2] * Math.sin(t1)) * rad
            };
            double[] d = dir(p0, p1);
            if (d == null) {
                continue;
            }
            double[] s = side(d);
            ribbon(t, p0, p1, s, cross(d, s), (float) th, 0.0F, 1.0F, r, g, b, 1.0F);
        }
    }

    private static double[] axis(int o, int k) {
        if (k == 0) {
            return new double[]{NodeData.U[o][0], NodeData.U[o][1], NodeData.U[o][2]};
        }
        if (k == 1) {
            return new double[]{NodeData.V[o][0], NodeData.V[o][1], NodeData.V[o][2]};
        }
        return new double[]{NodeData.W[o][0], NodeData.W[o][1], NodeData.W[o][2]};
    }

    // ---------------------------------------------------------------- 几何工具

    private static String fmt(double[] v) {
        return String.format("%.3f,%.3f,%.3f", v[0], v[1], v[2]);
    }

    private static float[] rgb(int c) {
        return new float[]{((c >> 16) & 0xFF) / 255.0F, ((c >> 8) & 0xFF) / 255.0F,
                (c & 0xFF) / 255.0F};
    }

    private static double[] dir(double[] a, double[] b) {
        double dx = b[0] - a[0];
        double dy = b[1] - a[1];
        double dz = b[2] - a[2];
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-6D) {
            return null;
        }
        return new double[]{dx / len, dy / len, dz / len};
    }

    /** 与方向垂直的一个横向单位向量。 */
    private static double[] side(double[] d) {
        double ux = 0.0D;
        double uy = 1.0D;
        double uz = 0.0D;
        if (Math.abs(d[1]) > 0.985D) {
            ux = 1.0D;
            uy = 0.0D;
        }
        double[] s = cross(d, new double[]{ux, uy, uz});
        double l = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
        if (l < 1e-6D) {
            return new double[]{1, 0, 0};
        }
        return new double[]{s[0] / l, s[1] / l, s[2] / l};
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{
                a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]
        };
    }

    /**
     * 连线的竖直方向：同时垂直于走向、又是竖直的。
     *
     * <p>带宽沿它展开 → 节点之间是一面墙（0.72.2 起的观感）。原来是沿
     * {@link #side} 展开，那是水平方向，画出来是一条平铺在顶上的带；
     * 两者都画就是"侧面一片 + 顶面一片"。
     */
    private static double[] up(double[] d) {
        return cross(d, side(d));
    }

    private static double[] shift(double[] p, double[] v, double k) {
        return new double[]{p[0] + v[0] * k, p[1] + v[1] * k, p[2] + v[2] * k};
    }

    /** 直线段上的插值：{@code k=0} 取 a，{@code k=1} 取 b。给 {@link #wall} 切段用。 */
    private static double[] lerp(double[] a, double[] b, double k) {
        return new double[]{
                a[0] + (b[0] - a[0]) * k,
                a[1] + (b[1] - a[1]) * k,
                a[2] + (b[2] - a[2]) * k
        };
    }

    /**
     * 一片带子：水平、竖直各一片 —— <b>只给锚点环这类要体积感的地方用</b>。
     *
     * <p>连线<b>不要</b>走这里：那样节点之间会同时出现一面竖直的墙和一条水平铺在
     * 顶上的带（0.72.1 及以前就是这个观感）。连线一律走 {@link #wall}。
     */
    private static void ribbon(Tessellator t, double[] p0, double[] p1, double[] s, double[] h,
                               float half, float u0, float u1, float r, float g, float b,
                               float a) {
        float v1 = 2.0F * half * UV_K;
        quad(t, p0, p1, s[0] * half, s[1] * half, s[2] * half,
                u0 * UV_K, u1 * UV_K, 0.0F, v1, r, g, b, SEP, a);
        quad(t, p0, p1, h[0] * half, h[1] * half, h[2] * half,
                u0 * UV_K, u1 * UV_K, 0.0F, v1, r, g, b, SEP, a);
    }

    /**
     * 连线的墙面：只沿 h（竖直）展开一片。
     *
     * <p>{@code sep} 是这片墙**正反两个朝向各自离中轴的距离**。两个朝向的顶点位置
     * 原来是完全相同的：开背面剔除时只会画其中一个、看着没事，但光影管线里有些 pass
     * 会关掉剔除，那时两面共面就开始闪。错开 0.8mm 两边都不闪，肉眼看不出偏移。
     *
     * <h3>0.72.19：为什么必须按格切段</h3>
     * 贴图从"独立 {@code bindTexture}"改成"方块图集里的一个图标"后，U 不再是
     * {@code 0..∞} 的自由坐标 —— 图集里的图只能取 {@code [minU, maxU]} 这一小段，
     * 越界就采到隔壁方块的图。而连线是按**世界弧长**铺 U 的，一条 6 格长的线会
     * 直接跨 6 张图。
     *
     * <p>所以这里按整数边界切段：每段的 U 跨度不超过 1，段内 {@code ta..tb} 始终
     * 落在 {@code [0,1]}，映射进图标后既连续又不越界。切段点正好是贴图重复的
     * 接缝（{@code UV_UNIT=1} 时 1 格 = 一张图），几何共面、位置无偏移，
     * 所以<b>看不出任何接缝</b>，只是顶点数按格数线性增加。
     */
    private static void wall(Tessellator t, double[] p0, double[] p1, double[] h,
                             float half, float u0, float u1,
                             float r, float g, float b, double sep, float a, IIcon icon) {
        double s0 = u0 * UV_K;
        double s1 = u1 * UV_K;
        double span = s1 - s0;
        if (span <= 1e-6D) {
            return;
        }
        float wave = icon.getMaxU() - icon.getMinU();
        float hgt = icon.getMaxV() - icon.getMinV();
        // V 跨度 = 墙高（2×half 格）换算成 UV，和 U 用同一个尺度 → 图案不变形
        float v0 = icon.getMinV();
        float v1 = icon.getMinV() + 2.0F * half * UV_K * hgt;
        double s = s0;
        while (s < s1 - 1e-6D) {
            double e = Math.min(s1, Math.floor(s + 1e-9D) + 1.0D);
            if (e <= s + 1e-9D) {
                e = Math.min(s1, s + 1.0D);
            }
            double f0 = (s - s0) / span;
            double f1 = (e - s0) / span;
            double[] q0 = f0 <= 0.0D ? p0 : lerp(p0, p1, f0);
            double[] q1 = f1 >= 1.0D ? p1 : lerp(p0, p1, f1);
            float ta = (float) (s - Math.floor(s + 1e-9D));
            if (ta < 0.0F) {
                ta = 0.0F;
            }
            float tb = (float) Math.min(1.0D, ta + (e - s));
            quad(t, q0, q1, h[0] * half, h[1] * half, h[2] * half,
                    icon.getMinU() + ta * wave, icon.getMinU() + tb * wave, v0, v1,
                    r, g, b, sep, a);
            s = e;
        }
    }

    private static void quad(Tessellator t, double[] p0, double[] p1,
                             double ox, double oy, double oz,
                             float u0, float u1, float v0, float v1,
                             float r, float g, float b, double sep, float a) {
        double ax0 = p0[0] - ox, ay0 = p0[1] - oy, az0 = p0[2] - oz;
        double ax1 = p0[0] + ox, ay1 = p0[1] + oy, az1 = p0[2] + oz;
        double bx0 = p1[0] - ox, by0 = p1[1] - oy, bz0 = p1[2] - oz;
        double bx1 = p1[0] + ox, by1 = p1[1] + oy, bz1 = p1[2] + oz;
        // 法线 = 带宽方向 × 走向，两片朝向相反。不设就是 (0,0,0) → 被光照乘成黑。
        double dx = p1[0] - p0[0];
        double dy = p1[1] - p0[1];
        double dz = p1[2] - p0[2];
        double nx = oy * dz - oz * dy;
        double ny = oz * dx - ox * dz;
        double nz = ox * dy - oy * dx;
        double nl = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (nl < 1e-9D) {
            nx = 0.0D;
            ny = 1.0D;
            nz = 0.0D;
        } else {
            nx /= nl;
            ny /= nl;
            nz /= nl;
        }
        double sx = nx * sep, sy = ny * sep, sz = nz * sep;
        t.setColorRGBA_F(r, g, b, a);
        t.setNormal((float) nx, (float) ny, (float) nz);
        t.addVertexWithUV(ax0 + sx, ay0 + sy, az0 + sz, u0, v0);
        t.addVertexWithUV(ax1 + sx, ay1 + sy, az1 + sz, u0, v1);
        t.addVertexWithUV(bx1 + sx, by1 + sy, bz1 + sz, u1, v1);
        t.addVertexWithUV(bx0 + sx, by0 + sy, bz0 + sz, u1, v0);
        t.setNormal((float) -nx, (float) -ny, (float) -nz);
        t.addVertexWithUV(bx0 - sx, by0 - sy, bz0 - sz, u1, v0);
        t.addVertexWithUV(bx1 - sx, by1 - sy, bz1 - sz, u1, v1);
        t.addVertexWithUV(ax1 - sx, ay1 - sy, az1 - sz, u0, v1);
        t.addVertexWithUV(ax0 - sx, ay0 - sy, az0 - sz, u0, v0);
    }

    private static void edge(Tessellator t, double[] p0, double[] p1, float w, float[] c) {
        double[] d = dir(p0, p1);
        if (d == null) {
            return;
        }
        double[] s = side(d);
        ribbon(t, p0, p1, s, cross(d, s), w, 0.0F, 1.0F, c[0], c[1], c[2], 1.0F);
    }

    // ---------------------------------------------------------------- 盒子

    /**
     * 一片任意四边形（局部 u/v/w 坐标）。法线<b>自动朝外</b>。
     *
     * <p>{@code cu/cv/cw} 是这块几何的体心：算完叉积后与「面心 − 体心」点乘，
     * 反向就整片翻过来。这样上面摆顶点不用逐面推绕序 —— 45° 斜面的绕序
     * 靠手推太容易出错，而错了就是"那一面看不见"。
     */
    private static void poly4(Tessellator t, int o, int bx, int by, int bz,
                              double cu, double cv, double cw,
                              double u0, double v0, double w0,
                              double u1, double v1, double w1,
                              double u2, double v2, double w2,
                              double u3, double v3, double w3,
                              float minU, float minV, float maxU, float maxV,
                              float r, float g, float b) {
        double nu = (v1 - v0) * (w2 - w0) - (w1 - w0) * (v2 - v0);
        double nv = (w1 - w0) * (u2 - u0) - (u1 - u0) * (w2 - w0);
        double nw = (u1 - u0) * (v2 - v0) - (v1 - v0) * (u2 - u0);
        double fu = (u0 + u1 + u2 + u3) * 0.25D - cu;
        double fv = (v0 + v1 + v2 + v3) * 0.25D - cv;
        double fw = (w0 + w1 + w2 + w3) * 0.25D - cw;
        if (nu * fu + nv * fv + nw * fw < 0.0D) {
            double tu = u1, tv = v1, tw = w1;
            u1 = u3; v1 = v3; w1 = w3;
            u3 = tu; v3 = tv; w3 = tw;
            nu = -nu; nv = -nv; nw = -nw;
        }
        nrmLocal(t, o, nu, nv, nw);
        t.setColorOpaque_F(r, g, b);
        add(t, o, bx, by, bz, u0, v0, w0, minU, maxV);
        add(t, o, bx, by, bz, u1, v1, w1, maxU, maxV);
        add(t, o, bx, by, bz, u2, v2, w2, maxU, minV);
        add(t, o, bx, by, bz, u3, v3, w3, minU, minV);
    }

    /** 把局部 (u,v,w) 方向转成世界法线并归一化。 */
    private static void nrmLocal(Tessellator t, int o, double nu, double nv, double nw) {
        double nx = NodeData.U[o][0] * nu + NodeData.V[o][0] * nv + NodeData.W[o][0] * nw;
        double ny = NodeData.U[o][1] * nu + NodeData.V[o][1] * nv + NodeData.W[o][1] * nw;
        double nz = NodeData.U[o][2] * nu + NodeData.V[o][2] * nv + NodeData.W[o][2] * nw;
        double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1e-9D) {
            nx = 0.0D;
            ny = 0.0D;
            nz = 1.0D;
        } else {
            nx /= len;
            ny /= len;
            nz /= len;
        }
        t.setNormal((float) nx, (float) ny, (float) nz);
    }

    /**
     * 截头方锥：底面 (u0..u1, v0..v1) 在 w0，顶面 (u0t..u1t, v0t..v1t) 在 w1。
     * 四个侧面 + 顶面，不画底面（被下面那段挡住）。
     *
     * <p>inset 与高度相等时四条棱正好是 45° —— 本模型的"斜切收口"全靠它。
     */
    private static void frustum(Tessellator t, int o, int bx, int by, int bz,
                                double u0, double v0, double u1, double v1, double w0,
                                double u0t, double v0t, double u1t, double v1t, double w1,
                                IIcon icon, float r, float g, float b) {
        float minU = icon.getMinU();
        float maxU = icon.getMaxU();
        float minV = icon.getMinV();
        float maxV = icon.getMaxV();
        double cu = (u0 + u1 + u0t + u1t) * 0.25D;
        double cv = (v0 + v1 + v0t + v1t) * 0.25D;
        double cw = (w0 + w1) * 0.5D;
        // v1 侧
        poly4(t, o, bx, by, bz, cu, cv, cw,
                u0, v1, w0, u1, v1, w0, u1t, v1t, w1, u0t, v1t, w1,
                minU, minV, maxU, maxV, r, g, b);
        // v0 侧
        poly4(t, o, bx, by, bz, cu, cv, cw,
                u1, v0, w0, u0, v0, w0, u0t, v0t, w1, u1t, v0t, w1,
                minU, minV, maxU, maxV, r * 0.85F, g * 0.85F, b * 0.85F);
        // u1 侧
        poly4(t, o, bx, by, bz, cu, cv, cw,
                u1, v1, w0, u1, v0, w0, u1t, v0t, w1, u1t, v1t, w1,
                minU, minV, maxU, maxV, r * 0.92F, g * 0.92F, b * 0.92F);
        // u0 侧
        poly4(t, o, bx, by, bz, cu, cv, cw,
                u0, v0, w0, u0, v1, w0, u0t, v1t, w1, u0t, v0t, w1,
                minU, minV, maxU, maxV, r * 0.92F, g * 0.92F, b * 0.92F);
        // 顶面（朝 +w）
        poly4(t, o, bx, by, bz, cu, cv, cw,
                u0t, v0t, w1, u1t, v0t, w1, u1t, v1t, w1, u0t, v1t, w1,
                minU, minV, maxU, maxV, r * 1.02F, g * 1.02F, b * 1.02F);
    }

    private static void box(Tessellator t, int o, int bx, int by, int bz,
                            double u0, double u1, double v0, double v1, double w0, double w1,
                            IIcon icon, float light) {
        boxColored(t, o, bx, by, bz, u0, u1, v0, v1, w0, w1, icon, light, light, light);
    }

    private static void boxColored(Tessellator t, int o, int bx, int by, int bz,
                                   double u0, double u1, double v0, double v1, double w0, double w1,
                                   IIcon icon, float r, float g, float b) {
        boxColoredA(t, o, bx, by, bz, u0, u1, v0, v1, w0, w1, icon, r, g, b, 1.0F);
    }

    /**
     * 带顶点 alpha 的盒子 —— 只给「加法辉光层」用（0.72.6）。
     *
     * <p>为什么非要可变 alpha：加法混合要的是 {@code 颜色 × alpha}。把颜色本身乘小
     * 在"混合被关掉"的管线里（光影的 gbuffer 有可能关掉 blend）会变成**覆盖**，
     * 那一层就把灯环盖成暗色 —— 反而更糟。改成"颜色不变、alpha 就是强度"，
     * 混合被关时最多是写成原色（更亮），不会把东西压暗。
     */
    private static void boxColoredA(Tessellator t, int o, int bx, int by, int bz,
                                    double u0, double u1, double v0, double v1,
                                    double w0, double w1,
                                    IIcon icon, float r, float g, float b, float a) {
        float minU = icon.getMinU();
        float maxU = icon.getMaxU();
        float minV = icon.getMinV();
        float maxV = icon.getMaxV();

        // +w（朝外）
        axNormal(t, o, 2, 1.0D);
        face(t, o, bx, by, bz, u0, v0, w1, u1, v0, w1, u1, v1, w1, u0, v1, w1,
                minU, minV, maxU, maxV, r, g, b, a);
        // -w
        axNormal(t, o, 2, -1.0D);
        face(t, o, bx, by, bz, u0, v1, w0, u1, v1, w0, u1, v0, w0, u0, v0, w0,
                minU, minV, maxU, maxV, r * 0.62F, g * 0.62F, b * 0.62F, a);
        // +u
        axNormal(t, o, 0, 1.0D);
        face(t, o, bx, by, bz, u1, v0, w0, u1, v1, w0, u1, v1, w1, u1, v0, w1,
                minU, minV, maxU, maxV, r * 0.85F, g * 0.85F, b * 0.85F, a);
        // -u
        axNormal(t, o, 0, -1.0D);
        face(t, o, bx, by, bz, u0, v0, w1, u0, v1, w1, u0, v1, w0, u0, v0, w0,
                minU, minV, maxU, maxV, r * 0.85F, g * 0.85F, b * 0.85F, a);
        // +v（绕序必须让叉积落在 +v，否则背剔 —— 这两面初版就反了，
        // 表现是"顶上那一面看不见"，其它四面正常）
        axNormal(t, o, 1, 1.0D);
        face(t, o, bx, by, bz, u0, v1, w0, u0, v1, w1, u1, v1, w1, u1, v1, w0,
                minU, minV, maxU, maxV, r * 0.78F, g * 0.78F, b * 0.78F, a);
        // -v
        axNormal(t, o, 1, -1.0D);
        face(t, o, bx, by, bz, u0, v0, w1, u0, v0, w0, u1, v0, w0, u1, v0, w1,
                minU, minV, maxU, maxV, r * 0.70F, g * 0.70F, b * 0.70F, a);
    }

    /**
     * 给接下来那一面设外法线。
     *
     * <h3>为什么非设不可</h3>
     * 顶点法线不设时是 {@code (0,0,0)}。lwjgl3 的 compat 上下文里
     * {@code GL_LIGHTING} 是废弃枚举、关不掉（见 {@code GlFilm.beginNoLight}），
     * 于是顶点颜色还要过一遍 {@code 漫反射 = dot(法线, 光向)} —— 法线是零向量，
     * 结果是 0：<b>整块乘成纯黑</b>。贴图、UV、颜色都正常，画面上却什么都没有，
     * 这正是 0.72 第一次实机"放了四个节点什么都看不见"的原因。
     * dev 实例（lwjgl2）能真的关掉光照，所以这个错在那边复现不出来。
     */
    private static void axNormal(Tessellator t, int o, int axis, double sign) {
        double[] a = axis(o, axis);
        t.setNormal((float) (a[0] * sign), (float) (a[1] * sign), (float) (a[2] * sign));
    }

    private static void face(Tessellator t, int o, int bx, int by, int bz,
                             double ua, double va, double wa, double ub, double vb, double wb,
                             double uc, double vc, double wc, double ud, double vd, double wd,
                             float minU, float minV, float maxU, float maxV,
                             float r, float g, float b) {
        face(t, o, bx, by, bz, ua, va, wa, ub, vb, wb, uc, vc, wc, ud, vd, wd,
                minU, minV, maxU, maxV, r, g, b, 1.0F);
    }

    private static void face(Tessellator t, int o, int bx, int by, int bz,
                             double ua, double va, double wa, double ub, double vb, double wb,
                             double uc, double vc, double wc, double ud, double vd, double wd,
                             float minU, float minV, float maxU, float maxV,
                             float r, float g, float b, float a) {
        t.setColorRGBA_F(r, g, b, a);
        add(t, o, bx, by, bz, ua, va, wa, minU, maxV);
        add(t, o, bx, by, bz, ub, vb, wb, maxU, maxV);
        add(t, o, bx, by, bz, uc, vc, wc, maxU, minV);
        add(t, o, bx, by, bz, ud, vd, wd, minU, minV);
    }

    private static void add(Tessellator t, int o, int bx, int by, int bz,
                            double u, double v, double w, float tu, float tv) {
        double px = bx + NodeData.ORG[o][0] + NodeData.U[o][0] * u + NodeData.V[o][0] * v + NodeData.W[o][0] * w;
        double py = by + NodeData.ORG[o][1] + NodeData.U[o][1] * u + NodeData.V[o][1] * v + NodeData.W[o][1] * w;
        double pz = bz + NodeData.ORG[o][2] + NodeData.U[o][2] * u + NodeData.V[o][2] * v + NodeData.W[o][2] * w;
        t.addVertexWithUV(px, py, pz, tu, tv);
    }
}
