package structura.carve;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

/**
 * 雕刻工具上的八项设置（0.80.0 起，0.82 加弧度、0.85 加遮罩宽度、0.89 加独立/形体/发光（0.91.8 前叫"连接"））：
 * 形状 / 过渡 / 料槽 / 半径 / 遮罩宽度 / 独立 / 形体（凹·凸）/ 发光。
 *
 * <h3>为什么从静态字段搬到物品 NBT</h3>
 * 0.79.0 那三档是 {@code ItemCarveTool} 里的静态字段，理由写在那个类的注释里
 * （"只是发包时带的参数，服务端不需要知道第几档"）。有了面板之后这个理由不成立了：
 * <ol>
 *   <li>面板要把"现在是什么档"画出来，静态字段是<b>客户端内存</b>，退出游戏就回默认值，
 *       玩家会以为面板坏了；</li>
 *   <li>面板是 {@code Container}，勾选项的改变是<b>服务端</b>落地的，
 *       静态字段在专用服务端上根本改不到；</li>
 *   <li>两把雕刻笔想用两套设置，静态字段做不到。</li>
 * </ol>
 * 姿势和 {@link structura.panel.PanelData} 一样：服务端写、随物品同步回客户端，
 * 客户端只读。**客户端绝不写这份 NBT** —— 写了会被服务端下一次同步覆盖，
 * 中间那几帧的显示是真的，之后就"自己变回去了"。
 *
 * <h3>为什么挤在 byte 里</h3>
 * 四项 7 位：形状 2 位（1~2，0 是"没雕"不用）、过渡 1 位、料槽 2 位、圆角半径 2 位，
 * 正好一个字节（{@code cfg}），bit3 是 0.84.0 空出来的（原"环带来源"），留空不复用。
 *
 * <p>0.85.0 的遮罩宽度<b>挤不进这一个字节</b>了（再加 2 位就溢出），所以另开一个键
 * {@code cfg2}，只用低 2 位。为什么不干脆把形状收成 1 位：形状是 0.79 就写进存档的老字段，
 * 改口径的风险比多存一个键大得多。
 *
 * <p>0.81.0 及以前的工具存的 {@code cfg} 只用了低 6 位，高 2 位读出来是 0，
 * 也就是<b>半径 1px</b>。没有 {@code cfg2} 的老笔读出来是 {@link CarveShape#DEF_MASK}（2px）。
 *
 * <p>0.92.0 起半径和遮罩都是 8 档，一个字节的高 2 位装不下。半径改存 {@code cfg5}，
 * 遮罩改用 {@code cfg2} 的 bit0~2。没有 {@code cfg5} 的笔仍从 {@code cfg} 的 bit6~7
 * 读出 0..3，正好是新表的前四档（1/2/3/4px）。
 */
public final class CarveCfg {

    /** NBT 键（形状 / 过渡 / 料槽 / 半径）。和耗材列表的 {@code "mat"} 分开，两者共用一个 tag。 */
    public static final String KEY = "cfg";
    /** 0.85.0：遮罩宽度（0.92 起低 3 位）；0.89.0 起 bit3 连接、bit4 形体、bit5 发光。 */
    public static final String KEY2 = "cfg2";
    /** 0.92.0：半径档 0..7。没有这个键时回落到 {@code cfg} 的 bit6~7（旧的 1~4px）。 */
    public static final String KEY5 = "cfg5";
    /**
     * 0.90.0：文字那一套设置（雕刻笔的"第二种模式"）。
     * bit0~1 字号、bit2 形体、bit3 发光、bit4 文字链接、bit5 模式（0 图形 / 1 文字）。
     */
    public static final String KEY3 = "cfg3";
    /** 要刻的那串字（UTF-8 字符串，直接进 NBT）。 */
    public static final String TXT = "tt";
    /** 打字队列的光标（下一个要落的字）。 */
    public static final String CUR = "tc";
    /**
     * 0.91.8 的迁移标记。有它 = 这支笔的 {@link #KEY2} bit2 已经是"独立"语义。
     * <p>没有它的老笔，bit2 是被当成"连接"打开过的；语义一翻就变成"每一格各自一圈凹槽"，
     * 玩家升级后接着雕会莫名其妙又裂开。第一次打开面板时清掉（{@link #migrate}）。
     */
    public static final String KEY4 = "cfg4";

