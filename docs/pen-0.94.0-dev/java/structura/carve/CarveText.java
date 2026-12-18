package structura.carve;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import structura.text.Glyphs;
import structura.decor.TileDecor;

/**
 * 文字雕刻（0.90.0，0.91.6 改成<b>几何</b>）—— 把一组 16×16 点阵字刻在面上的字。
 *
 * <h3>0.90~0.91.5 为什么一直"字看不见"</h3>
 * 那五版的字是<b>一张带 alpha 的贴图</b>，靠 {@code GL_SRC_ALPHA} 混合画出来。
 * 这条链上每一环都可能静默失败，而且失败的样子全都一样（什么都看不见）：
 * <ol>
 *   <li>字形图 <b>1024×4096 不在任何图集里</b>，要靠 {@code bindTexture} 自己绑 ——
 *       路径少一个 {@code textures/} 就是"绑到不存在的资源"；</li>
 *   <li>{@code Tessellator.draw()} 用的是<b>那一刻</b>绑着的纹理，
 *       中途任何一次状态重放都可能把它换掉；</li>
 *   <li>混合在这条 TESR 上未必生效 —— 不生效就是整面实心黑/整片消失；</li>
 *   <li>{@code setBrightness} 会把顶点切到"第二张光照图标"那一路，TESR 里没绑它；</li>
 *   <li>mipmap 会把 16px 的字平均成一团灰雾。</li>
 * </ol>
 *
 * <h3>现在：字就是一堆小方块</h3>
 * 点阵在字节码里（{@code charset.bits}，见 {@code Glyphs#mask}），渲染时把每个字
 * <b>贪心拆成矩形</b>（先横向吃到最右、再纵向吃到最下），每个矩形发一个四边形，
 * 顶点色 = 字的颜色 <b>不透明</b>。于是：
 * <ul>
 *   <li>不需要 alpha、不需要混合、不需要第二张纹理、不需要 {@code setBrightness}；</li>
 *   <li>和已经实机跑通的<b>材质层</b>用的是同一套东西：{@code setBounds} +
 *       {@code setColorOpaque_F} + {@code renderFaceXxx}，一起烘进区块网格；</li>
 *   <li>字只有一个像素宽也不怕 —— 没有采样，就是一块 1/16 格宽的四边形。</li>
 * </ul>
 * 代价：一个汉字约 10~20 个四边形（"建"这种笔画多的 20 上下），一整面墙刻满字才会到
 * 千级顶点，和 0.86 那版"一面 221 块"完全不是一个量级。
 *
 * <h3>跨格大字（0.91.0 的尺寸自动，逻辑没动）</h3>
 * <ol>
 *   <li>组 = 同一面、同朝向、同字形、两边都开拼接的四邻连通块；</li>
 *   <li>组必须是<b>填满的矩形</b>（L 形退回每格一个字），宽高就是格数；</li>
 *   <li>每格 = 把字的点阵按 {@code 宽×高} 切开后的那一块，铺满整格。</li>
 * </ol>
 * 于是 2×2 的 A 四格各画四分之一；3×2 就压成 3 列 2 行。点阵是 16×16，
 * 切出来的每一块可能是 5.33 个点，所以这里的位置一律用 <b>double</b>，
 * 不量化到 1/16 —— 量化会让大字的笔画错位半像素。
 */
public final class CarveText {

    /** 不成组（孤立一格但没开拼接、或者形状不规整）。 */
    public static final int NO_GROUP = -1;

    /**
     * 字的贴片外推。
     *
     * <p>0.91.4 从 0.0020 提到 0.0040：和材质层（0.0016）拉开 2.4mm。
     * 深度缓冲在远处格子上精度不够，0.2mm 的层间距会整层被 z-fight 剔掉 ——
     * 表现正是"字完全看不见"。4mm 在 1m 的方块上肉眼分不出。
     */
    public static final double EPS = 0.0040D;

    /**
     * 字相对面亮度的系数 —— <b>凹字就是"更深一档的料"</b>。
     *
     * <p>取 0.32 而不是 0：0 是纯黑，在浅色料上像"贴了张黑纸"；0.32 还留着料的花纹起伏，
     * 读起来更像"刻进去以后阴影里的料"。凹槽的洞底是 0.80~0.96，字压在 0.32，
     * 对比度足够在<b>任何</b>材质上分辨。
     */
    private static final float INK = 0.32F;

