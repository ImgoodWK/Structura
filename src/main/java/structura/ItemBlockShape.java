package structura;

import net.minecraft.block.Block;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;

/** 构建块物品：meta = 形状，图标用预烘焙的等轴测小图。 */
public class ItemBlockShape extends ItemBlock {

    public ItemBlockShape(Block block) {
        super(block);
        setHasSubtypes(true);
    }

    @Override
    public int getMetadata(int damage) {
        return damage & 3;
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        int s = stack.getItemDamage() & 3;
        return super.getUnlocalizedName(stack) + "." + ShapeGeom.SHAPE_KEYS[s];
    }

    @Override
    public IIcon getIconFromDamage(int meta) {
        if (field_150939_a instanceof BlockShapeB) {
            return ((BlockShapeB) field_150939_a).shapeIcon(meta & 3);
        }
        return super.getIconFromDamage(meta);
    }
}
