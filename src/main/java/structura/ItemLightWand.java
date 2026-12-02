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

import structura.decor.IDecorHost;
import structura.decor.PacketFlood;

/**
 * 边缘光笔 / 调色台入口。
 * <ul>
 *   <li><b>右键方块</b> —— 打开调色台（{@link GuiDyeTable}）。</li>
 *   <li><b>潜行右键方块</b> —— 铺开：源格<b>有印记</b>就只把印记按当前范围铺出去
 *       （中心最浓、往外逐环变稀）；<b>没有印记</b>就把整份装饰刷满连通的同种方块
 *       （0.16 的老行为，见 {@link structura.decor.HandlerFlood}）。</li>
 *   <li><b>潜行右键空气</b> —— 切换铺开范围：3×3 / 5×5 / 7×7 / 9×9 / 整片。</li>
 * </ul>
 *
 * <p><b>清除挪进调色台了</b>：原来潜行右键是"清除"，但那个位置更值得给铺开 ——
 * 盖一面墙时"刷一整片"是高频动作，"清掉一格"是低频。清除做成了面板左下角一个按钮。
 *
 * <p><b>范围为什么存在静态字段里而不是物品 NBT</b>：它只是<b>客户端发请求时</b>用的参数，
 * 服务端收到的是算好的半径，不需要知道"当前是第几档"。放进 NBT 反而要处理
 * 手持物品 NBT 的客户端/服务端同步，改一次被回滚一次。代价是退出游戏后回到默认档。
 *
 * <p><b>为什么客户端直接 return true</b>：1.7.10 里 {@code onItemUse} 在客户端返回 true
 * 就不再发 C08 包，服务端也就不会执行 —— 正是我们要的（这一下点击不该触发"放方块"）。
 */
public class ItemLightWand extends Item {

    /** 可选的铺开半径：0 = 沿连通的同种方块整片铺。 */
    private static final int[] TIERS = {1, 2, 3, 4, 0};
    /** 默认 5×5：一摊印记差不多就是这个量级，比 3×3 更像"摊开来的"。 */
    private static final int DEFAULT_TIER = 1;

    /** 当前档位下标（客户端侧）。 */
    private static int tier = DEFAULT_TIER;

    public ItemLightWand(String name) {
        setMaxStackSize(1);
        setCreativeTab(Structura.TAB);
        // 必须带 modid 前缀：原版会给物品名自动补 "item."，语言文件里的键是
        // item.structura.light_wand.name。只传短名的话键变成 item.light_wand.name，
        // 对不上就显示原始键（0.23.0 实机就是这样）。
        setUnlocalizedName(Structura.MODID + "." + name);
        setTextureName(Structura.MODID + ":light_wand");
    }

    public static int radius() {
        return TIERS[tier % TIERS.length];
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.wand.open"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.wand.flood"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.wand.radius", radiusLabel()));
        list.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal("structura.tooltip.wand.cycle"));
        list.add(EnumChatFormatting.DARK_GRAY + StatCollector.translateToLocal("structura.tooltip.wand.clear"));
    }

    /** 当前范围的显示名：3×3 / 5×5 / … / 整片。 */
    private static String radiusLabel() {
        int r = radius();
        if (r <= 0) {
            return StatCollector.translateToLocal("structura.tooltip.wand.all");
        }
        int w = r * 2 + 1;
        return w + "\u00d7" + w;
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world,
                             int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ) {
        Block block = world.getBlock(x, y, z);
        TileEntity te = world.getTileEntity(x, y, z);
        // 两种能调的宿主：
        //   * 本 mod 的建材方块（BlockB 的装饰实例，BlockCTM 已关掉 decorated，笔对它无效）；
        //   * 建筑师工艺的构建 —— 它的 TileShape 由 mixin 实现 IDecorHost。
        // 认接口而不认方块：构建的 block 是 AC 的 BlockArchitecture，跟 BlockB 毫无关系。
        boolean usable = te instanceof IDecorHost
                || (block instanceof BlockB && ((BlockB) block).decorated());
        if (!usable) {
            // 静默返回会变成"点了没反应、以为 GUI 坏了"（0.23.0 实机踩到：
            // 碳纤维块是 CTM 方块，decorated() 返回 false，正好是创造页签第一个）。
            WandHint.noHost(world, player);
            return false;
        }

        if (!world.isRemote) {
            // 客户端不会发包到服务端，这里是兜底：真被调到就什么都不做
            return false;
        }

        if (player.isSneaking()) {
            Structura.NET.sendToServer(new PacketFlood(x, y, z, radius()));
        } else {
            StructuraClient.openDyeTable(x, y, z);
        }
        return true;
    }

    /**
     * 潜行 + 右键空气：切换铺开范围。
     * <p>只在客户端换档并回显一行提示；真正发出去的是 {@link #radius()} 算好的数字，
     * 所以服务端永远是"收到多少半径就用多少半径"，没有第二份状态要同步。
     */
    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        if (world.isRemote && player.isSneaking()) {
            tier = (tier + 1) % TIERS.length;
            player.addChatMessage(new ChatComponentText(
                    EnumChatFormatting.AQUA + StatCollector.translateToLocalFormatted(
                            "structura.tooltip.wand.radius", radiusLabel())));
        }
        return stack;
    }
}
