package structura.compat.ae2;

import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.registry.GameRegistry;

import structura.Structura;

/**
 * AE2 兼容的唯一入口（0.76.0）。
 *
 * <h3>为什么整个包都要靠反射加载</h3>
 * 这个类的每个字段、每个 import 都是 {@code appeng.*}。没有 AE2 的整合包里，
 * 只要有人在类加载阶段碰到它，就是 {@code NoClassDefFoundError} —— 而它挂的是
 * 一个方块 + 一个方块实体，会被 {@code GameRegistry} 摸。所以外层
 * {@code Structura} 只做一件事：
 * <pre>
 *   if (Loader.isModLoaded("appliedenergistics2")) {
 *       Class.forName("structura.compat.ae2.Ae2Init").getMethod("init").invoke(null);
 *   }
 * </pre>
 * 类名用字符串，编译期不产生任何指过来的引用。这和凿子那条 {@code ChiselCarving}
 * 是同一个套路（那边的失败代价是"整次登记炸掉"，这边是"mod 直接起不来"）。
 *
 * <h3>版本</h3>
 * 按 GTNH 的 {@code appliedenergistics2-rv3-beta-1095-GTNH} 编的，2.8.0 的
 * {@code rv3-beta-695} 用的是同一套 {@code appeng.api}（合成那部分接口没改过）。
 */
public final class Ae2Init {

    private Ae2Init() {
    }

    /**
     * preInit 阶段：<b>只注册方块和方块实体，绝不碰 {@code AEApi}</b>。
     *
     * <p>这里碰 AE2 的 API 会直接把整个 mod 打死 —— 见 {@link #initRecipes()}。
     */
    public static void init() {
        Structura.AE_PATTERNS = new BlockPanelPatterns();
        GameRegistry.registerBlock(Structura.AE_PATTERNS, "panel_patterns");
        GameRegistry.registerTileEntity(TilePanelPatterns.class, "structura_panel_patterns");
        Structura.ALL.add(Structura.AE_PATTERNS);
        Structura.ALL_NAMES.add("panel_patterns");
        FMLLog.info("[Structura] AE2 已加载：装饰板样板供应器已注册");
    }

    /**
     * init 阶段：登记配方。
     *
     * <h3>为什么不能顺手写在 {@link #init()} 里（0.76.1 的崩溃）</h3>
     * 0.76.1 把 {@code registerRecipe()} 和方块注册一起放在 preInit，结果 runClient 直接崩：
     * <pre>
     * Caused by: ExceptionInInitializerError:
     *   NullPointerException at appeng.core.AELog.grinder(AELog.java:269)
     *   at appeng.core.features.registries.GrinderRecipeManager.log(...)
     *   at appeng.core.Api.&lt;clinit&gt;(Api.java:35)
     *   at appeng.api.AEApi.&lt;clinit&gt;(AEApi.java:34)
     *   at structura.compat.ae2.Ae2Init.registerRecipe(Ae2Init.java:59)
     *   at structura.Structura.preInit(Structura.java:625)
     * </pre>
     * {@code AEApi.instance()} 的第一次触碰会把 AE2 的一整条静态初始化链（Api →
     * RegistryContainer → GrinderRecipeManager → AELog）拉起来，而那条链<b>本应由 AE2
     * 自己的 preInit 去完成</b>。我们在它的 preInit 之前先踩了它，AELog 的字段还是 null，
     * 于是 AE2 被标记成 {@code UCE}（Errored），整个包起不来。
     *
     * <p>FML 保证<b>所有 mod 的 preInit 都跑完，才会有任何一个 mod 的 init</b>，
     * 所以放到 init 阶段就一定安全。{@code @Mod(dependencies = "after:appliedenergistics2")}
     * 是第二道保险（保证连 preInit 的顺序也排对）。
     */
    public static void initRecipes() {
        registerRecipe();
    }

    /**
     * 配方：<b>1 个 ME 接口 + 2 块空白定制板 → 1 个样板供应器</b>。
     *
     * <p>刻意做成"改造一个接口"而不是另起一套材料表：它的功能和 {@code ME 接口}
     * 是同一档（往网络里报合成样板），玩家心里有价位锚点，不会被一个凭空出现的
     * 新机器搞得不知道该花多少。两个空板是"把面板印上去"的视觉理由。
     *
     * <p>材料全走 {@code AEApi.definitions()}，不写死 {@code MetaItem} 的 meta 数字：
     * GTNH 的 AE2 是重编译过的，meta 表在版本之间动过（2.8.0 的 rv3-beta-695 与
     * 2.9.0 的 1095 就不是同一份），走 API 才不会哪天悄悄变成"合出一堆别的处理器"。
     *
     * <p>取不到接口（AE2 的 feature 被 config 关掉）时只跳过配方、方块照样注册 ——
     * 方块本身还能用创造模式/NBT 拿到，总比整块内容消失好。
     */
    private static void registerRecipe() {
        try {
            net.minecraft.item.ItemStack iface = appeng.api.AEApi.instance().definitions()
                    .blocks().iface().maybeStack(1).orNull();
            if (iface == null) {
                FMLLog.info("[Structura] 取不到 AE 接口方块：样板供应器暂未登记配方");
                return;
            }
            GameRegistry.addShapelessRecipe(new net.minecraft.item.ItemStack(Structura.AE_PATTERNS),
                    iface, new net.minecraft.item.ItemStack(Structura.CUSTOM_PANEL, 2));
        } catch (Throwable t) {
            FMLLog.info("[Structura] 样板供应器配方登记失败（已跳过）：" + t);
        }
    }
}
