package structura.node;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.GuiScreen;
import net.minecraft.tileentity.TileEntity;

import structura.Structura;

/**
 * 节点桩的组属性面板。全部手绘 —— 本工程的编译 classpath 没有 lwjgl，
 * 不能用 {@code GuiTextField}，也不引 {@code GuiButton}（要用也要自己算位置）。
 *
 * <p>点一下立刻发包、立刻生效，没有"确定/取消"。和调色台同一套手感。
 * 面板上的改动一律作用于<b>整组</b>。
 *
 * <h3>三页（0.72.15）</h3>
 * <ul>
 *   <li><b>线路</b>：高度模式 / 走线 / 线型 / 位置与高度微调 / 宽度 / 亮度 / 透明 /
 *       闭环 / 编号 / 三个开关（线恒亮、隐藏模型、节点灯）。</li>
 *   <li><b>颜色</b>：五个颜色目标（A / B / 节点 / 灯环 / 文字）+ 色板 + RGB/HEX 手输。
 *       以前只有 A/B 能输，节点与灯环只能吃预设色 —— 现在五个目标同一套入口。</li>
 *   <li><b>装饰</b>：单/双线、双线间距、文字牌（开关 / 内容 / 左右上下两种滚动 /
 *       速度 / 缩放 / 分隔符 / 底板）。</li>
 * </ul>
 *
 * <p>顶部那行「序号 / 有效 / 基准」来自 {@code PacketNodeInfo}：
 * 方块实体自己只知道自己是第几号，数不到全组（组可以铺到未加载的区块）。
 */
public class GuiNode extends GuiScreen {

    private static final int W = 360;
    private static final int H = 326;

    private static final int TXT = 0xE8E6DE;
    private static final int DIM = 0x9C9A92;
    private static final int HINT = 0x888780;

    private static final int PAGE_LINE = 0;
    private static final int PAGE_COLOR = 1;
    private static final int PAGE_DECO = 2;
    private static final String[] PAGE_NAMES = {"线路", "颜色", "装饰"};

    private static final int[] PALETTE = {
            0xF2C21A, 0x1A1A1A, 0xE24B4A, 0x35E0C8,
            0x378ADD, 0xFFFFFF, 0x97C459, 0x7F77DD
    };

    private static final String[] STYLE_NAMES = {
            "斜纹", "双色", "虚线", "双轨", "光带", "箭头", "无线"
    };
    private static final String[] ROUTE_NAMES = {"直连", "直角", "悬垂"};
    private static final String[] POS_NAMES = {"上", "中", "下"};
    private static final String[] WIDTH_NAMES = {"细", "中", "粗"};
    // 0.72.17：这一档不再是"发光"—— 线外光晕整层删掉了，它现在只乘一次顶点色，
    // 不随时间变化、不产生任何额外几何。名称跟着改成"亮度"，免得玩家以为还有光。
    private static final String[] GLOW_NAMES = {"标准", "亮", "更亮", "最亮"};

    /** 颜色目标：A / B / 节点 / 灯环 / 文字。色板与输入框都作用在"当前目标"上。 */
    private static final String[] TARGET_NAMES = {"A", "B", "节点", "灯环", "文字"};
    private static final int T_A = 0;
    private static final int T_B = 1;
    private static final int T_NODE = 2;
    private static final int T_GLOW = 3;
    private static final int T_TEXT = 4;

    private static final String[] GAP_NAMES = {"近", "中", "远", "更远"};

    private final int bx;
    private final int by;
    private final int bz;
    private int gid;
    private int cfg;
    private int cfg2;
    private int colA;
    private int colB;
    private int colNode;
    private int colGlow;
    private int colText;
    private int alphaA;
    private int alphaB;
    private String text = "";
    private int seq;
    private byte err;

    private int page = PAGE_LINE;
    private int target = T_A;

    /** 刚点过按钮、还没收到服务端回推时的本地值保护时长。 */
    private long localUntil;

    private boolean inputFocus;
    private String input = "";

    private boolean textFocus;
    private String textBuf = "";

    private final List<Btn> btns = new ArrayList<Btn>();

    private static class Btn {
        int id;
        int x;
        int y;
        int w;
        int h;
        String label;

        Btn(int id, int x, int y, int w, int h, String label) {
            this.id = id;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.label = label;
        }
    }

