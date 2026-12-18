package structura.carve;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import structura.Structura;
import structura.text.Glyphs;

/**
 * 雕刻面板（0.80.0）—— <b>两页标签</b>：图形页（形状 / 过渡 / 弧度 / 遮罩 / 连接 / 形体 / 发光 + 4 格耗材）
 * 与文字页（字串 + 字号 / 落字 / 字形 / 发光 / 拼接）。
 *
 * <h3>0.90.1：文字页从"另一个窗口"搬进来了</h3>
 * 0.90.0 的文字面板是独立的 {@code GuiScreen}，从图形面板点一个按钮跳过去、再点"返回"跳回来。
 * 那样有三个毛病：<b>一</b>、跳转会关掉 {@code Container}，回来要重新开一次，中间空一帧；
 * <b>二</b>、那个"文字面板"按钮和下面那行三个开关<b>叠在同一个 y 上</b>（都被摆到 98），
 * 而且 id 撞了（都是 4），点它只会切"连接"开关 —— 入口根本打不开；
 * <b>三</b>、玩家感受不到"这是同一支笔的两个工作方式"。
 *
 * <p>现在改成面板顶部的<b>两个标签</b>：左"图形"、右"文字"，点一下换下半区的内容，
 * 容器与槽位不动。<b>切到文字页就等于把笔切进文字模式</b>（发 {@code F_MODE}），
 * 于是"界面上是哪一页"和"右键是刻字还是雕形状"永远是同一件事，不会错位。
 *
 * <h3>为什么文字页的输入框要自己转发按键</h3>
 * {@link GuiTextField} 不是 {@code GuiButton}，{@code GuiScreen} 不会替它收键。
 * 所以 {@link #keyTyped} 里先问它一遍，它不要的（ESC、回车之外的导航键）再交回父类。
 * ESC 要先 {@link #commitText()} 再走父类 —— 父类会关界面，关了就没机会发了。
 *
 * <h3>为什么这一支才用原生 {@code Container}</h3>
 * 本 mod 的调色台 / 节点面板都是手写 {@code GuiScreen} + 自定义包，因为它们没有物品槽。
 * 这里有真槽位（耗材要能从背包搬进来），手写拖放 / 同步 / Shift 点击是一条不该自己重铺的路 ——
 * 和 0.76.0 的定制装饰板同一个判断。
 *
 * <h3>设置的读写</h3>
 * 按钮点下去只发 {@code PacketCarveCfg}，由服务端写进笔的 NBT；客户端这边的
 * {@link #cfg} 只是"立刻能看到自己点的那一下"的镜像。真正的档位以 NBT 为准
 * （{@link CarveCfg} 的类注释解释了为什么不能反着来）。
 * 文字页那五个开关干脆连镜像都不存 —— 每帧从笔上现读，服务端写回就立刻反映出来。
 */
public class GuiCarve extends GuiContainer {

    private static final int W = 176;
    private static final int H = 246;

    /** 两页。值同时用作 {@code F_MODE} 的取值，别改。 */
    private static final int PAGE_SHAPE = 0;
    private static final int PAGE_TEXT = 1;

    // 图形页按钮
    private static final int BTN_SHAPE = 0;
    private static final int BTN_TRANS = 1;
    private static final int BTN_RADIUS = 2;
    private static final int BTN_MASK = 3;
    private static final int BTN_LINK = 4;
    private static final int BTN_RELIEF = 5;
    private static final int BTN_GLOW = 6;

    // 文字页按钮 —— 用另一段 id，两页即便同时留在表里也不会互相触发。
    // 0.91.0 起没有"字号"按钮了：尺寸由连通格数自动决定（见 CarveText 的类注释），
    // 玩家少一个必须理解的概念，也多不出"改字号结果整片散开"这种迷惑行为。
    private static final int BTN_T_STAMP = 10;
    private static final int BTN_T_RELIEF = 11;
    private static final int BTN_T_GLOW = 12;
    private static final int BTN_T_LINK = 13;

    private static final int BTN_X = 8;
    private static final int BTN_Y = 18;
    private static final int BTN_DY = 20;
    private static final int BTN_W = 160;
    private static final int BTN_H = 18;

    /** 0.89.0：三个半宽开关挤一行。50×3 + 间隙 4×2 = 158，和上面四行同宽。 */
    private static final int SW_X = 8;
    private static final int SW_DX = 54;
    private static final int SW_W = 50;
    private static final int SW_Y = BTN_Y + BTN_DY * 4;

    /** 顶部标签两个，左边距 8、每个 52 宽、间隔 2 —— 合计正好盖住 8..114。 */
    private static final int TAB_X = 8;
    private static final int TAB_Y = 3;
    private static final int TAB_W = 52;
    private static final int TAB_H = 13;
    private static final int TAB_GAP = 2;

    /** 与 {@link ContainerCarve} 的常量一致；这里只引用，不重写一份。 */
    private static final int MAT_X = ContainerCarve.MAT_X;
    private static final int MAT_DX = ContainerCarve.MAT_DX;
    private static final int MAT_Y = ContainerCarve.MAT_Y;

    private int cfg;
    /** 遮罩宽度的客户端镜像 —— 它不在 {@code cfg} 那 8 位里（存在另一个 NBT 键）。 */
    private int mask;
    /** 半径档的客户端镜像。8 档装不进 cfg 的那两位，所以单独记。 */
    private int radius;
    /** 0.89.0 三个开关的镜像，同样在另一个 NBT 键里。 */
    private int link;
    private int relief;
    private int glow;

    private int page;

