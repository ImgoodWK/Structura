package structura.carve;

import net.minecraft.block.Block;

import structura.panel.PanelMaterials;

/**
 * 一格的雕刻状态：<b>六个面各一个字节 + 各一份内部材质</b>。
 *
 * <h3>为什么是"每面一份"而不是"整块一份"</h3>
 * 0.79.0 / 0.80.0 只存一份材质，当时的想法是"洞底用什么料"属于整块方块。
 * 实机上这个假设站不住：先给北面上了石头、再给东面上木板，北面的洞底
 * <b>跟着变成木板</b> —— 也就是"雕一面，别的面也动了"。雕刻本来就是逐面的事，
 * 材质必须跟着面走，否则"只对雕过的面生效"这句话在任何一次换料时都会被破坏。
 *
 * <p>代价是体积：每个雕过的面多存一个注册名（十几到三十几个字符）。
 * 只给<b>雕过的面</b>写 NBT / 写同步包，没雕的面一个字节都不占。
 *
 * <h3>为什么只存注册名 + meta，不存图标</h3>
 * 图标是客户端图集里的对象，服务端没有；注册名才是跨存档稳定的键。
 * 理由和 {@link structura.panel.PanelData} 完全一样。
 */
public final class CarveData {
    // Client-side layout, never serialized. Zero means that the initial sync is pending.
    private volatile int[] layout;

    public int layout(int side) {
        int[] current = layout;
        return current == null ? 0 : current[side];
    }

    public boolean updateLayout(int side, int value) {
        if (layout(side) == value) return false;
        int[] next = layout == null ? new int[6] : layout.clone();
        next[side] = value;
        layout = next;
        return true;
    }

    /** 面数。顺序和 {@code ForgeDirection} / {@code RenderBlocks.renderFaceXxx} 一致：底 顶 北 南 西 东。 */
    public static final int FACES = 6;
    private int[] styles;
    private int[][] decals;
    public int[] decal(int side) { return decals==null?null:decals[side]; }
    public void setDecal(int side,int[] rows) {
        if (rows!=null && (rows.length==16 || rows.length==32) && glyphIndex(side)==PacketDecal.GLYPH) {
            if (decals==null) decals=new int[6][];
            decals[side]=rows.clone();
        } else if (decals!=null) {
            decals[side]=null;
            for (int[] value:decals) if (value!=null) return;
            decals=null;
        }
    }
    public int[] packDecals() {
        if (decals==null) return null;
        int len=6;
        for (int[] rows:decals) if (rows!=null) len+=rows.length;
        int[] data=new int[len];
        int at=6;
        for (int i=0;i<6;i++) if (decals[i]!=null) {
            data[i]=decals[i].length;
            System.arraycopy(decals[i],0,data,at,data[i]);
            at+=data[i];
        }
        return data;
    }
    public void unpackDecals(int[] data) {
        decals=null;
        if (data==null || data.length<6) return;
        int at=6;
        for (int i=0;i<6;i++) if (data[i]==16 || data[i]==32) {
            if (at+data[i]>data.length) return;
            setDecal(i,java.util.Arrays.copyOfRange(data,at,at+data[i]));
            at+=data[i];
        }
    }

    public int style(int side) { return styles == null ? 0 : styles[side]; }
    public int ink(int side) { return styles == null ? 0 : styles[side+6]; }
    public void setStyle(int side, int value) { setOption(side, value & 8191); }
    public void setInk(int side, int value) { setOption(side+6, value & 0x3fffffff); }
    private void setOption(int index, int value) {
        if (styles == null && value == 0) return;
        if (styles == null) styles = new int[12];
        styles[index] = value;
        if (value == 0) {
            for (int v : styles) if (v != 0) return;
            styles = null;
        }
    }
    public int[] packedStyles() { return styles == null ? null : styles.clone(); }
    public void unpackStyles(int[] values) {
        styles = null;
        if (values != null && values.length == 12) {
            for (int i=0;i<6;i++) { setStyle(i,values[i]); setInk(i,values[i+6]); }
        }
    }

