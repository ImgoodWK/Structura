package structura;

import net.minecraft.block.Block;
import net.minecraft.item.ItemBlock;

/**
 * 材质过渡件的物品形态：damage = 过渡档位（0..7），放置时原样写进 metadata。
 *
 * <p>为什么不复用 {@link ItemBlockB}：{@code BlockBlend} 的 metadata 不是"贴图变种下标"
 * （它的 texNames 只有 A/B 两张），而是<b>过渡到第几档</b>；{@link ItemBlockB} 会按
 * {@code variantNames().length} 去拼显示名，档位会被当变种名取模，全错。
 *
 * <p>为什么必须有 {@link #getMetadata(int)}：1.7.10 的 {@code Item.getMetadata} 恒返回 0，
 * 不覆写的话创造栏里挑到第 5 档、放下去还是第 0 档（全是 A 材质）。
 * 与 {@link ItemBlockB#getMetadata(int)} 是同一个坑，见那里的说明。
 */
public class ItemBlockBlend extends ItemBlock {

    public ItemBlockBlend(Block block) {
        super(block);
        setHasSubtypes(true);
    }

    @Override
    public int getMetadata(int damage) {
        return damage % BlockBlend.STEPS;
    }
}
