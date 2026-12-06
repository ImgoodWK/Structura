package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

/**
 * 构筑原坯的物品形态。
 *
 * <p>只多做一件事：在说明里写清它是"凿子的输入"。玩家第一次拿到它时，
 * 名字（构筑原坯）和图标（一块灰扑扑的毛坯）都不足以告诉他下一步该干什么 ——
 * 而这个 Mod 的全部生存获取路径都从"把它放进凿子"开始。
 */
public class ItemBlockBase extends ItemBlockB {

    public ItemBlockBase(Block block) {
        super(block);
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        super.addInformation(stack, player, list, advanced);
        list.add(EnumChatFormatting.GRAY
                + StatCollector.translateToLocal("structura.tooltip.base"));
    }
}