    /** 文字页的输入框。只在这里存在，切回图形页时不销毁 —— 字串要留着。 */
    private GuiTextField field;
    /** 打开面板时那串字的原样，关闭/切页时用来判断要不要发包。 */
    private String textOriginal = "";
    private static final int[] SHAPE_OPTS={15,16,17,18,19,20,29,30};
    private static final int[] TEXT_OPTS={24,25,26,27,28,31};
    private static final String[] SIGNS={"⚡ HV →","⚠ STOP","← EXIT","RACK-##","A1|B2","✓ OK"};
    private boolean drawer;
    private boolean management;
    private int confirmSlot=-1;
    private long confirmUntil;
    public void showManagement() {
        commitText();
        management=true;
        confirmSlot=-1;
        field.setFocused(false);
    }

    private static String penLabel(String key) {
        return StatCollector.translateToLocal("structura.pen."+key);
    }
    private void drawManagement(int mx,int my) {
        drawDefaultBackground();
        int x=guiLeft+8,y=guiTop+9;
        drawRect(guiLeft,guiTop,guiLeft+W,guiTop+H,0xff14181c);
        fontRendererObj.drawString(penLabel("pinTitle"),x,y,0x9de7d4);
        int locks=PenDesign.locks(tool());
        for (int i=0;i<4;i++) {
            int left=x+(i%2)*81,top=y+14+(i/2)*18;
            boolean on=(locks&(1<<i))!=0;
            drawRect(left,top,left+79,top+16,on?0xff316056:0xff233035);
            fontRendererObj.drawString((on?"[+] ":"[ ] ")+penLabel("pin"+i),left+3,top+4,0xcbe8dc);
        }
        fontRendererObj.drawString(penLabel("slotTitle"),x,y+55,0x9de7d4);
        for (int i=0;i<4;i++) {
            int left=x+(i%2)*81,top=y+68+(i/2)*18;
            boolean used=tool()!=null && tool().hasTagCompound() && tool().getTagCompound().hasKey("design"+i);
            boolean pending=confirmSlot==i && System.currentTimeMillis()<confirmUntil;
            drawRect(left,top,left+79,top+16,pending?0xff794328:used?0xff316056:0xff233035);
            fontRendererObj.drawString((i+1)+" "+penLabel(pending?"overwrite":used?"used":"free"),left+4,top+4,0xcbe8dc);
        }
        fontRendererObj.drawString(penLabel("palette"),x,y+109,0x9de7d4);
        int rgb=PenDesign.rgb(tool());
        for (int i=0;i<PALETTE.length;i++) {
            int left=x+20*i;
            drawRect(left,y+122,left+18,y+137,rgb==PALETTE[i]?0xffffffff:0xff233035);
            drawRect(left+1,y+123,left+17,y+136,0xff000000|PALETTE[i]);
        }
        fontRendererObj.drawString(PenDesign.hex(rgb)+"   "+penLabel("themeKey"),x,y+141,0xcbe8dc);
        for (int i=0;i<4;i++) fontRendererObj.drawString(penLabel("help"+i),x,y+157+i*13,0xb9cbd0);
        drawRect(x,y+211,x+160,y+227,0xff316056);
        fontRendererObj.drawString(penLabel("back"),x+5,y+215,0xffffff);
    }
    private static final int[] PALETTE={0x9be3ff,0x41d498,0xffba42,0xef5344,0xf7edde,0x293138,0xc798ff,0x4498f1};
    private void manageClick(int mx,int my,int button) {
        int x=mx-guiLeft-8,y=my-guiTop-9;
        if (x<0 || x>=160) return;
        if (y>=14 && y<50) {
            int i=(y-14)/18*2+x/81;
            Structura.NET.sendToServer(new PacketCarve(0,0,0,i,CarveEdits.LOCK));
        } else if (y>=68 && y<104) {
            int i=(y-68)/18*2+x/81;
            boolean used=tool()!=null && tool().hasTagCompound() && tool().getTagCompound().hasKey("design"+i);
            if (button==1 && used && (confirmSlot!=i || System.currentTimeMillis()>=confirmUntil)) {
                confirmSlot=i; confirmUntil=System.currentTimeMillis()+4000; return;
            }
            if (button!=1 && !used) return;
            Structura.NET.sendToServer(new PacketCarve(0,0,0,i,button==1?CarveEdits.SAVE:CarveEdits.LOAD));
            if (button!=1) mc.thePlayer.closeScreen();
        } else if (y>=122 && y<137) {
            int rgb=PALETTE[x/20];
            for(int i=0;i<3;i++) Structura.NET.sendToServer(new PacketCarveCfg(FaceStyle.RED+i,(rgb>>(16-8*i))&255));
            Structura.NET.sendToServer(new PacketCarveCfg(FaceStyle.TINT,1));
        } else if (y>=211 && y<227) management=false;
        confirmSlot=-1;
    }
    private int[] pixels;
    private int[] undoPixels;
    public void editStamp(int[] existing) {
        pixels=existing==null?new int[16]:existing.clone();
        undoPixels=null;
    }
    private void stampPoint(int mx,int my,int button) {
        int u=mx-guiLeft-8,v=my-guiTop-22;
        if (u<0 || v<0 || u>=160 || v>=160) return;
        int row=v*pixels.length/160,bit=1<<(u*pixels.length/160);
        if (button==0) pixels[row]|=bit;
        if (button==1) pixels[row]&=~bit;
    }
    private void stampClick(int mx,int my,int button) {
        int dx=mx-guiLeft-8,dy=my-guiTop;
        if (dx<0 || dx>=160) return;
        if (dy>=22 && dy<182) {
            undoPixels=pixels.clone();
            stampPoint(mx,my,button);
        } else if (dy>=185 && dy<203) {
            if (dx<54) {
                undoPixels=pixels;
                int newSize=pixels.length==16?32:16;
                pixels=new int[newSize];
                for (int y=0;y<newSize;y++) for (int x=0;x<newSize;x++)
                    if ((undoPixels[y*undoPixels.length/newSize]&(1<<(x*undoPixels.length/newSize)))!=0) pixels[y]|=1<<x;
            } else if (dx<108 && undoPixels!=null) {
                int[] swap=pixels; pixels=undoPixels; undoPixels=swap;
            } else if (dx>=108) { undoPixels=pixels; pixels=new int[pixels.length]; }
        } else if (dy>=207 && dy<225) {
            if (dx>=81) {
                field.setText("▧");
                textOriginal="▧";
                Structura.NET.sendToServer(new PacketDecal(pixels));
                drawer=false;
                buildButtons();
            }
            pixels=null;
        }
    }
    private void drawStamp() {
        int x=guiLeft+8,y=guiTop;
        drawDefaultBackground();
        drawRect(guiLeft,y,guiLeft+W,y+H,0xff141b20);
        int p=160/pixels.length;
        fontRendererObj.drawString(StatCollector.translateToLocal("structura.pen.stamp")+"   "+pixels.length+" × "+pixels.length,x,y+8,0xcbe8dc);
        for (int v=0;v<pixels.length;v++) for (int u=0;u<pixels.length;u++) {
            int left=x+u*p,top=y+22+v*p;
            int color=(pixels[v]&(1<<u))!=0?0xff73e2c6:((u+v)%2==0?0xff253038:0xff303c44);
            drawRect(left,top,left+p-1,top+p-1,color);
        }
        String[] keys={"size","undoStamp","erase","back","saveStamp"};
        for (int i=0;i<keys.length;i++) {
            int left=i<3?x+i*54:x+(i-3)*81,top=y+(i<3?185:207);
            drawRect(left,top,left+(i<3?52:79),top+17,i==4?0xff286458:0xff33424b);
            fontRendererObj.drawString(StatCollector.translateToLocal("structura.pen."+keys[i]),left+4,top+4,0xe0f4ee);
        }
    }