    private final int[] face = new int[FACES];

    /**
     * 每面遮罩档（0..7）。0.92.0 起不再塞进 {@link #face} 的 bit6~7：
     * 那两位让给了 8 档半径。老存档的 {@code cw} 仍是每面 2 位，读的时候原样映到 0..3。
     */
    private final int[] maskBits = new int[FACES];

    /**
     * 每面 1 位：这一面开了"连接"（0.89.0），见 {@link CarveLink}。
     * <p>为什么不塞进 {@link #face} 的字节里：那是 0.79 就定下的 4 位 × 6 口径
     * （bit0~1 形状、bit2 过渡、bit3 废弃、bit4~5 弧度、bit6~7 遮罩宽度），
     * 一个空位都没有；而 {@code packed()} 写的是 NBT 键 {@code cv}，改一位口径
     * 会让所有老存档六面整体错位。所以另开两个字段、另开两个 NBT 键。
     */
    private int link;

    /**
     * 每面 2 位（0.89.0）：bit0 = 凸起，bit1 = 发光。
     * 0.92 起 bit24~29 是「法线模式」（一位一面）：开了就贴在表面上，
     * 凹凸只写进配套法线贴图。bit0 仍表示凹还是凸。
     * <p>两个都是"每面各一份"的开关，和形状/过渡同级，但同样挤不进 {@link #face}。
     */
    private int extra;

    /** 法线模式的起始位。低 24 位是 0.89 起的形体 / 发光 / 独立，不能动。 */
    public static final int DEPTH_BIT = 24;

    /** 每面的内部材质（方块注册名）；没雕过的面这里是空串。 */
    private final String[] mat = new String[FACES];
    private final int[] matMeta = new int[FACES];

    /**
     * 每面一个"字"（0.90.0），0 = 没字。位表：
     * <pre>
     *   bit0~11  格号 + 1（格号是字表里的行号，见 {@code text.Glyphs}）
     *   bit12~13 字号 - 1（0..3 → 1..4 格见方）
     *   bit14    形体：0 凹 / 1 凸
     *   bit15    发光
     *   bit16    文字链接（大字拼接用）
     *   bit17    读取状态，bit18 为通断，bit19~21 为来源编号减一
     *   bit22~26 电平加一，0 代表尚未读到。实时状态不参与施工冲突比较。
     * </pre>
     *
     * <h3>为什么不并进 {@link #face}</h3>
     * 同一个理由：{@code cv} 是 0.79 定下的 4 位 × 6 口径，动了老存档六面全错位。
     * 而一个字的格号就要 12 位 —— 那是"另一个维度"的数据，本来就该另开一个键。
     *
     * <h3>为什么字有自己的凹/凸/发光/链接，不跟雕刻共用</h3>
     * 共用的话"凹进去的牌子上浮起一行亮字"就做不出来。三面开关各存一份，
     * 代价只是每面多 3 位。
     */
    private final int[] text = new int[FACES];

    public CarveData() {
        clearAll();
    }

    public boolean any() {
        for (int i = 0; i < FACES; i++) {
            if (face[i] != 0) {
                return true;
            }
        }
        return false;
    }

    /** 这一面的整字节（0 = 没雕）。 */
    public int face(int side) {
        return side < 0 || side >= FACES ? 0 : face[side];
    }

    public int shape(int side) {
        return face(side) & 3;
    }

    public int trans(int side) {
        return (face(side) >> 2) & 1;
    }

    /** 圆角半径档位（0..7）。直角形状也照存，切形状时不用重新点。 */
    public int radius(int side) {
        return (face(side) >> 4) & 7;
    }

