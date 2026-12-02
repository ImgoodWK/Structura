package structura.ctm;

import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

import structura.decor.DecorExtra;
import structura.render.OilFilm;

/**
 * 印记那一遍的<b>几何发射器</b> —— 把 {@link WearCut} 算出来的裁形落成四边形。
 *
 * <h3>两条路，各有各的理由</h3>
 *
 * <p><b>ISBRH（{@link #emit}）</b>：走 {@code RenderBlocks.renderFaceXxx} 逐小块发。
 * 0.54.0 自己拿 {@code Tessellator.instance} 写顶点，实机<b>一格印记都看不见</b>
 * （2026-11-26 验收：七种全无，满亮度、强制 alpha=1、改画红色都不出现）。
 * 根因是渲染栈：本整合包用 Angelica(celeritas)，它把 {@code renderWorldBlock} 的输出
 * 直接烘进区块网格，而这条采集通道只认 {@code RenderBlocks} 发出的顶点；
 * 我们在自己类里塞进 {@code Tessellator} 的顶点永远等不到 {@code draw()}
 * （Angelica 的 {@code IsbrhTessellatorAbuseTransform} 还会把 ISBRH 里的
 * {@code draw/startDrawingQuads} 剥掉）。
 *
 * <p><b>TESR（{@link #emitTesr}）</b>：仍然自己发顶点。TESR 是每帧现画，
 * {@code Tessellator} 处于绘制态，手写的顶点一定会落屏 —— 水膜就靠这条，
 * 这样才能把"边上该不该收口"写进<b>顶点 alpha</b>，边缘是柔的。
 *
 * <p>两条路的区别只有一件：{@code renderFaceXxx} 内部是 {@code setColorOpaque_F}，
 * <b>alpha 恒 255</b>，所以 ISBRH 那条只能做块级二值；TESR 那条能逐顶点给 alpha。
 *
 * <h3>小块怎么切</h3>
 * 每个面切成 {@code GRID × GRID} 块，每块的中心按 {@link WearCut#cut} 算一个系数。
 * ISBRH：过 {@link #THR} 就整块画，否则整块不画（{@link #GRID}=8 → 台阶 8px，
 * 轮廓主要由贴图自身的不规则 alpha 决定，块级裁形只负责"格边要不要收"）。
 * TESR：把系数写进四个顶点的 alpha，交给 alpha test / 混合。
 */
public final class WearMesh {

    /**
     * 每个面切成 {@code GRID × GRID} 小块。16 → 4px 台阶；<b>32 → 2px（顶点 ×4）</b>。
     *
     * <p>0.55.0 从 8 提到 12，0.56.0 提到 16；<b>0.63.0 提到 32</b>：形状改成 CTM 式
     * "多瓣团 + 边桥"之后，桥宽 1/2 格 = 32px，16 分段只有 8 块、桥缘会明显锯齿。
     * 32 分段 = 2px，桥缘有 16 块可表达，正好贴住 32px 贴图本身的像素粒度。
     * 只有"这一面确实跨在边界上"才按格细分，内部格仍是一个四边形，所以代价可控；
     * 想退回旧粒度加 {@code -Dstructura.wear.grid=16}。
     */
    public static final int GRID = Math.max(2, Integer.getInteger("structura.wear.grid", 32).intValue());

    /** 块级二值的阈值：小块的裁形系数高于它才算"这块有印记"。 */
    private static final double THR = 0.5D;

    /** 整面判"满覆盖 / 全空"的判定阈值 —— 留一点余量，免得边界块被当成满的。 */
    private static final double FULL = 0.985D;
    private static final double NONE = 0.015D;

    /**
     * 沿面法线的<b>定值</b>外推（格）。
     *
     * <p>这是 0.54.1 之后最要紧的一个数：印记和底材是同一张平面，谁赢完全取决于
     * 深度比较的精度。以前靠 {@code setRenderBounds(-e … 1+e)} 撑开，但那是<b>按比例</b>
     * 放大的 —— 面正中间那一点的位置根本没动，于是中心 z-fighting、边缘一层雾。
     * 现在每个面的平面坐标统一加 {@code EOUT}，整面平行外推，和底材永远差一个常数。
     */
    static final double EOUT = 0.0015D;

