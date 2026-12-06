package structura.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import cpw.mods.fml.common.FMLLog;
import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;

/**
 * 把本模组的方块登记进凿子（Chisel 2 / GTNH 分支）的"可凿组"（0.73.0）。
 *
 * <h3>为什么用反射，而不是直接 import</h3>
 * 凿子不是本 Mod 的硬前置。这条链路上有三种运行环境：
 * <ol>
 *   <li>GTNH 2.9.0 —— {@code chisel-2.16.x-GTNH.jar}；</li>
 *   <li>非 GTNH 的普通 Chisel 2 整合包 —— 同一套 {@code com.cricketcraft.chisel.api}；</li>
 *   <li>根本没有凿子 —— 这时 {@link Structura} 会退化成 1:1 合成。</li>
 * </ol>
 * 直接 import 的话，第 3 种环境下只要这个类被验证/加载就会 {@code NoClassDefFoundError}；
 * 而 {@code Loader.isModLoaded("chisel")} 只能保护"调用"，保护不了"类加载"。
 * 反射把类名变成字符串，第 3 种环境连类都不会被加载，最稳。
 *
 * <h3>为什么方法从接口上取，而不是从实现类上取</h3>
 * {@code CarvingUtils.getChiselRegistry()} 返回的是 {@code ICarvingRegistry}，
 * 实际实现 {@code team.chisel.carving.Carving} 是包私有的 —— 从实现类
 * {@code getMethod} 拿到的方法对象在 {@code invoke} 时会抛
 * {@code IllegalAccessException}。接口是 public，从这里取就永远能调。
 *
 * <h3>API 兼容性核对（已用 javap 对过两个版本）</h3>
 * {@code chisel-2.14.1-GTNH} 与 {@code chisel-2.16.15-GTNH} 的
 * {@code ICarvingRegistry} 签名完全一致：
 * {@code addVariation(String, Block, int, int)}、{@code getGroup(String)}、
 * {@code getGroupVariations(Block,int)} 都在。这两个覆盖 GTNH 2.8.x / 2.9.x。
 *
 * <h3>凿子侧的行为（决定了本类只需要登记组）</h3>
 * <ul>
 *   <li>GUI：{@code InventoryChiselSelection#updateItems} → {@code getItemsForChiseling}
 *       → 组内全部变体，一页 60 个、可滚动。这就是"把原坯放进凿子"那条路。</li>
 *   <li>世界左键：{@code ChiselController#onInteract} 先取组，<b>但有方块实体就直接 return</b>。
 *       所以带 {@code TileDecor} 的建材只能在 GUI 里凿；原坯本身没有方块实体，
 *       在世界里左键可以循环。</li>
 * </ul>
 *
 * <p>组是双向的：原坯能凿成任意成员，任意成员也能凿回原坯。这是玩家明确要的
 * "凿错了能退回来"，代价是材质之间可以自由兑换（建材 Mod 里这是特性，不是漏洞）。
 *
 * <h3>0.74.0：第二个组</h3>
 * 汉麻混凝土的装饰版本单独一组 {@code structura:hemp}，因为它的成员不是
 * {@code meta 0..n-1} 而是 {@code 变体*4}（低两位是朝向）。{@link #installMetas}
 * 接受显式 meta 列表，{@link #install(List)} 保持原来的"0..n-1"语义。
 */
public final class ChiselCarving {

    /** 建材组：构筑原坯 + 全部整块建材。 */
    public static final String GROUP = "structura:build";
    /** 汉麻组：料坯 + 汉麻装饰面。 */
    public static final String GROUP_HEMP = "structura:hemp";

    private static final String API_UTILS = "com.cricketcraft.chisel.api.carving.CarvingUtils";
    private static final String API_IFACE = "com.cricketcraft.chisel.api.carving.ICarvingRegistry";
    private static final String IMPL_CARVING = "team.chisel.carving.Carving";

    /** 最近一次登记成功的档数（0 = 没装上，调用方据此退回合成配方）。 */
    public static int installed;
    /** 最近一次失败原因，只用于日志与验收。 */
    public static String failure = "";

    private ChiselCarving() {
    }

    /**
     * 老入口：每项 {@code Object[]{Block, Integer metaCount}}，登记 {@code meta 0..n-1}。
     *
     * @param entries <b>第一项必须是原坯</b>（order 0 = 凿子 GUI 里排最前，也是左键循环的起点）
     */
    public static boolean install(List<Object[]> entries) {
        List<Object[]> explicit = new ArrayList<Object[]>();
        for (Object[] e : entries) {
            int n = ((Integer) e[1]).intValue();
            int[] metas = new int[n];
            for (int i = 0; i < n; i++) {
                metas[i] = i;
            }
            explicit.add(new Object[]{e[0], metas});
        }
        return installMetas(GROUP, explicit);
    }

