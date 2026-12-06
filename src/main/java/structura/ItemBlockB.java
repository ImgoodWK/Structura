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

    /**
     * <b>必须有。</b>1.7.10 的 {@code Item.getMetadata(int)} 恒返回 {@code 0}
     * （{@code ItemBlock} 也没有覆写），而 {@code ItemBlock#onItemUse} 走的正是
     * {@code int i1 = this.getMetadata(stack.getItemDamage())} ——
     * 不覆写的话<b>任何变种方块放下去都是 meta 0</b>。
     *
     * <p>0.76.11 就是栽在这上面：汉麻装饰板有 3 个形态（meta 0/4/8），物品图标、
     * 名字、凿子组全对，可玩家不管拿哪个放下去，世界里都是 meta 0 那一个形态 ——
     * 于是"物品栏里一个凹一个凸，世界对照两块一模一样"。存档实测也印证了：
     * 玩家摆的两组 2×2 共 8 块，meta 全是 0。
     *
     * <p>原版羊毛 / 台阶的 {@code ItemCloth}、{@code ItemSlab} 都覆写了这个方法，
     * 我们自己的 {@link ItemBlockShape} 也覆写了 —— 只有这条主干漏了。
     * {@link BlockB} 的 meta 就是变种下标，物品 damage 就是 meta，直接返回即可。
     */
    @Override
    public int getMetadata(int damage) {
        return damage;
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