    /** 遮罩宽度档位（0..7），见 {@link CarveShape#maskWidth(int)}。 */
    public int mask(int side) {
        return maskBits[side < 0 || side >= FACES ? 0 : side] & 7;
    }

    // ------------------------------------------------------------ 连接 / 形体 / 发光（0.89.0）

    /** 这一面开没开"连接"。 */
    public boolean link(int side) {
        return side >= 0 && side < FACES && ((link >> side) & 1) != 0;
    }

    public void setLink(int side, boolean on) {
        if (side < 0 || side >= FACES) {
            return;
        }
        link = on ? (link | (1 << side)) : (link & ~(1 << side));
    }

    /**
     * 这一面是否<b>强制独立</b>（0.91.8）—— 不参与"相邻同一面自动拼成一整块"。
     *
     * <h3>为什么把"连接"翻成"独立"</h3>
     * 0.89~0.91.7 的连接是<b>雕刻时</b>的开关：两格都得在雕之前打开，否则各自一圈槽壁。
     * 这个前提玩家从来没接受过 —— 他们的心智模型是"我把四格都雕了，它就该是一整块"。
     * 0.91.7 实机（玩家截图）的"左边两格和右边两格各自独立"就是<b>四格里只有两格开了连接</b>：
     * 已经写进数据的那两格永远拼不上，玩家除了全部拆掉重雕没有别的办法。
     *
     * <p>所以默认反过来：<b>相邻的同一面只要有雕刻就自动拼</b>，想要"每格各自一个完整凹槽"
     * 的人才去打开这个开关。存位从 {@code link}（老键 {@code cl}）搬到 {@code extra} 的
     * bit12~17，老存档读出来是 0 = 不独立 = 自动连 —— 正好是升级后该有的样子。
     *
     * <h3>0.91.9：每个"独立"位必须配一个<b>有效位</b>才算数</h3>
     * 0.91.8 上线后实机发现一件很坑的事：老雕刻笔的 {@code cfg2} bit2 原本表示"连接 = 开"，
     * 语义翻成"独立"之后<b>同样的 1 变成了"这一面要独立"</b>。凡是<b>没打开过面板</b>的笔
     * （{@code CarveCfg.migrate} 只在开面板时跑）都会把新雕的面写成 {@code 独立 = 1} ——
     * 玩家升级后随手雕两格，看到的就是"两格还各自一圈槽壁"，认定没修好。
     * <p>那些已经写进存档的位没法回收，所以这里改成<b>双位判据</b>：
     * bit12~17 是"独立"，bit18~23 是"这个位是在 0.91.9 之后由玩家明确设置的"。
     * 老残留只有低半截 → 一律当"不独立" → <b>自动拼，不用重雕</b>。
     */
    public boolean separate(int side) {
        return side >= 0 && side < FACES
                && ((extra >> (12 + side)) & 1) != 0
                && ((extra >> (SEPARATE_VALID + side)) & 1) != 0;
    }

    public void setSeparate(int side, boolean on) {
        if (side < 0 || side >= FACES) {
            return;
        }
        int a = 12 + side;
        int b = SEPARATE_VALID + side;
        if (on) {
            extra |= (1 << a) | (1 << b);
        } else {
            extra &= ~((1 << a) | (1 << b));
        }
    }

    /**
     * 只写老的"独立"位、<b>不写有效位</b> —— 只给验收探针用，模拟 0.91.8 残留在存档里的数据。
     * <p>生产代码一律走 {@link #setSeparate(int, boolean)}。
     */
    public void setSeparateLegacy(int side, boolean on) {
        if (side < 0 || side >= FACES) {
            return;
        }
        int a = 12 + side;
        extra = on ? (extra | (1 << a)) : (extra & ~(1 << a));
    }

