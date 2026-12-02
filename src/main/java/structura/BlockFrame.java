package structura;

import net.minecraft.block.material.Material;
import net.minecraft.util.IIcon;

/**
 * 框架方块 —— 把<b>别的 mod 的方块外观</b>装进来，然后照样能用调色台染色、加灯条。
 *
 * <h3>它解决的是什么</h3>
 * 装饰系统（{@link structura.decor.DecorData}）本来是长在 Structura 自己那批材质上的：
 * 逐方块的边框层来自材质自身像素，颜色进方块实体。别的 mod 的方块既没有那套边框层，
 * 也没有方块实体可以挂颜色 —— 想给它们加霓虹包边就只能重做别人的方块。
 * 框架换了个方向：<b>不碰别人的方块，而是做一个"容器"</b>，容器自己是 Strutura 的方块，
 * 有装饰数据、有灯条层，只是六个面画的是被装进来的那个方块。
 *
 * <h3>数据放哪</h3>
 * 内嵌方块的注册名 + meta 存在 {@link structura.decor.TileDecor} 上（{@code bi}/{@code bm}），
 * 和颜色、边框样式同一份 NBT、同一个描述包同步。这样"染了色、还开着灯、里面装着 GT 的机器外壳"
 * 这三件事是一份数据，不会各走各的通道。
 *
 * <h3>为什么它必须继承 BlockB</h3>
 * 调色台、边缘光笔、网络包、{@link structura.decor.DecorOps} 全都按
 * {@code instanceof BlockB} 认方块。继承过来，这套东西一行都不用改就能对框架生效 ——
 * 包括"照亮环境"要换孪生实例那段。
 */
public class BlockFrame extends BlockB {

    /**
     * 只有一张贴图：空框架的金属型材 + 哑光衬板。
     * 里面塞了材质之后这面根本看不见（被内嵌方块的六个面完全盖住），
     * 所以它只在"空框架"和"内嵌方块拿不到图标"时兜底。
     */
    public static final String BODY_TEX = "frame_body";

    public BlockFrame(String unlocalizedName) {
        super(unlocalizedName, new String[]{BODY_TEX}, Material.iron, 5.0F, 32.0F, true, false);
    }

    /** 空框架用的图标。继承来的 {@code icons[0]} 就是 {@link #BODY_TEX}。 */
    public IIcon emptyIcon() {
        return getIcon(0, 0);
    }

    @Override
    public int getRenderType() {
        return StructuraRender.FRAME;
    }

    /**
     * 框架的灯条层只有标准线宽那一套：{@code gen_frame_layer.py} 按型材剖面单独算的，
     * {@code edge_thin/thick/plate/frame_body/} 从来没生成过（缩细会把剖面吃掉）。
     * 说不实话的后果是图集里多出 15 张 missingno。
     */
    @Override
    protected boolean hasWidthVariants(String tex) {
        return false;
    }
}
