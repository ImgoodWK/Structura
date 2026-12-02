package structura;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.StatCollector;
import structura.decor.DecorData;
import structura.decor.DecorExtra;
import structura.decor.DecorFilm;
import structura.decor.DecorMark;
import structura.decor.DecorPos;
import structura.decor.IDecorHost;
import structura.decor.PacketDecor;
import structura.decor.PacketMark;

/**
 * 调色台：对准一个建材方块（或建筑师工艺的构建）右键打开。
 *
 * <p>上半是颜色：模式、浓度、边框样式、照亮；下半是行为：流动、红石联动、印记。
 * 两组状态分别存在 {@link DecorData} 和 {@link DecorExtra} 里，各 32 位。
 *
 * <p><b>为什么是手画而不是用 {@code GuiButton}</b>：这个界面几乎全是色块和开关，
 * 用 GuiButton 反而要写一堆子类；手画矩形 + 自己做命中测试更短也更可控。
 *
 * <p><b>为什么没有用 GL11</b>：这个构建环境的 classpath 里没有 lwjgl，
 * {@code org.lwjgl.opengl.GL11} 编译不过。所以全部靠 {@code drawRect} ——
 * 色板做成"56 格预设色"而不是连续 HSV 转盘，原因也在这里（连续转盘需要
 * {@code glDisable(GL_TEXTURE_2D)} + 自定义 quad）。预设色对建筑配色其实更实用。
 */
public class GuiDyeTable extends GuiScreen {

    private static final int W = 248;
    /**
     * 0.20.0 从 358 加到 392：底部多了一行「标线」。
     * <p>不再往上挤 —— 样式区已经两行半、印记区贴着状态行，再挪任何一块
     * 都要重排 34 个矩形。往下长 34px 只影响面板自身高度和状态行（它按 H 算）。
     */
    private static final int H = 466;

    private static final int COLS = 8;
    private static final int ROWS = 7;
    private static final int CW = 16;
    private static final int CH = 16;
    private static final int PX = 17;       // 格距 = 16 + 1
    private static final int PY = 17;       // 与 PX 同值，格子是方的

    private static final int PANEL = 0xF01B1E23;
    private static final int LINE = 0xFF464C57;
    private static final int BTN = 0xFF2A2E36;
    private static final int BTN_ON = 0xFF3D6E90;
    private static final int TXT = 0xFFE6EAF0;
    private static final int TXT_DIM = 0xFF98A0AB;

    // ---- 布局常量（相对面板左上角）----
    private static final int ROW_MODE = 22;
    private static final int ROW_STRENGTH = 56;
    private static final int ROW_STYLE = 82;
    private static final int ROW_LIT = 154;
    private static final int ROW_CLEAR = 176;
    /**
     * 0.64.0：线位置（外侧 / 居中 / 内侧）。右栏"清除"与分隔线之间正好空着，
     * 放这里既不用撑高面板，也不和左栏的透明度按钮打架。
     */
    private static final int ROW_POS = 198;
    // 线宽和"双色"挪到左栏（色板下方）：样式多到 7 个之后右栏已经排满，
    // 左栏色板底下那块一直是空的，正好装这两行
    private static final int ROW_WIDTH = 146;
    private static final int ROW_COLOR = 174;
    // 透明度只有警戒线用得上，但位置固定在 B 色块下面 —— 换样式时按钮不该跳来跳去
    private static final int ROW_ALPHA = 196;
    private static final int ROW_SEP = 228;
    private static final int ROW_FLOW = 232;
    private static final int ROW_RS = 261;
    private static final int ROW_WEAR = 290;
    /**
     * 标线（线框）：关 / CTM / 单格 / 手动。
     * <p>放在最底下单独一行，因为它是<b>第三组状态</b>（{@link structura.decor.DecorMark}），
     * 和上面"染色 + 边框 + 印记"不是一回事 —— 混在样式行里会让人以为
     * "选个样式就等于有线框"。
     */
    private static final int ROW_MARK = 326;
    /**
     * 0.69：RGB/HEX 手动输入。标线那一行的按钮最下沿是 y=353，
     * 这里从 360 起放标签、371 起放输入框，到 387 结束，离状态行分隔线还有 10px。
     */
    private static final int ROW_INPUT = 360;
    /**
     * 0.70：发光亮度呼吸 —— 开关 + 4 档速度。放在手输框下面，
     * 面板相应从 436 加高到 466（状态行按 H 自动下移）。
     */
    private static final int ROW_BREATHE = 392;

    /**
     * 0.72.22：印记选择面板。<b>点击弹出、点选项落定、点别处收起</b>，
     * 不再像以前那样"点一下轮询到下一档" —— 九档轮一圈最多要点八次，
     * 而且中途总要从头数一遍自己停在哪。
     *
     * <p>面板盖在调色台正中间：它只在这一下存在，不需要和别的控件共存，
     * 所以不去挤某个边角。3 列足够放下"涂鸦（荧光）"这种 6 字名，
     * 多出来的档位自动往下长行（{@link #pickRows}）。
     */
    private static final int PICK_COLS = 3;
    private static final int PICK_CW = 76;
    private static final int PICK_CH = 20;
    private static final int PICK_GX = 2;
    private static final int PICK_GY = 3;
    private static final int PICK_TITLE = 18;
    private static final int PICK_PAD = 6;

    /**
     * 亮度阈值：低于它就算"深色"，画成线看不见。
     * <p>警戒线不走这个（它要成对判，见 {@link structura.decor.DecorExtra#hazardPair}）——
     * 单色阈值正是 0.20.0 漏判「深蓝 0x284CB8」的原因：luma 77 刚好过线。
     */
    private static final int DARK_LUMA = 70;

    private final int bx;
    private final int by;
    private final int bz;

    private int edit;
    private int extra;
    /**
     * 第四组：水膜动不动（{@code DecorFilm}）。
     *
     * <p>印记按钮循环到"水渍（动态）"才置动态位，其余各档一律清掉 ——
     * 这一位不是"水渍的强度"，而是"要不要起伏"，留在别的类型身上只会变成
     * 一个看不见的隐患（将来切回水渍时自己开始荡漾）。
     */
    private int film;
    /** 第五组：线的位置（外侧 / 居中 / 内侧），边框与标线共用。 */
    private int pos;
    /**
     * 第三组：标线。调色台只改<b>模式 + 颜色 + 线宽</b>，四条边的逐条开关留给标线笔
     * （在 GUI 里画一个"点哪条边"的示意要再做一套命中区，收益不明显）。
     */
    private int markEdit;
    /** 用户是否真的动过。第一次动的时候自动给一套能看见效果的默认值。 */
    private boolean touched;
    private boolean dirty;
    private long lastSend;

    private int x0;
    private int y0;
    private int sx;
    private int sy;
    private int rx;