    /**
     * 诊断用三态：0 = 没有独立位、1 = 合法的独立、2 = <b>老残留</b>（低位有、有效位没有，按不独立处理）。
     * <p>渲染判定永远只看 {@link #separate(int)}；这个只给日志。
     */
    public int separateState(int side) {
        if (side < 0 || side >= FACES) {
            return 0;
        }
        int low = (extra >> (12 + side)) & 1;
        int high = (extra >> (SEPARATE_VALID + side)) & 1;
        return low == 0 ? 0 : (high == 0 ? 2 : 1);
    }

    /**
     * 形体。低位是凹 / 凸，{@link #depthNormal} 为真时再加 2，
     * 得到 {@link CarveShape#RELIEF_NORM_RECESS} / {@link CarveShape#RELIEF_NORM_RISE}。
     */
    public int relief(int side) {
        if (side < 0 || side >= FACES) {
            return CarveShape.RELIEF_RECESS;
        }
        int v = (extra >> (side * 2)) & 1;
        if (((extra >> (DEPTH_BIT + side)) & 1) != 0) {
            v += 2;
        }
        return v;
    }

    /** 这一面是不是法线凹凸（几何贴在表面上）。 */
    public boolean depthNormal(int side) {
        return side >= 0 && side < FACES && ((extra >> (DEPTH_BIT + side)) & 1) != 0;
    }

    public void setRelief(int side, int relief) {
        if (side < 0 || side >= FACES) {
            return;
        }
        int sh = side * 2;
        extra = (extra & ~(1 << sh)) | ((relief & 1) << sh);
        int d = DEPTH_BIT + side;
        if ((relief & 2) != 0) {
            extra |= 1 << d;
        } else {
            extra &= ~(1 << d);
        }
    }

    /** 这一面发不发光。 */
    public boolean glow(int side) {
        return side >= 0 && side < FACES && ((extra >> (side * 2 + 1)) & 1) != 0;
    }

    public void setGlow(int side, boolean on) {
        if (side < 0 || side >= FACES) {
            return;
        }
        int sh = side * 2 + 1;
        extra = on ? (extra | (1 << sh)) : (extra & ~(1 << sh));
    }

    public void carve(int side, int shape, int trans, int radius, int mask) {
        if (side < 0 || side >= FACES) {
            return;
        }
        face[side] = CarveShape.pack(shape, trans, radius, mask);
        maskBits[side] = mask & 7;
    }

    /** 清掉一面 —— 连它那份材质一起清，免得"清完再雕"沿用上一手的料还不再扣料。 */
    public void clear(int side) {
        if (side < 0 || side >= FACES) {
            return;
        }
        face[side] = 0;
        setStyle(side,0);
        maskBits[side] = 0;
        setLink(side, false);
        setRelief(side, CarveShape.RELIEF_RECESS);
        setGlow(side, false);
        setSeparate(side, false);
        mat[side] = "";
        matMeta[side] = 0;
    }

    public void clearAll() {
        decals=null;
        styles = null;
        for (int i = 0; i < FACES; i++) {
            face[i] = 0;
            maskBits[i] = 0;
            mat[i] = "";
            matMeta[i] = 0;
            text[i] = 0;
        }
        link = 0;
        extra = 0;
    }

    // ------------------------------------------------------------ 内部材质（每面）
    public boolean hasMat(int side) {
        return side >= 0 && side < FACES && mat[side] != null && mat[side].length() > 0;
    }

    /** 有没有任何一面带了材质 —— NBT / 同步包要不要带材质段就看它。 */
    public boolean anyMat() {
        for (int i = 0; i < FACES; i++) {
            if (hasMat(i)) {
                return true;
            }
        }
        return false;
    }

    public String matName(int side) {
        return side < 0 || side >= FACES || mat[side] == null ? "" : mat[side];
    }

    public int matMeta(int side) {
        return side < 0 || side >= FACES ? 0 : matMeta[side];
    }

    public void setMat(int side, Block block, int meta) {
        String n = block == null ? "" : Block.blockRegistry.getNameForObject(block);
        setMatName(side, n, meta);
    }