    // 字段号：面板按钮和 PacketCarveCfg 共用这一套编号。
    // 2 号（F_RING）在 0.84.0 随"环带来源"一起删了，**不要回收复用** ——
    // 万一新旧两端对上，3 号会被解释成环带、把"当前料槽"挪到别处。
    public static final int F_SHAPE = 0;
    public static final int F_TRANS = 1;
    public static final int F_SEL = 3;
    public static final int F_RADIUS = 4;
    public static final int F_MASK = 5;
    /**
     * 0.89.0 的"连接"、0.91.8 起改语义为"<b>独立</b>"（这一面保持自己完整的一圈凹槽，
     * 不和相邻同面拼）。0.92.0 起存 {@link #KEY2} 的 bit3（bit0~2 让给 8 档遮罩）。
     * 没有 {@link #KEY5} 的老笔仍读 bit2，位置和 0.91 一致。
     */
    public static final int F_LINK = 6;
    /** 0.89.0：形体（凹 / 凸 / 法线凹 / 法线凸）。0.92 起是 {@link #KEY2} 的 bit4，老笔是 bit3。 */
    public static final int F_RELIEF = 7;
    /** 0.89.0：发光。0.92 起是 {@link #KEY2} 的 bit5，老笔是 bit4。 */
    public static final int F_GLOW = 8;
    /** 0.90.0：文字的字号（1..4 格见方）。 */
    public static final int F_TEXT_TIER = 9;
    /** 0.90.0：文字的形体（凹 / 凸）。 */
    public static final int F_TEXT_RELIEF = 10;
    /** 0.90.0：文字发光。 */
    public static final int F_TEXT_GLOW = 11;
    /** 0.90.0：文字链接（大字拼接）。 */
    public static final int F_TEXT_LINK = 12;
    /** 0.90.0：笔的模式（0 图形 / 1 文字）。 */
    public static final int F_MODE = 13;
    /** 0.90.0：落字方式（0 打字队列 / 1 印章）。 */
    public static final int F_TEXT_STAMP = 14;

    /**
     * 合法的最大字段号。
     * <p>0.83/0.84 的校验写的是 {@code field > F_SEL}（= 3），于是 <b>F_RADIUS = 4 一直被丢掉</b>：
     * 面板上点"弧度"标签会变（那是客户端的镜像），服务端 NBT 一动不动，
     * 重开面板就变回去、雕出来的还是旧弧度。这个坑在本版一并修掉 —— 校验一律用它。
     * <p><b>每加一个设置字段都必须同步改这里</b>，否则新按钮就是"点了没反应"。
     */
    public static final int F_MAX = FaceStyle.SIGNAL;

    /**
     * 默认值：正方形 + 垂直凿开 + 0 号料槽 + 2px 圆角。
     * <p>和 0.79.0 的出厂档一致（那时形状/过渡的初值也是这两个），
     * 升级上来的老工具没有 {@code cfg} 键，读出来就是这一档。
     *
     * <p>bit3 空着：0.79~0.83 那里是"环带取表面/内部"，0.84.0 起没有这一位了。
     * 遮罩宽度不在这个字里（见 {@link #KEY2}）。
     */
    public static final int DEFAULT = CarveShape.RECT
            | (CarveShape.DEF_RADIUS << 6);

    private CarveCfg() {
    }

    /** 原始 8 位。没有 NBT / 没有键 / 值是 0（老版本写的空 tag）都退回默认。 */
    public static int raw(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        if (tag == null || !tag.hasKey(KEY)) {
            return DEFAULT;
        }
        int v = tag.getByte(KEY) & 0xFF;
        return v == 0 ? DEFAULT : v;
    }

    public static int shape(ItemStack stack) {
        int v = raw(stack) & 3;
        return v == CarveShape.ROUND ? CarveShape.ROUND : CarveShape.RECT;
    }

    public static int trans(ItemStack stack) {
        return (raw(stack) >> 2) & 1;
    }

    public static int sel(ItemStack stack) {
        return (raw(stack) >> 4) & 3;
    }

    /**
     * 圆角半径档位（0..7）。有 {@link #KEY5} 就用它；
     * 没有就读 {@code cfg} 的 bit6~7，旧笔仍是 1/2/3/4px。
     */
    public static int radius(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        if (tag != null && tag.hasKey(KEY5)) {
            return tag.getByte(KEY5) & 7;
        }
        return (raw(stack) >> 6) & 3;
    }

    /**
     * 遮罩宽度档位（0..7）。有 {@link #KEY5} 时占 {@link #KEY2} 的低 3 位；
     * 老笔只有低 2 位，读出来仍是 1/2/3/4px。
     */
    public static int mask(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        if (tag == null || !tag.hasKey(KEY2)) {
            return CarveShape.DEF_MASK;
        }
        int bits = wide(stack) ? 7 : 3;
        return tag.getByte(KEY2) & bits;
    }