    /**
     * 色板当前在改哪个颜色：false = 主色（DecorData 里那 24 位），
     * true = 警戒线的第二色（DecorExtra 的 bit16-31）。
     * <p>共用同一块 56 格色板，是因为再摆一块色板就得把面板再撑高 120px ——
     * 而"改哪个"本来就是一个二选一，一个开关比两块色板省地方也好懂。
     */
    private boolean editB;

    /**
     * 0.69：手输颜色缓冲区。支持 {@code 255,128,0} / {@code 255 128 0} /
     * {@code #FF8000} / {@code FF8000}。输到合法就立刻生效，不必按回车。
     */
    private String colorInput = "";
    private boolean colorInputFocus;

    private boolean dragSwatch;
    private boolean dragStrength;
    private boolean dragWear;
    /**
     * 印记选择面板是否打开（0.72.22）。
     *
     * <p>打开时<b>所有</b>点击都先经过面板：点选项 = 落定并收起，点面板外 = 取消并收起。
     * 不能让点击穿透到底下 —— 面板正好压在"线位置 / 线宽"那几行上，
     * 穿透就会一边选印记一边把线宽改了。
     */
    private boolean wearMenu;

    public GuiDyeTable(int x, int y, int z, int data, int extra, int mark, int film, int pos) {
        this.bx = x;
        this.by = y;
        this.bz = z;
        this.edit = data != 0 ? data : DecorData.pack(
                DecorData.DEFAULT_RGB, DecorData.STYLE_NONE, 0, DecorData.MODE_GLOW, false);
        this.extra = extra;
        this.markEdit = mark;
        this.film = film;
        this.pos = DecorPos.of(pos);
    }