    /**
     * 直接按注册名写 —— 给同步包和 NBT 用。
     *
     * <p>不去反查方块再存：客户端收到包时那个模组可能还没加载完，
     * 反查失败就把材质丢了；名字原样存下来，等真要画的时候再解析。
     */
    public void setMatName(int side, String name, int meta) {
        if (side < 0 || side >= FACES) {
            return;
        }
        mat[side] = name == null ? "" : name;
        matMeta[side] = mat[side].length() == 0 ? 0 : meta;
    }

    /** 解析成方块；注册名是空的、模组被卸了、方块被删了，一律返回 null。 */
    public Block matBlock(int side) {
        if (!hasMat(side)) {
            return null;
        }
        Block b = Block.getBlockFromName(mat[side]);
        return b == net.minecraft.init.Blocks.air ? null : b;
    }

    /**
     * 内部材质自带一圈边框时（汉麻装饰板那类），取样要从四周各裁一点。
     * <p>取值规则与定制装饰板共用一份表（{@link PanelMaterials#inset}），
     * 免得"同一个材质在定制板里裁 4px、在雕刻里不裁"这种不一致。
     */
    public float matInset(int side) {
        return hasMat(side) ? PanelMaterials.inset(matName(side), matMeta(side)) : 0.0F;
    }

    // ------------------------------------------------------------ 文字（0.90.0）

    /** 这一面的原始字数据（0 = 没字）。 */
    public int textRaw(int side) {
        return side < 0 || side >= FACES ? 0 : text[side];
    }

    public boolean hasText(int side) {
        return textRaw(side) != 0;
    }

    /** 有没有任何一面带字 —— NBT / 同步包要不要带文字段就看它。 */
    public boolean anyText() {
        for (int i = 0; i < FACES; i++) {
            if (text[i] != 0) {
                return true;
            }
        }
        return false;
    }

    /** 字表格号；没字返回 -1。 */
    public int glyphIndex(int side) {
        int v = textRaw(side);
        return v == 0 ? -1 : (v & 0xFFF) - 1;
    }

    /** 字号（1..4，几格见方）。 */
    public int textTier(int side) {
        int v = textRaw(side);
        return v == 0 ? 1 : ((v >> 12) & 3) + 1;
    }

    /** {@link CarveShape#RELIEF_RECESS} / {@link CarveShape#RELIEF_RISE}。 */
    public int textRelief(int side) {
        return (textRaw(side) >> 14) & 1;
    }

    public boolean textGlow(int side) {
        return ((textRaw(side) >> 15) & 1) != 0;
    }

    public boolean textLink(int side) {
        return ((textRaw(side) >> 16) & 1) != 0;
    }
    // bit 17 enables status. bit 18 and bits 22..26 are transient readings.
    private static final int READING=(1<<18)|(31<<22);
    public void setSignal(int side,int source) {
        if (hasText(side)) text[side]=(text[side]&0x1ffff)
                |(source>=1 && source<=5 ? (1<<17)|((source-1)<<19) : 0);
    }
    public boolean signal(int side) { return (textRaw(side)&(1<<17))!=0; }
    public int source(int side) { return signal(side)?1+((text[side]>>>19)&7):0; }
    public int reading(int side) { return ((textRaw(side)>>>22)&31)-1; }
    public boolean updatePower(int side,int level) {
        int bits=((level+1)<<22)|(level>0?1<<18:0);
        if ((text[side]&READING)==bits) return false;
        text[side]=(text[side]&~READING)|bits;
        return true;
    }
    public boolean needsSignal() {
        for (int i=0;i<FACES;i++) if (signal(i)) return true;
        return false;
    }