    /** 面明暗 —— 与 {@code RenderBlocks} 里六个 {@code renderFaceXxx} 的常量一一对应。 */
    private static final float[] SHADE = {0.5F, 1.0F, 0.8F, 0.8F, 0.6F, 0.6F};

    private static final int[] DX = {0, 0, 0, 0, -1, 1};
    private static final int[] DY = {-1, 1, 0, 0, 0, 0};
    private static final int[] DZ = {0, 0, -1, 1, 0, 0};

    /**
     * 两种绕序，(a,b) 序列。底/南/西 用 A 组，顶/北/东 用 B 组 ——
     * 不是"看起来顺"，是把位置表代进去用右手定则算外法线 {@code (P1-P0)×(P2-P0)} 得到的。
     * 绕序反了不会报错，只是**某些朝向的印记整层不显示**。
     */
    private static final double[] OAA = {1, 1, 0, 0};
    private static final double[] OBA = {0, 1, 1, 0};
    private static final double[] OAB = {0, 0, 1, 1};
    private static final double[] OBB = {0, 1, 1, 0};

    /** 诊断：前几个 emit 打一行。 */
    private static int dbgLeft = 6;

    /**
     * 上一个 <b>ISBRH</b> 面是不是被"整面全覆盖 → 一个四边形"短路掉的。
     * 只给 {@link #emit} 的自检汇总读，别的路径（TESR）不碰它。
     */
    private static boolean lastFull;

    /** 上一个 ISBRH 面整面格点里的最小值（自检用）。 */
    private static float lastMin = 1.0F;

    /**
     * 格点采样缓存：键 = 坐标 + 面 + 类型 + 掩码，值 = {@code (GRID+1)²} 个系数。
     * 满了整表清空（一次几十微秒），不做 LRU —— 这层只为了 TESR 每帧不再重算噪声。
     */
    private static final java.util.HashMap<Long, float[]> CACHE =
            new java.util.HashMap<Long, float[]>();
    private static final int CACHE_MAX = 2000;

    /**
     * 诊断开关（验收用，默认关）：
     * <ul>
     *   <li>{@code -Dstructura.wear.tesr.flat=true} → TESR 那条路的顶点色强制洋红、
     *       alpha 强制 1。用来判断"水膜根本没画"还是"画了但颜色不对"。</li>
     *   <li>{@code -Dstructura.wear.tesr.dbg=true} → 每个面打一行图标名 + 顶点色。</li>
     * </ul>
     */
    private static final boolean TESR_FLAT =
            Boolean.parseBoolean(System.getProperty("structura.wear.tesr.flat", "false"));

    private static final boolean TESR_DBG =
            Boolean.parseBoolean(System.getProperty("structura.wear.tesr.dbg", "false"));

    private static int tesrDbgLeft = 8;

    /**
     * 诊断开关：TESR 那条路改用<b>白色遮罩</b>（{@code ctm_wear/5_white/*}）当主体图，
     * 顶点色强制白。遮罩的 RGB 恒为 255、alpha 和原图一致 ——
     * 于是"画出来是不是白的"就只看混合有没有生效，和原图那几个蓝灰值无关。
     */
    private static final boolean TESR_MASK =
            Boolean.parseBoolean(System.getProperty("structura.wear.usemask", "false"));

    private WearMesh() {
    }

    private static boolean orderA(int side) {
        return side == 0 || side == 3 || side == 4;
    }

    // ================================================================== ISBRH：块级（进 chunk mesh）

