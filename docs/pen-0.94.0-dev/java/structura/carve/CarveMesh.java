package structura.carve;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * 雕刻层的几何发射器 —— <b>一个面两段几何：原表面 + 槽（壁 + 底）</b>。
 *
 * <h3>0.91.6：凹陷感回到"顶点色"，不再依赖阴影层</h3>
 * 0.88~0.91.5 的凹是<b>一张 alpha 贴图</b>（RGB 全黑、alpha = 压暗量）叠在材质层上，
 * 靠 {@code GL_SRC_ALPHA} 混合画出来，见 {@link CarveShade}。它<b>不能</b>烘进区块网格
 * （Angelica 建网格时开的混合状态对真正的 draw 无效，0.40.0 水膜的结论），所以只能由
 * {@code TileDecorRenderer} 每帧现画。
 *
 * <p>结果是玩家的<b>六个版本</b>反馈："雕刻完全看不出来""整面变成内部材质" ——
 * 这条 TESR 混合路径在本包从来没有稳定出现过，而"凹"的<b>全部</b>可见性都挂在它上面。
 * 材质层的料又是方块自己（玩家要求"内部纹理和外面一样"），槽底和周围颜色完全相同，
 * 于是一旦阴影层没画出来，屏幕上就是一块平的、换了料的区域。
 *
 * <p>现在把这件事挪回<b>必定成立</b>的那条路：一个面按 b（世界竖直）切成三段，每段
 * 一个普通四边形、亮度写进<b>顶点色</b>，和材质层一起烘进区块网格 ——
 * 不依赖混合、不依赖 TESR、不依赖 alpha test，任何光影设置下都看得见。
 * <ol>
 *   <li><b>原表面</b>：最外 1px（{@link CarveShape#OUT_INSET}）<b>不画</b>，
 *       露着方块自己的面 —— 这圈边界是"每块各自一个图案"的唯一依据；</li>
 *   <li><b>槽壁</b>：宽 {@link CarveShape#maskWidth}（1~4px），按方向压暗
 *       （上壁最暗、下壁迎光，见 {@link #WALL_UP}）；</li>
 *   <li><b>洞底</b>：三档、下亮上暗（{@link #FLOOR_LIT} .. {@link #FLOOR_DARK}）。</li>
 * </ol>
 * UV 一律用原图、几何铺满整格：图案与方块原面<b>逐像素对齐</b>，所以 CTM 连续、
 * 2×2 拼起来不会错位（0.91.4 把内缩后的几何拉回整图，造出了 6.25% 的缩放错位）。
 *
 * <p>{@link #shade}（阴影层）留着但<b>不再被调用</b>：它是"细一点的柔和过渡"，
 * 将来若要恢复，得先解决"混合在烘网格里不生效"这件事。
 *
 * <h3>0.89.0：连接（CTM）</h3>
 * 一条边"连上"= 邻格在<b>同一个面</b>上也有雕刻、而且那一面也开了连接
 * （判定见 {@link CarveLink}）。连上的边：
 * <ul>
 *   <li><b>没有原表面、没有槽壁</b> —— 两格的洞底在格线处直接对接，
 *       拼成一整块，中间既没有 1px 的环也没有暗线；</li>
 *   <li>露着的边才有那三段。四边全露 = 孤立一格 = 最"各自为政"的样子。</li>
 *   <li><b>圆角只属于凸角</b>：这个角的两条边都露着才用本格弧度。
 *       连上的一侧半径为 0，槽壁沿整片外轮廓走，不在每条格线上各自收成圆角。</li>
 * </ul>
 *
 * <h3>0.89.0：凸（{@link CarveShape#RELIEF_RISE}）</h3>
 * 垫子内缩 {@code 1px + 遮罩宽度}，外面那一圈是"地面"，烘成暗色、下方最重
 * （{@link #RING_DOWN}）。0.91.6 起这一圈也是顶点色，不再等阴影层。
 *
 * <h3>0.89.0：发光</h3>
 * 发光面的材质层用 {@code 0xF00000}（天空光满、方块光 0）当亮度，顶点色写纯白。
 * 这两样都会<b>烘进区块网格</b>（lightmap 坐标是逐顶点的），所以夜里也亮，
 * 效果等同于荧石/岩浆那种"自己会亮"的面。
 *
 * <p><b>为什么是 0xF00000 不是 0xF000F0</b>：后者把方块光也顶满，
 * 光照图里那一格是偏橙的火把色，白底会变成暗褐（0.76.x 栽过）。
 *
 * <p>这里只改得动 lightmap 这一条 —— {@code GL_LIGHTING} 和雾是整趟渲染的全局状态，
 * 烘进网格时改不了。地形那趟本来就没开光照，所以观感上是够的。
 *
 * <h3>为什么全部走 {@code RenderBlocks.renderFaceXxx}</h3>
 * 这条是本整合包的硬约束：Angelica 只认 {@code RenderBlocks} 发出的顶点，
 * 自己往 {@code Tessellator} 塞的永远等不到 {@code draw()}（0.54.0 验收过）。
 * 好处是 {@code renderFaceXxx} 会按包围盒位置自动算 UV，材质和阴影图都不用自己映射。
 */
public final class CarveMesh {

    /** 材质层沿法线的定值外推。 */
    public static final double EPS = 0.0016D;

    /**
     * 凹槽要让开的宿主面，一位一个面。0 = 一面都不跳。
     *
     * <p>只在主体和边框 / 印记 / 标线那几遍里置位。{@link #draw} 和文字层期间必须是 0，
     * 否则它们自己的遮挡判断会把凹槽整面跳掉。
     * 不用 {@code FaceGate}：它的 0 表示“全部放行”，六面全凹时
     * {@code (~mask) & 0x3F} 正好是 0，洞底会被宿主盖住。
     */
    private static final ThreadLocal<Integer> SKIP = ThreadLocal.withInitial(() -> 0);
    public static int hostSkip() { return SKIP.get(); }
    public static void hostSkip(int mask) { SKIP.set(mask); }
    private int style, localLight;
    private IIcon border;
    private static final int RIM_BIT = 0x40000;
    private static final String[] FINISH = {"", "brushed_steel", "carbon_panel", "marble", "rusted_steel"};

    private IIcon finish(int side) {
        int index = (style >> 8) & 7;
        if (index == 0 || index >= FINISH.length) return null;
        int id = structura.Structura.ALL_NAMES.indexOf(FINISH[index]);
        return id < 0 ? null : structura.Structura.ALL.get(id).getIcon(side,0);
    }

    /**
     * 坡面相对宿主面的最大深度，方块边长的分数。
     * 遮罩越宽越深，到这里封顶，免得 12px 把整块掏空。
     */
    private static final double DEPTH_CAP = 3.5D / 16.0D;

    /** 再浅的坡，光影的导数法线读不出来。 */
    private static final double DEPTH_MIN = 1.25D / 16.0D;

    /**
     * 阴影层的外推。
     *
     * <p>0.91.4：从 0.0018 提到 0.0026。0.0018 和材质层只差 0.2mm，在十几格开外
     * 深度缓冲已经量化到同一格 —— 阴影层会被 {@code GL_LEQUAL} 判成"同在面上"
     * 而随机丢一半，远看就是"边缘阴影时有时无"。1mm 的间距足够稳，肉眼仍看不出来。
     *
     * <p>必须小于文字层（0.0040），让字压在阴影之上。
     */
    public static final double EPS_SHADE = 0.0026D;

    /**
     * 发光面的 lightmap —— 天空光 15、方块光 0。
     * <p><b>绝不要写 0xF000F0</b>：那会顺带顶满方块光，光照图那一格是偏橙的火把色，
     * 中性色变成暗褐。
     */
    public static final int GLOW_BRIGHT = 0xF00000;

    /**
     * 凹槽的<b>四项明暗</b>（0.91.6）—— 凹陷感从此<b>不依赖任何 GL 状态</b>。
     *
     * <h3>0.88~0.91.5 的问题</h3>
     * 那几版只把"槽壁压暗"做在<b>阴影层</b>里：一张 alpha 图，靠 {@code SRC_ALPHA} 混合。
     * 而阴影层必须在 TESR 里每帧现画（烘进网格时混合不生效），于是整个"凹"的可见性
     * 挂在了这条本包<b>从来没稳定过</b>的路上。玩家的两轮反馈
     * ——"雕刻完全看不出来""整面被换成内部材质"—— 都是这一层没画出来的样子。
     *
     * <p>更糟的是 0.91.5 把材质层铺满了整格（连最外 1px 原表面也盖了），
     * 于是"边框"这条最后的视觉依据也没了，屏幕上一块平的深色料。
     *
     * <h3>现在：三段几何 + 顶点色</h3>
     * 一个雕过的面按 b（世界竖直方向）分成三段：
     * <pre>
     *   0 .. 1px        原表面（本条不画，露着方块自己的面）—— 图案的边界
     *   1px .. 1px+w    槽壁（宽 w = 遮罩宽度 1~4px），按方向压暗 —— 凹的那条暗线
     *   再往里          洞底，三档：下亮上暗 —— 坑底被自己挡住光
     * </pre>
     * 三段都是普通四边形，亮度写进<b>顶点色</b>：烘进区块网格，和材质层同一趟，
     * 任何光影设置下必定可见。
     *
     * <p><b>为什么上壁最暗、下壁最亮</b>：光从上方来 —— 洞口的上内壁背光（挡光），
     * 下内壁迎光。上亮下暗会被读成<b>凸台</b>，这条 0.86 已经拿三轮实机换过了。
     * 顶面/底面（side 0/1）的 b 映射到 z，没有"上下"可言，四壁取同一个值。
     */
    public static final float[] SHADE = {0.5F, 1.0F, 0.8F, 0.8F, 0.6F, 0.6F};

    /** 凹：上壁（b 大，世界里在上）。 */
    public static final float WALL_UP = 0.38F;
    /** 凹：下壁（b 小，迎光）。 */
    public static final float WALL_DOWN = 0.96F;
    /** 凹：a 负侧。 */
    public static final float WALL_LEFT = 0.66F;
    /** 凹：a 正侧。 */
    public static final float WALL_RIGHT = 0.56F;
    /** 凹：顶面 / 底面的槽壁（天空光各向同性，不做方向区分）。 */
    public static final float WALL_FLAT = 0.38F;

    /** 洞底三档，沿 b 由下到上 —— 坑壁挡住上方来的光。 */
    public static final float FLOOR_LIT = 0.90F;
    public static final float FLOOR_MID = 0.80F;
    public static final float FLOOR_DARK = 0.70F;
    /** 顶面 / 底面的洞底：没有上下之分，取中间值。 */
    public static final float FLOOR_FLAT = 0.80F;

    /**
     * 洞口"唇边"的提亮系数（0.91.7）。
     *
     * <p>玩家选的内部料常常是深色（碳纤维是近黑）：槽壁压到 0.38 也还是黑，
     * 于是<b>凹槽没有轮廓</b>，看起来只是"换了一层深色料"。实机 0.91.7 第一版就是这个样子。
     *
     * <p>真实凹坑的洞口下缘是<b>迎光</b>的（掠射角高光），所以紧贴原表面的那 1px
     * 不必压暗 —— 提亮一档，和它内侧的暗环一起构成"亮边 + 黑缝"，
     * 在深色料上也能一眼读出洞口。系数取 1.18：浅色料上只是"略亮一条线"，
     * 深色料上（40/255 → 47/255）足够从暗环里跳出来。
     */
    public static final float LIP_LIFT = 1.18F;

    /** 凸：垫子外面那一圈地面（投影落在下方）。 */
    public static final float RING_DOWN = 0.45F;
    public static final float RING_UP = 0.86F;
    public static final float RING_LEFT = 0.72F;
    public static final float RING_RIGHT = 0.62F;

    public static final int[] DX = {0, 0, 0, 0, -1, 1};
    public static final int[] DY = {-1, 1, 0, 0, 0, 0};
    public static final int[] DZ = {0, 0, -1, 1, 0, 0};

    /** 面法线，给坡面法线做底。顺序和 {@link #DX} 一样：底顶北南东西。 */
    private static final float[] FACE_X = {0.0F, 0.0F, 0.0F, 0.0F, -1.0F, 1.0F};
    private static final float[] FACE_Y = {-1.0F, 1.0F, 0.0F, 0.0F, 0.0F, 0.0F};
    private static final float[] FACE_Z = {0.0F, 0.0F, -1.0F, 1.0F, 0.0F, 0.0F};

    /**
     * 凹 / 凸的采样格。{@link CarveShape#ROWS} = 48，一格 1/3 像素。
     * 渲染线程单线程，静态复用、不分配。
     * <p>键：0 = 不画；否则低 8 位是亮度档（1 起），高 8 位是坡面方向（0 = 面法线）。
     */
    private final int[][] KEY = new int[CarveShape.ROWS][CarveShape.ROWS];
    private final float[][] LUM = new float[CarveShape.ROWS][CarveShape.ROWS];
    private final boolean[][] USED = new boolean[CarveShape.ROWS][CarveShape.ROWS];
    /** 距离场梯度，渲染线程复用。 */
    private final double[] GRAD = new double[2];

    /**
     * 当前这一面的高度场。下标是格子角点，比格子多一行一列。
     * 正值沿面法线向外（凸），负值向里（凹）。
     */
    private final double[][] HEIGHT = new double[CarveShape.ROWS + 1][CarveShape.ROWS + 1];

    /** {@link #place} 的四角暂存。渲染单线程，不在格子循环里分配。 */
    private final double[] P0 = new double[3];
    private final double[] P1 = new double[3];
    private final double[] P2 = new double[3];
    private final double[] P3 = new double[3];

    /**
     * 诊断：材质层前 40 次发顶点各打一行日志（0.91.7）。
     * <p>0.91.6 只打第一行，于是"某一格画出来是错误图标"根本抓不到 ——
     * 这一轮玩家的蓝白面就是这么漏掉的。带上坐标和当时三个叠层开关。
     */
    private static int SAID_DRAW;

    /** UV 退化（精灵没被拼进图集）的告警只喊一次。 */
    private static boolean SAID_BAD_SPRITE;

    /** 0.91.3：阴影层第一次真的发几何时，报一次图的身份与 UV。 */
    private static boolean SAID_SHADE;

    private CarveMesh() {
    }

    /**
     * 凹槽要跳过的宿主面，一位一个面。
     *
     * <p>宿主面是贴在表面上的一整块不透明四边形。洞底沉进方块里会被它挡住，
     * 光影按位置求导也只能读到一块平面。这些面交给 {@link #draw} 自己画：
     * 最外 1px 仍在表面上，遮罩沿距离场沉下去，洞底停在固定深度。
     * 凸台画在宿主前面，不进这个掩码。
     */
    public static int recessHostMask(CarveData cd) {
        if (cd == null) {
            return 0;
        }
        int mask = 0;
        for (int side = 0; side < 6; side++) {
            if (cd.face(side) != 0 && cd.relief(side) == CarveShape.RELIEF_RECESS) {
                mask |= 1 << side;
            }
        }
        return mask;
    }

    private static final ThreadLocal<CarveMesh> WORK = ThreadLocal.withInitial(CarveMesh::new);

    public static boolean draw(Block block, IBlockAccess world, RenderBlocks rb,
                               int x, int y, int z, CarveData cd, int bright) {
        return WORK.get().render(block,world,rb,x,y,z,cd,bright);
    }

    private boolean render(Block block, IBlockAccess world, RenderBlocks rb,
                               int x, int y, int z, CarveData cd, int bright) {
        if (cd == null || !cd.any()) {
            return false;
        }
        boolean any = false;
        // AO 分支会去读 RenderBlocks 那批只有 AO 通道才填的 private 字段，
        // 这里手发顶点走的是同一批 renderFaceXxx，必须显式关掉（同 WearIcons 那条路）。
        boolean oldAo = rb.enableAO;
        rb.enableAO = false;
        Tessellator t = Tessellator.instance;
        try {
            for (int side = 0; side < 6; side++) {
                if (cd.face(side) == 0) {
                    continue;
                }
                // 这个面被邻居挡住了就不画 —— 和主体同一判据，省得白刷一层看不见的几何
                if (!block.shouldSideBeRendered(world,
                        x + DX[side], y + DY[side], z + DZ[side], side)) {
                    continue;
                }
                // 材质按面取：每面各存一份（见 CarveData 的类注释）。
                // 整块共用一份的话，给东面换料会把北面洞底一起改掉 —— 表现为"雕一面别的面也动"。
                Block mat = cd.matBlock(side);
                // 耗材的连接图按「同一面、同料、没开独立」的雕刻邻居算，
                // 不看宿主方块。见 {@link #materialIcon}。
                IIcon inner = materialIcon(block, world, x, y, z, side, cd, mat);
                if (inner == null) {
                    continue;
                }
                int relief = cd.relief(side);
                style = cd.style(side);
                border = finish(side);
                localLight = bright;
                boolean glow = cd.glow(side) && (style >> 11) == 0;
                int exp = CarveLink.exposure(world, x, y, z, side, cd);
                boolean normal = relief >= CarveShape.RELIEF_NORM_RECESS;
                float base = glow ? 1.0F
                        : (relief == CarveShape.RELIEF_RISE
                        ? Math.min(1.0F, SHADE[side] * CarveShape.RISE_LIFT)
                        : SHADE[side]);
                t.setBrightness(glow ? GLOW_BRIGHT : bright);
                boolean eAN = (exp & CarveLink.E_A_NEG) != 0;
                boolean eAP = (exp & CarveLink.E_A_POS) != 0;
                boolean eBN = (exp & CarveLink.E_B_NEG) != 0;
                boolean eBP = (exp & CarveLink.E_B_POS) != 0;
                int wPx = CarveShape.maskPx(cd.mask(side));
                int rPx = cd.shape(side) == CarveShape.ROUND
                        ? CarveShape.radiusPx(cd.radius(side)) : 0;
                if (normal) {
                    // 法线凹 / 凸：贴在表面上，不掏洞。轮廓和几何凹同一套：
                    // 最外 1px 是宿主，遮罩带盖中性灰膜（配套 _n 出坡），
                    // 里面是耗材，UV 跟面 1:1，连上的格子图案才接得上。
                    // 膜不进中间，所以连接图不会被灰盖住，也不会露进过渡框。
                    IIcon shell = block.getIcon(world, x, y, z, side);
                    IIcon film = (style & 7) != 0 || border != null ? null : CarveNorm.film(relief == CarveShape.RELIEF_NORM_RISE,
                            cd.mask(side), cd.shape(side) == CarveShape.ROUND ? cd.radius(side) : 0);
                    flatRegions(rb, block, x, y, z, side, inner, shell, film, base, EPS,
                            eAN, eAP, eBN, eBP, wPx, rPx);
                    any = true;
                } else if (relief == CarveShape.RELIEF_RISE) {
                    // 凸：垫子是内缩的圆角矩形，外面那圈是落影。UV 跟面 1:1，
                    // 连接图的缝才落在真正的外轮廓上。
                    // 坡在垫子外面那一圈：从宿主表面爬到垫子顶，垫子内部是平的。
                    rise(rb, block, x, y, z, side, inner, base, EPS,
                            eAN, eAP, eBN, eBP, wPx, rPx, cd.trans(side));
                    any = true;
                } else {
                    // 凹：外轮廓按这一面的四邻现算，不按单格四角收口。
                    // 圆角只画在两条边都露着的凸角上；连上的边洞底直通格线。
                    // 宿主整面已经让开，最外 1px 用方块自己的图补回来。
                    IIcon shell = block.getIcon(world, x, y, z, side);
                    recess(rb, block, x, y, z, side, inner, shell, base, EPS,
                            eAN, eAP, eBN, eBP, wPx, rPx, cd.trans(side));
                    any = true;
                }
                if (SAID_DRAW < 40) {
                    SAID_DRAW++;
                    // 凹的槽壁亮度。顶面 / 底面四壁同色；只写进这 40 行诊断，几何不靠它们。
                    float wUp = base * (side < 2 ? WALL_FLAT : WALL_UP);
                    float wDown = base * (side < 2 ? WALL_FLAT : WALL_DOWN);
                    float wLeft = base * (side < 2 ? WALL_FLAT : WALL_LEFT);
                    float wRight = base * (side < 2 ? WALL_FLAT : WALL_RIGHT);
                    // 一行诊断：这一层到底有没有被调到、用的是哪张图、什么亮度。
                    // "雕刻区发黑"分两种：这一行没出现 = 材质层根本没画；出现了还黑 = 亮度/混色的问题。
                    // 0.91.6 起"凹"是靠顶点色，所以洞底/槽壁那几个数就是实机画面的亮度，
                    // 对不上就说明不是这条路画的。
                    cpw.mods.fml.common.FMLLog.info("[Structura] 雕刻材质层 " + SAID_DRAW + "/40 @("
                            + x + "," + y + "," + z + ") side=" + side
                            + " 料=[" + cd.matName(side) + "]"
                            + " 料块=" + (mat == null ? "null" : mat.getClass().getSimpleName())
                            + " 形体=" + relief + " 露边=" + exp
                            + " 亮度=" + Integer.toHexString(glow ? GLOW_BRIGHT : bright)
                            + " 面亮度=" + base
                            + " 槽壁=" + (base * wUp) + "/" + (base * wDown)
                            + "/" + (base * wLeft) + "/" + (base * wRight)
                            + " 洞底=" + (base * FLOOR_DARK) + ".." + (base * FLOOR_LIT)
                            + " 图=" + (inner == null ? "null" : inner.getIconName())
                            + " 图类=" + (inner == null ? "-" : inner.getClass().getSimpleName())
                            + " 图尺寸=" + (inner == null ? "-"
                                    : inner.getIconWidth() + "x" + inner.getIconHeight())
                            + " UV=[" + (inner == null ? "-" : inner.getMinU() + ".." + inner.getMaxU()
                                    + " / " + inner.getMinV() + ".." + inner.getMaxV()) + "]"
                            + " ｜ 开关 标线=" + structura.ctm.MarkIcons.active
                            + " 边框=" + structura.ctm.BorderIcons.active
                            + " 印记=" + structura.ctm.WearIcons.active()
                            + (mat == null ? " 料为空(用方块自己的面)" : " 料=" + mat.getUnlocalizedName())
                            + " ｜ 凹=原表面+槽壁+洞底（顶点色），凸=垫子+地面圈");
                }
            }
        } finally {
            CarveBevel.face();
            // 坡面把 Tessellator 的法线留在最后一块斜面上。后面的边框 / 印记
            // 走 renderFace，自己不设法线，会把这块斜法线抄进顶点。
            Tessellator.instance.setNormal(0.0F, 1.0F, 0.0F);
            rb.enableAO = oldAo;
            // 包围盒退回满格：后面还有边框 / 标线两遍，接着一个缩到 0.0625 的小框用会整片错位
            rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        }
        return any;
    }

    /**
     * 把这一格的雕刻<b>阴影层</b>发出去，贴图 alpha 负责渐变。
     *
     * <p><b>调用方负责</b>：绑方块图集、开混合（{@code SRC_ALPHA / ONE_MINUS_SRC_ALPHA}）、
     * {@code startDrawingQuads()}、{@code setTranslation}、以及最后的 {@code draw()}。
     * 这里只发顶点 —— 和 {@code WearMesh.emit} 在同一条路上。
     *
     * @return 有没有发出几何
     */
    public static boolean shade(Block block, IBlockAccess world, RenderBlocks rb,
                                int x, int y, int z, CarveData cd) {
        if (cd == null || !cd.any() || !CarveShade.ready()) {
            return false;
        }
        boolean any = false;
        boolean oldAo = rb.enableAO;
        rb.enableAO = false;
        try {
            for (int side = 0; side < 6; side++) {
                if (cd.face(side) == 0) {
                    continue;
                }
                if (!block.shouldSideBeRendered(world,
                        x + DX[side], y + DY[side], z + DZ[side], side)) {
                    continue;
                }
                int relief = cd.relief(side);
                int mask = cd.mask(side);
                int trans = cd.trans(side);
                int rPx = relief == CarveShape.RELIEF_RISE || cd.shape(side) != CarveShape.ROUND
                        ? 0 : CarveShape.radiusPx(cd.radius(side));
                int exp = CarveLink.exposure(world, x, y, z, side, cd);
                if (exp == CarveLink.NONE && relief == CarveShape.RELIEF_RECESS) {
                    // 孤立一格：老的一整张图，里面烤着洞底"上暗下亮"的渐变（0.88 观感不变）
                    IIcon ic = CarveShade.whole(cd.shape(side), cd.radius(side), mask, trans, side);
                    if (stitched(ic, "阴影层·整面")) {
                        noteShade(ic, "整面", side, exp, relief, mask, trans);
                        float out = CarveShape.OUT_INSET;
                        // UV 原样（不 fillUv）：这张 32×32 图的内容只占中间 87.5%，
                        // 内缩 1px 的几何正好也只取 87.5% —— 两边口径本来就对得上。
                        // 0.91.4 在这里套了 fillUv，把阴影内容外扩 6.25%，
                        // 洞口的暗边位置跟着漂，观感变糊。
                        quadRaw(rb, block, x, y, z, side, ic, 1.0F, EPS_SHADE,
                                out, out, 1.0F - out, 1.0F - out);
                        any = true;
                    }
                    continue;
                }
                // 连上了（或者凸）：一个面拆 4 个象限，只画"至少有一条边露着"的那几个。
                // 两条边都连着的象限整块是内部区 —— 平坦、alpha 全 0，画了纯属浪费顶点。
                for (int corner = 0; corner < 4; corner++) {
                    boolean eA = (exp & CarveLink.edgeA(corner)) != 0;
                    boolean eB = (exp & CarveLink.edgeB(corner)) != 0;
                    if (!eA && !eB) {
                        continue;
                    }
                    int expq = (eA ? 1 : 0) | (eB ? 2 : 0);
                    IIcon ic = CarveShade.quad(relief, corner, expq, rPx, mask, trans, side);
                    if (!stitched(ic, "阴影层·象限")) {
                        continue;
                    }
                    noteShade(ic, "象限" + corner, side, exp, relief, mask, trans);
                    double a0 = CarveLink.aSign(corner) < 0 ? 0.0D : 0.5D;
                    double b0 = CarveLink.bSign(corner) < 0 ? 0.0D : 0.5D;
                    // 顶点色必须是纯白：压暗量全在贴图 alpha 里。
                    // 这里如果按面明暗乘一遍，阴影会变成"越暗的面越不遮"—— 和直觉相反。
                    // UV 原样：象限图是"32×32 画布、内容只贴对应那一格"，
                    // 几何取半个面就正好取到那一格，套 fillUv 反而会把整张四格图压进来。
                    quadRaw(rb, block, x, y, z, side, ic, 1.0F, EPS_SHADE,
                            a0, b0, a0 + 0.5D, b0 + 0.5D);
                    any = true;
                }
            }
        } finally {
            rb.enableAO = oldAo;
            rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        }
        return any;
    }

    /** 阴影层首次发几何时的一行诊断（只喊一次）。 */
    private static void noteShade(IIcon ic, String what, int side, int exp,
                                  int relief, int mask, int trans) {
        if (SAID_SHADE) {
            return;
        }
        SAID_SHADE = true;
        cpw.mods.fml.common.FMLLog.info("[Structura] 阴影层首次绘制：" + what
                + " side=" + side + " 露边=" + exp + " 形体=" + relief
                + " 遮罩=" + mask + " 过渡=" + trans
                + " 图=" + ic.getIconName() + " 尺寸=" + ic.getIconWidth() + "x" + ic.getIconHeight()
                + " UV=[" + ic.getMinU() + ".." + ic.getMaxU()
                + " / " + ic.getMinV() + ".." + ic.getMaxV() + "]");
    }

    /**
     * 这个精灵<b>真的被拼进图集了吗</b>——UV 有没有跨度。
     *
     * <p>没拼进去的精灵，{@code getMinU/getMaxU} 恒 0、{@code getIconWidth} 恒 0，
     * 于是八个顶点的 UV 全落到图集上的<b>同一个纹素</b>，整面被涂成那个纹素的颜色
     * （实测就是纯黑）。0.91.1/0.91.2 的"雕刻区纯黑"正是它
     * （{@link CarveShade#register} 用 ready 只登记一次，第二轮被
     * {@code TextureMap#func_110573_f} 的 {@code clear()} 抹掉，永不 initSprite）。
     *
     * <p>这里是最后一道闸：UV 退化的层<b>直接不发几何</b> ——
     * 宁可没有边缘阴影，也不要一整块黑面。告警只喊一次，作为下次的判据。
     */
    static boolean stitched(IIcon ic, String where) {
        if (ic == null) {
            return false;
        }
        if (ic.getMaxU() > ic.getMinU() && ic.getMaxV() >= ic.getMinV()) {
            return true;
        }
        if (!SAID_BAD_SPRITE) {
            SAID_BAD_SPRITE = true;
            cpw.mods.fml.common.FMLLog.info("[Structura] 精灵没拼进图集，整层跳过："
                    + where + " 图=" + ic.getIconName()
                    + " 尺寸=" + ic.getIconWidth() + "x" + ic.getIconHeight()
                    + " UV=[" + ic.getMinU() + ".." + ic.getMaxU()
                    + " / " + ic.getMinV() + ".." + ic.getMaxV() + "]");
        }
        return false;
    }

    /**
     * 发一整个面：包围盒铺满，沿法线外推 {@code eps}，顶点色带 alpha。
     *
     * <p>给文字层用（{@link CarveText}）—— 它要的不是"面里的一小块"，
     * 而是"整格 16px，花色由图标窗口决定"（见 {@code Glyphs.Win}）。
     * <b>alpha 走顶点色</b>：{@code renderFaceXxx} 只负责发顶点，不碰颜色。
     */
    public static void faceQuad(RenderBlocks rb, Block block, int x, int y, int z, int side,
                                IIcon ic, float r, float g, float b, float a, double eps) {
        if (ic == null) {
            return;
        }
        setBounds(rb, side, 0.0D, 0.0D, 1.0D, 1.0D, eps);
        Tessellator tess = Tessellator.instance;
        tess.setColorRGBA_F(r, g, b, a);
        if (side >= 0 && side < FACE_X.length) {
            tess.setNormal(FACE_X[side], FACE_Y[side], FACE_Z[side]);
        }
        renderFace(rb, block, x, y, z, side, ic);
    }

    /**
     * 发一块：{@code (a0,b0)-(a1,b1)} 的那一片，沿法线外推 {@code eps}。
     *
     * <p>凹的材质层外沿那 1px <b>不覆盖</b> —— 它留给方块自己的原表面，这是
     * "每块各自一个图案"的唯一视觉依据。连上的边内缩 0，图案直接接过格线。
     */
    private static void quadAt(RenderBlocks rb, Block block, int x, int y, int z, int side,
                               IIcon ic, float shade, double eps,
                               double a0, double b0, double a1, double b1) {
        setBounds(rb, side, a0, b0, a1, b1, eps);
        Tessellator.instance.setColorOpaque_F(shade, shade, shade);
        renderFace(rb, block, x, y, z, side, fillUv(ic, a0, b0, a1, b1));
    }

    /**
     * 和 {@link #quadAt} 一样，但 <b>UV 原样传给 {@code renderFaceXxx}</b>。
     *
     * <p>凹的材质层走这条：几何位置和 UV 位置<b>一一对应</b>（盒 1..15 配图标 1/16..15/16），
     * 所以一整面拆成"四块槽壁 + 一块洞底"时，五块的图案在格线上能<b>严丝合缝拼回原图</b>，
     * 既不缩放也不错位 —— 这正是 2×2 / 1×2 拼接的唯一正确做法。
     *
     * <p>如果这里也套 {@link #fillUv}，每块都会把整张图压进自己那一小块里，
     * 五块拼起来就是"图案重复五次"，比原来更糟。
     */
    private static void quadRaw(RenderBlocks rb, Block block, int x, int y, int z, int side,
                                IIcon ic, float shade, double eps,
                                double a0, double b0, double a1, double b1) {
        setBounds(rb, side, a0, b0, a1, b1, eps);
        Tessellator tess = Tessellator.instance;
        tess.setColorOpaque_F(shade, shade, shade);
        // renderFace 不写逐顶点法线，四个顶点沿用这里设的。
        // 坡面开着用倾斜的，否则用这条面自己的，免得槽壁的法线漏到洞底。
        if (CarveBevel.active()) {
            CarveBevel.apply();
        } else if (side >= 0 && side < FACE_X.length) {
            tess.setNormal(FACE_X[side], FACE_Y[side], FACE_Z[side]);
        }
        renderFace(rb, block, x, y, z, side, ic);
    }

    /**
     * 耗材图标。连接按雕刻邻居算，不看宿主。
     *
     * <p>碳纤维只有面板 / 无缝两张图，状态写在世界 meta 里，假邻居改不了它。
     * 同一面上有同料雕刻邻居就取无缝，否则取面板。
     * 其它方块（接缝板、凿子、大板）走 {@link CarveMatView}，让它们自己的
     * {@code getIcon(world)} 去问邻居。问崩了就退回静态图，别把这一面画没。
     */
    private static IIcon materialIcon(Block host, IBlockAccess world, int x, int y, int z,
                                      int side, CarveData cd, Block mat) {
        if (mat instanceof structura.BlockCTM) {
            return mat.getIcon(side, ctmJoined(world, x, y, z, side, cd, mat) ? 1 : 0);
        }
        if (mat != null) {
            IIcon ic = null;
            try {
                ic = mat.getIcon(new CarveMatView(world, x, y, z, side, mat, cd.matMeta(side)),
                        x, y, z, side);
            } catch (Throwable ignored) {
                ic = null;
            }
            if (ic == null) {
                ic = mat.getIcon(side, cd.matMeta(side));
            }
            if (ic != null) {
                return ic;
            }
        }
        return host.getIcon(world, x, y, z, side);
    }

    /** 碳纤维：同一面有同料、且两边都没独立的邻居，就用无缝图。 */
    private static boolean ctmJoined(IBlockAccess world, int x, int y, int z, int side,
                                     CarveData self, Block mat) {
        if (self == null || self.separate(side)) {
            return false;
        }
        int[] a = CarveLink.axisA(side);
        int[] b = CarveLink.axisB(side);
        return ctmLink(world, x + a[0], y + a[1], z + a[2], side, mat)
                || ctmLink(world, x - a[0], y - a[1], z - a[2], side, mat)
                || ctmLink(world, x + b[0], y + b[1], z + b[2], side, mat)
                || ctmLink(world, x - b[0], y - b[1], z - b[2], side, mat);
    }

    private static boolean ctmLink(IBlockAccess world, int x, int y, int z, int side, Block mat) {
        net.minecraft.tileentity.TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof ICarveHost)) {
            return false;
        }
        CarveData n = ((ICarveHost) te).carveData();
        return n != null && n.face(side) != 0 && !n.separate(side) && n.matBlock(side) == mat;
    }

    /** 法线膜的合并键。和宿主圈、耗材区分开，贪心合并不会跨过这三条。 */
    private static final int FILM_BIT = 0x20000;

    /**
     * 法线凹 / 凸的一整面，高度恒为 0。分区和几何凹同一套距离场：
     * 轮廓外是宿主，遮罩带是法线膜，里面是耗材。
     * 三层都走 {@code quadRaw}，UV 跟面 1:1，所以耗材在格线上严丝合缝，
     * 连接图留在中间，不会被裁进过渡框。膜没有时遮罩带退回耗材。
     */
    private void flatRegions(RenderBlocks rb, Block block, int x, int y, int z, int side,
                                    IIcon icon, IIcon shell, IIcon film, float base, double eps,
                                    boolean eL, boolean eR, boolean eB, boolean eT,
                                    int wPx, int rPx) {
        double px = 1.0D / 16.0D;
        double w = Math.max(1, wPx) * px;
        double r = Math.max(0, rPx) * px;
        int n = CarveShape.ROWS;
        double cell = 1.0D / n;
        for (int row = 0; row <= n; row++) {
            for (int col = 0; col <= n; col++) {
                HEIGHT[row][col] = 0.0D;
            }
        }
        for (int row = 0; row < n; row++) {
            double b = (row + 0.5D) * cell;
            for (int col = 0; col < n; col++) {
                double a = (col + 0.5D) * cell;
                USED[row][col] = false;
                double d = signedDist(a, b, eL, eR, eB, eT, r, px);
                int bit = 0;
                if (d < 0.0D) {
                    bit = SHELL_BIT;
                } else if (d < w) {
                    bit = RIM_BIT | (film == null ? 0 : FILM_BIT);
                }
                LUM[row][col] = base;
                KEY[row][col] = packKey(0, base) | bit;
            }
        }
        flush(rb, block, x, y, z, side, icon, shell == null ? icon : shell, eps);
        if (film == null) {
            return;
        }
        for (int row = 0; row < n; row++) {
            for (int col = 0; col < n; col++) {
                USED[row][col] = false;
                if ((KEY[row][col] & FILM_BIT) == 0) {
                    KEY[row][col] = 0;
                }
            }
        }
        flush(rb, block, x, y, z, side, film, film, eps + EPS);
    }

    /**
     * 凹槽的一整面。采样 {@link CarveShape#ROWS} 格，弧度按真实像素走，不按格量化。
     *
     * <p>距离场和 {@code gen_carve_link.py} 的 {@code face_dist} 是同一套：
     * 只量露着的边，圆弧只在两条边都露着的凸角上挖一刀。
     * 连上的边不参与，洞底铺到格线。最外 1px 仍在表面上，由这一层自己补 ——
     * 宿主那一整面已经让开，洞底才能沉进去。
     */
    private void recess(RenderBlocks rb, Block block, int x, int y, int z, int side,
                               IIcon icon, IIcon shell, float base, double eps,
                               boolean eL, boolean eR, boolean eB, boolean eT,
                               int wPx, int rPx, int trans) {
        double px = 1.0D / 16.0D;
        double w = Math.max(1, wPx) * px;
        double r = Math.max(0, rPx) * px;
        double depth = bevelDepth(wPx) * FaceStyle.depth(style);
        boolean bands = side >= 2 && eL && eR && eB && eT;
        int n = CarveShape.ROWS;
        double cell = 1.0D / n;
        for (int row = 0; row <= n; row++) {
            double b = row * cell;
            for (int col = 0; col <= n; col++) {
                double a = col * cell;
                double d = signedDist(a, b, eL, eR, eB, eT, r, px);
                HEIGHT[row][col] = heightOf(d, w, depth, true);
            }
        }
        for (int row = 0; row < n; row++) {
            double b = (row + 0.5D) * cell;
            for (int col = 0; col < n; col++) {
                double a = (col + 0.5D) * cell;
                USED[row][col] = false;
                double d = signedDist(a, b, eL, eR, eB, eT, r, px);
                float lum;
                int shellBit = 0;
                if (d < 0.0D) {
                    lum = base;
                    shellBit = SHELL_BIT;
                } else if (d < w) {
                    shellBit = RIM_BIT;
                    if (d < px) {
                        lum = Math.min(1.0F, base * LIP_LIFT);
                    } else {
                        slopeGrad(a, b, eL, eR, eB, eT, r, px);
                        float dir = side < 2 ? WALL_FLAT : dirMix(GRAD[0], GRAD[1], false);
                        double span = Math.max(px, w - px);
                        float t = (float) ((d - px) / span);
                        lum = base * fade(dir, t, trans);
                    }
                } else if (!bands) {
                    lum = base * FLOOR_FLAT;
                } else {
                    double b0 = px + w;
                    double b1 = 1.0D - px - w;
                    double t = b1 <= b0 ? 0.0D : (b - b0) / (b1 - b0);
                    float g = t < 1.0D / 3.0D ? FLOOR_LIT
                            : (t < 2.0D / 3.0D ? FLOOR_MID : FLOOR_DARK);
                    lum = base * g;
                }
                LUM[row][col] = lum;
                KEY[row][col] = packKey(0, lum) | shellBit;
            }
        }
        flush(rb, block, x, y, z, side, icon, shell == null ? icon : shell, eps);
    }

    /**
     * 凸台的一整面。垫子是内缩 {@code 1px + 遮罩} 的圆角矩形，外面那圈贴着宿主。
     * 垫子沿面法线抬起来。遮罩是垫子<b>外面</b>那一圈：从宿主表面爬到垫子顶，
     * 垫子内部保持平顶。坡若画在垫子里面，外轮廓仍是直角，遮罩宽度看不出来。
     */
    private void rise(RenderBlocks rb, Block block, int x, int y, int z, int side,
                             IIcon icon, float base, double eps,
                             boolean eL, boolean eR, boolean eB, boolean eT,
                             int wPx, int rPx, int trans) {
        double px = 1.0D / 16.0D;
        double maskW = Math.max(1, wPx) * px;
        double inset = px + maskW;
        double r = Math.max(0, rPx) * px;
        double depth = bevelDepth(wPx) * FaceStyle.depth(style);
        int n = CarveShape.ROWS;
        double cell = 1.0D / n;
        boolean anyEdge = eL || eR || eB || eT;
        for (int row = 0; row <= n; row++) {
            double b = row * cell;
            for (int col = 0; col <= n; col++) {
                double a = col * cell;
                double d = signedDist(a, b, eL, eR, eB, eT, r, inset);
                HEIGHT[row][col] = riseHeight(d, maskW, depth, anyEdge);
            }
        }
        for (int row = 0; row < n; row++) {
            double b = (row + 0.5D) * cell;
            for (int col = 0; col < n; col++) {
                double a = (col + 0.5D) * cell;
                USED[row][col] = false;
                double d = signedDist(a, b, eL, eR, eB, eT, r, inset);
                float lum;
                if (anyEdge && d < 0.0D) {
                    slopeGrad(a, b, eL, eR, eB, eT, r, inset);
                    float dir = side < 2 ? 0.62F : dirMix(GRAD[0], GRAD[1], true);
                    float t = (float) Math.min(1.0D, -d / Math.max(inset, px));
                    lum = base * fade(dir, t, trans);
                } else {
                    lum = base;
                }
                LUM[row][col] = lum;
                KEY[row][col] = d < -maskW ? 0 : packKey(0, lum) | (d < 0 ? RIM_BIT : 0);
            }
        }
        flush(rb, block, x, y, z, side, icon, icon, eps);
    }

    /** 这一格画的是宿主原表面，不是耗材。 */
    private static final int SHELL_BIT = 0x10000;

    /**
     * 文字该贴在哪一层：凹贴洞底，凸贴垫子顶。调用方再加自己的防闪外推。
     */
    public static double textLift(int relief, int maskIdx) {
        if (relief >= CarveShape.RELIEF_NORM_RECESS) {
            return 0.0D;
        }
        double depth = bevelDepth(CarveShape.maskPx(maskIdx));
        return relief == CarveShape.RELIEF_RISE ? depth : -depth;
    }

    /**
     * 遮罩宽度换成坡的深度。1px 已经够陡，宽遮罩更深，封顶 {@link #DEPTH_CAP}。
     */
    private static double bevelDepth(int wPx) {
        double d = Math.max(1, wPx) / 16.0D * 0.55D;
        if (d < DEPTH_MIN) {
            d = DEPTH_MIN;
        }
        if (d > DEPTH_CAP) {
            d = DEPTH_CAP;
        }
        return d;
    }

    /**
     * 凹槽：距离场换成沿面法线向里的高度。
     * 轮廓外（{@code d <= 0}）贴着表面，遮罩带宽里收到 {@code -depth}，洞底是平的。
     */
    private static double heightOf(double d, double width, double depth, boolean recess) {
        double t;
        if (d <= 0.0D) {
            t = 0.0D;
        } else if (width <= 1.0E-6D || d >= width) {
            t = 1.0D;
        } else {
            t = d / width;
            t = t * t * (3.0D - 2.0D * t);
        }
        return recess ? -depth * t : depth * t;
    }

    /**
     * 凸台：坡在垫子外面。{@code d} 是到垫子轮廓的距离（垫子内为正）。
     * 最外 1px（{@code d <= -maskW}）贴着宿主；{@code -maskW .. 0} 从 0 爬到
     * {@code +depth}；垫子内部保持平顶。四边都不露时整面都是垫子，高度取满。
     */
    private static double riseHeight(double d, double maskW, double depth, boolean anyEdge) {
        if (!anyEdge) {
            return depth;
        }
        if (d <= -maskW) {
            return 0.0D;
        }
        if (d >= 0.0D) {
            return depth;
        }
        double t = (d + maskW) / maskW;
        t = t * t * (3.0D - 2.0D * t);
        return depth * t;
    }
    /** 亮度压成 20 档，再和坡面方向合成合并键。0 留给「不画」。 */
    private static int packKey(int bucket, float lum) {
        int q = Math.round(lum * 20.0F);
        if (q < 1) {
            q = 1;
        }
        if (q > 20) {
            q = 20;
        }
        return (bucket << 8) | q;
    }

    /**
     * 把同亮度的格子贪心并成矩形。
     * 四个角高度一样（洞底、垫子顶、轮廓外的平地）才合并；
     * 遮罩带每个格子单独发，四个角各取自己的高度，光影才能从位置差里读出坡。
     */
    private void flush(RenderBlocks rb, Block block, int x, int y, int z, int side,
                              IIcon icon, IIcon shell, double eps) {
        int n = CarveShape.ROWS;
        double cell = 1.0D / n;
        for (int row = 0; row < n; row++) {
            for (int col = 0; col < n; col++) {
                int knd = KEY[row][col];
                if (knd == 0 || USED[row][col]) {
                    continue;
                }
                int c1 = col + 1;
                int r1 = row + 1;
                if (flatCell(row, col)) {
                    while (c1 < n && KEY[row][c1] == knd && !USED[row][c1]
                            && flatCell(row, c1) && sameHeight(row, col, c1)) {
                        c1++;
                    }
                    while (r1 < n && rowSame(r1, col, c1, knd)
                            && rowFlat(r1, col, c1, HEIGHT[row][col])) {
                        r1++;
                    }
                }
                for (int rr = row; rr < r1; rr++) {
                    for (int cc = col; cc < c1; cc++) {
                        USED[rr][cc] = true;
                    }
                }
                IIcon use = (knd & SHELL_BIT) != 0 && (knd & FILM_BIT) == 0 ? shell : icon;
                boolean rim = (knd & RIM_BIT) != 0;
                if (rim && border != null) use = border;
                int glow = style >> 11;
                boolean lit = (glow == 1 && rim) || (glow == 2 && !rim && (knd & SHELL_BIT) == 0);
                if (glow != 0) Tessellator.instance.setBrightness(lit ? GLOW_BRIGHT : localLight);
                emitCell(rb, block, x, y, z, side, use, lit ? 1F : LUM[row][col], eps,
                        col, row, c1, r1, cell);
            }
        }
    }

    /** 这一格四个角是不是同一个高度。 */
    private boolean flatCell(int row, int col) {
        double h = HEIGHT[row][col];
        return Math.abs(HEIGHT[row][col + 1] - h) < 1.0E-6D
                && Math.abs(HEIGHT[row + 1][col] - h) < 1.0E-6D
                && Math.abs(HEIGHT[row + 1][col + 1] - h) < 1.0E-6D;
    }

    /** {@code [col, c1]} 这一行的角高度是不是都等于 {@code HEIGHT[row][col]}。 */
    private boolean sameHeight(int row, int col, int c1) {
        double h = HEIGHT[row][col];
        for (int c = col; c <= c1; c++) {
            if (Math.abs(HEIGHT[row][c] - h) > 1.0E-6D
                    || Math.abs(HEIGHT[row + 1][c] - h) > 1.0E-6D) {
                return false;
            }
        }
        return true;
    }

    /**
     * 这一行 {@code [c0, c1)} 是不是都平，而且高度等于合并区一开始的那一档。
     * 高度必须从外面传进来：用本行自己的角当基准，会把不同高度的平地并成一块。
     */
    private boolean rowFlat(int row, int c0, int c1, double h) {
        for (int c = c0; c < c1; c++) {
            if (!flatCell(row, c) || Math.abs(HEIGHT[row][c] - h) > 1.0E-6D) {
                return false;
            }
        }
        return Math.abs(HEIGHT[row][c1] - h) < 1.0E-6D
                && Math.abs(HEIGHT[row + 1][c1] - h) < 1.0E-6D;
    }

    /** 这一行 {@code [c0, c1)} 是不是还没画过、而且全是 {@code knd}。 */
    private boolean rowSame(int row, int c0, int c1, int knd) {
        for (int c = c0; c < c1; c++) {
            if (USED[row][c] || KEY[row][c] != knd) {
                return false;
            }
        }
        return true;
    }

    /**
     * 到合并区外轮廓的有符号距离。内部为正，轮廓外为负。
     *
     * <p>和 {@code gen_carve_link.py} 的 {@code face_dist} 是同一套：
     * 只量露着的边，圆弧只在两条边都露着的凸角上挖一刀。
     * 连上的边不进这个 min，所以洞底可以铺到格线。
     * 四边都不露时整面都在内部（距离取 1）。
     *
     * <p>{@code r == 0} 时不能改成「两轴都参与的圆角盒」：
     * 那会把方槽内部也算成外面，槽壁和洞底都会消失。
     */
    private double signedDist(double a, double b,
                                     boolean eL, boolean eR, boolean eB, boolean eT,
                                     double r, double inset) {
        if ((style & 7) != 0) return FaceStyle.distance(style,a,b) + .0625 - inset;
        double d = 1.0e9D;
        if (eL) {
            d = Math.min(d, a - inset);
        }
        if (eR) {
            d = Math.min(d, 1.0D - inset - a);
        }
        if (eB) {
            d = Math.min(d, b - inset);
        }
        if (eT) {
            d = Math.min(d, 1.0D - inset - b);
        }
        if (d > 1.0e8D) {
            d = 1.0D;
        }
        if (r > 0.0D) {
            for (int sa = -1; sa <= 1; sa += 2) {
                for (int sb = -1; sb <= 1; sb += 2) {
                    boolean eA = sa < 0 ? eL : eR;
                    boolean eB2 = sb < 0 ? eB : eT;
                    if (!eA || !eB2) {
                        continue;
                    }
                    double ca = sa < 0 ? inset + r : 1.0D - inset - r;
                    double cb = sb < 0 ? inset + r : 1.0D - inset - r;
                    double qa = sa < 0 ? (ca - a) : (a - ca);
                    double qb = sb < 0 ? (cb - b) : (b - cb);
                    if (qa > 0.0D && qb > 0.0D) {
                        d = Math.min(d, r - Math.sqrt(qa * qa + qb * qb));
                    }
                }
            }
        }
        return d;
    }

    /** 距离场梯度，指向内部。结果写进 {@link #GRAD}。 */
    private void slopeGrad(double a, double b,
                                  boolean eL, boolean eR, boolean eB, boolean eT,
                                  double r, double inset) {
        double e = 1.0E-4D;
        double gx = signedDist(a + e, b, eL, eR, eB, eT, r, inset)
                - signedDist(a - e, b, eL, eR, eB, eT, r, inset);
        double gy = signedDist(a, b + e, eL, eR, eB, eT, r, inset)
                - signedDist(a, b - e, eL, eR, eB, eT, r, inset);
        GRAD[0] = gx;
        GRAD[1] = gy;
    }

    /**
     * 坡面方向分 9 档：0 平，1 上 2 下 3 左 4 右，5~8 四个斜角。
     * 斜角单独成档，圆角才不会被并成一条直的法线。
     */
    private static int slopeBucket(double gx, double gy) {
        double ax = Math.abs(gx);
        double ay = Math.abs(gy);
        double m = Math.max(ax, ay);
        if (m < 1.0E-4D) {
            return 0;
        }
        boolean diag = ax > m * 0.45D && ay > m * 0.45D;
        if (diag) {
            if (gy >= 0.0D) {
                return gx >= 0.0D ? 5 : 6;
            }
            return gx >= 0.0D ? 7 : 8;
        }
        if (ay >= ax) {
            return gy >= 0.0D ? 1 : 2;
        }
        return gx >= 0.0D ? 3 : 4;
    }

    /**
     * 槽壁或凸台落影的顶点色。
     *
     * <p>梯度指向内部。{@code gy > 0} 表示我们站在 b 小的那条边上（竖直面上是下壁）。
     * 凹槽：下壁迎光、上壁背光。凸台的影子落在同一侧，所以上下<b>不</b>对调，
     * 只是换成落影那一套系数（上方浅、下方重）。
     */
    private static float dirMix(double gx, double gy, boolean rise) {
        double len = Math.sqrt(gx * gx + gy * gy);
        if (len < 1.0E-6D) {
            return rise ? RING_UP : WALL_FLAT;
        }
        double nx = gx / len;
        double ny = gy / len;
        double wUp = Math.max(0.0D, -ny);
        double wDown = Math.max(0.0D, ny);
        double wLeft = Math.max(0.0D, nx);
        double wRight = Math.max(0.0D, -nx);
        double tot = wUp + wDown + wLeft + wRight;
        if (tot < 1.0E-6D) {
            return rise ? RING_UP : WALL_FLAT;
        }
        double up = rise ? RING_UP : WALL_UP;
        double down = rise ? RING_DOWN : WALL_DOWN;
        double left = rise ? RING_LEFT : WALL_LEFT;
        double right = rise ? RING_RIGHT : WALL_RIGHT;
        return (float) ((wUp * up + wDown * down + wLeft * left + wRight * right) / tot);
    }

    /**
     * 从开口那一侧收到里面。
     * 开口处是 {@code dir} 再压一档，内沿收到接近全亮，宽遮罩才看得出坡。
     * 斜切用 S 曲线，垂直凿开保持线性。
     */
    private static float fade(float dir, float t, int trans) {
        if (t < 0.0F) {
            t = 0.0F;
        }
        if (t > 1.0F) {
            t = 1.0F;
        }
        if (trans == CarveShape.TRANS_BEVEL) {
            t = t * t * (3.0F - 2.0F * t);
        }
        float edge = dir * 0.72F;
        float inner = Math.min(1.0F, dir + (1.0F - dir) * 0.85F);
        return edge + (inner - edge) * t;
    }

    /** 按档位把面法线往坡面偏一截。符号由凹 / 凸决定。 */
    private static void bevelOf(int side, int key, float slopeSign) {
        int bucket = key >>> 8;
        if (bucket == 0 || side < 0 || side > 5) {
            CarveBevel.face();
            return;
        }
        float ta;
        float tb;
        switch (bucket) {
            case 1:
                ta = 0.0F;
                tb = 1.0F;
                break;
            case 2:
                ta = 0.0F;
                tb = -1.0F;
                break;
            case 3:
                ta = 1.0F;
                tb = 0.0F;
                break;
            case 4:
                ta = -1.0F;
                tb = 0.0F;
                break;
            case 5:
                ta = 0.7F;
                tb = 0.7F;
                break;
            case 6:
                ta = -0.7F;
                tb = 0.7F;
                break;
            case 7:
                ta = 0.7F;
                tb = -0.7F;
                break;
            default:
                ta = -0.7F;
                tb = -0.7F;
                break;
        }
        float s = slopeSign;
        float ox;
        float oy;
        float oz;
        switch (side) {
            case 0:
            case 1:
                ox = ta;
                oy = 0.0F;
                oz = tb;
                break;
            case 2:
            case 3:
                ox = ta;
                oy = tb;
                oz = 0.0F;
                break;
            default:
                ox = 0.0F;
                oy = tb;
                oz = ta;
                break;
        }
        CarveBevel.use(FACE_X[side] + ox * s, FACE_Y[side] + oy * s, FACE_Z[side] + oz * s);
    }

    /**
     * 凹 / 凸的每一段都走这条：一块 {@code (a0,b0)-(a1,b1)} 的料，UV 原样、亮度由顶点色给。
     *
     * <p>宽度或高度塌成 0 就直接不发 —— 玩家把遮罩宽度调到 4px 时，14px 的洞里
     * {@code ba0..ba1} 只剩 6px，某些边可能因为内缩夹取变成 0，发出去是退化四边形
     * （渲染器会画成一条线或 NaN）。这里挡掉。
     */
    private static void strip(RenderBlocks rb, Block block, int x, int y, int z, int side,
                              IIcon ic, float shade, double eps,
                              double a0, double b0, double a1, double b1) {
        if (ic == null || a1 - a0 < 1.0E-6D || b1 - b0 < 1.0E-6D) {
            return;
        }
        quadRaw(rb, block, x, y, z, side, ic, shade, eps, a0, b0, a1, b1);
    }

    /**
     * 发一块高度场。四个角的高度来自 {@link #HEIGHT}，UV 仍按面上的 (a,b) 1:1 取，
     * 绕序照抄 {@code RenderBlocks.renderFaceXxx} 不开 AO 的那一支。
     *
     * <p>{@code renderFace} 发不出四个角高度不同的面，所以这里直接
     * {@code addVertexWithUV}。法线由这一块自己的三条边叉乘得到，
     * 光影无论用顶点法线还是对位置求导，读到的都是这块坡。
     */
    private void emitCell(RenderBlocks rb, Block block, int x, int y, int z, int side,
                                 IIcon ic, float shade, double eps,
                                 int c0, int r0, int c1, int r1, double cell) {
        if (ic == null || c1 <= c0 || r1 <= r0) {
            return;
        }
        double a0 = c0 * cell;
        double b0 = r0 * cell;
        double a1 = c1 * cell;
        double b1 = r1 * cell;
        double h00 = HEIGHT[r0][c0];
        double h10 = HEIGHT[r0][c1];
        double h01 = HEIGHT[r1][c0];
        double h11 = HEIGHT[r1][c1];
        double lift = eps;
        // 贴着表面的角外推一截，避开宿主面的深度冲突。
        // 已经沉进去或抬起来的角不再加，否则坡的起点会离开轮廓。
        place(P0, side, x, y, z, a0, b0, h00 + (Math.abs(h00) < 1.0E-8D ? lift : 0.0D));
        place(P1, side, x, y, z, a1, b0, h10 + (Math.abs(h10) < 1.0E-8D ? lift : 0.0D));
        place(P2, side, x, y, z, a1, b1, h11 + (Math.abs(h11) < 1.0E-8D ? lift : 0.0D));
        place(P3, side, x, y, z, a0, b1, h01 + (Math.abs(h01) < 1.0E-8D ? lift : 0.0D));
        int[] order = WIND[side];
        double[][] corner = corners;
        double[] q0 = corner[order[0]];
        double[] q1 = corner[order[1]];
        double[] q2 = corner[order[2]];
        float nx = (float) ((q1[1] - q0[1]) * (q2[2] - q0[2]) - (q1[2] - q0[2]) * (q2[1] - q0[1]));
        float ny = (float) ((q1[2] - q0[2]) * (q2[0] - q0[0]) - (q1[0] - q0[0]) * (q2[2] - q0[2]));
        float nz = (float) ((q1[0] - q0[0]) * (q2[1] - q0[1]) - (q1[1] - q0[1]) * (q2[0] - q0[0]));
        float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (len < 1.0E-6F) {
            nx = FACE_X[side];
            ny = FACE_Y[side];
            nz = FACE_Z[side];
        } else {
            nx /= len;
            ny /= len;
            nz /= len;
            if (nx * FACE_X[side] + ny * FACE_Y[side] + nz * FACE_Z[side] < 0.0F) {
                nx = -nx;
                ny = -ny;
                nz = -nz;
            }
        }
        Tessellator tess = Tessellator.instance;
        tess.setNormal(nx, ny, nz);
        tess.setColorOpaque_F(shade, shade, shade);
        for (int k = 0; k < 4; k++) {
            int id = order[k];
            double a = (id == 1 || id == 2) ? a1 : a0;
            double b = (id >= 2) ? b1 : b0;
            double[] p = corner[id];
            if ((style & 32) != 0) a = 1-a;
            for (int turn=0; turn<((style>>3)&3); turn++) {
                double tmp=a; a=1-b; b=tmp;
            }
            tess.addVertexWithUV(p[0], p[1], p[2], uvU(ic, side, a), uvV(ic, side, b));
        }
    }

    /** 角点下标：0=(a0,b0) 1=(a1,b0) 2=(a1,b1) 3=(a0,b1)。顺序是各面 renderFace 的绕序。 */
    private final double[][] corners = {P0, P1, P2, P3};
    private static final int[][] WIND = {
            {3, 0, 1, 2},
            {2, 1, 0, 3},
            {3, 2, 1, 0},
            {3, 0, 1, 2},
            {2, 3, 0, 1},
            {1, 0, 3, 2}
    };

    /** 面上的 (a,b) 加上沿面法线的高度，写进 {@code out}。正高度朝外。 */
    static void place(double[] out, int side, int x, int y, int z,
                              double a, double b, double h) {
        switch (side) {
            case 0:
                out[0] = x + a;
                out[1] = y - h;
                out[2] = z + b;
                break;
            case 1:
                out[0] = x + a;
                out[1] = y + 1.0D + h;
                out[2] = z + b;
                break;
            case 2:
                out[0] = x + a;
                out[1] = y + b;
                out[2] = z - h;
                break;
            case 3:
                out[0] = x + a;
                out[1] = y + b;
                out[2] = z + 1.0D + h;
                break;
            case 4:
                out[0] = x - h;
                out[1] = y + b;
                out[2] = z + a;
                break;
            default:
                out[0] = x + 1.0D + h;
                out[1] = y + b;
                out[2] = z + a;
                break;
        }
    }

    /** 和 renderFace 不开旋转时的 U 同一套：北面、东面的 a 是反的。 */
    private static double uvU(IIcon ic, int side, double a) {
        double u = (side == 2 || side == 5) ? (1.0D - a) * 16.0D : a * 16.0D;
        return ic.getInterpolatedU(u);
    }

    /** 侧面的 v 以方块顶为 0，和 renderFace 一致。顶面和底面的 v 跟着 b。 */
    private static double uvV(IIcon ic, int side, double b) {
        double v = side >= 2 ? (1.0D - b) * 16.0D : b * 16.0D;
        return ic.getInterpolatedV(v);
    }

    /**
     * 和 {@link #strip} 同一块几何，但颜色是<b>三个通道各自给</b> —— 文字层的发光字要暖白。
     *
     * <p>0.91.6 起文字是<b>几何</b>（见 {@link CarveText}）：一笔就是一个四边形，
     * 顶点色就是字的颜色，<b>没有 alpha、没有混合</b>。这条路和材质层完全同一套调用，
     * 烘进区块网格之后任何光影设置下都必然可见。
     */
    public static void solidQuad(RenderBlocks rb, Block block, int x, int y, int z, int side,
                                 IIcon ic, float r, float g, float b, double eps,
                                 double a0, double b0, double a1, double b1) {
        if (ic == null || a1 - a0 < 1.0E-6D || b1 - b0 < 1.0E-6D) {
            return;
        }
        setBounds(rb, side, a0, b0, a1, b1, eps);
        Tessellator tess = Tessellator.instance;
        tess.setColorOpaque_F(r, g, b);
        if (side >= 0 && side < FACE_X.length) {
            tess.setNormal(FACE_X[side], FACE_Y[side], FACE_Z[side]);
        }
        renderFace(rb, block, x, y, z, side, ic);
    }

    /**
     * 把"内缩后的那一块几何"重新铺满<b>整张图标</b>（0.91.4）。
     *
     * <h3>为什么需要它</h3>
     * {@code RenderBlocks.renderFaceXxx} 的 UV 是<b>按包围盒算</b>的
     * （{@code getInterpolatedU(renderMinX * 16)}）—— 几何缩到 1/16~15/16，
     * UV 就跟着只取图标中间 87.5%。对平铺的噪声纹理看不出来，但
     * <b>带 CTM 的方块，边框、横条、内凹角全在那被裁掉的边缘 1~2px 里</b>，
     * 于是"雕完内部就没有连接效果了"（玩家 0.91.3 反馈的原话）。
     *
     * <p>这里把几何和 UV <b>解耦</b>：几何仍然内缩（槽壁那一圈留给方块自己的面），
     * 但 UV 从 0 到 1 铺满整图 —— 整块材质压进垫子里，图案完整。
     * 压缩比例就是内缩量（1px / 16 = 6.25%），肉眼几乎看不出。
     *
     * <p>四边全连（{@code a0=0,b0=0,a1=1,b1=1}）时直接返回原图标，零开销。
     */
    private static IIcon fillUv(IIcon ic, double a0, double b0, double a1, double b1) {
        if (ic == null) {
            return null;
        }
        boolean full = a0 <= 1.0E-6D && b0 <= 1.0E-6D
                && a1 >= 1.0D - 1.0E-6D && b1 >= 1.0D - 1.0E-6D;
        return full ? ic : new FillUv(ic, a0, b0, a1, b1);
    }

    /** 只改 UV 的图标装饰器：{@code d} 在 {@code [a0*16, a1*16]} 之间，映射回整图 0..1。 */
    private static final class FillUv implements IIcon {

        private final IIcon base;
        private final double a0;
        private final double b0;
        private final double a1;
        private final double b1;

        FillUv(IIcon base, double a0, double b0, double a1, double b1) {
            this.base = base;
            this.a0 = a0;
            this.b0 = b0;
            // 除零保险：内缩量到 1 时（不该发生）退回整图
            this.a1 = a1 > a0 ? a1 : a0 + 1.0E-4D;
            this.b1 = b1 > b0 ? b1 : b0 + 1.0E-4D;
        }

        @Override
        public float getInterpolatedU(double d) {
            return base.getInterpolatedU(((d / 16.0D - a0) / (a1 - a0)) * 16.0D);
        }

        @Override
        public float getInterpolatedV(double d) {
            // 有些面（YPos）传进来的 d 是反的，线性映射双向都对，不用分面处理
            return base.getInterpolatedV(((d / 16.0D - b0) / (b1 - b0)) * 16.0D);
        }

        @Override
        public float getMinU() {
            return base.getMinU();
        }

        @Override
        public float getMaxU() {
            return base.getMaxU();
        }

        @Override
        public float getMinV() {
            return base.getMinV();
        }

        @Override
        public float getMaxV() {
            return base.getMaxV();
        }

        @Override
        public int getIconWidth() {
            return base.getIconWidth();
        }

        @Override
        public int getIconHeight() {
            return base.getIconHeight();
        }

        @Override
        public String getIconName() {
            return base.getIconName();
        }
    }

    /**
     * 把包围盒设成"这一小块所在的那个平面"，并沿面法线外推 {@code eps}。
     *
     * <p>轴序照抄 {@code RenderBlocks}：底/顶 (a→x, b→z)，北/南 (a→x, b→y)，西/东 (a→z, b→y)。
     * 外推用<b>定值</b>不是按比例放大 —— 按比例会把面心留在原地，中心照样闪烁。
     */
    private static void setBounds(RenderBlocks rb, int side,
                                  double a0, double b0, double a1, double b1, double e) {
        switch (side) {
            case 0:
                rb.setRenderBounds(a0, -e, b0, a1, -e, b1);
                break;
            case 1:
                rb.setRenderBounds(a0, 1.0D + e, b0, a1, 1.0D + e, b1);
                break;
            case 2:
                rb.setRenderBounds(a0, b0, -e, a1, b1, -e);
                break;
            case 3:
                rb.setRenderBounds(a0, b0, 1.0D + e, a1, b1, 1.0D + e);
                break;
            case 4:
                rb.setRenderBounds(-e, b0, a0, -e, b1, a1);
                break;
            default:
                rb.setRenderBounds(1.0D + e, b0, a0, 1.0D + e, b1, a1);
                break;
        }
    }

    private static void renderFace(RenderBlocks rb, Block block, int x, int y, int z,
                                   int side, IIcon ic) {
        switch (side) {
            case 0:
                rb.renderFaceYNeg(block, x, y, z, ic);
                break;
            case 1:
                rb.renderFaceYPos(block, x, y, z, ic);
                break;
            case 2:
                rb.renderFaceZNeg(block, x, y, z, ic);
                break;
            case 3:
                rb.renderFaceZPos(block, x, y, z, ic);
                break;
            case 4:
                rb.renderFaceXNeg(block, x, y, z, ic);
                break;
            default:
                rb.renderFaceXPos(block, x, y, z, ic);
                break;
        }
    }

    /**
     * 自己 + 六邻取最大 —— <b>满格不透明方块必须这么取光</b>。
     *
     * <p>满格不透明块自己那一格的 light 恒为 0（光进不来），只取自己会把整层压成黑。
     * 汉麻面（0.76.9）和定制板（0.78.6）各栽过一次，都是这个原因。
     */
    public static int packedAround(IBlockAccess world, int x, int y, int z) {
        int best = 0;
        for (int k = -1; k < 6; k++) {
            int px = k < 0 ? x : x + DX[k];
            int py = k < 0 ? y : y + DY[k];
            int pz = k < 0 ? z : z + DZ[k];
            int p = world.getLightBrightnessForSkyBlocks(px, py, pz, 0);
            int sky = Math.max((p >> 20) & 15, (best >> 20) & 15);
            int blk = Math.max((p >> 4) & 15, (best >> 4) & 15);
            best = (sky << 20) | (blk << 4);
        }
        return best;
    }
}