    @Override
    public void initGui() {
        x0 = (width - W) / 2;
        y0 = (height - H) / 2;
        sx = x0 + 10;
        sy = y0 + 22;
        rx = x0 + 152;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    // ------------------------------------------------------------ 绘制
    @Override
    public void drawScreen(int mx, int my, float partial) {
        drawDefaultBackground();

        drawRect(x0, y0, x0 + W, y0 + H, PANEL);
        drawRect(x0, y0, x0 + W, y0 + 1, LINE);
        drawRect(x0, y0 + H - 1, x0 + W, y0 + H, LINE);
        drawCenteredString(fontRendererObj, tr("structura.gui.title"), x0 + W / 2, y0 + 6, TXT);

        drawSwatches(mx, my);
        drawControls();
        drawBehavior();
        drawMark();
        drawColorInput();
        drawBreathing();
        // 选择面板最后画：它要压住中间的按钮，但底部状态行仍然露着
        if (wearMenu) {
            drawWearMenu(mx, my);
        }

        // 底部状态
        int statY = y0 + H - 34;
        drawRect(x0 + 10, statY - 5, x0 + W - 10, statY - 4, LINE);
        String stat = tr(DecorData.styleKey(DecorData.style(edit)))
                + " · " + tr(DecorData.modeKey(DecorData.mode(edit)))
                + " · " + Math.round(DecorData.strength(edit) * 100.0F / DecorData.STRENGTH_MAX) + "%"
                + (DecorData.lit(edit) ? " · " + tr("structura.gui.litOn") : "")
                + " · " + tr(DecorExtra.flowKey(DecorExtra.flow(extra)))
                + (DecorExtra.redstone(extra) ? " · " + tr("structura.gui.rsOn") : "")
                + (DecorData.style(edit) != DecorData.STYLE_NONE
                        ? " · " + tr(DecorExtra.edgeWidthKey(DecorExtra.edgeWidth(extra))) : "")
                + (DecorData.style(edit) == DecorData.STYLE_HAZARD
                        ? String.format(" · A#%06X B#%06X · %s",
                                effectiveHazardPair()[0], effectiveHazardPair()[1],
                                tr(DecorExtra.hazardAlphaKey(DecorExtra.hazardAlpha(extra)))) : "")
                + (wearChoice(extra) != 0
                        ? " · " + tr(DecorExtra.wearKey(DecorExtra.wear(extra), film)) : "")
                + ((DecorData.style(edit) != DecorData.STYLE_NONE || !DecorMark.off(markEdit))
                        ? " · " + tr(DecorPos.key(pos))
                          + (DecorPos.glow(pos) ? "" : " · " + tr("structura.gui.lineGlowOff"))
                          + (DecorPos.breathing(pos)
                                  ? " · " + tr("structura.gui.breathOn") + DecorPos.breatheSpeed(pos) : "")
                        : "");
        fontRendererObj.drawString(stat, x0 + 10, statY, TXT);

        fontRendererObj.drawString(tr("structura.gui.hint"), x0 + 10, y0 + H - 16, TXT_DIM);

        flushIfDue();
    }

    private void drawSwatches(int mx, int my) {
        for (int r = 0; r < ROWS; r++) {
            for (int c = 0; c < COLS; c++) {
                int idx = r * COLS + c;
                int px = sx + c * PX;
                int py = sy + r * PY;
                drawRect(px, py, px + CW, py + CH, 0xFF000000 | swatchRgb(idx));
            }
        }
        int sel = findSwatch(targetRgb());
        if (sel >= 0) {
            int px = sx + (sel % COLS) * PX;
            int py = sy + (sel / COLS) * PY;
            frame(px - 1, py - 1, CW + 2, CH + 2, 0xFFFFFFFF);
        }
        int hov = hitSwatch(mx, my);
        if (hov >= 0 && hov != sel) {
            frame(sx + (hov % COLS) * PX - 1, sy + (hov / COLS) * PY - 1, CW + 2, CH + 2, 0xFFB8C4D0);
        }
    }

    private void drawControls() {
        int y = y0 + ROW_MODE;

        label(tr("structura.gui.mode"), rx, y);
        button(rx, y + 11, 44, 16, tr("structura.mode.glow.short"), DecorData.mode(edit) == DecorData.MODE_GLOW);
        button(rx + 48, y + 11, 44, 16, tr("structura.mode.block.short"), DecorData.mode(edit) == DecorData.MODE_BLOCK);

        int sy2 = y0 + ROW_STRENGTH;
        label(tr("structura.gui.strength"), rx, sy2);
        slider(rx, sy2 + 11, 92, 8, DecorData.strength(edit) / (float) DecorData.STRENGTH_MAX);

        int by2 = y0 + ROW_STYLE;
        label(tr("structura.gui.style"), rx, by2);
        for (int i = 0; i < DecorData.STYLE_COUNT; i++) {
            int cx = rx + (i % 3) * 32;
            int cy = by2 + 11 + (i / 3) * 20;
            button(cx, cy, 28, 16, styleShort(i), DecorData.style(edit) == i);
        }

        int ly = y0 + ROW_LIT;
        button(rx, ly, 92, 16, tr(DecorData.lit(edit) ? "structura.gui.litOn" : "structura.gui.litOff"),
                DecorData.lit(edit));

        // 清除整格装饰（原来放在光笔的潜行右键上，那个位置让给了成组刷）
        button(rx, y0 + ROW_CLEAR, 92, 16, tr("structura.gui.clear"), false);

        // 线位置：边框 / 警戒线 / 标线共用。只决定"画在哪"，不改 CTM 邻接判定。
        // 0.67：三档缩到 22px，右边腾出一格放"线发光"开关。
        int py = y0 + ROW_POS;
        label(tr("structura.gui.linePos"), rx, py);
        for (int i = 0; i < DecorPos.COUNT; i++) {
            button(rx + i * 24, py + 11, 22, 16,
                    tr("structura.pos.short." + i), DecorPos.pos(pos) == i);
        }
        button(rx + 72, py + 11, 20, 16, tr("structura.gui.lineGlow"), DecorPos.glow(pos));

        // 线宽：灯带的粗细必须真的换一套图（缩放 UV 只会把带子挪位置，不会变细）
        int wy2 = y0 + ROW_WIDTH;
        label(tr("structura.gui.width"), sx, wy2);
        for (int i = 0; i < DecorExtra.EDGE_W_COUNT; i++) {
            button(sx + i * 32, wy2 + 11, 30, 16,
                    tr(DecorExtra.edgeWidthShortKey(i)),
                    DecorExtra.edgeWidth(extra) == i);
        }

        // 双色：色板改的是哪个颜色。选 B 就顺手把样式切到警戒线 ——
        // 第二个颜色只有警戒线用得上，光选颜色看不到任何变化会以为坏了。
        int cy0 = y0 + ROW_COLOR;
        label(tr("structura.gui.dualColor"), sx, cy0 + 6);
        colorChip(sx + 40, cy0, "A", DecorData.rgb(edit), !editB, true);
        colorChip(sx + 66, cy0, "B", effectiveHazardPair()[1], editB,
                DecorData.style(edit) == DecorData.STYLE_HAZARD);

        // 透明度：四档，靠"预先生成挖了孔的图"实现 —— 1.7.10 的方块渲染只有
        // alpha test、没有混合，顶点 alpha 只会被整块丢弃，做不出真的半透明。
        // 只在警戒线上有图；其他样式的按钮画灰，免得点了没反应像坏了。
        int ay = y0 + ROW_ALPHA;
        boolean hazStyle = DecorData.style(edit) == DecorData.STYLE_HAZARD;
        label(tr("structura.gui.alpha"), sx, ay);
        for (int i = 0; i < DecorExtra.HAZARD_ALPHA_COUNT; i++) {
            button(sx + i * 24, ay + 11, 22, 16,
                    tr(DecorExtra.hazardAlphaShortKey(i)),
                    hazStyle && DecorExtra.hazardAlpha(extra) == i);
            if (!hazStyle) {
                // 灰掉：和"选中"区分开（选中是亮的，灰是半透明黑）
                drawRect(sx + i * 24, ay + 11, sx + 22 + i * 24, ay + 27, 0x90000000);
            }
        }
    }

    /** 一个 20×20 的色块，上面写 A / B；选中时白框，没在用的时候暗框。 */
    private void colorChip(int x, int y, String tag, int rgb, boolean selected, boolean active) {
        drawRect(x, y, x + 20, y + 20, 0xFF000000 | rgb);
        int lum = (((rgb >> 16) & 0xFF) * 30 + ((rgb >> 8) & 0xFF) * 59 + (rgb & 0xFF) * 11) / 100;
        fontRendererObj.drawString(tag, x + 7, y + 6, lum > 140 ? 0x202020 : 0xF0F0F0);
        frame(x - 1, y - 1, 22, 22, selected ? 0xFFFFFFFF : (active ? 0xFF6A7280 : 0xFF3A3F48));
    }

    /** 下半区：流动 / 红石 / 印记，占满整宽。 */
    private void drawBehavior() {
        int sepY = y0 + ROW_SEP;
        drawRect(x0 + 10, sepY, x0 + W - 10, sepY + 1, LINE);

        int fx = x0 + 10;
        int fy = y0 + ROW_FLOW;
        // 样式 6 没有灯条，"流动"那个字段本来就是空的 —— 直接兼职成
        // "斜纹滚不滚"。少一个字段、少一行控件，语义也不冲突（都是"会动"）。
        boolean haz = DecorData.style(edit) == DecorData.STYLE_HAZARD;
        label(tr(haz ? "structura.gui.hazAnim" : "structura.gui.flow"), fx, fy);
        int flowN = haz ? 2 : DecorExtra.FLOW_COUNT;
        // 0.16.0 起非警戒线有 4 个档（静止/流动/呼吸/扫光），按钮从 48 宽 52 距
        // 缩到 40 宽 42 距 —— 右边 speed 那一列的标签在 fx+170，4×52 会压上去。
        // 40 宽是"Breathe"这种 7 字母在 6px 字宽下还塞得下的下限。
        for (int i = 0; i < flowN; i++) {
            button(fx + i * 42, fy + 11, 40, 16,
                    tr(haz ? "structura.hazanim.short." + i : "structura.flow.short." + i),
                    (haz ? (DecorExtra.flow(extra) > 0 ? 1 : 0) : DecorExtra.flow(extra)) == i);
        }
        // 速度四档
        label(tr("structura.gui.speed"), fx + 170, fy);
        for (int i = 0; i < DecorExtra.SPEED_COUNT; i++) {
            button(fx + 170 + i * 16, fy + 11, 14, 16, String.valueOf(i + 1),
                    DecorExtra.speed(extra) == i);
        }

        int ry = y0 + ROW_RS;
        label(tr("structura.gui.redstone"), fx, ry);
        button(fx, ry + 11, 60, 16, tr("structura.gui.rsOn"),
                DecorExtra.redstone(extra));
        button(fx + 64, ry + 11, 60, 16, tr("structura.gui.rsInvert"),
                DecorExtra.invert(extra));

        int wy = y0 + ROW_WEAR;
        label(tr("structura.gui.wear"), fx, wy);
        // 0.72.22：这不再是"点一下换下一档"的轮询键 —— 右边那个小三角表示它会弹出面板。
        button(fx, wy + 11, 96, 16, tr(DecorExtra.wearKey(DecorExtra.wear(extra), film)),
                wearChoice(extra) != 0 || wearMenu);
        arrowDown(fx + 84, wy + 19, wearMenu);
        label(tr("structura.gui.wearStrength"), fx + 106, wy + 2);
        sliderAt(fx + 106, wy + 13, 82, 8,
                DecorExtra.wearStrength(extra) / (float) DecorExtra.WEAR_MAX);
    }

    /**
     * 0.72.22：印记选择面板。
     *
     * <p>九档一次全摊开：每档左边一块代表色、右边名字，当前那档亮着。
     * 之前是"点一次走一档"，从锈迹换到荧光涂鸦要点六下，中间还看不清下一档是什么 ——
     * 档位一多，"轮询"这条交互就彻底不成立了。
     *
     * <p>面板只画在调色台内部（不新开 GuiScreen）：换档要立刻在方块上看到效果，
     * 开子界面就得来回关，而且 {@code mc.displayGuiScreen} 一换，
     * 未发出的 {@code PacketDecor} 还得另外保命。
     */
    private void drawWearMenu(int mx, int my) {
        int n = DecorExtra.WEAR_CHOICES;
        int pw = pickW();
        int ph = pickH(n);
        int px = pickX();
        int py = pickY(n);
        // 先压暗底下的控件：不是装饰，是提示"这些都点不到"
        drawRect(x0, y0, x0 + W, y0 + H, 0xB4000000);
        drawRect(px, py, px + pw, py + ph, 0xFF14171C);
        frame(px, py, pw, ph, 0xFF8A94A4);
        fontRendererObj.drawString(tr("structura.gui.wearPick"), px + PICK_PAD, py + 5, TXT);

        int cur = DecorExtra.wearChoice(DecorExtra.wear(extra), film);
        int hov = pickIndexAt(mx, my);
        for (int i = 0; i < n; i++) {
            int cx = pickCellX(px, i);
            int cy = pickCellY(py, i);
            boolean on = i == cur;
            drawRect(cx, cy, cx + PICK_CW, cy + PICK_CH,
                    on ? BTN_ON : (i == hov ? 0xFF3B424D : BTN));
            drawRect(cx, cy, cx + PICK_CW, cy + 1,
                    on ? 0xFF6FA8CC : 0xFF454B55);
            // 代表色块：和贴图主色一致（锈的赭、油的近黑、苔的橄榄……）
            drawRect(cx + 3, cy + 5, cx + 13, cy + 15, 0xFF000000 | pickRgb(i));
            frame(cx + 3, cy + 5, 10, 10, 0xFF0A0C10);
            fontRendererObj.drawString(tr(DecorExtra.wearChoiceKey(i)), cx + 17, cy + 6,
                    on ? 0xFFFFFF : 0xC2C8D2);
        }
    }

    /** 面板宽：3 列 + 列距 + 两侧留白。 */
    private static int pickW() {
        return PICK_COLS * PICK_CW + (PICK_COLS - 1) * PICK_GX + PICK_PAD * 2;
    }

    private static int pickRows(int n) {
        return (n + PICK_COLS - 1) / PICK_COLS;
    }

    private static int pickH(int n) {
        int rows = pickRows(n);
        return PICK_TITLE + rows * PICK_CH + (rows - 1) * PICK_GY + PICK_PAD;
    }

    private int pickX() {
        return x0 + (W - pickW()) / 2;
    }

    private int pickY(int n) {
        return y0 + (H - pickH(n)) / 2;
    }

    private static int pickCellX(int px, int i) {
        return px + PICK_PAD + (i % PICK_COLS) * (PICK_CW + PICK_GX);
    }

    private static int pickCellY(int py, int i) {
        return py + PICK_TITLE + (i / PICK_COLS) * (PICK_CH + PICK_GY);
    }

    /** 命中的是第几档；-1 表示没点在任何一档上（= 点空白，收起面板）。 */
    private int pickIndexAt(int mx, int my) {
        int n = DecorExtra.WEAR_CHOICES;
        int px = pickX();
        int py = pickY(n);
        for (int i = 0; i < n; i++) {
            if (hitButton(mx, my, pickCellX(px, i), pickCellY(py, i), PICK_CW, PICK_CH)) {
                return i;
            }
        }
        // 0.72.24：格与格之间有 2px / 3px 的缝，落在缝里原先算"没点中"——
        // 面板直接收起、什么都没选，玩家看到的就是"点了没反应"。
        // 缝是纯装饰（画出来是为了分隔），不该吃掉点击：只要点在面板体内，
        // 就按算术取最近的一格。面板外仍然是 -1（收起）。
        if (mx < px || mx >= px + pickW() || my < py + PICK_TITLE || my >= py + pickH(n)) {
            return -1;
        }
        int col = (mx - px - PICK_PAD) / (PICK_CW + PICK_GX);
        int row = (my - py - PICK_TITLE) / (PICK_CH + PICK_GY);
        if (col < 0) {
            col = 0;
        }
        if (col > PICK_COLS - 1) {
            col = PICK_COLS - 1;
        }
        if (row > pickRows(n) - 1) {
            return -1;      // 最后一排底下的留白：算没点中，收起面板，别硬塞一个档
        }
        int i = row * PICK_COLS + col;
        return i < n ? i : n - 1;
    }

    /** 这一格现在是面板里的第几档（0 = 无）—— 高亮 / 亮灯 / 状态行共用。 */
    private int wearChoice(int e) {
        return DecorExtra.wearChoice(DecorExtra.wear(e), film);
    }

    /**
     * 每档的代表色 —— 只用于面板上的小色块，<b>不参与渲染</b>。
     * 取值照 {@code gen_wear_big.py} / {@code gen_graf_mural.py} 的主色，
     * 这样"锈迹"那块色看起来就是锈的样子。
     *
     * <p>档位 0..8（无 + 七种 + 荧光涂鸦）。<b>新增一档必须在这里补一行</b>，
     * 否则面板上是一个纯黑的方块，玩家只能靠名字猜，等于白加。
     */
    private static int pickRgb(int choice) {
        switch (choice) {
            case 1: return 0x8B4A2B;    // 锈
            case 2: return 0x2A2318;    // 油
            case 3: return 0x9A9088;    // 尘
            case 4: return 0x4A6B3A;    // 苔
            case 5: return 0x415873;    // 水
            case 6: return 0x2A2A2A;    // 裂纹
            case 7: return 0xB44C78;    // 涂鸦
            case DecorExtra.GRAFFITI_GLOW_SLOT: return 0x8EE8FF; // 涂鸦（荧光）
            default: return 0x3A3F48;   // 无
        }
    }

    /**
     * 落定一档印记。
     *
     * <p>档位和 {@link #film} <b>必须一起算、一起写</b>：第 8 档「涂鸦（荧光）」的类型号仍是 7，
     * 只改 extra 会得到"标签写着荧光、贴图还是普通"（反过来切回第 8 档又留着荧光位）。
     * 这段和 0.72.20 的轮询版本是同一套逻辑，只是入口从"下一档"换成了"指定档"。
     */
    private void pickWear(int choice) {
        int e = DecorExtra.withWear(extra, DecorExtra.wearOfChoice(choice));
        film = DecorExtra.filmOfChoice(choice, film);
        if (choice != DecorExtra.WEAR_NONE && DecorExtra.wearStrength(e) == 0) {
            e = DecorExtra.withWearStrength(e, 3);
        }
        setExtra(e);
    }

    /** 按钮右下角的小三角 —— 表示"点了会弹出选择"。用矩形堆，不依赖字体里的字形。 */
    private void arrowDown(int x, int y, boolean open) {
        int c = open ? 0xFFFFFFFF : 0xFFC2C8D2;
        drawRect(x, y, x + 7, y + 1, c);
        drawRect(x + 1, y + 1, x + 6, y + 2, c);
        drawRect(x + 2, y + 2, x + 5, y + 3, c);
        drawRect(x + 3, y + 3, x + 4, y + 4, c);
    }

    /**
     * 最底下一行：标线（线框）。
     *
     * <p>四个按钮就是 {@link DecorMark} 的四个模式。之前这条功能只能靠
     * "潜行右键空气"在标线笔里循环 —— 界面上一个字都没有，实机上完全不可发现
     * （0.19.1 的回报就是"GUI 没有选项、也不知道怎么选 CTM"）。
     * 放进调色台之后，"右键方块 → 选 CTM"是两步，和改颜色一样自然。
     *
     * <p>颜色直接用 A 色、线宽直接用左边那三档：标线是"涂上去的漆"，
     * 没有理由再单独维护一份颜色状态（多一套状态就多一处不同步）。
     */
    private void drawMark() {
        int fx = x0 + 10;
        int my = y0 + ROW_MARK;
        int mode = DecorMark.mode(markEdit);
        label(tr("structura.gui.mark"), fx, my);
        for (int i = 0; i < DecorMark.MODE_COUNT; i++) {
            button(fx + i * 42, my + 11, 40, 16,
                    tr("structura.mark.short." + i), mode == i);
        }
        // 关着的时候把"将用的颜色"的说明灰掉，免得以为选了色就会自己长出来
        if (mode == DecorMark.MODE_OFF) {
            drawRect(fx + 170, my + 11, fx + 226, my + 27, 0x90000000);
        }
        fontRendererObj.drawString(tr("structura.gui.markHint"), fx + 170, my + 15,
                mode == DecorMark.MODE_OFF ? TXT_DIM : TXT);
    }

    /** 0.69：手输 RGB/HEX —— 56 格色板不够用时走这里，对准当前 A/B 色块生效。 */
    private void drawColorInput() {
        int x = x0 + 10;
        int y = y0 + ROW_INPUT;
        label(tr("structura.gui.rgbHex"), x, y);
        int fx = x + 60;
        int fy = y + 11;
        int fw = 168;
        drawRect(fx, fy, fx + fw, fy + 16, 0xFF14171C);
        frame(fx - 1, fy - 1, fw + 2, 18,
                colorInputFocus ? 0xFFFFFFFF : 0xFF6A7280);
        String s = colorInput;
        boolean hint = s.isEmpty() && !colorInputFocus;
        if (hint) {
            s = tr("structura.gui.rgbHint");
        } else if (colorInputFocus) {
            s = s + "_";
        }
        fontRendererObj.drawString(s, fx + 3, fy + 4, hint ? TXT_DIM : TXT);
    }

    /** 0.70：发光亮度呼吸 —— 开关 + 4 档速度，独立于流动动画的速度。 */
    private void drawBreathing() {
        int x = x0 + 10;
        int y = y0 + ROW_BREATHE;
        boolean on = DecorPos.breathing(pos);
        label(tr("structura.gui.breath"), x, y);
        button(x, y + 11, 44, 16,
                tr(on ? "structura.gui.breathOn" : "structura.gui.breathOff"), on);
        label(tr("structura.gui.speed"), x + 72, y);
        for (int i = 0; i < DecorPos.BREATHE_SPEED_COUNT; i++) {
            button(x + 72 + i * 18, y + 11, 16, 16, String.valueOf(i + 1),
                    DecorPos.breatheSpeed(pos) == i);
        }
    }

    // ------------------------------------------------------------ 交互
    @Override
    protected void mouseClicked(int mx, int my, int button) {
        // 选择面板开着的时候，一切点击先归它：点选项 = 落定，点别处 = 取消。
        // 绝不能让点击穿透 —— 面板压着"线位置 / 线宽"，穿透会顺手改掉别的状态。
        if (wearMenu) {
            int idx = pickIndexAt(mx, my);
            if (idx >= 0 && button == 0) {
                pickWear(idx);
            }
            wearMenu = false;
            return;
        }
        if (button != 0) {
            super.mouseClicked(mx, my, button);
            return;
        }
        // 0.69：RGB/HEX 输入框在面板最底部，不和别的控件重叠，先判它。
        if (hitButton(mx, my, x0 + 70, y0 + ROW_INPUT + 11, 168, 16)) {
            colorInputFocus = true;
            return;
        }
        if (colorInputFocus) {
            // 点了别处：丢掉没输完的半截值，下次点进来是干净的
            colorInputFocus = false;
            colorInput = "";
        }
        // 0.70：呼吸灯开关 + 速度（新行在手输框下方，不重叠）
        if (hitButton(mx, my, x0 + 10, y0 + ROW_BREATHE + 11, 44, 16)) {
            pos = DecorPos.withBreathe(pos, !DecorPos.breathing(pos));
            touched = true;
            apply();
            return;
        }
        for (int i = 0; i < DecorPos.BREATHE_SPEED_COUNT; i++) {
            if (hitButton(mx, my, x0 + 82 + i * 18, y0 + ROW_BREATHE + 11, 16, 16)) {
                pos = DecorPos.withBreatheSpeed(pos, i);
                touched = true;
                apply();
                return;
            }
        }
        int sw = hitSwatch(mx, my);
        if (sw >= 0) {
            dragSwatch = true;
            pickColor(swatchRgb(sw));
            return;
        }
        if (inSlider(mx, my)) {
            dragStrength = true;
            setStrengthFrom(mx);
            return;
        }
        if (inWearSlider(mx, my)) {
            dragWear = true;
            setWearFrom(mx);
            return;
        }
        // 上半：模式 / 样式 / 照亮
        if (hitButton(mx, my, rx, y0 + ROW_MODE + 11, 44, 16)) {
            setMode(DecorData.MODE_GLOW);
            return;
        }
        if (hitButton(mx, my, rx + 48, y0 + ROW_MODE + 11, 44, 16)) {
            setMode(DecorData.MODE_BLOCK);
            return;
        }
        for (int i = 0; i < DecorData.STYLE_COUNT; i++) {
            int cx = rx + (i % 3) * 32;
            int cy = y0 + ROW_STYLE + 11 + (i / 3) * 20;
            if (hitButton(mx, my, cx, cy, 28, 16)) {
                setStyle(i);
                return;
            }
        }
        // 线位置三档：外侧 / 居中 / 内侧。边框、警戒线、标线共用这一个值。
        for (int i = 0; i < DecorPos.COUNT; i++) {
            if (hitButton(mx, my, rx + i * 24, y0 + ROW_POS + 11, 22, 16)) {
                setPos(i);
                return;
            }
        }
        // 线发光开关：和位置共用一个 int 的 bit4，不影响 CTM 接续
        if (hitButton(mx, my, rx + 72, y0 + ROW_POS + 11, 20, 16)) {
            pos = DecorPos.withGlow(pos, !DecorPos.glow(pos));
            touched = true;
            apply();
            return;
        }
        // 标线：四个模式按钮。放在最前判定，因为它离底部最近、没有别的控件与它重叠，
        // 顺序其实无所谓；写在这里只是让"下半区"的点击逻辑集中在一处。
        for (int i = 0; i < DecorMark.MODE_COUNT; i++) {
            if (hitButton(mx, my, x0 + 10 + i * 42, y0 + ROW_MARK + 11, 40, 16)) {
                setMarkMode(i);
                return;
            }
        }
        if (hitButton(mx, my, rx, y0 + ROW_LIT, 92, 16)) {
            edit = DecorData.withLit(edit, !DecorData.lit(edit));
            touched = true;
            apply();
            return;
        }
        if (hitButton(mx, my, rx, y0 + ROW_CLEAR, 92, 16)) {
            edit = 0;
            extra = 0;
            film = 0;
            pos = DecorPos.OUTER;
            apply();
            return;
        }
        for (int i = 0; i < DecorExtra.EDGE_W_COUNT; i++) {
            if (hitButton(mx, my, sx + i * 32, y0 + ROW_WIDTH + 11, 30, 16)) {
                setExtra(DecorExtra.withEdgeWidth(extra, i));
                return;
            }
        }
        // 双色：点 A/B 决定色板改哪个颜色
        if (hitButton(mx, my, sx + 40, y0 + ROW_COLOR, 20, 20)) {
            editB = false;
            return;
        }
        if (hitButton(mx, my, sx + 66, y0 + ROW_COLOR, 20, 20)) {
            editB = true;
            // 第二个颜色只有警戒线看得见：顺手切过去，不然点了没反应像坏了
            if (DecorData.style(edit) != DecorData.STYLE_HAZARD) {
                edit = DecorData.withStyle(edit, DecorData.STYLE_HAZARD);
                if (DecorData.strength(edit) == 0) {
                    edit = DecorData.withStrength(edit, DecorData.STRENGTH_MAX);
                }
                touched = true;
                apply();
            }
            return;
        }
        // 透明度四档（只有警戒线有图，其他样式点了也白点 —— 直接不给点）
        if (DecorData.style(edit) == DecorData.STYLE_HAZARD) {
            for (int i = 0; i < DecorExtra.HAZARD_ALPHA_COUNT; i++) {
                if (hitButton(mx, my, sx + i * 24, y0 + ROW_ALPHA + 11, 22, 16)) {
                    setExtra(DecorExtra.withHazardAlpha(extra, i));
                    return;
                }
            }
        }
        // 下半：流动 / 速度 / 红石 / 印记
        int fx = x0 + 10;
        int fy = y0 + ROW_FLOW;
        boolean hazMode = DecorData.style(edit) == DecorData.STYLE_HAZARD;
        for (int i = 0; i < (hazMode ? 2 : DecorExtra.FLOW_COUNT); i++) {
            if (hitButton(mx, my, fx + i * 42, fy + 11, 40, 16)) {
                setExtra(DecorExtra.withFlow(extra, i));
                return;
            }
        }
        for (int i = 0; i < DecorExtra.SPEED_COUNT; i++) {
            if (hitButton(mx, my, fx + 170 + i * 16, fy + 11, 14, 16)) {
                setExtra(DecorExtra.withSpeed(extra, i));
                return;
            }
        }
        int ry = y0 + ROW_RS;
        if (hitButton(mx, my, fx, ry + 11, 60, 16)) {
            setExtra(DecorExtra.withRedstone(extra, !DecorExtra.redstone(extra)));
            return;
        }
        if (hitButton(mx, my, fx + 64, ry + 11, 60, 16)) {
            setExtra(DecorExtra.withInvert(extra, !DecorExtra.invert(extra)));
            return;
        }
        int wy = y0 + ROW_WEAR;
        if (hitButton(mx, my, fx, wy + 11, 96, 16)) {
            // 0.72.22：不再"点一下轮询到下一档"，改成弹出面板让人直接挑。
            // 轮询在七档时代勉强能用，加到第 9 档（荧光涂鸦）之后
            // "想换回锈迹要点六下、还看不清下一档是什么"，已经不算可选了。
            wearMenu = true;
            return;
        }
        super.mouseClicked(mx, my, button);
    }

    @Override
    protected void mouseClickMove(int mx, int my, int button, long time) {
        if (dragSwatch) {
            int sw = hitSwatch(mx, my);
            if (sw >= 0) {
                pickColor(swatchRgb(sw));
            }
        } else if (dragStrength) {
            setStrengthFrom(mx);
        } else if (dragWear) {
            setWearFrom(mx);
        }
        super.mouseClickMove(mx, my, button, time);
    }

    @Override
    protected void mouseMovedOrUp(int mx, int my, int button) {
        dragSwatch = false;
        dragStrength = false;
        dragWear = false;
        flush();
        super.mouseMovedOrUp(mx, my, button);
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (colorInputFocus) {
            if (key == 14) {            // Backspace
                if (!colorInput.isEmpty()) {
                    colorInput = colorInput.substring(0, colorInput.length() - 1);
                    tryColorInput();
                }
                return;
            }
            if (key == 28 || key == 156) { // Enter / 小键盘 Enter：收起输入框
                colorInputFocus = false;
                colorInput = "";
                return;
            }
            if (key == 1) {             // ESC 仍然关 GUI
                flush();
                mc.displayGuiScreen(null);
                return;
            }
            // 只收 RGB 十进制、逗号/分号/空格分隔与 HEX 需要的字符
            boolean ok = Character.isDigit(c) || c == ',' || c == ';' || c == ' '
                    || c == '#' || c == 'x' || c == 'X'
                    || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (ok && colorInput.length() < 24) {
                colorInput += c;
                tryColorInput();          // 合法即可见，不必按回车
            }
            return;
        }
        if (key == 1) {                 // ESC
            // 选择面板开着时只收面板 —— 一次 ESC 关掉整个调色台会让人白调一遍
            if (wearMenu) {
                wearMenu = false;
                return;
            }
            flush();
            mc.displayGuiScreen(null);
            return;
        }
        super.keyTyped(c, key);
    }

    /**
     * 解析手输颜色。支持 {@code 255,128,0} / {@code 255 128 0} /
     * {@code #FF8000} / {@code FF8000} / {@code 0xFF8000}。
     * 一旦解析出合法的 0xRRGGBB 就走 {@link #pickColor(int)}，A/B 共用同一入口。
     */
    private void tryColorInput() {
        String s = colorInput.trim().toLowerCase();
        if (s.isEmpty()) {
            return;
        }
        Integer rgb = null;
        if (s.startsWith("#") || s.startsWith("0x")) {
            String h = s.startsWith("#") ? s.substring(1) : s.substring(2);
            if (h.length() == 6 && isHex(h)) {
                rgb = Integer.valueOf(Integer.parseInt(h, 16));
            }
        } else if (s.length() == 6 && isHex(s)) {
            // 纯 6 位十六进制也认；纯十进制 6 位（如 123456）会被当成 HEX，
            // 想要那个颜色请用逗号分隔写法，避免歧义。
            rgb = Integer.valueOf(Integer.parseInt(s, 16));
        } else {
            String[] p = s.split("[,;\\s]+");
            if (p.length == 3) {
                try {
                    int r = Integer.parseInt(p[0]);
                    int g = Integer.parseInt(p[1]);
                    int b = Integer.parseInt(p[2]);
                    if (r >= 0 && r <= 255 && g >= 0 && g <= 255 && b >= 0 && b <= 255) {
                        rgb = Integer.valueOf((r << 16) | (g << 8) | b);
                    }
                } catch (NumberFormatException ignored) {
                    // 还在输入中，等下一个字符
                }
            }
        }
        if (rgb != null) {
            pickColor(rgb.intValue());
        }
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isDigit(c) && !(c >= 'a' && c <= 'f')) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void onGuiClosed() {
        flush();
    }

    // ------------------------------------------------------------ 状态
    private void pickColor(int rgb) {
        if (editB) {
            // 改的是警戒线第二色。不去动样式/浓度 —— 那属于主色那一路的自动逻辑，
            // 在这里顺手改会把用户刚调好的东西冲掉
            setExtra(DecorExtra.withHazardRgb(extra, rgb));
            return;
        }
        edit = DecorData.withRgb(edit, rgb);
        if (!touched) {
            if (DecorData.style(edit) == DecorData.STYLE_NONE) {
                edit = DecorData.withStyle(edit, 1);
            }
            if (DecorData.strength(edit) == 0) {
                edit = DecorData.withStrength(edit, 3);
            }
        }
        touched = true;
        apply();
    }

    private void setStyle(int style) {
        edit = DecorData.withStyle(edit, style);
        if (style != DecorData.STYLE_NONE) {
            // 样式按钮表达的是"在方块表面加一层边框"，而整块染色会先把整个面
            // 染成 A 色 —— 两者语义互斥。0.19.1 的回报就是"点警戒线得到一个
            // 深色的黑紫块"：那时 mode 还停在整块染色上，整面被染了，边框
            // 反而看不见。选中任何样式都切回"只染边框"，让这一下立刻可见。
            if (DecorData.mode(edit) == DecorData.MODE_BLOCK) {
                edit = DecorData.withMode(edit, DecorData.MODE_GLOW);
            }
            if (DecorData.strength(edit) == 0) {
                // 浓度 0 时边框只有 45% 亮度又几乎全透，点了像没反应 —— 给个能看见的起点
                edit = DecorData.withStrength(edit, DecorData.STRENGTH_MAX);
            }
        }
        if (style == DecorData.STYLE_HAZARD && DecorData.rgb(edit) == 0) {
            // A 没设过（老存档）才给默认警示黄。B 必须保持"没设过"：
            // 渲染侧按 A 亮度决定它该是近黑还是亮色；这里写死成近黑，
            // 用户之后把 A 调暗就会退回"一整块黑紫"。
            edit = DecorData.withRgb(edit, DecorExtra.HAZARD_A_FALLBACK);
        }
        touched = true;
        apply();
    }

    /**
     * 切换标线的四个模式（关 / CTM / 单格 / 手动）。
     *
     * <p>为什么颜色和线宽在这里<b>顺手写进 markEdit</b>，而不是让用户
     * "先设色再点模式"：标线的颜色存在 {@code DecorMark} 自己的 24 位里，
     * 和 A 色不是同一份数据。点一下按钮时把当前 A 色抄过去，界面上才只有一个
     * "颜色"概念；否则用户改了色板却发现标线颜色没变，会认为坏了。
     *
     * <p>深色要换成白：深灰/黑的线画在钢板上等于没画（0.19.1 里"画了看不到"
     * 的一半原因就是它）。A 色太暗时用白，至少保证"点了一定看得见"。
     */
    private void setMarkMode(int mode) {
        markEdit = DecorMark.withMode(markEdit, mode);
        if (mode != DecorMark.MODE_OFF) {
            int rgb = DecorData.rgb(edit);
            markEdit = DecorMark.withRgb(markEdit, luma(rgb) < DARK_LUMA ? 0xFFFFFF : rgb);
            markEdit = DecorMark.withWidth(markEdit,
                    Math.min(DecorExtra.edgeWidth(extra), DecorMark.WIDTH_THICK));
        }
        if (mc.theWorld != null) {
            TileEntity te = mc.theWorld.getTileEntity(bx, by, bz);
            if (te instanceof IDecorHost) {
                // 本地先落，画面立刻出线；服务端那份由包去改
                ((IDecorHost) te).setMarkData(markEdit);
            }
        }
        Structura.NET.sendToServer(PacketMark.apply(bx, by, bz, mode,
                DecorMark.rgb(markEdit), DecorMark.width(markEdit)));
    }

    /**
     * 切换线位置。本地先落到方块实体上，画面立刻变；发包走 {@link #apply()} 的
     * 80ms 节流，连点三档不会一次刷三个包。
     *
     * <p>这里不碰 CTM 邻接数据：三档只改"判定完之后画在哪/画不画"。
     * 内侧档的"只画被包围格一圈"也是在渲染期由 {@link DecorPos#transform} 完成的，
     * 不会把邻居状态改掉。
     */
    private void setPos(int p) {
        // 切档时保留发光 / 呼吸 / 速度位，否则切一次位置就把这些开关洗掉了
        int v = DecorPos.withBreatheSpeed(p, DecorPos.breatheSpeed(pos));
        v = DecorPos.withBreathe(v, DecorPos.breathing(pos));
        pos = DecorPos.withGlow(v, DecorPos.glow(pos));
        apply();
    }

    /** 感知亮度（0..255）。只用来判断"这个颜色画成线还看不看得见"。 */
    private static int luma(int rgb) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        return (r * 30 + g * 59 + b * 11) / 100;
    }

