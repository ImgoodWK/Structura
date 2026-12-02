package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import structura.ctm.MarkIcons;
import structura.decor.DecorMark;
import structura.decor.PacketMark;

/**
 * 标线笔（线框笔）—— 给方块表面加一圈细线。
 *
 * <h3>两种模式对应两种"线"</h3>
 * <ul>
 *   <li><b>CTM</b>：整片连通的标线只在外轮廓上有线。摆一个 2×2，中间那个十字
 *       自动消失，只剩外面一圈拐角 —— 这就是参考图里"范围内只有四个角有效果"。
 *       再加一块它会长出去，不用手动补线。</li>
 *   <li><b>单方块</b>：每一格自己画满一圈，不看邻居。摆成一片就是网格，
 *       摆成一列就是并排的方框。</li>
 * </ul>
 * 第三种<b>手动</b>是 CTM 的补充：四条边逐条开关，于是 L 形、T 形、十字形
 * 都能点出来 —— 参考图里那几种图案本来就是"几条边"的不同组合。
 *
 * <h3>为什么是"点边"而不是"点角"</h3>
 * 角省不掉：一个角就是<b>两条相邻的边</b>，掩码里没有"角"这个自由变量。
 * 想要 L 形就点两次（先点一条边、再点相邻那条），结果和"点一次角"完全一样，
 * 但工具只需要记 4 位而不是 8 位。
 *
 * <h3>操作</h3>
 * <ul>
 *   <li><b>右键方块</b> —— CTM / 单方块：把这格设成该模式；手动：翻转离点击点最近的那条边。</li>
 *   <li><b>潜行右键方块</b> —— 清掉这格的标线。</li>
 *   <li><b>潜行右键空气</b> —— 切换模式（CTM → 单方块 → 手动）。</li>
 *   <li><b>右键空气</b> —— 切换预设（白/细/粗/黄/红/黑），同时改颜色和线宽。</li>
 * </ul>
 *
 * <p><b>为什么模式存在静态字段而不是物品 NBT</b>：和边缘光笔同一理由 ——
 * 它只是"客户端发包时带的参数"，服务端收到的是算好的值，不需要知道当前第几档。
 * 放进 NBT 反而要处理手持物品的同步，改一次被服务端回滚一次。
 */
public class ItemMarkWand extends Item {

    /** 模式循环：CTM → 单方块 → 手动。没有"关"，清除有单独的操作。 */
    private static final int[] MODES = {
            DecorMark.MODE_CTM, DecorMark.MODE_SINGLE, DecorMark.MODE_MANUAL,
    };

    /**
     * 预设：(名字键, 颜色, 线宽)。
     * <p>把颜色和线宽合成一个循环，是因为它们共用"右键空气"这一个入口 ——
     * 两个独立的循环没有地方挂（右键方块已经给应用、潜行右键给清除）。
     * 前三个都是白色，只差粗细，因为参考图就是白线，粗细是最常调的一项。
     */
    private static final Object[][] PRESETS = {
            {"std", 0xFFFFFF, DecorMark.WIDTH_STD},
            {"thin", 0xFFFFFF, DecorMark.WIDTH_THIN},
            {"thick", 0xFFFFFF, DecorMark.WIDTH_THICK},
            {"warn", 0xFFC21A, DecorMark.WIDTH_STD},
            {"red", 0xE03A2F, DecorMark.WIDTH_STD},
            {"dark", 0x1A1A1A, DecorMark.WIDTH_STD},
    };

    private static int modeIndex = 0;
    private static int presetIndex = 0;

    public ItemMarkWand(String name) {
        setMaxStackSize(1);
        setCreativeTab(Structura.TAB);
        // 同 ItemLightWand：键是 item.structura.mark_wand.name，必须带 modid 前缀
        setUnlocalizedName(Structura.MODID + "." + name);
        setTextureName(Structura.MODID + ":mark_wand");
    }

    private static int mode() {
        return MODES[modeIndex % MODES.length];
    }

    private static int presetRgb() {
        return ((Integer) PRESETS[presetIndex % PRESETS.length][1]).intValue();
    }

    private static int presetWidth() {
        return ((Integer) PRESETS[presetIndex % PRESETS.length][2]).intValue();
    }