    /** 这支笔是不是已经按 0.92 的 8 档布局写过。 */
    private static boolean wide(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        return tag != null && tag.hasKey(KEY5);
    }

    /**
     * {@link #KEY2} 的原始字节，<b>没有这个键时返回 0</b>。
     * <p>注意不能拿它去取遮罩宽度 —— 遮罩的缺省值是 {@link CarveShape#DEF_MASK}（2px），
     * 不是 0（那会塌成 1px，看着像"雕完没有阴影"）。三档开关的缺省值恰好都是 0，所以分开取。
     */
    private static int raw2(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        return tag == null || !tag.hasKey(KEY2) ? 0 : tag.getByte(KEY2) & 0xFF;
    }

    /**
     * "独立"开关（0.89.0 的"连接"，0.91.8 翻转语义）。缺省关 = <b>自动和相邻同面拼成一整块</b>。
     * <p>0.89~0.91.7 缺省关的意思正好相反（各自一圈槽壁）。翻过来是因为"玩家雕了一片就该是一整块"
     * 是唯一符合直觉的口径 —— 见 {@link CarveLink} 的类注释。
     *
     * <h3>为什么必须看 {@link #KEY4}</h3>
     * 0.91.8 上线后实机栽在这上面：{@link #migrate} 只在<b>打开雕刻面板</b>时跑，玩家若直接
     * 右键雕（很常见），笔上的 bit2 还是老"连接 = 开"留下的 1，翻成"独立"之后
     * <b>每一面都被写成"要独立"</b> —— 屏幕上就是"雕了两格还是各自一圈槽壁"。
     * <p>所以：<b>没有迁移标记的笔，bit2 一律当 0</b>。玩家真想要独立，在面板上点一下
     * 这个开关，{@link #set} 会同时补上标记，从那以后才作数。
     */
    public static boolean link(ItemStack stack) {
        return migrated(stack) && ((raw2(stack) >> (2 + sw(stack))) & 1) != 0;
    }

    /** 0.92 把遮罩扩到 3 位之后，三个开关各往后挪一位。老笔仍是原来的位置。 */
    private static int sw(ItemStack stack) {
        return wide(stack) ? 1 : 0;
    }

    /** 这支笔的 {@link #KEY2} bit2 是否已经是"独立"语义（{@link #migrate} 或面板写过）。 */
    public static boolean migrated(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        return tag != null && tag.hasKey(KEY4);
    }

    /**
     * 形体：0 几何凹、1 几何凸、2 法线凹、3 法线凸。
     * 低位在 {@link #KEY2}，法线那一位在 {@link #KEY3} 的 bit7。
     * 老笔没有那一位，读出来仍是几何凹 / 凸。
     */
    public static int relief(ItemStack stack) {
        int v = (raw2(stack) >> (3 + sw(stack))) & 1;
        if (((raw3(stack) >> 7) & 1) != 0) {
            v += 2;
        }
        return v;
    }

    /** 发光开关（0.89.0）。缺省关。 */
    public static boolean glow(ItemStack stack) {
        return ((raw2(stack) >> (4 + sw(stack))) & 1) != 0;
    }

    // ------------------------------------------------------------ 文字（0.90.0）

    /** {@link #KEY3} 的原始字节，没有这个键时返回 0。 */
    private static int raw3(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        return tag == null || !tag.hasKey(KEY3) ? 0 : tag.getByte(KEY3) & 0xFF;
    }

    /** 字号 1..4（几格见方）。缺省 1 —— 老笔不会突然变成大字。 */
    public static int textTier(ItemStack stack) {
        return (raw3(stack) & 3) + 1;
    }

    public static int textRelief(ItemStack stack) {
        return (raw3(stack) >> 2) & 1;
    }

    public static boolean textGlow(ItemStack stack) {
        return ((raw3(stack) >> 3) & 1) != 0;
    }

    /** 文字的"连接"：只影响大字拼接，不影响雕刻区的连接（两者各存一份）。 */
    public static boolean textLink(ItemStack stack) {
        return ((raw3(stack) >> 4) & 1) != 0;
    }

    /** 笔的模式：{@code false} = 雕图形（缺省），{@code true} = 刻字。 */
    public static boolean textMode(ItemStack stack) {
        return ((raw3(stack) >> 5) & 1) != 0;
    }