    private void setMode(int mode) {
        edit = DecorData.withMode(edit, mode);
        touched = true;
        apply();
    }

    private void setStrengthFrom(int mx) {
        int v = Math.round((mx - rx) * DecorData.STRENGTH_MAX / 92.0F);
        edit = DecorData.withStrength(edit, Math.max(0, Math.min(DecorData.STRENGTH_MAX, v)));
        touched = true;
        apply();
    }

    private void setWearFrom(int mx) {
        int base = x0 + 10 + 106;
        int v = Math.round((mx - base) * DecorExtra.WEAR_MAX / 82.0F);
        setExtra(DecorExtra.withWearStrength(extra, Math.max(0, Math.min(DecorExtra.WEAR_MAX, v))));
    }

    private void setExtra(int e) {
        extra = e;
        apply();
    }

    /** 本地先改，画面立刻变；发包按 80ms 节流，拖动时不会一帧一个包。 */
    private void apply() {
        if (mc.theWorld != null) {
            TileEntity te = mc.theWorld.getTileEntity(bx, by, bz);
            if (te instanceof IDecorHost) {
                IDecorHost h = (IDecorHost) te;
                h.setDecorData(edit);
                h.setExtraData(extra);
                h.setFilmData(film);
                h.setPosData(pos);
            }
        }
        dirty = true;
        flushIfDue();
    }