    /**
     * 把这一格印记的可见面全发一遍 —— <b>块级二值</b>，走原版通道。
     *
     * @param rb     调用方已设好 {@code renderBounds}（满格）的 RenderBlocks
     * @param type   印记类型
     * @param r/g/b  顶点色乘子 —— 这条路上会被 {@code renderFaceXxx} 的
     *               {@code setColorOpaque_F} 覆盖，只留作日志
     * @return false 表示一个面都没发（这一格六面全被挡、或没有图）
     */
    public static boolean emit(RenderBlocks rb, Block block, IBlockAccess world,
                               int x, int y, int z, int type, int strength,
                               float r, float g, float b) {
        // begin() 之后 WearIcons 握着这一遍的有效类型，有就用它 —— 调用点不用自己合成。
        int eff = WearIcons.active ? WearIcons.effType() : type;
        if (!WearCut.known(eff)) {
            return false;
        }
        if (world == null) {
            return false;
        }
        // ---- 0.72.27：涂鸦不再是特例 ----
        // 0.72.21~0.72.26 涂鸦（以及已撤掉的八种新图案）走的是"每格撒几朵、允许压格线、
        // 溢出部分按格线切开画到隔壁"那条贴花路（GraffitiDecal）。它的失败方式很固定：
        // 隔壁那格只要不是"实心不透明方块"（网格板 / 猫道 / 任何非满块），溢出块就被丢掉，
        // 每朵于是被自己的格子齐平切断 —— 实机就是"圆角方块贴着格线拼"。
        // 现在涂鸦和其余七种一样：<b>一张 5×5 的连续画面按世界坐标取窗口</b>，
        // 邻格取邻窗，形状由 WearCut 按邻居咬边，格线不再参与构图。
        // 四邻掩码的缓存键是"本格坐标+类型"，却依赖邻居 —— 换格必须先失效
        WearCut.reset();
        // 调用方给的包围盒就是基准（满格 0..1），撑开量原样带下来
        double mnx = rb.renderMinX;
        double mny = rb.renderMinY;
        double mnz = rb.renderMinZ;
        double mxx = rb.renderMaxX;
        double mxy = rb.renderMaxY;
        double mxz = rb.renderMaxZ;
        boolean any = false;
        int quads = 0;
        int masks = 0;
        int seen = 0;
        int fulls = 0;
        float minSeen = 1.0F;
        for (int side = 0; side < 6; side++) {
            if (!block.shouldSideBeRendered(world, x + DX[side], y + DY[side], z + DZ[side], side)) {
                continue;
            }
            IIcon ic = WearIcons.icon(type, strength, side, x, y, z);
            if (ic == null) {
                continue;
            }
            int mask = WearCut.mask(world, x, y, z, side, type);
            masks = masks * 16 + mask;
            quads += face(rb, block, ic, x, y, z, side, type, mask, r, g, b,
                    mnx, mny, mnz, mxx, mxy, mxz);
            seen++;
            if (lastFull) {
                fulls++;
            }
            if (lastMin < minSeen) {
                minSeen = lastMin;
            }
            any = true;
        }
        // 收尾恢复成调用方给的范围，别把后面的标线遍带偏
        rb.setRenderBounds(mnx, mny, mnz, mxx, mxy, mxz);
        if (dbgLeft > 0) {
            dbgLeft--;
            // cov 是这一轮"实际画出来的小块 / 可见面应有的小块"。
            // 这就是"形状到底生效了没有"的唯一客观指标：
            //   cov ≈ 100% → 等于整面一画，玩家看到的是方块（0.56.0 的 78~81% 就是这个病）；
            //   cov 40~60% → 边缘真的被咬掉了一圈；
            //   cov 极低  → 形状过碎，印记快没了。
            float cov = seen == 0 ? 0.0F : (float) quads / (float) (seen * GRID * GRID);
            cpw.mods.fml.common.FMLLog.info(
                    "[Structura] WearMesh (%d,%d,%d) t=%d k=%d any=%s masks=%d quads=%d"
                            + " grid=%d cov=%.0f%% full=%d/%d min=%.3f left=%d",
                    x, y, z, type, strength, any, masks, quads,
                    GRID, cov * 100.0F, fulls, seen, minSeen, dbgLeft);
            if (cov > 0.90F && seen > 0) {
                cpw.mods.fml.common.FMLLog.info(
                        "[Structura] WearMesh (%d,%d,%d) cov=%.0f%% —— 形状几乎没生效，"
                                + "检查 WearCut 的 dmax / S_MID 是否被改回去了",
                        x, y, z, cov * 100.0F);
            }
        }
        return any;
    }