    @Override protected void mouseClickMove(int mx,int my,int button,long time) {
        if (management) return;
        if (pixels!=null) { stampPoint(mx,my,button); return; }
        super.mouseClickMove(mx,my,button,time);
    }
    private int[] options() { return page==PAGE_TEXT?TEXT_OPTS:SHAPE_OPTS; }

    public void showDetails(boolean textPage) {
        setPage(textPage ? PAGE_TEXT : PAGE_SHAPE);
        drawer=true;
        buildButtons();
    }

    private void drawOptions(int mx,int my) {
        if (!drawer) return;
        GL11.glDisable(GL11.GL_LIGHTING);
        int x=guiLeft+8, y=guiTop+18;
        int[] rows=options();
        for (int i=0;i<rows.length;i++) {
            int top=y+(i/2)*18, left=x+i%2*81;
            boolean over=mx>=left && mx<left+79 && my>=top && my<top+17;
            drawRect(left,top,left+79,top+17,over?0xff336457:0xff233035);
            int id=rows[i];
            String key="structura.pen.opt"+id+"."+CarveCfg.get(tool(),id);
            String label=StatCollector.translateToLocal(key);
            if (fontRendererObj.getStringWidth(label)>76) label=label.replace(" · "," ");
            fontRendererObj.drawString(structura.ToolUi.fit(fontRendererObj,label,74),left+3,top+4,0xcbe8dc);
        }
        if (page==PAGE_TEXT) {
            int rgb=FaceStyle.rgb(FaceStyle.pack(tool(),FaceStyle.RED,FaceStyle.BLUE));
            drawRect(x+96,y+109,x+108,y+120,0xff000000|rgb);
            fontRendererObj.drawString(String.format("#%06X",rgb),x+111,y+110,0xffffff);
            fontRendererObj.drawString(structura.ToolUi.fit(fontRendererObj,penLabel("colorHelp"),109),x+3,y+56,0x94b6ac);
            drawRect(x+114,y+54,x+160,y+67,0xff316056);
            fontRendererObj.drawString(StatCollector.translateToLocal("structura.pen.stamp"),x+117,y+56,0xcbf4ed);
            for (int i=0;i<SIGNS.length;i++) {
                int xx=x+i%3*54, yy=y+69+i/3*16;
                drawRect(xx,yy,xx+52,yy+15,0xff26383f);
                fontRendererObj.drawString(SIGNS[i],xx+3,yy+3,0xdeeae9);
            }
        } else {
            int style=FaceStyle.pack(tool(),FaceStyle.PROFILE,FaceStyle.LIGHT);
            for (int i=0;i<7;i++) {
                int xx=x+i*23;
                drawRect(xx,y+74,xx+21,y+98,(style&7)==i?0xff316056:0xff233035);
                for (int u=0;u<16;u++) for (int v=0;v<16;v++) {
                    if (FaceStyle.distance((style&~7)|i,(u+.5)/16,1-(v+.5)/16)>0)
                        drawRect(xx+2+u,y+78+v,xx+3+u,y+79+v,0xff9de7d4);
                }
            }
        }
    }