    /**
     * 显式 meta 列表版：每项 {@code Object[]{Block, int[] metas}}。
     *
     * <p>给"metadata 不是 0..n-1"的方块用（例如 {@code BlockHempFace} 的
     * {@code 变体*4 + 朝向}，只登记朝向 0 那几档）。
     *
     * @return 是否至少登记成功一档
     */
    public static boolean installMetas(String group, List<Object[]> entries) {
        installed = 0;
        failure = "";

        Object registry = findRegistry();
        if (registry == null) {
            failure = "CarvingUtils.getChiselRegistry() 返回 null（凿子还没初始化，或不是 Chisel 2 系）";
            log("[Structura] 凿子接入失败：%s", failure);
            return false;
        }

        Method add;
        Method getGroup;
        try {
            Class<?> iface = Class.forName(API_IFACE);
            add = iface.getMethod("addVariation", String.class, Block.class, int.class, int.class);
            getGroup = iface.getMethod("getGroup", String.class);
        } catch (Throwable t) {
            failure = "ICarvingRegistry 上没有 addVariation(String,Block,int,int)：" + t;
            log("[Structura] 凿子接入失败：%s", failure);
            return false;
        }

        int order = 0;
        int failed = 0;
        for (int i = 0; i < entries.size(); i++) {
            Object[] e = entries.get(i);
            Block block = (Block) e[0];
            int[] metas = (int[]) e[1];
            for (int k = 0; k < metas.length; k++) {
                int m = metas[k];
                try {
                    add.invoke(registry, group, block, Integer.valueOf(m), Integer.valueOf(order));
                    installed++;
                } catch (Throwable t) {
                    // 单个方块失败不该带走整组：把第一个原因记下来，其余继续
                    if (failed == 0) {
                        failure = "addVariation(" + block.getUnlocalizedName() + "/" + m + ") 失败：" + t;
                    }
                    failed++;
                }
                order += 10;
            }
        }

        int groupSize = -1;
        try {
            Object grp = getGroup.invoke(registry, group);
            if (grp != null) {
                Method variations = grp.getClass().getMethod("getVariations");
                Object list = variations.invoke(grp);
                groupSize = (list instanceof List) ? ((List<?>) list).size() : -1;
            }
        } catch (Throwable ignored) {
            // 只是自检，取不到不影响功能
        }

        log("[Structura] 凿子接入：组 %s 已登记 %d 档（自检读出 %d 档，失败 %d）",
                group, Integer.valueOf(installed), Integer.valueOf(groupSize), Integer.valueOf(failed));
        return installed > 0;
    }

    /**
     * 取 Chisel 的白色汉麻混凝土（{@code hempcrete}，meta 0）。
     *
     * <p><b>不能用 {@code ChiselBlocks.hempcrete}</b>：GTNH 分支里那个字段是
     * {@code public static final BlockCarvable hempcrete = null} —— 恒为 null 的
     * 遗留占位（真正的实例是 {@code Features} 里 new 出来后交给
     * {@code CarvableHelper.registerAll(block, "hempcrete")} 注册的）。踩过一次：
     * 反射拿到类、字段读出来是 null，配方就静默没了。
     *
     * <p>注册名是 {@code chisel:hempcrete}（owner 取活跃 mod，名就是 "hempcrete"）。
     * 再兜一层扫 {@code blockRegistry} 比 unlocalizedName —— 注册名拼法变了也不会断，
     * 因为 {@code registerBlock} 里 {@code func_149663_c("chisel." + name)} 是写死的。
     *
     * @return 没有凿子 / 找不到方块都返回 {@code null}，调用方跳过整条线
     */
    public static ItemStack hempStack() {
        try {
            Block b = cpw.mods.fml.common.registry.GameRegistry.findBlock("chisel", "hempcrete");
            if (b == null) {
                for (Object key : Block.blockRegistry.getKeys()) {
                    Object o = Block.blockRegistry.getObject(key);
                    if (o instanceof Block
                            && "chisel.hempcrete".equals(((Block) o).getUnlocalizedName())) {
                        b = (Block) o;
                        break;
                    }
                }
            }
            return b == null ? null : new ItemStack(b, 1, 0);
        } catch (Throwable ignored) {
            // 没装凿子 = 这个方块根本不存在
            return null;
        }
    }

    /** 日志本身绝不能让登记失败：{@code FMLLog} 在 FML 还没初始化时会抛 NPE（离线探针踩过）。 */
    private static void log(String fmt, Object... args) {
        try {
            FMLLog.info(fmt, args);
        } catch (Throwable ignored) {
            // 没有日志环境就算了，功能不受影响
        }
    }

    /**
     * 找 {@code ICarvingRegistry} 实例。三条路，按可靠性排：
     * 静态方法 → {@code CarvingUtils.chisel} 字段 → 实现类的 {@code Carving.chisel} 字段。
     */
    private static Object findRegistry() {
        try {
            Class<?> utils = Class.forName(API_UTILS);
            try {
                Object r = utils.getMethod("getChiselRegistry").invoke(null);
                if (r != null) {
                    return r;
                }
            } catch (Throwable ignored) {
                // 老版本只有字段、没有方法
            }
            Field f = utils.getField("chisel");
            Object r = f.get(null);
            if (r != null) {
                return r;
            }
        } catch (Throwable ignored) {
            // 没有这个类 = 不是 Chisel 2 系
        }
        try {
            Class<?> impl = Class.forName(IMPL_CARVING);
            return impl.getField("chisel").get(null);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