    /**
     * 一个面：<b>整面先判一次</b>，只有确实跨在团块边界上才按 {@code GRID × GRID} 细分。
     *
     * <p>三种结局：
     * <ul>
     *   <li>整面每个采样点都满覆盖 → <b>一个四边形</b>（大片印记的中间，占绝大多数）；</li>
     *   <li>整面每个采样点都空 → <b>一个都不发</b>；</li>
     *   <li>其余（边界） → 逐小块判，台阶 64/GRID 像素。</li>
     * </ul>
     * 0.54.x 是"{@code mask == 15} 就整面一块" —— 那个判据在门槛场下已经错了：
     * 四邻都接续不代表这一面全被覆盖，格心照样有洞。
     *
     * @return 实际发出的四边形数
     */
    private static int face(RenderBlocks rb, Block block, IIcon ic,
                            int x, int y, int z, int side, int type, int mask,
                            float r, float g, float b,
                            double mnx, double mny, double mnz,
                            double mxx, double mxy, double mxz) {
        int n = GRID;
        float[] L = lattice(x, y, z, side, type, mask);
        if (L == null) {
            return 0;
        }
        int m = n + 1;
        float min = 1.0F;
        for (int i = 0; i < L.length; i++) {
            if (L[i] < min) {
                min = L[i];
            }
        }
        if (min >= FULL) {
            lastFull = true;
            lastMin = min;
            // 整面都在团块里面 → 一个四边形，别为了"精确"白刷 n² 块
            bounds(rb, side, 0.0D, 0.0D, 1.0D, 1.0D, mnx, mny, mnz, mxx, mxy, mxz);
            shade(side, r, g, b);
            renderFace(rb, block, x, y, z, side, ic);
            return 1;
        }
        lastFull = false;
        lastMin = min;
        int count = 0;
        for (int i = 0; i < n; i++) {
            double a0 = (double) i / n;
            double a1 = (double) (i + 1) / n;
            for (int j = 0; j < n; j++) {
                // 小块用自己四个角点的均值判 —— 只算一次，不再额外采噪声
                double avg = 0.25D * (L[i * m + j] + L[(i + 1) * m + j]
                        + L[i * m + j + 1] + L[(i + 1) * m + j + 1]);
                if (avg < THR) {
                    continue;
                }
                double b0 = (double) j / n;
                double b1 = (double) (j + 1) / n;
                bounds(rb, side, a0, b0, a1, b1, mnx, mny, mnz, mxx, mxy, mxz);
                shade(side, r, g, b);
                renderFace(rb, block, x, y, z, side, ic);
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------ 采样格点（带缓存）

    /**
     * 这一面 {@code (GRID+1)²} 个格点的裁形系数，<b>按格缓存</b>。
     *
     * <p>为什么要有缓存：TESR 每帧都要重算同一批方块，而一次采样是 3 次值噪声 +
     * 2 次高频锯齿，12×12 的面就是 169 次。<b>不缓存的话一屏 100 格水渍每帧要算
     * 十万次噪声</b>，帧率会直接掉下去。键里带上 mask，所以隔壁刷了同类印记
     * （掩码变了）自然换一条新表，不需要任何失效广播。
     */
    private static float[] lattice(int x, int y, int z, int side, int type, int mask) {
        long key = key(x, y, z, side, type, mask);
        float[] c = CACHE.get(key);
        if (c != null) {
            return c;
        }
        int au = axisOf(BorderIcons.uDir(side));
        int av = axisOf(BorderIcons.vDir(side));
        int m = GRID + 1;
        c = new float[m * m];
        for (int i = 0; i < m; i++) {
            double a = (double) i / GRID;
            for (int j = 0; j < m; j++) {
                double b = (double) j / GRID;
                c[i * m + j] = (float) cutAt(side, type, mask, a, b, au, av, x, y, z);
            }
        }
        if (CACHE.size() >= CACHE_MAX) {
            CACHE.clear();
        }
        CACHE.put(key, c);
        return c;
    }

    private static long key(int x, int y, int z, int side, int type, int mask) {
        long k = (long) (x + 30000000) * 60000001L + (long) (z + 30000000);
        k = k * 384L + (long) (y + 64);
        k = k * 8L + (long) side;
        k = k * 8L + (long) type;
        return k * 64L + (long) mask;
    }

    // ================================================================== TESR：手写顶点（带 alpha）

    /**
     * 把这一格印记的可见面全发一遍 —— <b>逐顶点 alpha</b>，只给 TESR 用。
     *
     * <p>包围盒由调用方撑开（水膜要躲 z-fighting），这里只按 {@code renderBounds}
     * 的比例插值，所以撑开量原样带下来。
     */
    public static boolean emitTesr(RenderBlocks rb, Block block, IBlockAccess world,
                                   int x, int y, int z, int type, int strength,
                                   float r, float g, float b) {
        return emitTesrImpl(rb, block, world, x, y, z, type, strength,
                r, g, b, null, false);
    }

    /**
     * 0.61.0 油污虹彩遍：和 {@link #emitTesr} 用同一份裁形、同一套 UV，
     * 但每顶点改由 {@link OilFilm} 按膜厚 × 视线角现算颜色。
     *
     * <p>相机坐标必须在 TESR 入口还原成世界坐标（{@code x-dx} 那套），
     * 不能把相机相对的{dx/dy/dz}直接传进来 —— 那会让颜色随方块位置漂。
     */
    public static boolean emitTesrOil(RenderBlocks rb, Block block, IBlockAccess world,
                                      int x, int y, int z, int type, int strength,
                                      double camX, double camY, double camZ) {
        oilCamX = camX;
        oilCamY = camY;
        oilCamZ = camZ;
        try {
            return emitTesrImpl(rb, block, world, x, y, z, type, strength,
                    1.0F, 1.0F, 1.0F, OIL_TINT, true);
        } finally {
            oilCamX = 0.0D;
            oilCamY = 0.0D;
            oilCamZ = 0.0D;
        }
    }

    /** 逐顶点上色回调。普通印记传 null，走原来的固定顶点色。 */
    public interface Tint {
        void color(double px, double py, double pz, int side,
                   float thick, float[] out);
    }

    private static final float[] TINT_RGB = new float[3];
    private static double oilCamX;
    private static double oilCamY;
    private static double oilCamZ;
    private static final Tint OIL_TINT = new Tint() {
        public void color(double px, double py, double pz, int side,
                          float thick, float[] out) {
            OilFilm.color(px, py, pz, side, thick, oilCamX, oilCamY, oilCamZ, out);
        }
    };

    private static boolean emitTesrImpl(RenderBlocks rb, Block block, IBlockAccess world,
                                        int x, int y, int z, int type, int strength,
                                        float r, float g, float b,
                                        Tint tint, boolean forceMask) {
        if (!WearCut.known(type) || world == null) {
            return false;
        }
        Tessellator t = Tessellator.instance;
        WearCut.reset();
        // 光照贴图那一路由下面的 setBrightness 显式接管（见那里的说明）。
        // 这一遍的固定管线光照由 {@code GlFilm.beginNoLight()} 关掉，
        // 面明暗直接写进顶点色 —— 两层各管一段，不要重复着色。
        boolean any = false;
        // **绝对不要 t.setBrightness(...)**（0.54.1 的结论，代价是三轮实机验收）
        //
        // Tessellator 的 hasBrightness 是**粘**的：设过一次，这一批顶点就改走
        // "光照贴图"那一路（每个顶点多带一套纹理坐标，draw 时绑第二张纹理）。
        // 而 TESR 是在区块网格之外单独一次 draw，**光照贴图那张纹理根本没绑**，
        // 第二套坐标采到的是一个固定像素 —— 结果就是整层被乘一个固定的深色：
        //   · 顶点色给洋红 → 出来是暗紫；给纯白遮罩 → 出来是深灰；
        //   · 换成亮染色几乎看不出差别（乘数是常数，和顶点色无关）。
        // 波光层（{@code drawWavePass}）和反射层（{@code drawReflectPass}）
        // 从头到尾没碰过 setBrightness，它们画出来的亮度一直是对的。
        // 面明暗已经由 {@link #SHADE} 写进顶点色，光照就交给
        // {@code GlFilm.beginNoLight()} 关掉 —— 这一遍不需要光照贴图。
        for (int side = 0; side < 6; side++) {
            if (!block.shouldSideBeRendered(world, x + DX[side], y + DY[side], z + DZ[side], side)) {
                continue;
            }
            IIcon ic = (forceMask || TESR_MASK)
                    ? WearIcons.maskIcon(type, strength, side, x, y, z)
                    : WearIcons.icon(type, strength, side, x, y, z);
            if (ic == null) {
                continue;
            }
            if (forceMask || TESR_MASK) {
                r = 1.0F;
                g = 1.0F;
                b = 1.0F;
            }
            int mask = WearCut.mask(world, x, y, z, side, type);
            if (TESR_DBG && tesrDbgLeft > 0) {
                tesrDbgLeft--;
                String nm;
                try {
                    nm = ic.getIconName();
                } catch (Throwable e) {
                    nm = "?" + e;
                }
                cpw.mods.fml.common.FMLLog.info(
                        "[Structura] wearTesr side=%d t=%d k=%d mask=%d icon=%s"
                                + " u=[%.5f..%.5f] v=[%.5f..%.5f] rgb=%.2f/%.2f/%.2f%s",
                        side, type, strength, mask, nm,
                        ic.getMinU(), ic.getMaxU(), ic.getMinV(), ic.getMaxV(),
                        r * SHADE[side], g * SHADE[side], b * SHADE[side],
                        TESR_FLAT ? " FLAT" : "");
            }
            faceTesr(t, rb, ic, x, y, z, side, type, mask,
                    r * SHADE[side], g * SHADE[side], b * SHADE[side], tint);
            any = true;
        }
        return any;
    }

    private static void faceTesr(Tessellator t, RenderBlocks rb, IIcon ic,
                                 int x, int y, int z, int side, int type, int mask,
                                 float r, float g, float b, Tint tint) {
        if (TESR_FLAT) {
            r = 1.0F;
            g = 0.0F;
            b = 1.0F;
        }
        final float aForce = TESR_FLAT ? 1.0F : -1.0F;
        int n = GRID;
        int m = n + 1;
        float[] L = lattice(x, y, z, side, type, mask);
        if (L == null) {
            return;
        }
        // 膜厚按顶点算一次就够（相机变化时只有视角项变）。用格点坐标而不是
        // renderBounds 外推后的位置，避免 EOUT 那 1.5mm 把噪声采偏。
        float[] thick = null;
        if (tint != null) {
            thick = new float[m * m];
            for (int i = 0; i <= n; i++) {
                double a = (double) i / n;
                for (int j = 0; j <= n; j++) {
                    double bb = (double) j / n;
                    thick[i * m + j] = OilFilm.thickness(
                            x + relX(side, a, bb),
                            y + relY(side, bb),
                            z + relZ(side, a, bb));
                }
            }
        }
        double[] oa = orderA(side) ? OAA : OAB;
        double[] ob = orderA(side) ? OBA : OBB;
        for (int i = 0; i < n; i++) {
            double a0 = (double) i / n;
            double a1 = (double) (i + 1) / n;
            for (int j = 0; j < n; j++) {
                double b0 = (double) j / n;
                double b1 = (double) (j + 1) / n;
                boolean live = false;
                for (int k = 0; k < 4; k++) {
                    // 顶点 alpha 直接取格点（与 ISBRH 那条路同一张表）—— 所以这一层的
                    // 边界是插值出来的柔边，不是小块台阶。
                    if (L[(oa[k] > 0.5D ? i + 1 : i) * m + (ob[k] > 0.5D ? j + 1 : j)] > 0.02F) {
                        live = true;
                        break;
                    }
                }
                if (!live) {
                    continue;
                }
                for (int k = 0; k < 4; k++) {
                    double a = a0 + (a1 - a0) * oa[k];
                    double bb = b0 + (b1 - b0) * ob[k];
                    int vi = (oa[k] > 0.5D ? i + 1 : i) * m
                            + (ob[k] > 0.5D ? j + 1 : j);
                    float c = L[vi];
                    double uu = uFlip(side) ? 1.0D - a : a;
                    double vv = vFlip(side) ? 1.0D - bb : bb;
                    float cr = r, cg = g, cb = b;
                    if (tint != null) {
                        tint.color(x + posX(rb, side, a, bb),
                                y + posY(rb, side, bb),
                                z + posZ(rb, side, a, bb),
                                side, thick[vi], TINT_RGB);
                        cr = TINT_RGB[0];
                        cg = TINT_RGB[1];
                        cb = TINT_RGB[2];
                    }
                    t.setColorRGBA_F(cr, cg, cb, aForce >= 0.0F ? aForce : c);
                    t.addVertexWithUV(
                            x + posX(rb, side, a, bb),
                            y + posY(rb, side, bb),
                            z + posZ(rb, side, a, bb),
                            ic.getInterpolatedU(uu * 16.0D),
                            ic.getInterpolatedV(vv * 16.0D));
                }
            }
        }
    }

    // ================================================================== 裁形

    private static int axisOf(int[] dir) {
        return Math.abs(dir[0]) | Math.abs(dir[1]) << 1 | Math.abs(dir[2]) << 2;
    }

    /**
     * 小块中心的裁形系数 —— ISBRH 与 TESR 共用。
     *
     * <p>判据的 u/v 是<b>贴图方向</b>，不是几何方向：北面 u 翻、侧面 v 翻，
     * 和 {@code RenderBlocks} 里那几个 {@code getInterpolatedU/V} 的取法一致。
     */
    private static double cutAt(int side, int type, int mask, double a, double b,
                                int au, int av, int x, int y, int z) {
        // 噪声坐标 = 顶点世界坐标在该面 u/v 轴上的投影（|分量| 之和），
        // 与 WearIcons.cuOf/cvOf 取块用的是同一套投影，只是这里要浮点值。
        double px = x + relX(side, a, b);
        double py = y + relY(side, b);
        double pz = z + relZ(side, a, b);
        double nx = ((au & 1) != 0 ? px : 0.0D) + ((au & 2) != 0 ? py : 0.0D)
                + ((au & 4) != 0 ? pz : 0.0D);
        double ny = ((av & 1) != 0 ? px : 0.0D) + ((av & 2) != 0 ? py : 0.0D)
                + ((av & 4) != 0 ? pz : 0.0D);
        double uu = uFlip(side) ? 1.0D - a : a;
        double vv = vFlip(side) ? 1.0D - b : b;
        return WearCut.cut(type, mask, uu, vv, nx, ny);
    }

    private static boolean uFlip(int side) {
        return side == 2 || side == 5;
    }

    private static boolean vFlip(int side) {
        return side >= 2;
    }

    // ================================================================== 几何

    /**
     * 把 {@code renderBounds} 设成这一小块所在的那个面（按调用方基准插值）。
     *
     * <p>厚度为 0，所以 {@code renderFaceXxx} 只画一张平面；平面坐标再统一加
     * {@link #EOUT} —— <b>定值</b>外推，不是按比例放大，所以面心也一样躲开底材。
     * 轴序照抄 {@code RenderBlocks}：底/顶 (a→x, b→z)，北/南 (a→x, b→y)，西/东 (a→z, b→y)。
     */
    private static void bounds(RenderBlocks rb, int side,
                               double a0, double b0, double a1, double b1,
                               double mnx, double mny, double mnz,
                               double mxx, double mxy, double mxz) {
        bounds0(rb, side, a0, b0, a1, b1, mnx, mny, mnz, mxx, mxy, mxz, EOUT);
    }

    /**
     * 满格（0..1）上的面局部矩形 → 一个平行外推了 {@code e} 的四边形。
     *
     * <p>外推量逐块给，不写死 {@link #EOUT}。0.72.27 起已经没有调用方了
     * （涂鸦的"撒朵"通路删掉之后，每格只发一块），留着是因为
     * "同一平面上要分好几层厚度"这件事随时会回来。
     */
    static void boundsE(RenderBlocks rb, int side, double a0, double b0,
                        double a1, double b1, double e) {
        bounds0(rb, side, a0, b0, a1, b1, 0.0D, 0.0D, 0.0D, 1.0D, 1.0D, 1.0D, e);
    }

    private static void bounds0(RenderBlocks rb, int side,
                                double a0, double b0, double a1, double b1,
                                double mnx, double mny, double mnz,
                                double mxx, double mxy, double mxz, double e) {
        double x0 = mnx + (mxx - mnx) * a0;
        double x1 = mnx + (mxx - mnx) * a1;
        double y0 = mny + (mxy - mny) * b0;
        double y1 = mny + (mxy - mny) * b1;
        double z0 = mnz + (mxz - mnz) * a0;
        double z1 = mnz + (mxz - mnz) * a1;
        double zb0 = mnz + (mxz - mnz) * b0;
        double zb1 = mnz + (mxz - mnz) * b1;
        switch (side) {
            case 0:
                rb.setRenderBounds(x0, mny - e, zb0, x1, mny - e, zb1);
                break;
            case 1:
                rb.setRenderBounds(x0, mxy + e, zb0, x1, mxy + e, zb1);
                break;
            case 2:
                rb.setRenderBounds(x0, y0, mnz - e, x1, y1, mnz - e);
                break;
            case 3:
                rb.setRenderBounds(x0, y0, mxz + e, x1, y1, mxz + e);
                break;
            case 4:
                rb.setRenderBounds(mnx - e, y0, z0, mnx - e, y1, z1);
                break;
            default:
                rb.setRenderBounds(mxx + e, y0, z0, mxx + e, y1, z1);
                break;
        }
    }

    /**
     * 给这一面的顶点上色。
     *
     * <p>必须自己设：{@code RenderBlocks.renderFaceXxx} 只在 {@code enableAO == true}
     * 时才调 {@code setColorOpaque_F}/{@code setBrightness}（反编译确认，那两个调用
     * 都在 AO 分支里）。AO 关着的时候它<b>一个颜色都不设</b> —— 于是这一层会继承
     * 上一遍留下的颜色，六个面同一个明暗，看着像一块贴纸。
     */
    static void shade(int side, float r, float g, float b) {
        float s = SHADE[side];
        Tessellator.instance.setColorRGBA_F(r * s, g * s, b * s, 1.0F);
    }

    static void renderFace(RenderBlocks rb, Block block, int x, int y, int z,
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

    // ------------------------------------------------------------------ 面上的 (a,b) → 方块内偏移
    //   0 底  YNeg：位置 (a, 0, b)
    //   1 顶  YPos：位置 (a, 1, b)
    //   2 北  ZNeg：位置 (a, b, 0)
    //   3 南  ZPos：位置 (a, b, 1)
    //   4 西  XNeg：位置 (0, b, a)
    //   5 东  XPos：位置 (1, b, a)

    private static double relX(int side, double a, double b) {
        switch (side) {
            case 0:
            case 1:
            case 2:
            case 3:
                return a;
            case 4:
                return 0.0D;
            default:
                return 1.0D;
        }
    }

    private static double relY(int side, double b) {
        if (side == 0) {
            return 0.0D;
        }
        if (side == 1) {
            return 1.0D;
        }
        return b;
    }

    private static double relZ(int side, double a, double b) {
        switch (side) {
            case 0:
            case 1:
                return b;
            case 2:
                return 0.0D;
            case 3:
                return 1.0D;
            default:
                return a;
        }
    }

    /** TESR 的顶点位置（按 renderBounds 插值，平面坐标再沿法线外推 {@link #EOUT}）。 */
    private static double posX(RenderBlocks rb, int side, double a, double b) {
        switch (side) {
            case 0:
            case 1:
            case 2:
            case 3:
                return rb.renderMinX + (rb.renderMaxX - rb.renderMinX) * a;
            case 4:
                return rb.renderMinX - EOUT;
            default:
                return rb.renderMaxX + EOUT;
        }
    }

    private static double posY(RenderBlocks rb, int side, double b) {
        switch (side) {
            case 0:
                return rb.renderMinY - EOUT;
            case 1:
                return rb.renderMaxY + EOUT;
            default:
                return rb.renderMinY + (rb.renderMaxY - rb.renderMinY) * b;
        }
    }

    private static double posZ(RenderBlocks rb, int side, double a, double b) {
        switch (side) {
            case 0:
            case 1:
                return rb.renderMinZ + (rb.renderMaxZ - rb.renderMinZ) * b;
            case 2:
                return rb.renderMinZ - EOUT;
            case 3:
                return rb.renderMaxZ + EOUT;
            default:
                return rb.renderMinZ + (rb.renderMaxZ - rb.renderMinZ) * a;
        }
    }
}