    public GuiNode(int x, int y, int z, TileNode node) {
        this.bx = x;
        this.by = y;
        this.bz = z;
        this.gid = node.gid;
        this.cfg = node.cfg;
        this.cfg2 = node.cfg2;
        this.colA = node.colA;
        this.colB = node.colB;
        this.colNode = node.colNode;
        this.colGlow = node.colGlow;
        this.colText = node.colText;
        this.alphaA = node.alphaA;
        this.alphaB = node.alphaB;
        this.text = node.text == null ? "" : node.text;
        this.seq = node.seq;
        this.err = node.err;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private int left() {
        return (width - W) / 2;
    }

    private int top() {
        return (height - H) / 2;
    }

    // ---------------------------------------------------------------- 构建控件

    private void build() {
        btns.clear();
        int x = left();
        int y = top();
        int i;
        // 页签
        for (i = 0; i < 3; i++) {
            btns.add(new Btn(90 + i, x + 10 + i * 54, y + 24, 50, 16, PAGE_NAMES[i]));
        }
        if (page == PAGE_LINE) {
            buildLine(x, y);
        } else if (page == PAGE_COLOR) {
            buildColor(x, y);
        } else {
            buildDeco(x, y);
        }
        // 底部动作（三页共用）
        btns.add(new Btn(71, x + 62, y + 298, 92, 18, "断开为新组"));
        btns.add(new Btn(72, x + 160, y + 298, 82, 18, "重排编号"));
        btns.add(new Btn(70, x + W - 70, y + 298, 60, 18, "完成"));
    }

    private void buildLine(int x, int y) {
        int i;
        // 高度模式
        btns.add(new Btn(1, x + 62, y + 46, 54, 18, "固定"));
        btns.add(new Btn(2, x + 120, y + 46, 54, 18, "异形"));
        // 走线
        for (i = 0; i < 3; i++) {
            btns.add(new Btn(3 + i, x + 62 + i * 58, y + 70, 54, 18, ROUTE_NAMES[i]));
        }
        // 线型（7 种一排）
        for (i = 0; i < NodeData.STYLE_COUNT; i++) {
            btns.add(new Btn(10 + i, x + 62 + i * 40, y + 94, 38, 18, STYLE_NAMES[i]));
        }
        // 位置
        for (i = 0; i < 3; i++) {
            btns.add(new Btn(20 + i, x + 62 + i * 38, y + 118, 36, 18, POS_NAMES[i]));
        }
        // 高度微调：− 值 ＋（每步 1/32 格，点中间归零）
        btns.add(new Btn(26, x + 200, y + 118, 20, 18, "-"));
        btns.add(new Btn(28, x + 222, y + 118, 44, 18, ""));
        btns.add(new Btn(27, x + 268, y + 118, 20, 18, "+"));
        // 宽度
        for (i = 0; i < 3; i++) {
            btns.add(new Btn(23 + i, x + 62 + i * 38, y + 142, 36, 18, WIDTH_NAMES[i]));
        }
        // 亮度（4 档，只乘顶点色，不再有呼吸/脉冲）
        // 原来的「速度」4 个按钮删掉了：它只给呼吸/脉冲定节奏，光效删除后没有任何
        // 作用对象，留着就是"点了没反应"。cfg 的两位仍然保留（旧存档不丢数据）。
        for (i = 0; i < NodeData.GLOW_COUNT; i++) {
            btns.add(new Btn(50 + i, x + 62 + i * 40, y + 166, 38, 18, GLOW_NAMES[i]));
        }
        // 透明度（作用于当前选中的颜色目标 A 或 B）
        for (i = 0; i < NodeData.ALPHA_STEPS.length; i++) {
            btns.add(new Btn(80 + i, x + 62 + i * 30, y + 190, 28, 18, NodeData.ALPHA_NAMES[i]));
        }
        // 闭环 / 序号牌
        btns.add(new Btn(60, x + 62, y + 214, 92, 18, ""));
        btns.add(new Btn(61, x + 162, y + 214, 92, 18, ""));
        // 三个开关：线恒亮 / 隐藏模型 / 节点灯
        // 「警戒不亮」在 0.72.17 改叫「线恒亮」：光晕删掉后它只剩一个意义 ——
        // 置位（取消恒亮）时连线和文字回到"跟世界亮度走"，正好用来做 A/B 对照。
        btns.add(new Btn(62, x + 62, y + 238, 72, 18, "线恒亮"));
        btns.add(new Btn(63, x + 140, y + 238, 72, 18, "隐藏模型"));
        btns.add(new Btn(64, x + 218, y + 238, 72, 18, "节点灯"));
    }

    private void buildColor(int x, int y) {
        int i;
        // 五个颜色目标
        for (i = 0; i < TARGET_NAMES.length; i++) {
            btns.add(new Btn(30 + i, x + 62 + i * 48, y + 46, 44, 18, TARGET_NAMES[i]));
        }
        // 色板
        for (i = 0; i < PALETTE.length; i++) {
            btns.add(new Btn(40 + i, x + 62 + i * 24, y + 70, 22, 18, ""));
        }
    }

    private void buildDeco(int x, int y) {
        int i;
        // 单线 / 双线
        btns.add(new Btn(100, x + 62, y + 46, 60, 18, "单线"));
        btns.add(new Btn(101, x + 126, y + 46, 60, 18, "双线"));
        for (i = 0; i < NodeData.DUAL_GAP.length; i++) {
            btns.add(new Btn(102 + i, x + 232 + i * 26, y + 46, 22, 18, GAP_NAMES[i]));
        }
        // 文字开关 + 模式
        btns.add(new Btn(110, x + 62, y + 70, 44, 18, "关"));
        btns.add(new Btn(111, x + 110, y + 70, 44, 18, "开"));
        btns.add(new Btn(112, x + 176, y + 70, 58, 18, "左右"));
        btns.add(new Btn(113, x + 238, y + 70, 58, 18, "上下"));
        // 滚动速度（4 档）
        for (i = 0; i < NodeData.TEXT_SPEED.length; i++) {
            btns.add(new Btn(120 + i, x + 62 + i * 24, y + 94, 20, 18, String.valueOf(i + 1)));
        }
        // 缩放：− 值 ＋（8 档循环）
        btns.add(new Btn(124, x + 176, y + 94, 20, 18, "-"));
        btns.add(new Btn(126, x + 198, y + 94, 48, 18, ""));
        btns.add(new Btn(125, x + 248, y + 94, 20, 18, "+"));
        // 分隔符（上下模式生效）
        for (i = 0; i < NodeData.TEXT_SEP_NAME.length; i++) {
            btns.add(new Btn(130 + i, x + 62 + i * 26, y + 118, 22, 18, NodeData.TEXT_SEP_NAME[i]));
        }
        // 底板
        btns.add(new Btn(134, x + 178, y + 118, 60, 18, "底板"));
    }

    // ---------------------------------------------------------------- 绘制

    @Override
    public void drawScreen(int mouseX, int mouseY, float partial) {
        drawDefaultBackground();
        liveRead();
        build();
        int x = left();
        int y = top();

        drawRect(x, y, x + W, y + H, 0xF01A1A1A);
        frame(x, y, W, H, 0xFF4A4A46);

        fontRendererObj.drawString("节点桩 · 组属性", x + 10, y + 8, TXT);
        fontRendererObj.drawString("#" + String.format("%08X", gid), x + W - 78, y + 8, 0x9FE1CB);

        String info;
        if (NodeFx.infoGid == gid) {
            info = "序号 " + seq + "/" + NodeFx.infoN + " 有效 " + NodeFx.infoValid
                    + " 基准Y " + String.format("%.2f", NodeFx.infoBaseY / 16.0D);
        } else {
            info = "序号 " + seq;
        }
        fontRendererObj.drawString(info, x + 182, y + 26, DIM);
        String state = err == NodeData.ERR_NONE ? "§a青灯" : "§c红灯";
        fontRendererObj.drawString(state, x + 322, y + 26, 0xB4B2A9);

        if (page == PAGE_LINE) {
            drawLinePage(x, y);
        } else if (page == PAGE_COLOR) {
            drawColorPage(x, y);
        } else {
            drawDecoPage(x, y);
        }

        for (Btn b : btns) {
            boolean hover = mouseX >= b.x && mouseX < b.x + b.w
                    && mouseY >= b.y && mouseY < b.y + b.h;
            if (b.id >= 40 && b.id < 48) {
                drawSwatch(b, PALETTE[b.id - 40], hover,
                        (colorOf(target) & 0xFFFFFF) == PALETTE[b.id - 40]);
                continue;
            }
            String label = b.label;
            if (b.id == 60) {
                label = NodeData.loop(cfg) ? "开" : "关";
            } else if (b.id == 61) {
                label = NodeData.num(cfg) ? "开" : "关";
            } else if (b.id == 28) {
                int f = NodeData.fineSteps(cfg2);
                label = f == 0 ? "0" : (f > 0 ? "+" + f : String.valueOf(f));
            } else if (b.id == 126) {
                label = String.format("%.1f×", NodeData.textScale(cfg2));
            }
            boolean on = isOn(b.id);
            button(b, label, on, hover);
        }

        drawHorizontalLine(x + 10, x + W - 11, y + 284, 0xFF3A3A36);
        fontRendererObj.drawString(hint(), x + 10, y + 288, HINT);
        super.drawScreen(mouseX, mouseY, partial);
    }

    private void drawLinePage(int x, int y) {
        fontRendererObj.drawString("高度模式", x + 10, y + 51, DIM);
        fontRendererObj.drawString("走线", x + 10, y + 75, DIM);
        fontRendererObj.drawString("线型", x + 10, y + 99, DIM);
        fontRendererObj.drawString("位置", x + 10, y + 123, DIM);
        fontRendererObj.drawString("高度", x + 177, y + 123, DIM);
        fontRendererObj.drawString("宽度", x + 10, y + 147, DIM);
        fontRendererObj.drawString("亮度", x + 10, y + 171, DIM);
        fontRendererObj.drawString("透明", x + 10, y + 195, DIM);
        fontRendererObj.drawString("作用 " + (target == T_B ? "B" : "A"), x + 214, y + 195, DIM);
        fontRendererObj.drawString("闭环", x + 10, y + 219, DIM);
        fontRendererObj.drawString("编号", x + 110, y + 219, DIM);
        fontRendererObj.drawString("开关", x + 10, y + 243, DIM);
    }

    private void drawColorPage(int x, int y) {
        fontRendererObj.drawString("颜色目标", x + 10, y + 51, DIM);
        fontRendererObj.drawString("色板", x + 10, y + 75, DIM);
        fontRendererObj.drawString("颜色值", x + 10, y + 99, DIM);
        int rgb = colorOf(target);
        // 输入框
        int fx = x + 62;
        int fy = y + 96;
        int fw = 180;
        drawRect(fx, fy, fx + fw, fy + 16, 0xFF141414);
        frame(fx - 1, fy - 1, fw + 2, 18, inputFocus ? 0xFFFFFFFF : 0xFF5F5E5A);
        String s = input;
        boolean hint = s.isEmpty() && !inputFocus;
        if (hint) {
            s = "255,128,0 / #FF8000";
        } else if (inputFocus) {
            s = s + "_";
        }
        fontRendererObj.drawString(s, fx + 3, fy + 4, hint ? HINT : TXT);

        // 预览：一大块当前色 + 十六进制
        drawRect(x + 250, y + 96, x + 320, y + 112, 0xFF000000 | (rgb & 0xFFFFFF));
        frame(x + 250, y + 96, 70, 16, 0xFF5F5E5A);
        fontRendererObj.drawString("#" + String.format("%06X", rgb & 0xFFFFFF),
                x + 250, y + 118, DIM);

        fontRendererObj.drawString(target == T_GLOW
                        ? "灯环 = 柱顶那圈灯；点「自动」按节点状态（正常青 / 非法红）。"
                        : "点目标再点色板，或直接输入 RGB / HEX。",
                x + 10, y + 140, HINT);
        fontRendererObj.drawString("节点 = 柱体白件，灰件与斜段按比例派生。", x + 10, y + 156, HINT);
        fontRendererObj.drawString("文字 = 连线中点文字牌的字色。", x + 10, y + 172, HINT);
        fontRendererObj.drawString("灯环输 000000 / 点自动 = 恢复按状态。", x + 10, y + 188, HINT);
    }

    private void drawDecoPage(int x, int y) {
        fontRendererObj.drawString("线条", x + 10, y + 51, DIM);
        fontRendererObj.drawString("间距", x + 196, y + 51, DIM);
        fontRendererObj.drawString("文字", x + 10, y + 75, DIM);
        fontRendererObj.drawString("滚动", x + 164, y + 75, DIM);
        fontRendererObj.drawString("速度", x + 10, y + 99, DIM);
        fontRendererObj.drawString("缩放", x + 154, y + 99, DIM);
        fontRendererObj.drawString("分隔", x + 10, y + 123, DIM);
        fontRendererObj.drawString("内容", x + 10, y + 147, DIM);

        // 文字内容输入框
        int fx = x + 62;
        int fy = y + 143;
        int fw = 280;
        drawRect(fx, fy, fx + fw, fy + 16, 0xFF141414);
        frame(fx - 1, fy - 1, fw + 2, 18, textFocus ? 0xFFFFFFFF : 0xFF5F5E5A);
        String s = textFocus ? textBuf : text;
        boolean hint = s.isEmpty() && !textFocus;
        if (hint) {
            s = "点这里输入 · Ctrl+V 可粘贴（支持中文）";
        } else if (textFocus) {
            s = s + "_";
        }
        fontRendererObj.drawString(s, fx + 3, fy + 4, hint ? HINT : TXT);
        fontRendererObj.drawString("最多 " + NodeData.TEXT_MAX + " 字 · 分隔符只在「上下」滚动生效",
                x + 10, y + 168, HINT);
        fontRendererObj.drawString("双线时文字挂在基准高度上（只一块）。", x + 10, y + 182, HINT);
    }

    private String hint() {
        if (page == PAGE_DECO) {
            return "空手右键开面板 · 文字支持 Ctrl+V 粘贴 · 分隔符 "
                    + NodeData.TEXT_SEP_NAME[NodeData.sepIndex(cfg2)];
        }
        return "空手右键开面板 · 手持节点右键节点 = 绑组号 · Shift+右键 = 设插入点";
    }

    private boolean isOn(int id) {
        if (id == 90) {
            return page == PAGE_LINE;
        }
        if (id == 91) {
            return page == PAGE_COLOR;
        }
        if (id == 92) {
            return page == PAGE_DECO;
        }
        if (id == 1) {
            return NodeData.heightMode(cfg) == NodeData.HEIGHT_FIXED;
        }
        if (id == 2) {
            return NodeData.heightMode(cfg) == NodeData.HEIGHT_ADAPT;
        }
        if (id >= 3 && id <= 5) {
            return NodeData.route(cfg) == id - 3;
        }
        if (id >= 10 && id < 10 + NodeData.STYLE_COUNT) {
            return NodeData.style(cfg) == id - 10;
        }
        if (id >= 20 && id <= 22) {
            return NodeData.pos(cfg) == NodeData.POS_ORDER[id - 20];
        }
        if (id >= 23 && id <= 25) {
            return NodeData.width(cfg) == NodeData.WIDTH_ORDER[id - 23];
        }
        if (id >= 30 && id < 30 + TARGET_NAMES.length) {
            return target == id - 30;
        }
        if (id >= 50 && id < 50 + NodeData.GLOW_COUNT) {
            return NodeData.glow(cfg) == id - 50;
        }
        if (id >= 54 && id <= 57) {
            return NodeData.speed(cfg) == id - 54;
        }
        if (id >= 80 && id <= 84) {
            return (target == T_B ? alphaB : alphaA) == NodeData.ALPHA_STEPS[id - 80];
        }
        if (id == 60) {
            return NodeData.loop(cfg);
        }
        if (id == 61) {
            return NodeData.num(cfg);
        }
        // 62/63 反向位（置位=关）；64 的"开"就是灯亮着（位是 lampOff）
        if (id == 62) {
            return !NodeData.hazFlat(cfg);
        }
        if (id == 63) {
            return NodeData.hideBody(cfg);
        }
        if (id == 64) {
            return !NodeData.lampOff(cfg);
        }
        if (id == 100) {
            return !NodeData.dual(cfg2);
        }
        if (id == 101) {
            return NodeData.dual(cfg2);
        }
        if (id >= 102 && id < 102 + NodeData.DUAL_GAP.length) {
            return NodeData.dual(cfg2) && NodeData.gapIndex(cfg2) == id - 102;
        }
        if (id == 110) {
            return !NodeData.textOn(cfg2);
        }
        if (id == 111) {
            return NodeData.textOn(cfg2);
        }
        if (id == 112) {
            return NodeData.textMode(cfg2) == NodeData.MODE_SCROLL;
        }
        if (id == 113) {
            return NodeData.textMode(cfg2) == NodeData.MODE_FLIP;
        }
        if (id >= 120 && id < 120 + NodeData.TEXT_SPEED.length) {
            return NodeData.textSpeedIndex(cfg2) == id - 120;
        }
        if (id >= 130 && id < 130 + NodeData.TEXT_SEP_NAME.length) {
            return NodeData.sepIndex(cfg2) == id - 130;
        }
        if (id == 134) {
            return NodeData.textBack(cfg2);
        }
        return false;
    }

    private void drawSwatch(Btn b, int rgb, boolean hover, boolean on) {
        drawRect(b.x, b.y + 2, b.x + b.w, b.y + b.h - 2, 0xFF000000 | rgb);
        int edge = on ? 0xFFFFFFFF : (hover ? 0xFFB4B2A9 : 0xFF55554F);
        frame(b.x, b.y + 2, b.w, b.h - 4, edge);
    }

    private void button(Btn b, String label, boolean on, boolean hover) {
        int fill = on ? 0xFF2F6E62 : (hover ? 0xFF3A3A38 : 0xFF262624);
        drawRect(b.x, b.y, b.x + b.w, b.y + b.h, fill);
        frame(b.x, b.y, b.w, b.h, on ? 0xFF9FE1CB : 0xFF5F5E5A);
        int tw = fontRendererObj.getStringWidth(label);
        fontRendererObj.drawString(label, b.x + (b.w - tw) / 2, b.y + 5,
                on ? 0xE8FFF8 : 0xD3D1C7);
    }

    private void frame(int x, int y, int w, int h, int color) {
        drawHorizontalLine(x, x + w - 1, y, color);
        drawHorizontalLine(x, x + w - 1, y + h - 1, color);
        drawVerticalLine(x, y, y + h - 1, color);
        drawVerticalLine(x + w - 1, y, y + h - 1, color);
    }

    // ---------------------------------------------------------------- 颜色目标

    private int colorOf(int t) {
        switch (t) {
            case T_B:
                return colB;
            case T_NODE:
                return colNode;
            case T_GLOW:
                return colGlow;
            case T_TEXT:
                return colText;
            default:
                return colA;
        }
    }

    private void setColorOf(int t, int rgb) {
        rgb &= 0xFFFFFF;
        switch (t) {
            case T_B:
                colB = rgb;
                break;
            case T_NODE:
                colNode = rgb;
                break;
            case T_GLOW:
                // 黑色 = 回到"自动派生"，和默认值同一个语义，玩家不用记两个概念
                colGlow = rgb == 0 ? NodeData.COLOR_GLOW_AUTO : rgb;
                break;
            case T_TEXT:
                colText = rgb;
                break;
            default:
                colA = rgb;
                break;
        }
        send();
    }

    /**
     * 从方块实体读最新状态。
     *
     * <p>刚点完按钮的 250ms 内不覆盖 cfg/颜色 —— 否则本地已经改成新值，
     * 服务端回推还没到，这一帧又被旧值盖回去，画面会闪一下。
     */
    private void liveRead() {
        if (mc == null || mc.theWorld == null) {
            return;
        }
        TileEntity live = mc.theWorld.getTileEntity(bx, by, bz);
        if (!(live instanceof TileNode)) {
            return;
        }
        TileNode n = (TileNode) live;
        err = n.err;
        seq = n.seq;
        if (gid == 0) {
            gid = n.gid;
        }
        if (System.currentTimeMillis() > localUntil) {
            gid = n.gid;
            cfg = n.cfg;
            cfg2 = n.cfg2;
            colA = n.colA;
            colB = n.colB;
            colNode = n.colNode;
            colGlow = n.colGlow;
            colText = n.colText;
            alphaA = n.alphaA;
            alphaB = n.alphaB;
            if (!textFocus) {
                text = n.text == null ? "" : n.text;
            }
        }
    }

    // ---------------------------------------------------------------- 交互

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int button) {
        if (button != 0) {
            super.mouseClicked(mouseX, mouseY, button);
            return;
        }
        // 颜色输入框（页 2）
        if (page == PAGE_COLOR) {
            int fx = left() + 62;
            int fy = top() + 96;
            if (mouseX >= fx - 1 && mouseX < fx + 181 && mouseY >= fy - 1 && mouseY < fy + 17) {
                inputFocus = true;
                input = "";
                textFocus = false;
                return;
            }
        }
        // 文字输入框（页 3）
        if (page == PAGE_DECO) {
            int fx = left() + 62;
            int fy = top() + 143;
            if (mouseX >= fx - 1 && mouseX < fx + 281 && mouseY >= fy - 1 && mouseY < fy + 17) {
                textFocus = true;
                textBuf = text;
                inputFocus = false;
                return;
            }
        }
        if (inputFocus) {
            inputFocus = false;
            input = "";
        }
        if (textFocus) {
            textFocus = false;
            textBuf = "";
        }
        build();
        for (Btn b : btns) {
            if (mouseX < b.x || mouseX >= b.x + b.w || mouseY < b.y || mouseY >= b.y + b.h) {
                continue;
            }
            if (b.id >= 90 && b.id <= 92) {
                page = b.id - 90;
                return;
            }
            if (b.id == 70) {
                mc.displayGuiScreen(null);
                return;
            }
            if (b.id == 71) {
                Structura.NET.sendToServer(new PacketNodeEdit(bx, by, bz, PacketNodeEdit.SPLIT));
                mc.displayGuiScreen(null);
                return;
            }
            if (b.id == 72) {
                Structura.NET.sendToServer(new PacketNodeEdit(bx, by, bz, PacketNodeEdit.REORDER));
                return;
            }
            applyClick(b.id);
            return;
        }
    }

