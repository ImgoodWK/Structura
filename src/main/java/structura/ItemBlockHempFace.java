package structura;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;

/**
 * 汉麻装饰板的物品形态。
 *
 * <p>{@link ItemBlockB#getUnlocalizedName(ItemStack)} 用的是
 * {@code 变体 % names.length} —— 我们的 meta 是 {@code 变体*4}，因为
 * {@code 4 % 3 == 1}、{@code 8 % 3 == 2} 恰好也能对上，但那是巧合，
 * 一旦变体数从 3 改成 4 就会全错位。这里按 {@link BlockHempFace#variantOfMeta(int)}
 * 明算，不再依赖取模巧合。
 *
 * <p>名字用短尾缀（{@code out / in / mix}），语言文件里是
 * {@code tile.structura.hemp_face.out.name}；反色那套是
 * {@code tile.structura.hemp_face_inv.out.name}。前缀由方块实例给
 * （{@link BlockHempFace#langKey}），不要把整张贴图名拼进去。
 */
public class ItemBlockHempFace extends ItemBlockB {

    /** 由方块实例给（{@code hemp_face} / {@code hemp_face_inv} 两套配色）。 */
    private final String langKey;

    public ItemBlockHempFace(Block block) {
        super(block);
        this.langKey = (block instanceof BlockHempFace)
                ? ((BlockHempFace) block).langKey
                : "tile.structura.hemp_face.";
    }

    @Override
    public String getUnlocalizedName(ItemStack stack) {
        int v = BlockHempFace.variantOfMeta(stack.getItemDamage());
        return langKey + BlockHempFace.VARIANT_KEYS[v];
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        list.add(EnumChatFormatting.GRAY
                + StatCollector.translateToLocal("structura.tooltip.rotatable"));
    }
}
