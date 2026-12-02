package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import structura.decor.DecorData;
import structura.decor.DecorExtra;
import structura.decor.DecorMark;
import structura.decor.DecorPos;
import structura.decor.HandlerCopy;
import structura.decor.IDecorHost;
import structura.decor.PacketCopy;

/**
 * 配置复制笔 —— 把一格的装饰配置（颜色 / 浓度 / 样式 / 流动 / 印记 / 标线）
 * 复制下来，再按三种范围刷出去。
 *
 * <h3>为什么是"配置"而不是"方块"</h3>
 * 方块本身用创造模式的选取方块就够了，缺的恰恰是<b>装饰状态</b>：
 * 一格调好的警戒线 + 印记 + 标线，手点一遍要开四次调色台，铺一面墙就是几百次。
 *
 * <h3>三种粘贴范围</h3>
 * <ul>
 *   <li><b>单方块</b>：点哪刷哪，逐格精修用。</li>
 *   <li><b>对角平面</b>：点两下圈一个矩形，<b>厚度归零</b> —— 天花板、墙、地板
 *       各是一次操作。固定哪一根轴由<b>第一次点的是哪个面</b>决定：
 *       点顶/底面 → 固定 y（水平面），点南/北面 → 固定 z，点东/西面 → 固定 x。
 *       这比让玩家自己选轴省事，也符合"看着哪个面就想刷哪个面"的直觉。</li>
 *   <li><b>对角立方体</b>：两个对角刷满整块，房间内壁一次做完。</li>
 * </ul>
 *
 * <h3>操作</h3>
 * <ul>
 *   <li><b>右键方块</b> —— 复制这一格的配置（聊天栏回显摘要）。</li>
 *   <li><b>潜行右键方块</b> —— 粘贴。平面/立方体模式下第一下是"记第一个角"，
 *       第二下才真正刷出去。</li>
 *   <li><b>右键空气</b> —— 切换粘贴范围（单方块 → 对角平面 → 对角立方体）。</li>
 *   <li><b>潜行右键空气</b> —— 取消还没配对的第一个角。</li>
 * </ul>
 *
 * <p><b>为什么复制到的数据放静态字段</b>：和标线笔同一理由 —— 它只是"发包时要带的
 * 参数"，服务端收到的是具体三组 int，不需要知道笔里存了什么。放进物品 NBT 反而要
 * 处理手持物品同步，改一次被服务端回滚一次。
 */
public class ItemCopyWand extends Item {

    /** 粘贴范围：单方块 / 对角平面 / 对角立方体。 */
    private static final int MODE_SINGLE = 0;
    private static final int MODE_PLANE = 1;
    private static final int MODE_CUBE = 2;

    private static final String[] MODE_KEYS = {
            "structura.copy.mode.single",
            "structura.copy.mode.plane",
            "structura.copy.mode.cube",
    };

    private static int modeIndex = 0;

    private static boolean hasCopy;
    private static int copyD;
    private static int copyE;
    private static int copyM;
    /** 第四组：水膜动不动（静态 / 动态水渍），见 {@code DecorFilm}。 */
    private static int copyF;
    /** 第五组：线的位置，见 {@code DecorPos}。 */
    private static int copyP;

    private static boolean hasCorner;
    private static int cornerX;
    private static int cornerY;
    private static int cornerZ;
    private static int cornerAxis;

    public ItemCopyWand(String name) {
        setMaxStackSize(1);
        setCreativeTab(Structura.TAB);
        // 同 ItemLightWand：键是 item.structura.copy_wand.name，必须带 modid 前缀
        setUnlocalizedName(Structura.MODID + "." + name);
        setTextureName(Structura.MODID + ":copy_wand");
    }

    private static String modeName() {
        return StatCollector.translateToLocal(MODE_KEYS[modeIndex % MODE_KEYS.length]);
    }

    private static void say(EntityPlayer player, String text) {
        player.addChatMessage(new ChatComponentText(text));
    }