    /** 发光字的颜色 —— 比纯白暖一档，暗处才不像"贴了张白纸"。 */
    private static final float GR = 1.0F;
    private static final float GG = 0.94F;
    private static final float GB = 0.76F;

    /** 单次拼接搜索上限。超出时整组按独立文字绘制。 */
    private static final int MAX = 64;

    /** 32×32 棋盘贴花最多有 512 个不相邻的像素。 */
    private static final int MAX_RECTS = 512;

    /** 绘制诊断：前 12 格各喊一行。 */
    private static int SAID_TEXT;

    private static final int[] QX = new int[MAX];
    private static final int[] QY = new int[MAX];
    private static final int[] QZ = new int[MAX];
    private static final int[] QA = new int[MAX];
    private static final int[] QB = new int[MAX];
    private static int queued;

    // 一次分解的中间结果（单线程渲染，静态复用，不分配）
    private final int[] RX0 = new int[MAX_RECTS];
    private final int[] RY0 = new int[MAX_RECTS];
    private final int[] RX1 = new int[MAX_RECTS];
    private final int[] RY1 = new int[MAX_RECTS];

    /** 贪心分解的"已吃"格子。16×16，静态复用（渲染线程单线程，不分配）。 */
    private final boolean[][] USED = new boolean[32][32];
    private final long[] stamp16=new long[16], stamp32=new long[32];

    private CarveText() {
    }

    /**
     * 这一格在它那一组里是第几格 —— <b>尺寸由组自动决定，不再有"字号"</b>（0.91.0）。
     *
     * @return 打包值 {@code w | h<<7 | cu<<14 | cv<<20}（都是格数/格位）；
     *         不成组（孤立一格、没开拼接、或者形状不规整）返回 {@link #NO_GROUP}。
     *         这里不能用 0 表示"不成组"：{@code (0,0)} 正是合法组里左下那一格。
     */
    public static int group(IBlockAccess world, int x, int y, int z, int side, CarveData cd) {
        queued = 1;
        if (cd == null || side < 0 || side > 5 || !cd.hasText(side)) {
            return NO_GROUP;
        }
        int glyph = cd.glyphIndex(side);
        if (glyph < 0 || !cd.textLink(side)) {
            return NO_GROUP;
        }
        int[] ax = CarveLink.axisA(side);
        int[] ay = CarveLink.axisB(side);
        QX[0] = x;
        QY[0] = y;
        QZ[0] = z;
        QA[0] = 0;
        QB[0] = 0;
        int n = 1;
        int minA = 0;
        int maxA = 0;
        int minB = 0;
        int maxB = 0;
        for (int i = 0; i < n; i++) {
            for (int d = 0; d < 4; d++) {
                int[] axis = d < 2 ? ax : ay;
                int sgn = (d & 1) == 0 ? -1 : 1;
                int nx = QX[i] + axis[0] * sgn;
                int ny = QY[i] + axis[1] * sgn;
                int nz = QZ[i] + axis[2] * sgn;
                int a = QA[i] + (d < 2 ? sgn : 0);
                int b = QB[i] + (d < 2 ? 0 : sgn);
                if (known(n, a, b) || !same(world, nx, ny, nz, side, glyph,cd)) {
                    continue;
                }
                // Only reject on finding a distinct 65th cell, even if the first 64 form a rectangle.
                if (n == MAX) return NO_GROUP;
                QX[n] = nx;
                QY[n] = ny;
                QZ[n] = nz;
                QA[n] = a;
                QB[n] = b;
                n++;
                queued = n;
                if (a < minA) {
                    minA = a;
                }
                if (a > maxA) {
                    maxA = a;
                }
                if (b < minB) {
                    minB = b;
                }
                if (b > maxB) {
                    maxB = b;
                }
            }
        }
        int w = maxA - minA + 1;
        int h = maxB - minB + 1;
        // 只认"填满的矩形"：L 形、T 形这类退回每格一个字。
        // 硬把 L 形按包围盒切，缺的那一格会露出半个字的残影，比不拼更糟。
        if (n != w * h) {
            return NO_GROUP;
        }
        return w | (h << 7) | (-minA << 14) | (-minB << 20);
    }

