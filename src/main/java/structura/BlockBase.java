package structura;

import net.minecraft.block.material.Material;

/**
 * 构筑原坯 —— 本模组的"万能底料"（0.73.0）。
 *
 * <h3>它解决什么问题</h3>
 * 这个 Mod 有 80 多种建材，但早期一个配方都没有：创造模式里能拿到，生存里拿不到。
 * 一种做法是给每种方块写一条配方，代价是配方表爆炸、而且"钢块用什么换"这种账
 * 每个整合包算得都不一样。另一种做法是<b>只给一种便宜底料写配方</b>，其余的
 * 全部通过凿子（Chisel）从底料"凿"出来 —— 凿子本来就是"一块石头换一种切面"的工具，
 * 语义正好对上，也只需要维护一张组表。
 *
 * <h3>为什么它不是一个普通的 {@link BlockB}</h3>
 * <ul>
 *   <li><b>不挂方块实体</b>（{@link #decorated()} 返回 false）：它是原料，不参与
 *       调色 / 边框 / 印记；顺带的好处是<b>凿子可以在世界里直接左键循环</b> ——
 *       {@code ChiselController} 遇到带方块实体的方块会直接 return（怕把容器数据凿没）。</li>
 *   <li><b>不注册边框层</b>（{@link #hasEdgeLayers()} 返回 false）：{@code BlockB}
 *       会按材质名去要 {@code edge/<材质>/<样式>} 一整套图。这块石头没有那套图，
 *       真要登记就是一整批 missingno（紫黑格）。</li>
 *   <li><b>走原版标准渲染</b>（{@link #getRenderType()} 返回 0）：没有装饰层可画，
 *       用不着 {@code BlockBRenderer} 那套逐格取数据的开销。</li>
 * </ul>
 *
 * <p>贴图由 {@code gen_base_block.py} 生成：浅灰复合浆体 + 细骨料，四边无缝。
 * 刻意做得"没加工完"——它旁边就该是凿子和一堆切面。
 */
public class BlockBase extends BlockB {

    public BlockBase(String unlocalizedName) {
        this(unlocalizedName, "base_blank");
    }

    /**
     * @param tex 单张底面贴图（原坯类方块不需要成套变体）
     */
    public BlockBase(String unlocalizedName, String tex) {
        // 硬度和抗爆都取低档：原料块不该比成品还难挖。
        super(unlocalizedName, new String[]{tex}, Material.rock,
                2.0F, 6.0F, false, false);
    }

    /** 原料块不背装饰数据 —— 也因此能被凿子在世界里直接循环。 */
    @Override
    protected boolean decorated() {
        return false;
    }

    /** 没有 {@code edge/base_blank/*} 这套图，绝不能去登记。 */
    @Override
    protected boolean hasEdgeLayers() {
        return false;
    }

    /** 没有第二遍（边框 / 印记），原版标准渲染就够。 */
    @Override
    public int getRenderType() {
        return 0;
    }
}