    private void applyClick(int id) {
        if (id == 1) {
            cfg = NodeData.withHeight(cfg, NodeData.HEIGHT_FIXED);
        } else if (id == 2) {
            cfg = NodeData.withHeight(cfg, NodeData.HEIGHT_ADAPT);
        } else if (id >= 3 && id <= 5) {
            cfg = NodeData.withRoute(cfg, id - 3);
        } else if (id >= 10 && id < 10 + NodeData.STYLE_COUNT) {
            cfg = NodeData.withStyle(cfg, id - 10);
        } else if (id >= 20 && id <= 22) {
            cfg = NodeData.withPos(cfg, NodeData.POS_ORDER[id - 20]);
        } else if (id == 26) {
            cfg2 = NodeData.withFineSteps(cfg2, NodeData.fineSteps(cfg2) - 1);
        } else if (id == 27) {
            cfg2 = NodeData.withFineSteps(cfg2, NodeData.fineSteps(cfg2) + 1);
        } else if (id == 28) {
            cfg2 = NodeData.withFineSteps(cfg2, 0);
        } else if (id >= 23 && id <= 25) {
            cfg = NodeData.withWidth(cfg, NodeData.WIDTH_ORDER[id - 23]);
        } else if (id >= 30 && id < 30 + TARGET_NAMES.length) {
            target = id - 30;
            return;
        } else if (id >= 40 && id < 48) {
            setColorOf(target, PALETTE[id - 40]);
            return;
        } else if (id >= 50 && id < 50 + NodeData.GLOW_COUNT) {
            cfg = NodeData.withGlow(cfg, id - 50);
        } else if (id >= 54 && id <= 57) {
            cfg = NodeData.withSpeed(cfg, id - 54);
        } else if (id >= 80 && id <= 84) {
            if (target == T_B) {
                alphaB = NodeData.ALPHA_STEPS[id - 80];
            } else {
                alphaA = NodeData.ALPHA_STEPS[id - 80];
            }
        } else if (id == 60) {
            cfg = NodeData.withLoop(cfg, !NodeData.loop(cfg));
        } else if (id == 61) {
            cfg = NodeData.withNum(cfg, !NodeData.num(cfg));
        } else if (id == 62) {
            cfg = NodeData.withHazFlat(cfg, !NodeData.hazFlat(cfg));
        } else if (id == 63) {
            cfg = NodeData.withHideBody(cfg, !NodeData.hideBody(cfg));
        } else if (id == 64) {
            cfg = NodeData.withLampOff(cfg, !NodeData.lampOff(cfg));
        } else if (id == 100) {
            cfg2 = NodeData.withDual(cfg2, false);
        } else if (id == 101) {
            cfg2 = NodeData.withDual(cfg2, true);
        } else if (id >= 102 && id < 102 + NodeData.DUAL_GAP.length) {
            cfg2 = NodeData.withGapIndex(cfg2, id - 102);
            cfg2 = NodeData.withDual(cfg2, true);
        } else if (id == 110) {
            cfg2 = NodeData.withTextOn(cfg2, false);
        } else if (id == 111) {
            cfg2 = NodeData.withTextOn(cfg2, true);
        } else if (id == 112) {
            cfg2 = NodeData.withTextMode(cfg2, NodeData.MODE_SCROLL);
        } else if (id == 113) {
            cfg2 = NodeData.withTextMode(cfg2, NodeData.MODE_FLIP);
        } else if (id >= 120 && id < 120 + NodeData.TEXT_SPEED.length) {
            cfg2 = NodeData.withTextSpeedIndex(cfg2, id - 120);
        } else if (id == 124) {
            int i = NodeData.scaleIndex(cfg2);
            cfg2 = NodeData.withScaleIndex(cfg2, (i + NodeData.TEXT_SCALE.length - 1)
                    % NodeData.TEXT_SCALE.length);
        } else if (id == 125) {
            int i = NodeData.scaleIndex(cfg2);
            cfg2 = NodeData.withScaleIndex(cfg2, (i + 1) % NodeData.TEXT_SCALE.length);
        } else if (id >= 130 && id < 130 + NodeData.TEXT_SEP_NAME.length) {
            cfg2 = NodeData.withSepIndex(cfg2, id - 130);
        } else if (id == 134) {
            cfg2 = NodeData.withTextBack(cfg2, !NodeData.textBack(cfg2));
        } else {
            return;
        }
        send();
    }