    /** 一行摘要：让玩家确认自己复制到的是什么，而不是盲贴。 */
    private static String summary(int d, int e, int m, int f, int p) {
        String style = StatCollector.translateToLocal(DecorData.styleKey(DecorData.style(d)));
        // 名字必须带上水膜形态：类型 5 的静态和动态贴图完全一样，只报"水渍"分不出来
        String wear = StatCollector.translateToLocal(
                DecorExtra.wearKey(DecorExtra.wear(e), f));
        String mark = StatCollector.translateToLocal(DecorMark.modeKey(DecorMark.mode(m)));
        String pos = StatCollector.translateToLocal(DecorPos.key(p));
        if (!DecorPos.glow(p)) {
            pos += "·" + StatCollector.translateToLocal("structura.gui.lineGlowOff");
        }
        if (DecorPos.breathing(p)) {
            pos += "·" + StatCollector.translateToLocal("structura.gui.breathOn")
                    + DecorPos.breatheSpeed(p);
        }
        return style + " / " + wear + " / " + mark + " / " + pos;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.copy.copy"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.copy.paste", modeName()));
        list.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal("structura.tooltip.copy.mode"));
        list.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal("structura.tooltip.copy.reset"));
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world,
                             int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ) {
        if (!world.isRemote) {
            // 客户端自己发包；服务端这一侧什么都不做（同标线笔）
            return false;
        }
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IDecorHost)) {
            if (!player.isSneaking()) {
                say(player, EnumChatFormatting.YELLOW
                        + StatCollector.translateToLocal("structura.copy.nodata"));
            }
            return false;
        }
        IDecorHost host = (IDecorHost) te;

        if (!player.isSneaking()) {
            copyD = host.decorData();
            copyE = host.extraData();
            copyM = host.markData();
            copyF = host.filmData();
            copyP = host.posData();
            hasCopy = true;
            hasCorner = false;
            say(player, EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                    "structura.copy.copied", summary(copyD, copyE, copyM, copyF, copyP)));
            return true;
        }

        if (!hasCopy) {
            say(player, EnumChatFormatting.YELLOW
                    + StatCollector.translateToLocal("structura.copy.empty"));
            return true;
        }

        switch (modeIndex % MODE_KEYS.length) {
            case MODE_SINGLE:
                Structura.NET.sendToServer(PacketCopy.single(x, y, z, copyD, copyE, copyM, copyF, copyP));
                break;
            case MODE_PLANE:
            case MODE_CUBE:
            default:
                if (!hasCorner) {
                    hasCorner = true;
                    cornerX = x;
                    cornerY = y;
                    cornerZ = z;
                    cornerAxis = axisOf(side);
                    say(player, EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                            "structura.copy.corner1", coords(x, y, z), modeName()));
                } else {
                    int op = (modeIndex % MODE_KEYS.length == MODE_PLANE)
                            ? PacketCopy.OP_PLANE : PacketCopy.OP_CUBE;
                    Structura.NET.sendToServer(PacketCopy.range(op, cornerAxis,
                            cornerX, cornerY, cornerZ, x, y, z,
                            copyD, copyE, copyM, copyF, copyP));
                    hasCorner = false;
                }
                break;
        }
        return true;
    }

    /**
     * 点中的面决定平面固定哪根轴：0 = x，1 = y，2 = z。
     * <p>顶/底面 → 固定 y；南/北面 → 固定 z；东/西面 → 固定 x。
     */
    private static int axisOf(int side) {
        if (side <= 1) {
            return 1;
        }
        return side <= 3 ? 2 : 0;
    }

    private static String coords(int x, int y, int z) {
        return x + ", " + y + ", " + z;
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (!world.isRemote) {
            return stack;
        }
        if (player.isSneaking()) {
            hasCorner = false;
            say(player, EnumChatFormatting.GRAY
                    + StatCollector.translateToLocal("structura.copy.cancel"));
            return stack;
        }
        modeIndex = (modeIndex + 1) % MODE_KEYS.length;
        hasCorner = false;
        say(player, EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                "structura.copy.modeset", modeName()));
        return stack;
    }

    /** 给外部（提示/调试）看的上限，和 {@link HandlerCopy} 保持一致。 */
    public static int maxVolume() {
        return HandlerCopy.MAX_VOLUME;
    }
}
