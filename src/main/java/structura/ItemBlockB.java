package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.IIcon;
import net.minecraft.util.StatCollector;

import structura.ctm.CtmRegistry;

/** 带 metadata 变种的 ItemBlock：让创造栏、物品图标、名称都按变种区分。 */
public class ItemBlockB extends ItemBlock {

    private final String[] names;

    public ItemBlockB(Block block) {
        super(block);
        this.names = (block instanceof BlockB) ? ((BlockB) block).variantNames() : new String[]{""};
        setHasSubtypes(names.length > 1);
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        if (names.length <= 1) {
            return super.getUnlocalizedName(stack);
        }
        int m = stack.getItemDamage();
        if (m < 0) {
            m = 0;
        }
        return super.getUnlocalizedName(stack) + "." + names[m % names.length];
    }

    @Override
    public IIcon getIconFromDamage(int meta) {
        if (field_150939_a instanceof BlockB) {
            return ((BlockB) field_150939_a).getIcon(2, meta);
        }
        return super.getIconFromDamage(meta);
    }

    /**
     * 在建筑师工艺的台子里，这个材质会被按"面"重新铺，边框按拼接关系现算。
     * 这里只是把这件事告诉玩家——能不能用由 {@link CtmRegistry} 决定。
     */
    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        int m = stack.getItemDamage();
        if (CtmRegistry.has(field_150939_a, m)) {
            list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.acCtm"));
        }
        if (field_150939_a instanceof BlockB) {
            BlockB bb = (BlockB) field_150939_a;
            if (bb.decorated()) {
                list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.decor"));
            }
            if (bb.isLitTwin()) {
                list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.lit"));
            }
        }
    }
}
