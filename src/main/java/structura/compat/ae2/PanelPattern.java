package structura.compat.ae2;

import java.util.ArrayList;
import java.util.List;

import appeng.api.AEApi;
import appeng.api.networking.crafting.ICraftingPatternDetails;
import appeng.api.storage.data.IAEItemStack;
import net.minecraft.block.Block;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.ItemStack;
import net.minecraft.world.World;

import structura.panel.PanelData;

/**
 * 一条"装饰板样板"（0.76.0）：两种方块 → 一块定制板。
 *
 * <h3>为什么输入是"两种方块"而不是 9 格图案</h3>
 * 定制板的配方本来就是"它的两格材质各 1 个"。做成 3×3 图案反而要在模板里表达
 * "这两格是哪两种方块"，而那两格是 NBT 数据、不是能在样板终端里摆出来的形状。
 * 所以把所有原料放进前两个格，其余留空 —— 对 AE 来说这就是一条合法的"有形状"
 * 配方，{@code getCondensedInputs()} 才是它规划时真正看的东西。
 *
 * <h3>输出带 NBT</h3>
 * 成品是"指定了两格材质的那一块板"，不是"任意定制板"。所以
 * {@link #getOutputs()} 返回的那一个 {@code IAEItemStack} 必须原样带着 NBT ——
 * AE 的比较是按 (item, damage, NBT) 三元组走的，少了 NBT 终端里就会显示成一个
 * 空白板，下单之后又变回带材质的那块。
 */
public class PanelPattern implements ICraftingPatternDetails {

    /** 标记物：玩家放进格子的那块板（同时充当终端的图标）。 */
    private final ItemStack marker;
    private final PanelData data;

    /** 展开成 3×3 的输入（AE 推原料时按这个往合成格里放）。 */
    private final IAEItemStack[] inputs;
    /** 去重后的输入（规划时按这个扣库存）。 */
    private final IAEItemStack[] condensed;
    private final IAEItemStack output;

    private int priority;

    public PanelPattern(ItemStack marker, PanelData data) {
        this.marker = marker.copy();
        this.marker.stackSize = 1;
        this.data = new PanelData();
        this.data.copyFrom(data);

        List<IAEItemStack> need = new ArrayList<IAEItemStack>(2);
        for (int i = 0; i < PanelData.CELLS; i++) {
            Block b = data.block(i);
            if (b == null) {
                continue;
            }
            ItemStack one = new ItemStack(b, 1, data.meta(i));
            IAEItemStack ae = AEApi.instance().storage().createItemStack(one);
            ae.setStackSize(1);
            // 两格是同一种方块时合成一条，别在计划里算成两份不同的原料
            IAEItemStack same = null;
            for (int k = 0; k < need.size(); k++) {
                if (need.get(k).isSameType(one)) {
                    same = need.get(k);
                    break;
                }
            }
            if (same != null) {
                same.setStackSize(same.getStackSize() + 1);
            } else {
                need.add(ae);
            }
        }
        this.condensed = need.toArray(new IAEItemStack[need.size()]);

        this.inputs = new IAEItemStack[9];
        for (int i = 0; i < condensed.length && i < 9; i++) {
            inputs[i] = condensed[i];
        }

        ItemStack out = new ItemStack(marker.getItem(), 1, marker.getItemDamage());
        PanelData d = new PanelData();
        d.copyFrom(data);
        d.applyTo(out);
        this.output = AEApi.instance().storage().createItemStack(out);
        this.output.setStackSize(1);
    }

    /** 给 {@code pushPattern} 用的成品。 */
    public ItemStack outputStack() {
        ItemStack out = output.getItemStack().copy();
        out.stackSize = 1;
        return out;
    }

    @Override
    public ItemStack getPattern() {
        return marker;
    }

    @Override
    public boolean isValidItemForSlot(int slot, ItemStack stack, World world) {
        if (slot < 0 || slot >= condensed.length || stack == null) {
            return false;
        }
        return condensed[slot].isSameType(stack);
    }

    @Override
    public boolean isCraftable() {
        // 只要有原料就是"能合成"。反过来（空样板）在 provideCrafting 那一步就被筛掉了
        return condensed.length > 0;
    }

    @Override
    public IAEItemStack[] getInputs() {
        return inputs;
    }

    @Override
    public IAEItemStack[] getCondensedInputs() {
        return condensed;
    }

    @Override
    public IAEItemStack[] getOutputs() {
        return new IAEItemStack[]{output};
    }

    @Override
    public IAEItemStack[] getCondensedOutputs() {
        return new IAEItemStack[]{output};
    }

    @Override
    public boolean canSubstitute() {
        // 不做矿辞替换：板子的两格是"具体哪种方块"，换一种就变成另一块板了
        return false;
    }

    @Override
    public ItemStack getOutput(InventoryCrafting crafting, World world) {
        ItemStack out = output.getItemStack().copy();
        out.stackSize = 1;
        return out;
    }

    @Override
    public int getPriority() {
        return priority;
    }

    @Override
    public void setPriority(int value) {
        this.priority = value;
    }
}
