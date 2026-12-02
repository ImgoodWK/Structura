package structura;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

/**
 * 工具点到「不带装饰数据的方块」时的统一提示。
 * <p>
 * 0.23.0 实机踩到的坑：三个工具对不合格方块都是静默 {@code return false}，
 * 玩家看到的是「右键完全没反应、GUI 打不开」。而创造页签第一个方块正好是
 * 碳纤维块——它是 {@link BlockCTM}，{@code decorated()} 返回 {@code false}，
 * 是全场唯一一类"看着是建材、其实没有装饰数据"的方块，一上手就撞上。
 * <p>
 * 只在客户端提示（{@code world.isRemote}），并且按墙上时间节流：
 * 按住右键时 {@code onItemUse} 每 4 tick 触发一次，不限流会把聊天栏刷满。
 */
public final class WandHint {

    /** 上次提示的时间戳（毫秒）。 */
    private static long at;

    private WandHint() {
    }

    public static void noHost(World world, EntityPlayer player) {
        if (world == null || player == null || !world.isRemote) {
            return;
        }
        // 潜行是「铺开/清除」的副功能，这时候不该插话
        if (player.isSneaking()) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - at < 900L) {
            return;
        }
        at = now;
        player.addChatMessage(new ChatComponentText(EnumChatFormatting.YELLOW
                + StatCollector.translateToLocal("structura.wand.nohost")));
    }
}