    private void pasteInk() {
        try {
            String value=getClipboardString().trim();
            int rgb;
            if (value.matches("#?[a-fA-F0-9]{6}")) rgb=Integer.parseInt(value.replace("#",""),16);
            else {
                String[] parts=value.split(",");
                if (parts.length!=3) throw new IllegalArgumentException();
                rgb=0;
                for (String part:parts) {
                    int v=Integer.parseInt(part.trim());
                    if (v<0 || v>255) throw new IllegalArgumentException();
                    rgb=rgb*256+v;
                }
            }
            for (int i=0;i<3;i++) Structura.NET.sendToServer(new PacketCarveCfg(FaceStyle.RED+i,(rgb>>(16-8*i))&255));
            Structura.NET.sendToServer(new PacketCarveCfg(FaceStyle.TINT,1));
        } catch (IllegalArgumentException ex) {
            mc.thePlayer.addChatMessage(new net.minecraft.util.ChatComponentTranslation("structura.pen.colorInvalid"));
        }
    }

    public GuiCarve(ContainerCarve cont) {
        super(cont);
        this.xSize = W;
        this.ySize = H;
        // 这里**不能**读玩家：GuiScreen.mc 是在 displayGuiScreen → setWorldAndResolution
        // 里才赋值的，构造器跑的时候还是 null。档位放到 initGui 里读。
    }

    private ItemStack tool() {
        return InventoryCarve.tool(mc.thePlayer);
    }

    private int sel() {
        return (cfg >> 4) & 3;
    }

    @Override
    public void initGui() {
        super.initGui();
        ItemStack t = tool();
        cfg = CarveCfg.raw(t);
        mask = CarveCfg.mask(t);
        radius = CarveCfg.radius(t);
        link = CarveCfg.link(t) ? 1 : 0;
        relief = CarveCfg.relief(t);
        glow = CarveCfg.glow(t) ? 1 : 0;
        // 上次是文字模式就直接落在文字页 —— 别让玩家每次都要再点一下标签
        page = CarveCfg.textMode(t) ? PAGE_TEXT : PAGE_SHAPE;
        textOriginal = CarveCfg.text(t);

        field = new GuiTextField(fontRendererObj, guiLeft + 8, guiTop + 20, W - 16, 18);
        field.setMaxStringLength(PacketCarveText.MAX);
        field.setText(textOriginal);

        buildButtons();
    }

    /**
     * 按当前页重建按钮表。
     * <p>重建而不是"藏起来"：{@code buttonList} 里的按钮即使 {@code visible=false}
     * 仍然会参与 {@code GuiScreen} 的绘制与命中，两页按钮在 y 上是重叠的，
     * 藏不干净就是"点到看不见的按钮"。
     */
    private void buildButtons() {
        buttonList.clear();
        if (drawer) { field.setFocused(false); return; }
        if (page == PAGE_TEXT) {
            int x0 = guiLeft + 8;
            int x1 = guiLeft + 92;
            // 四个开关两两一行。尺寸不设按钮：连通几格就多大（见 CarveText#group）
            buttonList.add(new GuiButton(BTN_T_STAMP, x0, guiTop + 41, 76, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_T_RELIEF, x1, guiTop + 41, 76, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_T_GLOW, x0, guiTop + 62, 76, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_T_LINK, x1, guiTop + 62, 76, BTN_H, ""));
            field.setFocused(true);
            refreshTextLabels();
        } else {
            buttonList.add(new GuiButton(BTN_SHAPE, guiLeft + BTN_X, guiTop + BTN_Y, BTN_W, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_TRANS, guiLeft + BTN_X, guiTop + BTN_Y + BTN_DY, BTN_W, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_RADIUS, guiLeft + BTN_X, guiTop + BTN_Y + BTN_DY * 2, BTN_W, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_MASK, guiLeft + BTN_X, guiTop + BTN_Y + BTN_DY * 3, BTN_W, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_LINK, guiLeft + SW_X, guiTop + SW_Y, SW_W, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_RELIEF, guiLeft + SW_X + SW_DX, guiTop + SW_Y, SW_W, BTN_H, ""));
            buttonList.add(new GuiButton(BTN_GLOW, guiLeft + SW_X + SW_DX * 2, guiTop + SW_Y, SW_W, BTN_H, ""));
            field.setFocused(false);
            refreshLabels();
        }
    }

    private void refreshLabels() {
        if (page != PAGE_SHAPE) {
            return;
        }
        label(BTN_SHAPE, StatCollector.translateToLocalFormatted("structura.carve.btn.shape",
                StatCollector.translateToLocal("structura.carve.shape."
                        + ((cfg & 3) == CarveShape.ROUND ? "round" : "rect"))));
        label(BTN_TRANS, StatCollector.translateToLocalFormatted("structura.carve.btn.trans",
                StatCollector.translateToLocal("structura.carve.trans."
                        + (((cfg >> 2) & 1) == CarveShape.TRANS_BEVEL ? "bevel" : "vert"))));
        // 弧度只对圆角有意义。凹槽的外轮廓、凸台的垫子都吃这个值。
        // 直角时置灰，免得面板上写着像素数、点了却没变化（0.83 那个坑）。
        boolean round = (cfg & 3) == CarveShape.ROUND;
        GuiButton b = find(BTN_RADIUS);
        if (b != null) {
            b.enabled = round;
        }
        label(BTN_RADIUS, StatCollector.translateToLocalFormatted("structura.carve.btn.radius",
                CarveShape.radiusPx(radius) + "px"));
        // 遮罩宽度对两种形状、两种形体都有效，所以永远可点（不像弧度那样置灰）
        label(BTN_MASK, StatCollector.translateToLocalFormatted("structura.carve.btn.mask",
                CarveShape.maskPx(mask) + "px"));
        label(BTN_LINK, StatCollector.translateToLocalFormatted("structura.carve.btn.link",
                onOff(link != 0)));
        label(BTN_RELIEF, StatCollector.translateToLocalFormatted("structura.carve.btn.relief",
                reliefLabel(relief)));
        label(BTN_GLOW, StatCollector.translateToLocalFormatted("structura.carve.btn.glow",
                onOff(glow != 0)));
    }