    public void setText(int side, int glyph, int tier, int relief, boolean glow, boolean link) {
        if (side < 0 || side >= FACES || glyph < 0 || glyph > 0xFFE) {
            return;
        }
        int v = (glyph + 1) & 0xFFF;
        v |= ((tier < 1 ? 1 : (tier > 4 ? 4 : tier)) - 1) << 12;
        v |= (relief & 1) << 14;
        v |= (glow ? 1 : 0) << 15;
        v |= (link ? 1 : 0) << 16;
        text[side] = v;
        setDecal(side,null);
    }

    public void clearText(int side) {
        if (side >= 0 && side < FACES) {
            text[side] = 0;
            setDecal(side,null);
            setInk(side,0);
        }
    }

    /** 六面各一个 int 直接走 NBT 整型数组（键 {@code ct}）。 */
    public int[] packedText() {
        int[] v = new int[FACES];
        System.arraycopy(text, 0, v, 0, FACES);
        return v;
    }

    public void unpackText(int[] v) {
        for (int i = 0; i < FACES; i++) {
            text[i] = v != null && i < v.length ? v[i] : 0;
        }
    }

    // ------------------------------------------------------------ 打包 / 复制
    /** 六面 4 位压成一个 int（低 4 位 = 底，依次往上）。材质不在这份里，见 {@link #matName(int)}。 */
    public int packed() {
        int v = 0;
        for (int i = 0; i < FACES; i++) {
            v |= (face[i] & 15) << (i * 4);
        }
        return v;
    }

    public void unpack(int v) {
        for (int i = 0; i < FACES; i++) {
            // & ~8：0.79~0.83 的 bit3 是"环带取表面/内部"，0.84.0 起没有这一位了
            // （环带恒用内部材质）。老存档里置了 1 的面在这里就地清掉，
            // 否则它会一直被 packed() 原样写回去，成为一份永远说不清的死数据。
            face[i] = ((v >> (i * 4)) & 15) & ~8;
        }
    }

    /**
     * 六面圆角半径各 4 位压成一个 int（24 位），写进 {@code cr8}。
     *
     * <h3>为什么半径单独打包，不并进 {@link #packed()}</h3>
     * {@code packed()} 是 <b>0.79.0 就定下的 4 位 × 6</b> 存档口径，写进 NBT 键 {@code cv}。
     * 把它改成 5 位口径会让所有老存档整体错位一位 —— 打开旧世界时六面图案全部换形。
     * 所以半径另开一个键。
     *
     * <p>0.82~0.91 的 {@code cr} 是每面 2 位（值 0..3 = 1..4px）。不能就地改成 4 位：
     * 旧的 {@code 0x555}（六面都是 2px）按 4 位去读会变成六面 6px。
     * 所以 8 档走新键 {@code cr8}；没有这个键时仍用 {@link #unpackRadiusLegacy(int)}。
     * 低档 0..3 的像素数没变，已经雕好的面弧度不变。
     *
     * <p>调用顺序必须是先 {@link #unpack(int)} 再本方法：{@code unpack} 会把整个字节覆盖掉。
     */
    public int packedRadius() {
        int v = 0;
        for (int i = 0; i < FACES; i++) {
            v |= (radius(i) & 7) << (i * 4);
        }
        return v;
    }

    public void unpackRadius(int v) {
        for (int i = 0; i < FACES; i++) {
            face[i] = (face[i] & 15) | (((v >> (i * 4)) & 7) << 4);
        }
    }

    /** 0.82~0.91 的 {@code cr}：每面 2 位。 */
    public void unpackRadiusLegacy(int v) {
        for (int i = 0; i < FACES; i++) {
            face[i] = (face[i] & 15) | (((v >> (i * 2)) & 3) << 4);
        }
    }