    /** 落字方式：{@code false} = 打字队列（缺省，每落一个字光标前进），{@code true} = 印章。 */
    public static boolean textStamp(ItemStack stack) {
        return ((raw3(stack) >> 6) & 1) != 0;
    }

    /** 要刻的那串字。老笔没有这个键 → 空串。 */
    public static String text(ItemStack stack) {
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        return tag == null || !tag.hasKey(TXT) ? "" : tag.getString(TXT);
    }

    /** 写字串。<b>同时把光标归零</b> —— 换了内容还接着上一个位置，落字会莫名其妙。 */
    public static void setText(ItemStack stack, String s) {
        if (stack == null) {
            return;
        }
        NBTTagCompound tag = tagOf(stack);
        tag.setString(TXT, s == null ? "" : s);
        tag.setByte(CUR, (byte) 0);
    }

    /** 打字队列的光标（第几个字）。印章模式下不用它。 */
    public static int cursor(ItemStack stack) {
        String s = text(stack);
        NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
        int c = tag == null || !tag.hasKey(CUR) ? 0 : tag.getByte(CUR) & 0xFF;
        return s.length() == 0 ? 0 : (c % s.length() + s.length()) % s.length();
    }

    public static void setCursor(ItemStack stack, int c) {
        if (stack != null) {
            tagOf(stack).setByte(CUR, (byte) (c & 0xFF));
        }
    }

    /** 这一下要落的那个字；没字返回 0。 */
    public static char currentChar(ItemStack stack) {
        String s = text(stack);
        if (s.length() == 0) {
            return 0;
        }
        return s.charAt(cursor(stack));
    }

    /**
     * 0.91.8 的一次性迁移：把老笔上"连接 = 开"的位清成"独立 = 关"。
     *
     * <p>为什么必须在升级后清：老笔的 {@code cfg2} bit2 代表"连接"（开 = 相邻格拼成一整块）。
     * 新版同一个位代表"<b>独立</b>"（开 = 每格各自一圈凹槽）—— 位不变、意思反过来。
     * 不清的话，玩家升级后接着用这支笔雕，新格子全是独立的，会以为"还是没修好"。
     *
     * <p><b>只允许服务端调用</b>（客户端写 NBT 会被下一次同步覆盖）。
     * 调用点：{@link ContainerCarve} 的构造器，对背包里所有雕刻笔扫一遍。
     */
    public static void migrate(ItemStack stack) {
        if (stack == null || !(stack.getItem() instanceof ItemCarveTool)) {
            return;
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag != null && tag.hasKey(KEY4)) {
            return;
        }
        int v2 = raw2(stack) & ~(1 << 2);
        NBTTagCompound t = tagOf(stack);
        t.setByte(KEY2, (byte) v2);
        t.setByte(KEY4, (byte) 1);
    }

    /** 按字段号取当前值（面板画标签用）。 */
    public static int get(ItemStack stack, int field) {
        if (field >= FaceStyle.PROFILE && field <= F_MAX) {
            NBTTagCompound tag = stack == null ? null : stack.getTagCompound();
            return tag == null ? 0 : (tag.getByte("opt"+field) & 255) % FaceStyle.LIMIT[field-FaceStyle.PROFILE];
        }
        switch (field) {
            case F_SHAPE:
                return shape(stack);
            case F_TRANS:
                return trans(stack);
            case F_SEL:
                return sel(stack);
            case F_RADIUS:
                return radius(stack);
            case F_MASK:
                return mask(stack);
            case F_LINK:
                return link(stack) ? 1 : 0;
            case F_RELIEF:
                return relief(stack);
            case F_GLOW:
                return glow(stack) ? 1 : 0;
            case F_TEXT_TIER:
                return textTier(stack) - 1;
            case F_TEXT_RELIEF:
                return textRelief(stack);
            case F_TEXT_GLOW:
                return textGlow(stack) ? 1 : 0;
            case F_TEXT_LINK:
                return textLink(stack) ? 1 : 0;
            case F_MODE:
                return textMode(stack) ? 1 : 0;
            case F_TEXT_STAMP:
                return textStamp(stack) ? 1 : 0;
            default:
                return 0;
        }
    }

