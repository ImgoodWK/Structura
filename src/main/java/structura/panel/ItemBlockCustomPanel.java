package structura.panel;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;

/**
 * 定制装饰板的物品形态（0.76.0）。
 *
 * <p>外观（两格材质 + 发光位）全在物品 NBT 里，所以一块板挖下来再放回去还是那一块，
 * 也能当"配方"喂给合成台和 AE 样板。物品栏里的图标统一是空白板 —— 要按 NBT 画
 * 一个小立方体得挂 {@code IItemRenderer}，先不做，tooltip 里把两种材质写清楚。
 */
public class ItemBlockCustomPanel extends ItemBlock {

    public ItemBlockCustomPanel(Block block) {
        super(block);
        setMaxDamage(0);
        setHasSubtypes(false);
    }

    @Override
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        PanelData d = PanelData.of(stack);
        for (int i = 0; i < PanelData.CELLS; i++) {
            String tag = i == 0 ? "格 A：" : "格 B：";
            if (!d.filled(i)) {
                list.add(tag + "§7（空）");
                continue;
            }
            ItemStack one = new ItemStack(d.block(i), 1, d.meta(i));
            String name = one.getItem() == null ? d.name(i) : one.getDisplayName();
            list.add(tag + "§f" + name + (d.glow(i) ? "§e·发光" : ""));
        }
        list.add("§8" + StatCollector.translateToLocal("tooltip.structura.panel.hint"));
    }
}