    private void flushIfDue() {
        if (!dirty) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastSend >= 80L) {
            flush();
        }
    }

    private void flush() {
        if (!dirty) {
            return;
        }
        Structura.NET.sendToServer(new PacketDecor(bx, by, bz, edit, extra, film, pos));
        dirty = false;
        lastSend = System.currentTimeMillis();
    }

    /**
     * 警戒线当前真正生效的 A/B —— 和四处渲染器共用 {@link DecorExtra#hazardPair}。
     * B 没设过时它按 A 亮度补出的亮色也要显示在色块和状态行上，
     * 否则 GUI 看着是近黑、画面却是亮边，玩家会以为调色没生效。
     */
    private int[] effectiveHazardPair() {
        return DecorExtra.hazardPair(DecorData.rgb(edit), extra);
    }

    /** 色板当前在改的颜色：主色或第二色。 */
    private int targetRgb() {
        return editB ? effectiveHazardPair()[1] : DecorData.rgb(edit);
    }

    // ------------------------------------------------------------ 小工具
    private int hitSwatch(int mx, int my) {
        int dx = mx - sx;
        int dy = my - sy;
        if (dx < 0 || dy < 0) {
            return -1;
        }
        int c = dx / PX;
        int r = dy / PY;
        if (c >= COLS || r >= ROWS || dx % PX >= CW || dy % PY >= CH) {
            return -1;
        }
        return r * COLS + c;
    }

    private boolean inSlider(int mx, int my) {
        int y = y0 + ROW_STRENGTH + 11;
        return mx >= rx && mx < rx + 92 && my >= y && my < y + 8;
    }

    private boolean inWearSlider(int mx, int my) {
        int bx0 = x0 + 10 + 106;
        int y = y0 + ROW_WEAR + 13;
        return mx >= bx0 && mx < bx0 + 82 && my >= y && my < y + 8;
    }

    private boolean hitButton(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int findSwatch(int rgb) {
        for (int i = 0; i < COLS * ROWS; i++) {
            if (swatchRgb(i) == rgb) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 色板第 0..5 行是 8 个色相 × 6 档明度，第 6 行是 8 档灰度。
     * 饱和度固定 0.78 —— 建筑配色要的是"能看出颜色但不刺眼"，
     * 全饱和在方块上（还要被 PBR 再压一次）会糊成一片。
     */
    private static int swatchRgb(int idx) {
        int r = idx / COLS;
        int c = idx % COLS;
        if (r >= 6) {
            int v = 255 - c * 27;
            return (v << 16) | (v << 8) | v;
        }
        return hsv(c * 45.0F, 0.78F, 1.0F - r * 0.14F);
    }

    private static int hsv(float hue, float sat, float val) {
        float hp = (hue % 360.0F) / 60.0F;
        float c = val * sat;
        float x = c * (1.0F - Math.abs(hp % 2.0F - 1.0F));
        float r = 0;
        float g = 0;
        float b = 0;
        int i = (int) hp;
        switch (i % 6) {
            case 0: r = c; g = x; break;
            case 1: r = x; g = c; break;
            case 2: g = c; b = x; break;
            case 3: g = x; b = c; break;
            case 4: r = x; b = c; break;
            default: r = c; b = x; break;
        }
        float m = val - c;
        return (b255(r + m) << 16) | (b255(g + m) << 8) | b255(b + m);
    }

    private static int b255(float v) {
        int i = Math.round(v * 255.0F);
        return i < 0 ? 0 : (i > 255 ? 255 : i);
    }

    private void label(String text, int x, int y) {
        fontRendererObj.drawString(text, x, y, TXT_DIM);
    }

    private void button(int x, int y, int w, int h, String text, boolean on) {
        drawRect(x, y, x + w, y + h, on ? BTN_ON : BTN);
        drawRect(x, y, x + w, y + 1, on ? 0xFF6FA8CC : 0xFF454B55);
        drawRect(x, y + h - 1, x + w, y + h, 0xFF12151A);
        int tw = fontRendererObj.getStringWidth(text);
        fontRendererObj.drawString(text, x + (w - tw) / 2, y + (h - 8) / 2, on ? 0xFFFFFF : 0xC2C8D2);
    }

    private void slider(int x, int y, int w, int h, float frac) {
        drawRect(x, y, x + w, y + h, 0xFF14171C);
        int fill = Math.round(w * Math.max(0.0F, Math.min(1.0F, frac)));
        if (fill > 0) {
            drawRect(x, y, x + fill, y + h, 0xFF4E8FBF);
        }
        drawRect(x, y, x + w, y + 1, 0xFF454B55);
        int knob = x + fill;
        drawRect(knob - 1, y - 2, knob + 1, y + h + 2, 0xFFE8EEF6);
    }

    private void sliderAt(int x, int y, int w, int h, float frac) {
        slider(x, y, w, h, frac);
    }

    private void frame(int x, int y, int w, int h, int color) {
        drawRect(x, y, x + w, y + 1, color);
        drawRect(x, y + h - 1, x + w, y + h, color);
        drawRect(x, y, x + 1, y + h, color);
        drawRect(x + w - 1, y, x + w, y + h, color);
    }

    private static String styleShort(int style) {
        return StatCollector.translateToLocal("structura.style.short." + style);
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal(key);
    }
}