    private static String modeName(int m) {
        return StatCollector.translateToLocal(DecorMark.modeKey(m));
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.mark.apply"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.mark.mode", modeName(mode())));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.mark.clear"));
        list.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal("structura.tooltip.mark.cycle"));
        list.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal("structura.tooltip.mark.preset"));
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world,
                             int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ) {
        Block block = world.getBlock(x, y, z);
        // 只有"自己能逐面取图标"的建材会画标线。
        //   DECOR（BlockBRenderer）—— 普通建材 + 大板/金箔（BlockPanel 走的就是这条，
        //       它覆写的是 getIcon 而不是渲染器，所以只差 getIcon 里的叠层分支，
        //       0.25.0 已补上）；
        //   FRAME（BlockFrameRenderer）—— 框架，0.25.0 起有自己的 drawMarkFaces。
        // 线脚 / 覆板 / 玻璃 / 形状 / 线缆的包围盒不是满格、渲染器也没画标线那一遍，
        // 接受了数据也画不出来 —— 与其"点了有反应但看不见"，不如直接拒绝。
        int renderType = block.getRenderType();
        boolean host = block instanceof BlockB
                && (renderType == StructuraRender.DECOR || renderType == StructuraRender.FRAME);
        if (!host) {
            // 静默拒绝会让玩家以为笔坏了（CTM 方块 / 线脚 / 覆板都进这里）
            WandHint.noHost(world, player);
            return false;
        }
        if (!world.isRemote) {
            // 客户端自己发包，服务端这一侧什么都不需要做
            return false;
        }

        if (player.isSneaking()) {
            Structura.NET.sendToServer(new PacketMark(x, y, z, PacketMark.OP_CLEAR, 0));
            return true;
        }

        int m = mode();
        if (m == DecorMark.MODE_MANUAL) {
            // 0.25.0：侧面也能逐边点了。四个侧面各有一套自己的局部 u/v（见 nearestEdge），
            // 四个面共用同一组 4 位 —— 语义是"这一格的环带"，不是"这一面的一块"。
            Structura.NET.sendToServer(new PacketMark(x, y, z, PacketMark.OP_TOGGLE_EDGE,
                    nearestEdge(side, hitX, hitY, hitZ)));
        } else {
            // 一条包解决：模式 + 预设的颜色 + 预设的线宽。
            // 拆成三条的话，中间丢一条就会留下"模式对了但线是黑的"。
            Structura.NET.sendToServer(PacketMark.apply(x, y, z, m,
                    presetRgb(), presetWidth()));
            // 回显这一格会算出什么掩码 —— 「点了没线」有三种成因
            // （没数据 / 掩码 15 四边全接续 / 图缺失），肉眼分不出来，
            // 打出数字才有得查。掩码是按"这一格已经变成 CTM"算的（包还没到服务端）。
            player.addChatMessage(new ChatComponentText(EnumChatFormatting.DARK_AQUA
                    + StatCollector.translateToLocalFormatted("structura.tooltip.mark.readout",
                    MarkIcons.describeNew(world, x, y, z))));
        }
        return true;
    }

    /**
     * 点中的是哪个方位的那条边（0 上缘 v- / 1 右缘 u+ / 2 下缘 v+ / 3 左缘 u-）。
     * <p>只取<b>最近的一条</b>，不取两条：想要角就点两次。
     * 取两条的话，"点在正中间"会四条一起翻，反而不可预测。
     *
     * <h3>为什么要按面算 u/v（0.25.0）</h3>
     * 每个面在图标空间里的 u/v 方向都不一样，这个方向不是猜的 —— 是把
     * {@code RenderBlocks.renderFaceYNeg/YPos/ZNeg/ZPos/XNeg/XPos} 四个
     * {@code addVertexWithUV} 的坐标和 {@code interpolateU/V} 参数逐个对上得来的
     * （表见 {@code BorderIcons.U} 的注释）。当年这里只处理了顶面、而且顶面的
     * u 用了 {@code 1 - hitX}，是把"从外面看"和 UV 方向搞混了：
     *
     * <pre>
     *   面    u            v
     *   下   hitX         hitZ
     *   上   hitX         hitZ
     *   北   1 - hitX     1 - hitY
     *   南   hitX         1 - hitY
     *   西   hitZ         1 - hitY
     *   东   1 - hitZ     1 - hitY
     * </pre>
     *
     * 侧面的 v 一律 {@code 1 - hitY}：贴图的 v+ 朝下，所以"上缘"是 v = 0 那一侧。
     */
    private static int nearestEdge(int side, float hitX, float hitY, float hitZ) {
        float u;
        float v;
        switch (side) {
            case 0:     // 下：u 沿 +x、v 沿 +z（和顶面一致，底面 UV 不镜像）
                u = hitX;
                v = hitZ;
                break;
            case 2:     // 北：u 沿 -x
                u = 1.0F - hitX;
                v = 1.0F - hitY;
                break;
            case 3:     // 南：u 沿 +x
                u = hitX;
                v = 1.0F - hitY;
                break;
            case 4:     // 西：u 沿 +z
                u = hitZ;
                v = 1.0F - hitY;
                break;
            case 5:     // 东：u 沿 -z
                u = 1.0F - hitZ;
                v = 1.0F - hitY;
                break;
            default:    // 上
                u = hitX;
                v = hitZ;
                break;
        }
        // 四个方向到边的距离：上缘 = v、右缘 = 1-u、下缘 = 1-v、左缘 = u
        float d0 = v;
        float d1 = 1.0F - u;
        float d2 = 1.0F - v;
        float d3 = u;
        float best = d0;
        int edge = 0;
        if (d1 < best) {
            best = d1;
            edge = 1;
        }
        if (d2 < best) {
            best = d2;
            edge = 2;
        }
        if (d3 < best) {
            edge = 3;
        }
        return edge;
    }

    /**
     * 右键空气：切预设；潜行时切模式。
     * <p>两者都只在客户端换档并回显 —— 真正发出去的包里带的是算好的值，
     * 服务端永远是"收到什么用什么"，没有第二份状态要同步。
     */
    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (!world.isRemote) {
            return stack;
        }
        if (player.isSneaking()) {
            modeIndex = (modeIndex + 1) % MODES.length;
            player.addChatMessage(new ChatComponentText(
                    EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                            "structura.tooltip.mark.mode", modeName(mode()))));
        } else {
            presetIndex = (presetIndex + 1) % PRESETS.length;
            player.addChatMessage(new ChatComponentText(
                    EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                            "structura.tooltip.mark.presetset",
                            StatCollector.translateToLocal(
                                    "structura.mark.preset." + PRESETS[presetIndex][0]))));
        }
        return stack;
    }
}