    private void send() {
        localUntil = System.currentTimeMillis() + 250L;
        Structura.NET.sendToServer(new PacketNodeCfg(bx, by, bz, gid, cfg, colA, colB,
                alphaA, alphaB, cfg2, colNode, colGlow, colText, text));
        // 顺带问一次整组概况：切高度模式会改变"有效"数，顶部那行要跟着动
        Structura.NET.sendToServer(new PacketNodeAsk(bx, by, bz));
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (inputFocus) {
            if (key == 14) {
                if (!input.isEmpty()) {
                    input = input.substring(0, input.length() - 1);
                    tryInput();
                }
                return;
            }
            if (key == 28 || key == 156) {
                inputFocus = false;
                input = "";
                return;
            }
            if (key == 1) {
                mc.displayGuiScreen(null);
                return;
            }
            boolean ok = Character.isDigit(c) || c == ',' || c == ';' || c == ' '
                    || c == '#' || c == 'x' || c == 'X'
                    || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (ok && input.length() < 24) {
                input += c;
                tryInput();
            }
            return;
        }
        if (textFocus) {
            if (key == 14) {
                if (!textBuf.isEmpty()) {
                    textBuf = textBuf.substring(0, textBuf.length() - 1);
                    pushText();
                }
                return;
            }
            if (key == 28 || key == 156 || key == 1) {
                textFocus = false;
                textBuf = "";
                return;
            }
            // Ctrl+V 粘贴：MC 的 GUI 没有输入法，中文只能靠这个进来
            if (key == 47 && isCtrlKeyDown()) {
                String clip = getClipboardString();
                if (clip != null && !clip.isEmpty()) {
                    textBuf = textBuf + clip.replaceAll("[\\r\\n\\t]", " ");
                    pushText();
                }
                return;
            }
            if (c >= 32 && c != 127) {
                textBuf += c;
                pushText();
            }
            return;
        }
        if (key == 1) {
            mc.displayGuiScreen(null);
            return;
        }
        super.keyTyped(c, key);
    }