    /**
     * 六面遮罩宽度各 4 位压成一个 int（24 位），走 {@code cw8}。
     *
     * <p>和半径同一个理由：{@code packed()} 是 0.79 定下的 4 位 × 6 口径，动不得。
     * 老存档没有 {@code cw} → 由调用方传 {@link #DEFAULT_MASK_BITS}（六面都是 2px），
     * 不是传 0 —— 传 0 会让所有老存档的遮罩塌成 1px，看着像"雕完没有阴影"。
     *
     * <p>0.85~0.91 的 {@code cw} 是每面 2 位，读法见 {@link #unpackMaskLegacy(int)}。
     * 没有 {@code cw8} 时走那条，前四档像素数不变。
     */
    public int packedMask() {
        int v = 0;
        for (int i = 0; i < FACES; i++) {
            v |= (mask(i) & 7) << (i * 4);
        }
        return v;
    }

    /** 老存档的回落值：六面全 {@link CarveShape#DEF_MASK}（2px），按每面 2 位排。 */
    public static final int DEFAULT_MASK_BITS =
            (CarveShape.DEF_MASK & 3) * 0x555;

    public void unpackMask(int v) {
        for (int i = 0; i < FACES; i++) {
            maskBits[i] = (v >> (i * 4)) & 7;
        }
    }

    /** 0.85~0.91 的 {@code cw}：每面 2 位。 */
    public void unpackMaskLegacy(int v) {
        for (int i = 0; i < FACES; i++) {
            maskBits[i] = (v >> (i * 2)) & 3;
        }
    }

    /**
     * 六面"连接"各 1 位压成一个 int（6 位），走独立 NBT 键 {@code cl}（0.89.0）。
     * <p><b>0.91.8 起这个键只用来读老存档、不再参与渲染判定</b> —— 判定看的是
     * {@link #separate(int)}（{@code extra} 的 bit12~17）。保留读写是为了老存档
     * 不丢字段，将来若要恢复"连接"语义也还有位可用。
     * <p>和半径/遮罩同一个理由：{@code cv} 的 4 位口径动不得。老存档没有这个键
     * → 读出来全 0 → 不连接，画面和 0.89 之前完全一致。
     */
    public int packedLink() {
        return link & 63;
    }

    public void unpackLink(int v) {
        link = v & 63;
    }

    /** {@link #separate(int)} 的"有效位"起始（0.91.9）—— bit18~23，每面一位。 */
    public static final int SEPARATE_VALID = 18;

    /**
     * 六面"形体 + 发光 + 独立 + 独立有效 + 法线模式"压成一个 int，走 NBT 键 {@code ce}。
     * <p>低 24 位仍是 0.89 / 0.91.9 的口径。bit(24+n) 是法线模式（0.92）：
     * 几何贴在表面上，凹凸只写进配套法线贴图。老存档没有这六位 → 仍是几何凹凸。
     */
    public int packedExtra() {
        return extra;
    }

    public void unpackExtra(int v) {
        extra = v;
    }

    public void copyFrom(CarveData o) {
        if (o == null) {
            clearAll();
            return;
        }
        for (int i = 0; i < FACES; i++) {
            face[i] = o.face[i];
            maskBits[i] = o.maskBits[i];
            mat[i] = o.mat[i];
            matMeta[i] = o.matMeta[i];
            text[i] = o.text[i];
        }
        link = o.link;
        styles = o.packedStyles();
        decals = o.decals==null?null:o.decals.clone();
        extra = o.extra;
    }

    public boolean sameAs(CarveData o) {
        if (o == null) {
            return !any() && !anyMat() && !anyText() && link == 0 && extra == 0;
        }
        if (link != o.link || extra != o.extra || !java.util.Arrays.equals(styles, o.styles)
                || !java.util.Arrays.deepEquals(decals,o.decals)) {
            return false;
        }
        for (int i = 0; i < FACES; i++) {
            if (face[i] != o.face[i] || maskBits[i] != o.maskBits[i]
                    || matMeta[i] != o.matMeta[i]
                    || ((text[i]^o.text[i]) & ~READING) != 0
                    || !matName(i).equals(o.matName(i))) {
                return false;
            }
        }
        return true;
    }
}