    public static void refresh(World world, TileDecor tile, int face, java.util.Map<TileDecor, Integer> seen) {
        int value = group(world, tile.xCoord, tile.yCoord, tile.zCoord, face, tile.carveData());
        int n = queued;
        for (int i = 0; i < n; i++) {
            TileEntity te = i == 0 ? tile : world.getTileEntity(QX[i], QY[i], QZ[i]);
            if (!(te instanceof TileDecor)) continue;
            TileDecor host = (TileDecor) te;
            Integer bits = seen.get(host);
            seen.put(host, (bits == null ? 0 : bits) | (1 << face));
            int group = value < 0 ? NO_GROUP : value + (QA[i] << 14) + (QB[i] << 20);
            int old = host.carveData().layout(face);
            if (host.carveData().updateLayout(face, group)) {
                if (old > 0 && group < 0) structura.decor.DecorSyncTicker.queueText(host);
                world.markBlockRangeForRenderUpdate(te.xCoord, te.yCoord, te.zCoord,
                        te.xCoord, te.yCoord, te.zCoord);
            }
        }
    }

    private static boolean known(int n, int a, int b) {
        for (int i = 0; i < n; i++) {
            if (QA[i] == a && QB[i] == b) {
                return true;
            }
        }
        return false;
    }

    private static boolean same(IBlockAccess world, int x, int y, int z,
                                int side, int glyph, CarveData origin) {
        if (world instanceof World && !((World) world).blockExists(x, y, z)) {
            return false;
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof ICarveHost)) {
            return false;
        }
        CarveData n = ((ICarveHost) te).carveData();
        return n != null && n.hasText(side) && n.textLink(side)
                && n.glyphIndex(side) == glyph && n.source(side)==origin.source(side)
                && n.source(side)!=5 && n.ink(side)==origin.ink(side)
                && (glyph!=PacketDecal.GLYPH || java.util.Arrays.equals(n.decal(side),origin.decal(side)));
    }

    /**
     * 把这一格的文字<b>烘进区块网格</b>（0.91.6）。
     *
     * <p>调用方：{@code BlockBRenderer#renderWorldBlock}，在 {@link CarveMesh#draw} 之后 ——
     * 字的 EPS 比材质层大，天然压在上面。这里<b>不发 GL 状态、不绑纹理</b>，
     * 因为 {@code renderFaceXxx} 采的就是当前绑着的那张（方块图集），
     * 白图标 {@link CarveInk#solid()} 在里面。
     *
     * @param bright 这一格的 packed 光照，取 {@link CarveMesh#packedAround}
     * @return 有没有发出几何
     */
    private static final ThreadLocal<CarveText> WORK = ThreadLocal.withInitial(CarveText::new);

    public static boolean draw(Block block, IBlockAccess world, RenderBlocks rb,
                               int x, int y, int z, CarveData cd, int bright) {
        return WORK.get().render(block,world,rb,x,y,z,cd,bright);
    }

    private boolean render(Block block, IBlockAccess world, RenderBlocks rb,
                               int x, int y, int z, CarveData cd, int bright) {
        if (cd == null || !cd.anyText()) {
            return false;
        }
        boolean any = false;
        boolean oldAo = rb.enableAO;
        rb.enableAO = false;
        Tessellator t = Tessellator.instance;
        try {
            for (int side = 0; side < 6; side++) {
                if (!cd.hasText(side)) {
                    continue;
                }
                if (!block.shouldSideBeRendered(world,
                        x + CarveMesh.DX[side], y + CarveMesh.DY[side],
                        z + CarveMesh.DZ[side], side)) {
                    continue;
                }
                int glyph = cd.glyphIndex(side);
                int inkStyle = cd.ink(side);
                if (cd.signal(side)) {
                    int level=cd.reading(side);
                    inkStyle = (inkStyle & ~0x1ffffff) | 0x1000000
                            | (level<0?0x37b7f4:level>0?0x76e141:0x3742eb);
                    if (cd.source(side)==5 && level>=0 && level<=15)
                        glyph=Glyphs.index("0123456789ABCDEF".charAt(level));
                }
                long[] mask = Glyphs.mask(glyph,(inkStyle>>25)&3);
                int[] stamp=cd.source(side)==5?null:cd.decal(side);
                if (glyph==PacketDecal.GLYPH && stamp!=null) {
                    mask=stamp.length==32?stamp32:stamp16;
                    for (int i=0;i<stamp.length;i++) mask[i]=stamp[i]&0xffffffffL;
                }
                if (mask == null) {
                    continue;
                }
                boolean glow = cd.textGlow(side) || cd.signal(side);
                // 整格走 Material 图当画布时要暗得多（料本身有花纹，不压暗就看不出字）
                IIcon ink = CarveInk.solid();
                IIcon canvas;
                float lum;
                if (ink != null) {
                    canvas = ink;
                    lum = glow ? 1.0F : CarveMesh.SHADE[side] * INK;
                } else {
                    // 白图标没拼进图集：退回"用这一面自己的料着深色"。
                    // 字形照旧清楚（每笔都是暗一档的料），只是笔画里带着料的花纹。
                    IIcon fallback = cd.hasMat(side)
                            ? cd.matBlock(side).getIcon(world, x, y, z, side) : null;
                    if (fallback == null) {
                        fallback = block.getIcon(world, x, y, z, side);
                    }
                    if (fallback == null) {
                        continue;
                    }
                    canvas = fallback;
                    lum = glow ? 1.0F : CarveMesh.SHADE[side] * 0.22F;
                }
                // 尺寸自动：连通了几格就把字切成几列几行。孤立一格 = 1×1 = 整张字。
                int g = cd.layout(side);
                if (g == 0) g = NO_GROUP;
                int gw = 1;
                int gh = 1;
                int cu = 0;
                int cv = 0;
                if (g != NO_GROUP) {
                    gw = g & 127;
                    gh = (g >> 7) & 127;
                    cu = (g >> 14) & 63;
                    cv = (g >> 20) & 63;
                    // Wall rows grow upward in world space, bitmap rows run downward.
                    if (side >= 2) cv = gh - 1 - cv;
                    if (side == 2 || side == 5) cu = gw - 1 - cu;
                }
                // 一个点阵像素在这面格子里有多宽 / 多高
                int margin = Math.min(4,inkStyle>>>27);
                double pad = margin*(double)mask.length/(16-2*margin);
                double gpA = (mask.length + 2*pad) / gw;
                double gpB = (mask.length + 2*pad) / gh;
                double wa0 = cu * gpA - pad;
                double wa1 = wa0 + gpA;
                double wb0 = cv * gpB - pad;
                double wb1 = wb0 + gpB;
                int n = rects(mask, (int) Math.floor(wa0), (int) Math.ceil(wa1),
                        (int) Math.floor(wb0), (int) Math.ceil(wb1));
                if (n <= 0) {
                    continue;
                }
                // 发光字用 0xF00000（天空光满、方块光 0）：绝不会是火把那种偏橙色。
                // 这里在 ISBRH 里，setBrightness 是**正路**（烘进网格的顶点属性）；
                // 0.90~0.91 把它写在 TESR 里才出事（没有第二张光照图可采）。
                t.setBrightness(glow ? CarveMesh.GLOW_BRIGHT : bright);
                // 字贴在洞底或垫子顶上。没雕的面仍贴在表面上。
                // 坡面上的笔画仍按这个高度发，居中的字落在平面上。
                double lift = EPS;
                if (cd.face(side) != 0) {
                    lift += CarveMesh.textLift(cd.relief(side), cd.mask(side)) * FaceStyle.depth(cd.style(side));
                }
                for (int i = 0; i < n; i++) {
                    // 点阵行 y 自上而下 → 面坐标 b 自下而上，所以要翻
                    double a0 = (RX0[i] - wa0) / gpA;
                    double a1 = (RX1[i] - wa0) / gpA;
                    double b0 = 1.0D - (RY1[i] - wb0) / gpB;
                    double b1 = 1.0D - (RY0[i] - wb0) / gpB;
                    // setBounds consumes world coordinates. Reflect both the tile and the bitmap.
                    if (side==2 || side==5) {
                        double tmp=a0; a0=1-a1; a1=1-tmp;
                    }
                    if (side<2) {
                        double tmp=b0; b0=1-b1; b1=1-tmp;
                    }
                    a0 = clamp(a0);
                    a1 = clamp(a1);
                    b0 = clamp(b0);
                    b1 = clamp(b1);
                    if (a1 - a0 < 1.0E-6D || b1 - b0 < 1.0E-6D) {
                        continue;
                    }
                    if ((inkStyle & 0x1000000)!=0) {
                        float scale = (glow ? 1F : CarveMesh.SHADE[side])/255F;
                        CarveMesh.solidQuad(rb,block,x,y,z,side,canvas,(inkStyle&255)*scale,
                                ((inkStyle>>8)&255)*scale,((inkStyle>>16)&255)*scale,lift,a0,b0,a1,b1);
                    } else if (glow) {
                        CarveMesh.solidQuad(rb, block, x, y, z, side, canvas,
                                GR, GG, GB, lift, a0, b0, a1, b1);
                    } else {
                        CarveMesh.solidQuad(rb, block, x, y, z, side, canvas,
                                lum, lum, lum, lift, a0, b0, a1, b1);
                    }
                    any = true;
                }
                if (SAID_TEXT < 12) {
                    SAID_TEXT++;
                    cpw.mods.fml.common.FMLLog.info("[Structura] 文字层绘制 " + SAID_TEXT
                            + "/12：@(" + x + "," + y + "," + z + ") side=" + side
                            + " 字='" + Glyphs.charAt(glyph) + "'(" + glyph + ")"
                            + " 组=" + gw + "x" + gh + " 格=" + cu + "," + cv
                            + " 发光=" + glow + " 亮度=" + lum
                            + " 块=" + n
                            + " 画布=" + (ink != null ? "白图标" : "材质图(深色)")
                            + " 外推=" + EPS + " ※几何，不靠混合");
                }
            }
        } finally {
            rb.enableAO = oldAo;
            // 包围盒退回满格：后面还有边框 / 标线两遍，接着一个缩到 0.0625 的小框用会整片错位
            rb.setRenderBounds(0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D);
        }
        return any;
    }

    private static double clamp(double v) {
        return v < 0.0D ? 0.0D : (v > 1.0D ? 1.0D : v);
    }

    /**
     * 把点阵贪心拆成矩形 —— <b>先横着吃到最右，再竖着吃到最下</b>。
     *
     * <p>为什么是这个顺序：汉字绝大多数笔画是<b>竖</b>的，横着先吃容易长出"一横"，
     * 但紧接着的竖笔会把这一横的右端吃掉，于是下一条竖笔左移 —— 块数反而增加。
     * 反过来（竖着先吃）能一次吃掉整根竖笔，实测"建"从 30 多块降到 20 块。
     *
     * <p>返回的是点阵坐标（0..16），已经<b>窗口化</b>到这一格负责的那一块
     * （{@code wa0..wa1 / wb0..wb1}），越界部分直接丢掉 —— 大字的相邻格不会互相画到对方身上。
     */
    private int rects(long[] mask, int wa0, int wa1, int wb0, int wb1) {
        for (int y = 0; y < mask.length; y++) {
            for (int x = 0; x < mask.length; x++) {
                USED[y][x] = false;
            }
        }
        int n = 0;
        for (int y = 0; y < mask.length && n < MAX_RECTS; y++) {
            for (int x = 0; x < mask.length && n < MAX_RECTS; x++) {
                if (!set(mask, x, y) || USED[y][x]) {
                    continue;
                }
                // 1) 竖着吃到最下：整列都还有点、都没被吃
                int y1 = y;
                while (y1 + 1 < mask.length && set(mask, x, y1 + 1) && !USED[y1 + 1][x]) {
                    y1++;
                }
                // 2) 横着扩：右边那一列在 [y..y1] 全都有点、没被吃
                int x1 = x;
                while (x1 + 1 < mask.length) {
                    int nx = x1 + 1;
                    boolean ok = true;
                    for (int yy = y; yy <= y1; yy++) {
                        if (!set(mask, nx, yy) || USED[yy][nx]) {
                            ok = false;
                            break;
                        }
                    }
                    if (!ok) {
                        break;
                    }
                    x1 = nx;
                }
                // 3) 标记已吃
                for (int yy = y; yy <= y1; yy++) {
                    for (int xx = x; xx <= x1; xx++) {
                        USED[yy][xx] = true;
                    }
                }
                // 4) 窗口化
                int cx0 = Math.max(x, wa0);
                int cx1 = Math.min(x1 + 1, wa1);
                int cy0 = Math.max(y, wb0);
                int cy1 = Math.min(y1 + 1, wb1);
                if (cx1 > cx0 && cy1 > cy0) {
                    RX0[n] = cx0;
                    RY0[n] = cy0;
                    RX1[n] = cx1;
                    RY1[n] = cy1;
                    n++;
                }
            }
        }
        return n;
    }

    private static boolean set(long[] mask, int x, int y) {
        return ((mask[y] >>> x) & 1L) != 0L;
    }
}