    /** 文字框的内容即时生效（每键一次包；一组最多 64 个小包，局域网无感）。 */
    private void pushText() {
        String t = textBuf;
        if (t.length() > NodeData.TEXT_MAX) {
            t = t.substring(0, NodeData.TEXT_MAX);
            textBuf = t;
        }
        text = t;
        send();
    }

    /**
     * 解析手输颜色：{@code 255,128,0} / {@code #FF8000} / {@code FF8000} / {@code 0xFF8000}。
     * 合法即生效，不必按回车（与 0.69 调色台同规则）。
     */
    private void tryInput() {
        String s = input.trim().toLowerCase();
        if (s.isEmpty()) {
            return;
        }
        Integer rgb = null;
        if (s.startsWith("#") || s.startsWith("0x")) {
            String h = s.startsWith("#") ? s.substring(1) : s.substring(2);
            if (h.length() == 6 && isHex(h)) {
                rgb = Integer.parseInt(h, 16);
            }
        } else if (s.indexOf(',') >= 0 || s.indexOf(';') >= 0 || s.indexOf(' ') >= 0) {
            String[] p = s.split("[,;\\s]+");
            if (p.length == 3) {
                int r = num(p[0]);
                int g = num(p[1]);
                int b = num(p[2]);
                if (r >= 0 && g >= 0 && b >= 0) {
                    rgb = (r << 16) | (g << 8) | b;
                }
            }
        } else if (s.length() == 6 && isHex(s)) {
            rgb = Integer.parseInt(s, 16);
        }
        if (rgb != null) {
            setColorOf(target, rgb);
        }
    }

    private static boolean isHex(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    private static int num(String s) {
        try {
            int v = Integer.parseInt(s);
            return v >= 0 && v <= 255 ? v : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** 给客户端入口用：从方块实体取一份当前值。 */
    public static GuiNode of(int x, int y, int z, TileEntity te) {
        return new GuiNode(x, y, z, (TileNode) te);
    }
}