    /**
     * 按字段号写回。**只允许服务端调用**（见类注释）。返回同一个 stack，方便链式。
     */
    public static ItemStack set(ItemStack stack, int field, int value) {
        if (stack != null && field >= FaceStyle.PROFILE && field <= F_MAX) {
            tagOf(stack).setByte("opt"+field, (byte)((value & 255) % FaceStyle.LIMIT[field-FaceStyle.PROFILE]));
            return stack;
        }
        if (stack == null) {
            return null;
        }
        // 文字那一套走第三个键，同样不能混进 cfg 的位运算
        if (field >= F_TEXT_TIER && field <= F_TEXT_STAMP) {
            int v3 = raw3(stack);
            switch (field) {
                case F_TEXT_TIER:
                    v3 = (v3 & ~3) | (value & 3);
                    break;
                case F_TEXT_RELIEF:
                    v3 = (v3 & ~(1 << 2)) | ((value & 1) << 2);
                    break;
                case F_TEXT_GLOW:
                    v3 = (v3 & ~(1 << 3)) | ((value & 1) << 3);
                    break;
                case F_TEXT_LINK:
                    v3 = (v3 & ~(1 << 4)) | ((value & 1) << 4);
                    break;
                case F_MODE:
                    v3 = (v3 & ~(1 << 5)) | ((value & 1) << 5);
                    break;
                default:
                    v3 = (v3 & ~(1 << 6)) | ((value & 1) << 6);
                    break;
            }
            tagOf(stack).setByte(KEY3, (byte) v3);
            return stack;
        }
        // 遮罩宽度和 0.89 的三个开关都走 KEY2。0.92 起先把老布局挪成 8 档布局，
        // 再写，否则低 3 位会吃掉原来的"独立"位。
        if (field == F_MASK || field == F_LINK || field == F_RELIEF || field == F_GLOW
                || field == F_RADIUS) {
            promote(stack);
        }
        if (field == F_RADIUS) {
            tagOf(stack).setByte(KEY5, (byte) (value & 7));
            return stack;
        }
        if (field == F_MASK || field == F_LINK || field == F_RELIEF || field == F_GLOW) {
            int v2 = raw2(stack);
            switch (field) {
                case F_MASK:
                    v2 = (v2 & ~7) | (value & 7);
                    break;
                case F_LINK:
                    v2 = (v2 & ~(1 << 3)) | ((value & 1) << 3);
                    // 0.91.9：玩家在面板上亲手点过这个开关 ⇒ 这一位从此是"独立"语义。
                    // 补标记是关键 —— 否则 {@link #link} 会把刚点上的值当老位丢掉。
                    tagOf(stack).setByte(KEY4, (byte) 1);
                    break;
                case F_RELIEF:
                    v2 = (v2 & ~(1 << 4)) | ((value & 1) << 4);
                    int v3 = raw3(stack);
                    v3 = (v3 & ~(1 << 7)) | (((value >> 1) & 1) << 7);
                    tagOf(stack).setByte(KEY3, (byte) v3);
                    break;
                default:
                    v2 = (v2 & ~(1 << 5)) | ((value & 1) << 5);
                    break;
            }
            tagOf(stack).setByte(KEY2, (byte) v2);
            return stack;
        }
        int v = raw(stack);
        switch (field) {
            case F_SHAPE:
                v = (v & ~3) | (value == CarveShape.ROUND ? CarveShape.ROUND : CarveShape.RECT);
                break;
            case F_TRANS:
                v = (v & ~(1 << 2)) | ((value & 1) << 2);
                break;
            case F_SEL:
                v = (v & ~(3 << 4)) | ((value & 3) << 4);
                break;
            default:
                return stack;
        }
        NBTTagCompound tag = tagOf(stack);
        tag.setByte(KEY, (byte) v);
        return stack;
    }

    /**
     * 把 0.91 的笔挪成 0.92 的 8 档布局：半径抄进 {@code cfg5}，
     * 遮罩占满低 3 位，独立 / 形体 / 发光各往后一位。已经挪过的笔不动。
     */
    private static void promote(ItemStack stack) {
        if (wide(stack)) {
            return;
        }
        int v2 = raw2(stack);
        int mask = v2 & 3;
        int linkBit = (v2 >> 2) & 1;
        int reliefBit = (v2 >> 3) & 1;
        int glowBit = (v2 >> 4) & 1;
        int n = mask | (linkBit << 3) | (reliefBit << 4) | (glowBit << 5);
        NBTTagCompound t = tagOf(stack);
        t.setByte(KEY2, (byte) n);
        t.setByte(KEY5, (byte) ((raw(stack) >> 6) & 3));
    }

    /** 取（必要时创建）物品的根 tag。{@link InventoryCarve} 用的是同一个。 */
    static NBTTagCompound tagOf(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        return tag;
    }
}