    /**
     * 文字页的五个标签 —— 每帧从笔上现读。
     * <p>文字设置没有客户端镜像字段：它们全在 {@code cfg3} 里，
     * 点一下要等服务端写回 NBT 才会变。镜像一份等于多一份可能走味的真值。
     */
    private void refreshTextLabels() {
        if (page != PAGE_TEXT) {
            return;
        }
        ItemStack t = tool();
        label(BTN_T_STAMP, tr("stampTitle") + " "
                + StatCollector.translateToLocal(CarveCfg.textStamp(t)
                        ? "structura.text.stamp" : "structura.text.queue"));
        label(BTN_T_RELIEF, tr("reliefTitle") + " "
                + StatCollector.translateToLocal(CarveCfg.textRelief(t) == CarveShape.RELIEF_RISE
                        ? "structura.text.rise" : "structura.text.recess"));
        label(BTN_T_GLOW, tr("glowTitle") + " " + onOff(CarveCfg.textGlow(t)));
        label(BTN_T_LINK, tr("linkTitle") + " " + onOff(CarveCfg.textLink(t)));
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("structura.text." + key);
    }

    /** 四种形体的面板文字。法线两档不改几何，凹凸只写在配套法线贴图里。 */
    private static String reliefLabel(int v) {
        String key;
        switch (v & 3) {
            case CarveShape.RELIEF_RISE:
                key = "structura.carve.relief.rise";
                break;
            case CarveShape.RELIEF_NORM_RECESS:
                key = "structura.carve.relief.normRecess";
                break;
            case CarveShape.RELIEF_NORM_RISE:
                key = "structura.carve.relief.normRise";
                break;
            default:
                key = "structura.carve.relief.recess";
                break;
        }
        return StatCollector.translateToLocal(key);
    }

    private static String onOff(boolean on) {
        return StatCollector.translateToLocal(on ? "structura.carve.on" : "structura.carve.off");
    }

    private GuiButton find(int id) {
        for (int i = 0; i < buttonList.size(); i++) {
            GuiButton b = (GuiButton) buttonList.get(i);
            if (b.id == id) {
                return b;
            }
        }
        return null;
    }

    private void label(int id, String s) {
        GuiButton b = find(id);
        if (b != null) {
            b.displayString = s;
        }
    }

    // ------------------------------------------------------------ 切页

    /** 鼠标落在哪个标签上；不在标签上返回 -1。 */
    private int tabAt(int mx, int my) {
        int lx = mx - guiLeft;
        int ly = my - guiTop;
        if (ly < TAB_Y || ly >= TAB_Y + TAB_H) {
            return -1;
        }
        for (int i = 0; i < 2; i++) {
            int x = TAB_X + i * (TAB_W + TAB_GAP);
            if (lx >= x && lx < x + TAB_W) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 换页。**同时把笔的 {@code F_MODE} 推给服务端** ——
     * 界面上在哪一页，右键就该干哪件事，两者不能各说各话。
     */
    private void setPage(int p) {
        if (p == page) {
            return;
        }
        commitText();
        page = p;
        Structura.NET.sendToServer(new PacketCarveCfg(
                CarveCfg.F_MODE, p == PAGE_TEXT ? 1 : 0));
        buildButtons();
    }

    // ------------------------------------------------------------ 输入框

    /** 把输入框推给服务端（只在内容变了时发）。 */
    private void commitText() {
        if (field == null) {
            return;
        }
        String now = field.getText();
        if (!now.equals(textOriginal)) {
            Structura.NET.sendToServer(new PacketCarveText(now));
            textOriginal = now;
        }
    }

    // ------------------------------------------------------------ 事件

    @Override
    protected void actionPerformed(GuiButton b) {
        if (b == null) {
            return;
        }
        if (b.id >= BTN_T_STAMP) {
            actionText(b.id);
            return;
        }
        // 注意别用 field 当变量名：那会遮蔽上面那个输入框
        int f;
        int value;
        if (b.id == BTN_SHAPE) {
            f = CarveCfg.F_SHAPE;
            value = (cfg & 3) == CarveShape.ROUND ? CarveShape.RECT : CarveShape.ROUND;
            cfg = (cfg & ~3) | value;
        } else if (b.id == BTN_TRANS) {
            f = CarveCfg.F_TRANS;
            value = (((cfg >> 2) & 1) == CarveShape.TRANS_BEVEL) ? CarveShape.TRANS_VERT : CarveShape.TRANS_BEVEL;
            cfg = (cfg & ~(1 << 2)) | (value << 2);
        } else if (b.id == BTN_RADIUS) {
            if ((cfg & 3) != CarveShape.ROUND) {
                return;
            }
            // 八档循环。前四档仍是 1/2/3/4px，后四档是 6/8/10/12px。
            f = CarveCfg.F_RADIUS;
            value = (radius + 1) & 7;
            radius = value;
        } else if (b.id == BTN_MASK) {
            f = CarveCfg.F_MASK;
            value = (mask + 1) & 7;
            mask = value;
        } else if (b.id == BTN_LINK) {
            f = CarveCfg.F_LINK;
            value = link == 0 ? 1 : 0;
            link = value;
        } else if (b.id == BTN_RELIEF) {
            // 几何凹 → 几何凸 → 法线凹 → 法线凸，再回到几何凹。
            f = CarveCfg.F_RELIEF;
            value = (relief + 1) & 3;
            relief = value;
        } else if (b.id == BTN_GLOW) {
            f = CarveCfg.F_GLOW;
            value = glow == 0 ? 1 : 0;
            glow = value;
        } else {
            return;
        }
        Structura.NET.sendToServer(new PacketCarveCfg(f, value));
        refreshLabels();
    }

    private void actionText(int id) {
        ItemStack t = tool();
        switch (id) {
            case BTN_T_STAMP:
                Structura.NET.sendToServer(new PacketCarveCfg(
                        CarveCfg.F_TEXT_STAMP, CarveCfg.textStamp(t) ? 0 : 1));
                break;
            case BTN_T_RELIEF:
                Structura.NET.sendToServer(new PacketCarveCfg(
                        CarveCfg.F_TEXT_RELIEF,
                        CarveCfg.textRelief(t) == CarveShape.RELIEF_RISE
                                ? CarveShape.RELIEF_RECESS : CarveShape.RELIEF_RISE));
                break;
            case BTN_T_GLOW:
                Structura.NET.sendToServer(new PacketCarveCfg(
                        CarveCfg.F_TEXT_GLOW, CarveCfg.textGlow(t) ? 0 : 1));
                break;
            case BTN_T_LINK:
                Structura.NET.sendToServer(new PacketCarveCfg(
                        CarveCfg.F_TEXT_LINK, CarveCfg.textLink(t) ? 0 : 1));
                break;
            default:
                return;
        }
        // 不在这里刷标签：真正的值在服务端，下一 tick 才回到客户端，
        // drawScreen 每帧会重读一次，让它去刷。
    }

    /** 鼠标在哪个料槽上（GUI 局部坐标），不在任何一个上返回 -1。 */
    private int matSlotAt(int mx, int my) {
        int lx = mx - guiLeft;
        int ly = my - guiTop;
        for (int i = 0; i < InventoryCarve.SLOTS; i++) {
            int x = MAT_X + i * MAT_DX;
            if (lx >= x && lx < x + 18 && ly >= MAT_Y && ly < MAT_Y + 18) {
                return i;
            }
        }
        return -1;
    }

    private static final int DESIGN=-1;
    private static final int[] ACTIONS={DESIGN,0,CarveEdits.PICK,CarveEdits.AREA,
            CarveEdits.SCAN,CarveEdits.PRINT,CarveEdits.REPLACE,CarveEdits.SURFACE,
            CarveEdits.TRIM,CarveEdits.THEME,CarveEdits.CANCEL,CarveEdits.UNDO,CarveEdits.REDO};

    private int actionTop(int i) {
        return guiTop+5+i*18+(i>=3?3:0)+(i>=10?3:0);
    }

    private void drawActions(int mx,int my) {
        int x=guiLeft-68;
        drawRect(x-2,guiTop,x+64,guiTop+H,0xf014181c);
        ItemStack pen=tool();
        int active=pen!=null && structura.works.WorksPacket.active(pen)?DESIGN:CarveEdits.mode(pen);
        for (int i=0;i<ACTIONS.length;i++) {
            int y=actionTop(i), op=ACTIONS[i];
            boolean hover=mx>=x && mx<x+62 && my>=y && my<y+16;
            drawRect(x,y,x+62,y+16,hover?0xff397466:op==active?0xff28584f:0xff23313a);
            if (op==active) drawRect(x,y,x+2,y+16,0xff85ead0);
            String label=structura.ToolUi.fit(fontRendererObj,penLabel("action"+op),56);
            fontRendererObj.drawString(label,x+31-fontRendererObj.getStringWidth(label)/2,y+4,
                    op==CarveEdits.THEME?0xffce91:op==active?0x9de7d4:0xe0edf1);
        }
    }

    private void chooseAction(int op) {
        ItemStack pen=tool();
        if (pen==null || mc.thePlayer.inventory.getItemStack()!=null) return;
        commitText();
        if (op==DESIGN) {
            mc.thePlayer.closeScreen();
            PenControls.design(pen);
            return;
        }
        boolean command=op==CarveEdits.UNDO || op==CarveEdits.REDO || op==CarveEdits.CANCEL;
        Structura.NET.sendToServer(new PacketCarve(0,0,0,command?0:op,command?op:CarveEdits.SELECT));
        if (!command) mc.thePlayer.closeScreen();
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) {
        if (management) { manageClick(mx,my,button); return; }
        if (pixels!=null) { stampClick(mx,my,button); return; }
        if (mx>=guiLeft-70 && mx<guiLeft-4 && my>=guiTop && my<guiTop+H) {
            for (int i=0;i<ACTIONS.length;i++)
                if (button==0 && my>=actionTop(i) && my<actionTop(i)+16) chooseAction(ACTIONS[i]);
            return;
        }
        if (drawer && mx>=guiLeft+102 && mx<guiLeft+168 && my>=guiTop+137 && my<guiTop+151) {
            showManagement(); return;
        }
        if (mx>=guiLeft+116 && mx<guiLeft+168 && my>=guiTop && my<guiTop+17) {
            drawer=!drawer;
            buildButtons();
            return;
        }
        int dx=mx-guiLeft-8, dy=my-guiTop-18;
        if (drawer && dx>=0 && dx<160 && dy>=0 && dy<102) {
            if (page==PAGE_TEXT && dy>=54 && dy<67 && dx>=114) {
                editStamp(PacketDecal.read(tool()));
                return;
            }
            int row=dy/18*2+dx/81;
            if (row<options().length) {
                int id=options()[row], count=FaceStyle.LIMIT[id-FaceStyle.PROFILE];
                int next=(CarveCfg.get(tool(),id)+(button==1?count-1:1))%count;
                Structura.NET.sendToServer(new PacketCarveCfg(id,next));
            } else if (page==PAGE_TEXT && dy>=69 && dy<101 && field!=null) {
                field.setText(SIGNS[(dy-69)/16*3+dx/54]);
                Structura.NET.sendToServer(new PacketCarveCfg(FaceStyle.FLOW,1));
                commitText();
                drawer=false;
                buildButtons();
            } else if (page==PAGE_SHAPE && dy>=74 && dy<98) {
                Structura.NET.sendToServer(new PacketCarveCfg(FaceStyle.PROFILE,dx/23));
            }
            return;
        }
        if (button == 0) {
            int tab = tabAt(mx, my);
            if (tab >= 0) {
                if (drawer) { drawer=false; buildButtons(); }
                setPage(tab);
                return;
            }
        }
        if (page == PAGE_TEXT && field != null) {
            field.mouseClicked(mx, my, button);
        }
        if (button == 1) {
            int i = matSlotAt(mx, my);
            if (i >= 0) {
                // 右键 = 指名这一槽当当前料，不碰物品本身
                if (i != sel()) {
                    cfg = (cfg & ~(3 << 4)) | (i << 4);
                    Structura.NET.sendToServer(new PacketCarveCfg(CarveCfg.F_SEL, i));
                }
                return;
            }
        }
        super.mouseClicked(mx, my, button);
    }

    @Override
    protected void keyTyped(char c, int key) {
        if (management) {
            if (key==Keyboard.KEY_ESCAPE) management=false;
            return;
        }
        if (pixels!=null) {
            if (key==Keyboard.KEY_ESCAPE) pixels=null;
            return;
        }
        if (page==PAGE_TEXT && isCtrlKeyDown() && isShiftKeyDown()) {
            if (key==Keyboard.KEY_V) { pasteInk(); return; }
            if (key==Keyboard.KEY_C) {
                setClipboardString(String.format("#%06X",FaceStyle.rgb(FaceStyle.pack(tool(),FaceStyle.RED,FaceStyle.BLUE))));
                return;
            }
        }
        if (page == PAGE_TEXT && field != null) {
            if (key == Keyboard.KEY_ESCAPE) {
                // 父类会关界面，关了就没机会发包 —— 必须先落字串
                commitText();
                super.keyTyped(c, key);
                return;
            }
            if (key == Keyboard.KEY_RETURN) {
                commitText();
                return;
            }
            if (field.textboxKeyTyped(c, key)) {
                return;
            }
        }
        super.keyTyped(c, key);
    }

    @Override
    public void onGuiClosed() {
        commitText();
        super.onGuiClosed();
    }

    // ------------------------------------------------------------ 绘制

    @Override
    public void drawScreen(int mx, int my, float partial) {
        if (management) { drawManagement(mx,my); return; }
        if (pixels!=null) { drawStamp(); return; }
        if (page == PAGE_TEXT) {
            // 每帧重读：服务端改完 NBT 会把整份 ItemStack 换掉，
            // 缓存下来那个就是旧对象了（标签会一直不更新）
            refreshTextLabels();
        }
        super.drawScreen(mx, my, partial);
        if (page == PAGE_TEXT && field != null) {
            // GuiContainer 画完一切之后坐标系已还原成绝对坐标，输入框可以最后补上
            GL11.glDisable(GL11.GL_LIGHTING);
            if (!drawer) field.drawTextBox();
        }
        drawOptions(mx,my);
        if (mx>=guiLeft-68 && mx<guiLeft-6) {
            for (int i=0;i<ACTIONS.length;i++) {
                if (my>=actionTop(i) && my<actionTop(i)+16) {
                    String tip=penLabel("action"+ACTIONS[i])+" · "+penLabel("hint"+ACTIONS[i]);
                    structura.ToolUi.tip(fontRendererObj,tip,mx,my,width,height);
                    break;
                }
            }
        }
        if (drawer) {
            boolean hover=mx>=guiLeft+102 && mx<guiLeft+168 && my>=guiTop+137 && my<guiTop+151;
            drawRect(guiLeft+102,guiTop+137,guiLeft+168,guiTop+151,hover?0xff397466:0xff316056);
            fontRendererObj.drawString(penLabel("manage"),guiLeft+105,guiTop+140,0xcbe8dc);
            if (hover) structura.ToolUi.tip(fontRendererObj,penLabel("manageTip"),mx,my,width,height);
            int dx=mx-guiLeft-8,dy=my-guiTop-18;
            if (dx>=0 && dx<160 && dy>=0 && dy<18*((options().length+1)/2)) {
                int id=options()[dy/18*2+dx/81];
                String tip=penLabel("opt"+id+"."+CarveCfg.get(tool(),id));
                String key="structura.pen.tip"+id;
                if (StatCollector.canTranslate(key)) tip+=" · "+StatCollector.translateToLocal(key);
                structura.ToolUi.tip(fontRendererObj,tip,mx,my,width,height);
            }
        }
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partial, int mx, int my) {
        GL11.glDisable(GL11.GL_LIGHTING);
        drawActions(mx,my);
        drawRect(guiLeft - 1, guiTop - 1, guiLeft + W + 1, guiTop + H + 1, 0xFF3A4046);
        drawRect(guiLeft, guiTop, guiLeft + W, guiTop + H, 0xF014181C);

        // 顶部两个标签。选中的那块底色提亮 + 底边一道绿线，
        // 比"把字加粗"更容易在小窗口里一眼看出
        for (int i = 0; i < 3; i++) {
            int x = guiLeft + TAB_X + i * (TAB_W + TAB_GAP);
            int y = guiTop + TAB_Y;
            boolean active=(drawer?2:page)==i;
            drawRect(x, y, x + TAB_W, y + TAB_H, active ? 0xFF2C3A33 : 0xFF1B2024);
            drawRect(x, y + TAB_H - 1, x + TAB_W, y + TAB_H, active ? 0xFF4FD07A : 0xFF262C31);
        }

        // 玩家背包：只铺暗底，不描边 —— 36 个边框会把面板压成一堆格子
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                drawRect(guiLeft + 8 + col * 18 - 1, guiTop + ContainerCarve.INV_Y + row * 18 - 1,
                        guiLeft + 8 + col * 18 + 17, guiTop + ContainerCarve.INV_Y + row * 18 + 17, 0xFF101316);
            }
        }
        for (int col = 0; col < 9; col++) {
            drawRect(guiLeft + 8 + col * 18 - 1, guiTop + ContainerCarve.HOTBAR_Y - 1,
                    guiLeft + 8 + col * 18 + 17, guiTop + ContainerCarve.HOTBAR_Y + 17, 0xFF101316);
        }
        // 四个料槽：选中的那格描绿边
        for (int i = 0; i < InventoryCarve.SLOTS; i++) {
            int x = guiLeft + MAT_X + i * MAT_DX;
            int y = guiTop + MAT_Y;
            drawRect(x - 1, y - 1, x + 18, y + 18, i == sel() ? 0xFF35D06A : 0xFF5A6169);
            drawRect(x, y, x + 17, y + 17, 0xFF0E1114);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mx, int my) {
        // 标签文字（局部坐标：GuiContainer 已经 translate 过来了）
        for (int i = 0; i < 2; i++) {
            String s = StatCollector.translateToLocal(
                    i == PAGE_SHAPE ? "structura.text.shape" : "structura.text.text");
            int x = TAB_X + i * (TAB_W + TAB_GAP)
                    + (TAB_W - fontRendererObj.getStringWidth(s)) / 2;
            fontRendererObj.drawString(s, x, TAB_Y + 3, page == i ? 0xBFEFC8 : 0x7C858D);
        }
        String title=StatCollector.translateToLocal("structura.pen.advanced");
        fontRendererObj.drawString(title,142-fontRendererObj.getStringWidth(title)/2,5,drawer?0xBFEFC8:0x7C858D);
        if (drawer) return;

        if (page == PAGE_TEXT) {
            textForeground();
            return;
        }

        fontRendererObj.drawString(StatCollector.translateToLocal("structura.carve.gui.mat"),
                8, MAT_Y - 11, 0x9AA3AA);
        // 料槽编号：四个槽长得一样，没有编号就没法在说明里指代
        for (int i = 0; i < InventoryCarve.SLOTS; i++) {
            fontRendererObj.drawString(String.valueOf(i + 1),
                    MAT_X + i * MAT_DX + 6, MAT_Y + 5, i == sel() ? 0x9BF0BB : 0x5A6169);
        }
        // 说明放在槽位右边那块空地：下面每一行都被背包占满了
        fontRendererObj.drawString(StatCollector.translateToLocal("structura.carve.gui.pick1"),
                98, MAT_Y + 3, 0x7C858D);
        fontRendererObj.drawString(StatCollector.translateToLocal("structura.carve.gui.pick2"),
                98, MAT_Y + 13, 0x7C858D);
        fontRendererObj.drawString(StatCollector.translateToLocal("container.inventory"),
                8, ContainerCarve.INV_Y - 11, 0x9AA3AA);
    }

    /** 文字页的说明文字：光标位置 + 当前字 + 这个字在不在字表里。 */
    private void textForeground() {
        fontRendererObj.drawString(StatCollector.translateToLocal("structura.carve.gui.mat"),
                8, MAT_Y - 11, 0x9AA3AA);
        for (int i = 0; i < InventoryCarve.SLOTS; i++) {
            fontRendererObj.drawString(String.valueOf(i + 1),
                    MAT_X + i * MAT_DX + 6, MAT_Y + 5, i == sel() ? 0x9BF0BB : 0x5A6169);
        }
        fontRendererObj.drawString(StatCollector.translateToLocal("container.inventory"),
                8, ContainerCarve.INV_Y - 11, 0x9AA3AA);

        String s = field == null ? "" : field.getText();
        String line;
        if (s.length() == 0) {
            line = tr("empty");
        } else {
            int cur = CarveCfg.cursor(tool());
            if (cur >= s.length()) {
                cur = 0;
            }
            if (Glyphs.ready()) {
                for (int i = 0; i < s.length(); i++) {
                    if (Glyphs.index(s.charAt(i)) < 0 && s.charAt(i)!='|') {
                        cur = i;
                        break;
                    }
                }
            }
            char ch = s.charAt(cur);
            int g = Glyphs.ready() ? Glyphs.index(ch) : -1;
            if (g < 0) {
                line = StatCollector.translateToLocalFormatted("structura.text.missingline",
                        String.valueOf(ch));
            } else {
                line = StatCollector.translateToLocalFormatted("structura.text.cursor",
                        cur + 1, s.length(), String.valueOf(ch), tr("ok"));
            }
        }
        // 80/91 两行解释"尺寸怎么来的"，104 那行是光标 + 当前字
        fontRendererObj.drawString(tr("auto"), 8, 80, 0x6E767D);
        fontRendererObj.drawString(tr("auto2"), 8, 91, 0x6E767D);
        fontRendererObj.drawString(line, 8, 104, 0x9AA3AA);
    }
}
