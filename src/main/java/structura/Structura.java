package structura;

import java.util.ArrayList;
import java.util.List;

import cpw.mods.fml.common.FMLLog;
import cpw.mods.fml.common.Loader;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLInitializationEvent;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.common.registry.GameRegistry;
import cpw.mods.fml.relauncher.Side;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.chunk.Chunk;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.world.ChunkWatchEvent;

import structura.compat.ChiselCarving;
import structura.decor.DecorDiag;
import structura.decor.HandlerDecor;
import structura.decor.HandlerDecorSync;
import structura.decor.PacketDecorSync;
import structura.decor.HandlerFlood;
import structura.decor.HandlerCopy;
import structura.decor.HandlerMark;
import structura.decor.IDecorHost;
import structura.decor.PacketDecor;
import structura.decor.PacketFlood;
import structura.decor.PacketCopy;
import structura.decor.PacketMark;
import structura.decor.TileDecor;
import structura.node.BlockNode;
import structura.node.ItemBlockNode;
import structura.node.PacketNodeAsk;
import structura.node.PacketNodeCfg;
import structura.node.PacketNodeEdit;
import structura.node.PacketNodeInfo;
import structura.node.NodeSync;
import structura.node.PacketNodeSync;
import structura.node.RecipeNodeBatch;
import structura.node.RecipeNodeCopy;
import structura.node.TileNode;
import structura.frame.HandlerFramePlace;
import structura.frame.PacketFramePlace;
import structura.panel.BlockCustomPanel;
import structura.panel.ItemBlockCustomPanel;
import structura.panel.PacketPanelApply;
import structura.panel.PacketPanelSync;
import structura.panel.TileCustomPanel;

/**
 * Structura —— 纯建材向 Mod。
 * <p>
 * 设计取向：只做方块的"表面质感"，不做玩法。所有方块 64x 贴图 +
 * 自带 _n / _s，交给 Angelica 的 PBR 管线；自发光走 _s 的 alpha 通道。
 * <p>
 * 所有方块由一张静态表声明，顺序即创造栏顺序，也是验收探针的展示顺序。
 */
@Mod(modid = Structura.MODID, name = "Structura", version = Structura.VERSION,
        acceptedMinecraftVersions = "[1.7.10]",
        // 凿子是软前置：没有它也能启动（退回 1:1 合成），
        // 但"after:" 保证有它时我们的 init 排在它之后 —— CarvingUtils.chisel
        // 是在 Chisel 的静态初始化里赋值的，早于它调用只会拿到 null。
        //
        // AE2 同理：AEApi.instance() 的第一次触碰会把 AE2 那一整条静态初始化链
        // （Api → RegistryContainer → GrinderRecipeManager → AELog）拉起来，
        // 而它本应由 AE2 自己的 preInit 完成。排晚一点，方块注册和配方都不会
        // 在 AE2 半初始化时踩到它（0.76.1 就是在这里崩的）。
        dependencies = "after:chisel;after:appliedenergistics2")
public class Structura {

    public static final String MODID = "structura";
    /**
     * 版本号。这里必须是字面量 —— {@code @Mod(version = VERSION)} 要求编译期常量，
     * 改成从 manifest 读会直接编译不过。
     * <p>
     * 这是<b>唯一</b>要手改的地方：{@code buildi.sh} / {@code buildd.sh} 会把这个字符串
     * 与 {@code OUT_VER} 对照，不一致就直接中止构建；{@code mcmod.info} 里的 version
     * 字段由构建脚本按 {@code OUT_VER} 注入。0.23.0 就因为这里忘了改，
     * FML 日志一直报 0.15.2，排查时被骗过两次。
     */
    public static final String VERSION = "0.76.11-anchor-dev";
    private final structura.agent.AgentBridge agent = new structura.agent.AgentBridge();

    public static CreativeTabs TAB;

    /**
     * mod 实例。{@code openGui} 要它（Forge 按 mod 实例找 GUI handler），
     * 而本 mod 之前所有面板都是客户端直接 {@code displayGuiScreen}，没用到过。
     */
    @cpw.mods.fml.common.Mod.Instance(MODID)
    public static Structura instance;

    /** GUI id：定制装饰板（Container + GuiContainer）。 */
    public static final int GUI_CUSTOM_PANEL = 1;
    /** GUI id：无 AE 的装饰板合成台。 */
    public static final int GUI_FABRICATOR = 2;
    /** GUI id：AE 样板供应器。 */
    public static final int GUI_AE_PATTERNS = 3;

    /** 客户端改装饰 -> 服务端的唯一通道。服务端不主动发，数据同步走方块实体的描述包。 */
    public static SimpleNetworkWrapper NET;

    /** 框架方块。孪生体（点亮 7 级）在 preInit 里建，两实例共享同一批图标。 */
    public static BlockFrame FRAME;

    /** 节点桩：成组连线的小立柱。 */
    public static BlockNode NODE;

    /**
     * 构筑原坯：本模组唯一自带配方的基础块（0.73.0）。
     * 其余建材全部通过凿子从它凿出来，见 {@link #CARVABLE}。
     */
    public static BlockBase BASE;

    /**
     * 汉麻混凝土料坯（0.74.0）：白色汉麻混凝土 + 构筑原坯换来的中间料。
     * 它是汉麻组 {@code structura:hemp} 的 order 0，也只在凿子里存在。
     */
    public static BlockBase HEMP_BASE;

    /**
     * 汉麻装饰面的全部「造型 × 配色」（0.74.0 起，0.75.0 / 0.75.1 扩表）。
     *
     * <p>每个方块都是 <b>3 形态 × 4 朝向</b>（{@code meta = 形态*4 + 朝向}）= 12 档，
     * 而 meta 只有 0..15 —— <b>一个方块塞不下两种造型或两种配色</b>。
     * 所以这里每多一种造型/配色就多一个方块，靠这张表统一注册。
     *
     * <p>顺序 = 凿子组顺序 = 创造栏顺序：
     * 标准正色 → 标准反色 → 粗框正色 → 粗框反色 → 圆角正色 → 圆角反色。
     */
    public static final String[] HEMP_FACE_KEYS = {
            "hemp_face", "hemp_face_inv",
            "hemp_face_bold", "hemp_face_bold_inv",
            "hemp_face_round", "hemp_face_round_inv",
    };

    /** 按 {@link #HEMP_FACE_KEYS} 顺序登记出来的实例，凿子组按这个顺序铺。 */
    public static final List<BlockHempFace> HEMP_FACES = new ArrayList<BlockHempFace>();

    /**
     * 定制装饰板（0.76.0）：两格三角格各自贴一种材质，可单独勾发光。
     * <p>外观存在方块实体里（两格 × 方块名 + meta + 发光位，meta 装不下），
     * 所以它<b>不是</b> BlockB 家族 —— 那套的 metadata 语义是"变种"，
     * 而这里 metadata 恒为 0。
     */
    public static BlockCustomPanel CUSTOM_PANEL;

    /** 无 AE 时的装饰板合成台（0.76.0）：目标槽 + 两个原料槽，够料就出成品。 */
    public static Block FABRICATOR;

    /** AE 样板供应器（0.76.0）：3×9 标记格，接进 ME 网络后被标记的板子在终端里"可合成"。 */
    public static Block AE_PATTERNS;

    /** 自带转向扳手（没有 GT 的环境用；装了 GTNH 时 GT 的扳手也能转）。 */
    public static ItemWrench WRENCH;

    /**
     * 可凿清单，每项 {@code Object[]{Block, Integer 变体数}}。
     * <p>只收"已经定稿的整块建材"—— DEFS 里的立方体（含玻璃 / 灯板）、无缝大板、
     * 金箔、材质过渡。构建块 / 管路 / 金属框板 / 线脚 / 覆板暂时不入组：
     * 它们的几何还没定稿，混进来会让人以为"凿出来就长这样"。
     * <p>孪生「点亮」实例也不入组 —— 它是同一种材质的另一档亮度，
     * 由照明笔切换，放进凿子只会把清单撑成两倍。
     * <p>材质过渡（{@link BlockBlend}）也不入组：它的 8 档在物品形态共用
     * 同一张图标（{@code getIcon} 永远给 A 面），凿子里会变成 32 个长得一样的
     * 条目。等做出"按档位出图标"再收，或者以后单独给一条配方。
     */
    public static final List<Object[]> CARVABLE = new ArrayList<Object[]>();

    /** 注册顺序 = 展示顺序，探针按此摆墙。 */
    public static final List<Block> ALL = new ArrayList<Block>();
    public static final List<String> ALL_NAMES = new ArrayList<String>();

    /** 构建块（多层材质 + 几何 CTM），独立于 ALL，探针另开场次。 */
    public static final List<BlockShapeB> SHAPES = new ArrayList<BlockShapeB>();
    public static final List<String> SHAPE_NAMES = new ArrayList<String>();

    /** 管路 / 线缆（几何 CTM），独立成一套管网场景展示。 */
    public static final List<BlockCable> CABLES = new ArrayList<BlockCable>();
    public static final List<String> CABLE_NAMES = new ArrayList<String>();

    /** 金属框蜂窝板（两种框密度），独立成一面墙展示。 */
    public static final List<BlockPlate> PLATES = new ArrayList<BlockPlate>();
    public static final List<String> PLATE_NAMES = new ArrayList<String>();

    // ------------------------------------------------------------ 表定义
    private static final int ROCK = 0;
    private static final int IRON = 1;
    private static final int GLASS = 2;
    /** 半透明玻璃：走 translucent pass，albedo 的 alpha 生效 */
    private static final int GLASS_T = 3;

    /**
     * name        方块内部名（同时是语言文件 key 与贴图前缀）
     * texs        贴图名数组，length>1 即为 metadata 变种
     * mat         材质类别
     * hard/res    硬度 / 抗爆
     * random      放置时随机选变种
     * light       发光等级，-1 表示不发光
     * ctm         是否用四态连接纹理
     */
    private static final Object[][] DEFS = {
            // ---- 第 1 行：碳纤维 + 高光金属
            // 两张图：0 = 面板态（四面收边，孤立块用），1 = 无缝态（与同材质相连时用）
            {"carbon_fiber",      new String[]{"carbon_fiber_0", "carbon_fiber"},
                    ROCK, 3.0F, 12.0F, false, -1.0F, true},
            {"carbon_panel",      new String[]{"carbon_panel"},
                    ROCK, 3.0F, 12.0F, false, -1.0F, false},
            {"carbon_forged",     new String[]{"carbon_forged"},
                    ROCK, 3.0F, 12.0F, false, -1.0F, false},
            {"brushed_steel",     new String[]{"brushed_steel"},
                    IRON, 5.0F, 20.0F, false, -1.0F, false},
            {"polished_steel",    new String[]{"polished_steel"},
                    IRON, 5.0F, 20.0F, false, -1.0F, false},
            {"diamond_plate",     new String[]{"diamond_plate_0", "diamond_plate_1", "diamond_plate_2", "diamond_plate_3"},
                    IRON, 5.0F, 20.0F, true, -1.0F, false},
            {"copper_plate",      new String[]{"copper_plate"},
                    IRON, 4.5F, 18.0F, false, -1.0F, false},

            // ---- 第 2 行：金属质感
            {"rusted_steel",      new String[]{"rusted_steel"},
                    IRON, 4.0F, 15.0F, false, -1.0F, false},
            {"galvanized",        new String[]{"galvanized"},
                    IRON, 4.5F, 18.0F, false, -1.0F, false},
            {"brass_mesh",        new String[]{"brass_mesh"},
                    IRON, 4.0F, 16.0F, false, -1.0F, false},
            {"perforated_steel",  new String[]{"perforated_steel"},
                    IRON, 4.0F, 16.0F, false, -1.0F, false},
            {"anodized",          new String[]{"anodized"},
                    IRON, 4.5F, 18.0F, false, -1.0F, false},
            {"concrete",          new String[]{"concrete"},
                    ROCK, 2.5F, 8.0F, false, -1.0F, false},
            {"granite",           new String[]{"granite"},
                    ROCK, 3.0F, 10.0F, false, -1.0F, false},

            // ---- 第 3 行：石与玻璃
            {"basalt",            new String[]{"basalt"},
                    ROCK, 3.0F, 12.0F, false, -1.0F, false},
            {"marble",            new String[]{"marble"},
                    ROCK, 2.5F, 9.0F, false, -1.0F, false},
            {"asphalt",           new String[]{"asphalt"},
                    ROCK, 2.0F, 6.0F, false, -1.0F, false},
            {"glass_block",       new String[]{"glass_block"},
                    GLASS, 0.6F, 3.0F, false, -1.0F, false},
            {"frosted_glass",     new String[]{"frosted_glass"},
                    GLASS, 0.6F, 3.0F, false, -1.0F, false},
            {"grating",           new String[]{"grating"},
                    IRON, 4.0F, 16.0F, false, -1.0F, false},
            {"vent",              new String[]{"vent"},
                    IRON, 3.5F, 14.0F, false, -1.0F, false},

            // ---- 第 4 行：装饰与灯光
            {"warning_stripe",    new String[]{"warning_stripe"},
                    ROCK, 2.5F, 8.0F, false, -1.0F, false},
            {"hazard_plate",      new String[]{"hazard_plate"},
                    IRON, 4.5F, 18.0F, false, -1.0F, false},
            {"rivet_panel",       new String[]{"rivet_panel"},
                    IRON, 4.5F, 18.0F, false, -1.0F, false},
            {"tile_plate",        new String[]{"tile_plate"},
                    ROCK, 2.5F, 9.0F, false, -1.0F, false},
            {"brick_industrial",  new String[]{"brick_industrial"},
                    ROCK, 2.5F, 9.0F, false, -1.0F, false},
            {"neon_accent",       new String[]{"neon_accent"},
                    ROCK, 3.0F, 12.0F, false, 1.0F, false},
            {"light_panel",       new String[]{"light_panel"},
                    GLASS, 1.5F, 6.0F, false, 1.0F, false},

            // ---- 第 5 行：科幻玻璃（半透明 + 自带发光带）
            {"glass_diag_frame",  new String[]{"glass_diag_frame"},
                    GLASS_T, 0.8F, 4.0F, false, 0.30F, false},
            {"glass_solar",       new String[]{"glass_solar"},
                    GLASS_T, 0.9F, 5.0F, false, -1.0F, false},
            {"glass_reactor",     new String[]{"glass_reactor"},
                    GLASS_T, 3.0F, 14.0F, false, 0.45F, false},
            {"glass_cyber_neon",  new String[]{"glass_cyber_neon"},
                    GLASS_T, 0.8F, 4.0F, false, 0.90F, false},
            {"glass_dichroic",    new String[]{"glass_dichroic"},
                    GLASS_T, 0.8F, 4.0F, false, -1.0F, false},
            {"glass_frosted_neon", new String[]{"glass_frosted_neon"},
                    GLASS_T, 0.8F, 4.0F, false, 0.70F, false},
            {"glass_blueprint",   new String[]{"glass_blueprint"},
                    GLASS_T, 0.8F, 4.0F, false, 0.25F, false},
            {"glass_smoked",      new String[]{"glass_smoked"},
                    GLASS_T, 1.2F, 6.0F, false, -1.0F, false},

            // ---- 第 6 行：机甲装甲
            {"mech_armor_plate",  new String[]{"mech_armor_plate"},
                    IRON, 6.0F, 30.0F, false, -1.0F, false},
            {"mech_armor_segmented", new String[]{"mech_armor_segmented"},
                    IRON, 6.0F, 30.0F, false, -1.0F, false},
            {"mech_vent_core",    new String[]{"mech_vent_core"},
                    IRON, 5.0F, 24.0F, false, 0.55F, false},
            {"mech_camo",         new String[]{"mech_camo"},
                    IRON, 5.5F, 26.0F, false, -1.0F, false},
            {"mech_greeble",      new String[]{"mech_greeble"},
                    IRON, 5.0F, 24.0F, false, -1.0F, false},
            {"mech_hydraulic",    new String[]{"mech_hydraulic"},
                    IRON, 5.0F, 24.0F, false, -1.0F, false},

            // ---- 第 7 行：赛博朋克
            {"cyber_neon_wall",   new String[]{"cyber_neon_wall"},
                    IRON, 4.0F, 18.0F, false, 1.0F, false},
            {"cyber_circuit",     new String[]{"cyber_circuit"},
                    ROCK, 3.0F, 12.0F, false, 0.35F, false},
            {"cyber_scifi_panel", new String[]{"cyber_scifi_panel"},
                    IRON, 4.5F, 20.0F, false, 0.35F, false},
            {"cyber_cable",       new String[]{"cyber_cable"},
                    ROCK, 3.0F, 10.0F, false, 0.30F, false},
            {"cyber_graffiti",    new String[]{"cyber_graffiti"},
                    ROCK, 2.5F, 9.0F, false, -1.0F, false},
            {"cyber_grate_neon",  new String[]{"cyber_grate_neon"},
                    IRON, 4.0F, 16.0F, false, 0.85F, false},

            // ---- 第 8 行：实验室
            {"lab_tile",          new String[]{"lab_tile"},
                    ROCK, 2.5F, 9.0F, false, -1.0F, false},
            {"lab_wall_panel",    new String[]{"lab_wall_panel"},
                    ROCK, 3.0F, 10.0F, false, -1.0F, false},
            {"lab_cleanroom",     new String[]{"lab_cleanroom"},
                    ROCK, 3.0F, 10.0F, false, 0.15F, false},
            {"lab_floor_hazard",  new String[]{"lab_floor_hazard"},
                    ROCK, 2.5F, 9.0F, false, -1.0F, false},
            {"lab_biohazard",     new String[]{"lab_biohazard"},
                    ROCK, 2.5F, 9.0F, false, 0.25F, false},
            {"lab_cabinet",       new String[]{"lab_cabinet"},
                    IRON, 4.5F, 18.0F, false, -1.0F, false},

            // ---- 第 9 行：动态材质（.mcmeta 多帧）
            {"anim_energy_flow",  new String[]{"anim_energy_flow"},
                    IRON, 4.5F, 20.0F, false, 1.0F, false},
            {"anim_scanline",     new String[]{"anim_scanline"},
                    IRON, 3.0F, 12.0F, false, 0.60F, false},
            {"anim_plasma",       new String[]{"anim_plasma"},
                    IRON, 3.0F, 12.0F, false, 0.90F, false},
            {"anim_holo_ring",    new String[]{"anim_holo_ring"},
                    IRON, 3.0F, 12.0F, false, 0.75F, false},
            {"anim_dna",          new String[]{"anim_dna"},
                    IRON, 3.0F, 12.0F, false, 0.70F, false},
            {"anim_pulse_grid",   new String[]{"anim_pulse_grid"},
                    IRON, 4.0F, 16.0F, false, 0.85F, false},

            // ---- 第 10 行：黑色蜂窝（硬表面）
            {"honeycomb_black",   new String[]{"honeycomb_black"},
                    IRON, 5.0F, 22.0F, false, -1.0F, false},
            {"honeycomb_black_chrome", new String[]{"honeycomb_black_chrome"},
                    IRON, 5.0F, 22.0F, false, -1.0F, false},
            {"honeycomb_carbon",  new String[]{"honeycomb_carbon"},
                    IRON, 5.0F, 24.0F, false, -1.0F, false},
            {"honeycomb_black_glow", new String[]{"honeycomb_black_glow"},
                    IRON, 4.0F, 18.0F, false, 0.85F, false},
            {"honeycomb_black_ember", new String[]{"honeycomb_black_ember"},
                    IRON, 4.0F, 18.0F, false, 0.45F, false},
            {"honeycomb_black_deep", new String[]{"honeycomb_black_deep"},
                    IRON, 5.0F, 22.0F, false, 0.35F, false},
            {"honeycomb_hexcore", new String[]{"honeycomb_hexcore"},
                    IRON, 4.5F, 20.0F, false, -1.0F, false},
            {"honeycomb_brass",   new String[]{"honeycomb_brass"},
                    IRON, 4.5F, 20.0F, false, -1.0F, false},
            {"honeycomb_black_glass", new String[]{"honeycomb_black_glass"},
                    GLASS_T, 1.2F, 6.0F, false, 0.30F, false},
            {"honeycomb_black_wet", new String[]{"honeycomb_black_wet"},
                    IRON, 5.0F, 22.0F, false, -1.0F, false},
            {"honeycomb_black_alert", new String[]{"honeycomb_black_alert"},
                    IRON, 5.0F, 22.0F, false, -1.0F, false},
            {"honeycomb_black_grille", new String[]{"honeycomb_black_grille"},
                    IRON, 4.5F, 20.0F, false, -1.0F, false},
    };

    /**
     * 构建块材质表。
     * name   方块名后缀（语言键 {@code tile.structura.shape_<name>.<shape>}）
     * tex    体材质贴图前缀，边框/压条由同名 _edge / _in 提供
     * kind   ROCK / IRON
     */
    private static final Object[][] SHAPE_DEFS = {
            {"brushed_steel", "brushed_steel", IRON, 5.0F, 20.0F},
            {"concrete",      "concrete",      ROCK, 2.5F, 8.0F},
            {"carbon_panel",  "carbon_panel",  ROCK, 3.0F, 12.0F},
            {"marble",        "marble",        ROCK, 2.5F, 9.0F},
    };

    /**
     * 管路 / 线缆表。
     * name   同时是语言键与贴图前缀（另有 _cap 封头图）
     * light  自发光等级，-1 不发光
     */
    private static final Object[][] CABLE_DEFS = {
            // 前六种是"实体管"：能看出材质，靠 PBR 出金属感
            {"cable_power",          0.50F},
            {"cable_hv",             0.30F},
            {"cable_data",           0.60F},
            {"cable_fluid",         -1.00F},
            {"cable_coolant",        0.40F},
            {"cable_hazard",         0.15F},
            // 后六种是"能量管"：多帧动画，脉冲沿管流动
            {"conduit_pulse_cyan",   1.00F},
            {"conduit_pulse_amber",  0.90F},
            {"conduit_pulse_magenta", 1.00F},
            {"conduit_plasma",       1.00F},
            {"conduit_data_stream",  0.80F},
            {"conduit_flux",         0.90F},
    };

    /**
     * 金属框蜂窝板表。
     * name  方块内部名（同时是语言键）
     * tex   板面贴图前缀，边框统一用 BlockPlate.FRAME_TEX
     * grid  true = 每格都画框；false = 几何 CTM，只在外轮廓画框
     */
    private static final Object[][] PLATE_DEFS = {
            {"plate_honeycomb_grid", "plate_cell", Boolean.TRUE},
            {"plate_honeycomb_ctm",  "plate_cell", Boolean.FALSE},
            // 细花：板面换成 128px、每面 9x10 个六边形（粗版是 64px / 4x6）。
            // 几何与渲染器完全复用，只换贴图前缀，所以框的位置、宽度、倒角都一样。
            {"plate_honeycomb_fine_grid", "plate_cell_fine", Boolean.TRUE},
            {"plate_honeycomb_fine_ctm",  "plate_cell_fine", Boolean.FALSE},
            // 菱形三面体（等轴测立方体）：六边形从格心引三条棱切成三个菱形，
            // 仍复用同一套框几何，只换板面。
            {"plate_cube_grid", "plate_cube", Boolean.TRUE},
            {"plate_cube_ctm",  "plate_cube", Boolean.FALSE},
    };

    /**
     * 无缝大板表。
     * name 同时是语言键与贴图前缀；贴图是 256×256，铺在 4×4 格上。
     * metal 决定音效与材质类别；light 是该材质本体是否已经发光。
     */
    private static final Object[][] PANEL_DEFS = {
            {"panel_marble",   IRON, 4.0F, 18.0F, -1.0F},
            {"panel_concrete", ROCK, 3.0F, 12.0F, -1.0F},
            {"panel_steel",    IRON, 5.0F, 20.0F, -1.0F},
            // 灯箱：整块柔光面，做实验室吊顶用。1.0 是满亮
            {"panel_lightbox", IRON, 1.5F, 6.0F, 1.0F},
    };

    /**
     * 褶皱金箔表（0.18.1）。与 {@link #PANEL_DEFS} 同一条路：<b>一张整图 + 坐标取象限</b>。
     *
     * <h3>为什么回到"一张图"</h3>
     * 相邻两格必须用同一张图，否则褶皱在格边硬断。而墙面是连通的，这条要求会沿任意路径
     * 一路传遍整个连通面 —— 也就是说<b>只要存在第二种变体，就一定有某处是两张图拼的</b>。
     * 0.17.0 按世界坐标 /2 归组，骑在组界上的 2×2 会裂成两张图（"有些地方放 4 块就不连续"）；
     * 0.18.0 改成按放置顺序 + 26 邻居归组 + 撞位判满，单独摆的 2×2 能全连续，但离线模拟
     * 显示 6×6 的墙仍分出 5 组、相邻 7 处象限重复。根因就是"换图 = 换图"。
     *
     * <p>所以只留一种变体，象限由 {@code mod(世界坐标, gx)} 决定：任意位置、任意顺序、
     * 任意形状都连续。代价是固定 8 格周期（512px），这也是图开到 8×8 的原因 ——
     * 4 格周期在 10×6 的墙上还看得出同一块花纹又出现了。
     *
     * <p>name 注册名后缀 / 语言键；kind 决定材质类别与音效；gx/gz 是整图跨几格。
     */
    private static final Object[][] FOIL_DEFS = {
            {"gold_foil", new String[]{"gold_foil"}, IRON, 4.0F, 16.0F, 8, 8},
    };

    /** 线脚四种形状的名字（同时是语言键与注册名后缀）。 */
    private static final String[] TRIM_NAMES = {"base", "crown", "strip", "corner"};

    /**
     * 覆板 / 地面标线表。
     * name  注册名后缀；tex 贴图前缀
     * 第一条是通用覆板（可内嵌任意方块），其余四条自带图案，直接铺地就是标线。
     */
    private static final Object[][] FACADE_DEFS = {
            {"facade",       "facade_blank"},
            {"decal_arrow",  "decal_arrow"},
            {"decal_hazard", "decal_hazard"},
            {"decal_zone",   "decal_zone"},
            {"decal_number", "decal_number"},
    };

    /**
     * 材质过渡表：一对材质铸造一个方块，metadata 只表示过渡档位 0..7。
     * 加新搭配就在这张表里加一行 —— 不需要新的类、不需要方块实体。
     */
    private static final Object[][] BLEND_DEFS = {
            {"blend_concrete_steel", "concrete",     "brushed_steel", IRON},
            {"blend_marble_concrete", "marble",      "concrete",      ROCK},
            {"blend_carbon_steel",   "carbon_panel", "brushed_steel", IRON},
            {"blend_rusted_steel",   "rusted_steel", "polished_steel", IRON},
    };

    /** 记一个可凿方块。变体数取"物品能表示的档数"，不是贴图张数（过渡块两者不同）。 */
    private static void addCarvable(Block block, int metas) {
        CARVABLE.add(new Object[]{block, Integer.valueOf(metas)});
    }

    /** 建建材方块。孪生体要用同一套参数再建一个，所以抽成方法免得两处走样。 */
    private static BlockB makeBlock(String uname, String[] texs, int matKind, Material mat,
                                    float hard, float res, boolean metalSound,
                                    boolean random, boolean ctm) {
        if (matKind == GLASS_T) {
            return new BlockGlassB(uname, texs, hard, res);
        }
        if (ctm) {
            return new BlockCTM(uname, texs, mat, hard, res, metalSound);
        }
        return new BlockB(uname, texs, mat, hard, res, metalSound, random);
    }

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        TAB = CreativeTabs.tabBlock;
        DecorDiag.log("### preInit " + VERSION + " diag=" + DecorDiag.ON);

        // 装饰数据挂在方块实体上（颜色要 24 bit，metadata 装不下）
        GameRegistry.registerTileEntity(TileDecor.class, MODID + "_decor");
        GameRegistry.registerTileEntity(TileNode.class, MODID + "_node");
        NET = new SimpleNetworkWrapper(MODID);
        NET.registerMessage(HandlerDecor.class, PacketDecor.class, 0, Side.SERVER);
        NET.registerMessage(HandlerFramePlace.class, PacketFramePlace.class, 1, Side.SERVER);
        NET.registerMessage(HandlerFlood.class, PacketFlood.class, 2, Side.SERVER);
        NET.registerMessage(HandlerMark.class, PacketMark.class, 3, Side.SERVER);
        NET.registerMessage(HandlerCopy.class, PacketCopy.class, 4, Side.SERVER);
        // 服务端 -> 客户端：装饰数据。原版 S35 这条路在 Angelica 接管区块后断掉了，
        // 详见 PacketDecorSync 的类注释（0.37.0 的端到端验收有完整证据）。
        NET.registerMessage(HandlerDecorSync.class, PacketDecorSync.class, 5, Side.CLIENT);
        // ---- 节点桩：组快照（S->C）与整组属性（C->S）----
        NET.registerMessage(PacketNodeSync.Handler.class, PacketNodeSync.class, 6, Side.CLIENT);
        NET.registerMessage(PacketNodeCfg.Handler.class, PacketNodeCfg.class, 7, Side.SERVER);
        NET.registerMessage(PacketNodeAsk.Handler.class, PacketNodeAsk.class, 8, Side.SERVER);
        NET.registerMessage(PacketNodeInfo.Handler.class, PacketNodeInfo.class, 9, Side.CLIENT);
        NET.registerMessage(PacketNodeEdit.Handler.class, PacketNodeEdit.class, 10, Side.SERVER);
        // ---- 定制装饰板（0.76.0）：写入/清空（C->S）+ 整块外观快照（S->C）----
        NET.registerMessage(PacketPanelApply.Handler.class, PacketPanelApply.class, 11, Side.SERVER);
        NET.registerMessage(PacketPanelSync.Handler.class, PacketPanelSync.class, 12, Side.CLIENT);
        // 三个新方块面板都是 Container/GuiContainer，第一次用 Forge 的 openGui 通道
        cpw.mods.fml.common.network.NetworkRegistry.INSTANCE.registerGuiHandler(
                instance, new structura.panel.GuiHandler());
        for (Object[] d : DEFS) {
            String name = (String) d[0];
            String[] texs = (String[]) d[1];
            int matKind = (Integer) d[2];
            float hard = (Float) d[3];
            float res = (Float) d[4];
            boolean random = (Boolean) d[5];
            float light = (Float) d[6];
            boolean ctm = (Boolean) d[7];

            Material mat = matKind == IRON ? Material.iron
                    : (matKind == GLASS || matKind == GLASS_T ? Material.glass : Material.rock);
            boolean metalSound = matKind == IRON;

            BlockB b = makeBlock(MODID + "." + name, texs, matKind, mat, hard, res, metalSound, random, ctm);
            if (light >= 0.0F) {
                b.withLight(light);
            }
            GameRegistry.registerBlock(b, ItemBlockB.class, MODID + "_" + name);

            // 可点亮的孪生体：1.7.10 的光照是方块实例字段，拿不到 metadata，
            // 所以"照亮环境"只能靠换一个 lightValue 不同的实例。两个实例注册名不同、
            // 显示名相同，共享同一批图标（图集里还是同一张图）。
            // 本来就比 7 级亮的材质不建孪生体 —— 切过去只会更暗，没意义。
            boolean canLight = !(b instanceof BlockCTM) && (light < 0.0F || light * 15.0F <= BlockB.GLOW_LIGHT);
            if (canLight) {
                BlockB lit = makeBlock(MODID + "." + name, texs, matKind, mat, hard, res, metalSound, random, ctm);
                lit.setCreativeTab(null);
                lit.setLitTwin(true);
                lit.setTwin(b);
                b.setTwin(lit);
                lit.withLight(Math.max(light < 0.0F ? 0.0F : light, BlockB.GLOW_LIGHT / 15.0F));
                GameRegistry.registerBlock(lit, ItemBlockB.class, MODID + "_" + name + "_lit");
            }

            ALL.add(b);
            ALL_NAMES.add(name);
            addCarvable(b, b.itemVariants());
        }

        // ---- 构筑原坯：唯一写配方的基础块，其余全靠凿子凿出来（0.73.0）----
        // 放在 DEFS 循环之后：它是"底料"，在创造栏里排在 76 种建材后面，
        // 不打断原来按材质分行的顺序（探针摆墙也沿用这个顺序）。
        BASE = new BlockBase(MODID + ".base_blank");
        GameRegistry.registerBlock(BASE, ItemBlockBase.class, MODID + "_base_blank");
        ALL.add(BASE);
        ALL_NAMES.add("base_blank");
        // 插到队首：order 0 = 凿子 GUI 第一页第一格，世界左键循环也从它开始。
        // （addCarvable 是追加，放在这里会把原坯排到 80 多档之后。）
        CARVABLE.add(0, new Object[]{BASE, Integer.valueOf(1)});

        // ---- 汉麻混凝土装饰线（0.74.0）----
        // 汉麻混凝土是 Chisel 自带方块，block+meta 已经归在 chisel 的 hempcrete 组里，
        // 硬抢会把那 16 色从原组抹掉。所以隔一层料坯：玩家用 白色汉麻混凝土 + 原坯
        // 换到 HEMP_BASE，它才是新组 structura:hemp 的 order 0。
        HEMP_BASE = new BlockBase(MODID + ".hemp_base", "hemp_base");
        GameRegistry.registerBlock(HEMP_BASE, ItemBlockBase.class, MODID + "_hemp_base");
        ALL.add(HEMP_BASE);
        ALL_NAMES.add("hemp_base");

        // 一套配色/造型一个方块（12 档占满 meta，见 HEMP_FACE_KEYS 的说明）。
        // 贴图前缀与语言键前缀都用同一个 key：hemp_face_round → hemp_face_round_out…
        for (String key : HEMP_FACE_KEYS) {
            BlockHempFace b = new BlockHempFace(MODID + "." + key, key, key);
            GameRegistry.registerBlock(b, ItemBlockHempFace.class, MODID + "_" + key);
            ALL.add(b);
            ALL_NAMES.add(key);
            HEMP_FACES.add(b);
        }

        WRENCH = new ItemWrench();
        GameRegistry.registerItem(WRENCH, MODID + "_wrench");

        // ---- 定制装饰板（0.76.0）----
        // 外观在方块实体里（两格材质 × 方块名 + meta + 发光位），所以它必须挂 TE。
        // 这一个方块也是"发光版材质图标"的登记口（见 BlockCustomPanel#registerBlockIcons）。
        GameRegistry.registerTileEntity(TileCustomPanel.class, MODID + "_custom_panel");
        CUSTOM_PANEL = new BlockCustomPanel();
        GameRegistry.registerBlock(CUSTOM_PANEL, ItemBlockCustomPanel.class, MODID + "_custom_panel");
        ALL.add(CUSTOM_PANEL);
        ALL_NAMES.add("custom_panel");

        // ---- 装饰板合成台（0.76.0）：无 AE 时的自动化 ----
        GameRegistry.registerTileEntity(structura.auto.TilePanelFabricator.class,
                MODID + "_panel_fabricator");
        FABRICATOR = new structura.auto.BlockPanelFabricator();
        GameRegistry.registerBlock(FABRICATOR, MODID + "_panel_fabricator");
        ALL.add(FABRICATOR);
        ALL_NAMES.add("panel_fabricator");

        // ---- AE 样板供应器（0.76.0）：整个 compat/ae2 包都靠反射加载 ----
        // 没有 AE2 的整合包里，直接 import 就会在类加载阶段 NoClassDefFoundError，
        // 而这个包挂的是方块 + 方块实体（GameRegistry 会去摸）。所以这里只给一个字符串。
        if (Loader.isModLoaded("appliedenergistics2")) {
            try {
                Class.forName("structura.compat.ae2.Ae2Init").getMethod("init").invoke(null);
            } catch (Throwable t) {
                FMLLog.info("[Structura] AE2 兼容初始化失败（已跳过）：" + t);
            }
        } else {
            FMLLog.info("[Structura] 没装 AE2（appliedenergistics2）：跳过样板供应器");
        }

        // ---- 构建块：每种材质一套四形状，贴图复用同名的体材质 ----
        for (Object[] d : SHAPE_DEFS) {
            String name = (String) d[0];
            String tex = (String) d[1];
            int kind = (Integer) d[2];
            float hard = (Float) d[3];
            float res = (Float) d[4];
            Material mat = kind == IRON ? Material.iron : Material.rock;
            BlockShapeB b = new BlockShapeB(MODID + ".shape_" + name, tex, mat, hard, res);
            GameRegistry.registerBlock(b, ItemBlockShape.class, MODID + "_shape_" + name);
            SHAPES.add(b);
            SHAPE_NAMES.add(name);
        }

        // ---- 管路 / 线缆：几何 CTM，六邻接现算 ----
        for (Object[] d : CABLE_DEFS) {
            String name = (String) d[0];
            float light = (Float) d[1];
            BlockCable b = new BlockCable(MODID + "." + name, name, Material.iron, 2.5F, 14.0F,
                    name.startsWith("conduit_"));
            if (light >= 0.0F) {
                b.withLight(light);
            }
            GameRegistry.registerBlock(b, MODID + "_" + name);
            CABLES.add(b);
            CABLE_NAMES.add(name);
        }

        // ---- 金属框蜂窝板：两种框密度，共用一张板面与一条型材 ----
        for (Object[] d : PLATE_DEFS) {
            String name = (String) d[0];
            String tex = (String) d[1];
            boolean grid = (Boolean) d[2];
            BlockPlate b = new BlockPlate(MODID + "." + name, tex, grid);
            GameRegistry.registerBlock(b, MODID + "_" + name);
            PLATES.add(b);
            PLATE_NAMES.add(name);
        }

        // ---- 框架方块：容器，里面装别的 mod 的方块外观 ----
        // 建两个实例（普通 / 点亮）是为了复用"照亮环境"那套孪生机制，
        // 和上面 80 多个建材方块完全一样 —— 框架不需要自己一套光照逻辑。
        FRAME = new BlockFrame(MODID + ".frame");
        BlockFrame frameLit = new BlockFrame(MODID + ".frame");
        frameLit.setCreativeTab(null);
        frameLit.setLitTwin(true);
        frameLit.setTwin(FRAME);
        FRAME.setTwin(frameLit);
        frameLit.withLight(BlockB.GLOW_LIGHT / 15.0F);
        GameRegistry.registerBlock(FRAME, ItemBlockFrame.class, MODID + "_frame");
        GameRegistry.registerBlock(frameLit, ItemBlockFrame.class, MODID + "_frame_lit");

        // ---- 无缝大板：一张 4×4 跨格贴图 ----
        for (Object[] d : PANEL_DEFS) {
            String name = (String) d[0];
            int kind = (Integer) d[1];
            float hard = (Float) d[2];
            float res = (Float) d[3];
            float light = (Float) d[4];
            Material mat = kind == IRON ? Material.iron : Material.rock;
            BlockPanel p = new BlockPanel(MODID + "." + name, new String[]{name},
                    mat, hard, res, kind == IRON);
            if (light >= 0.0F) {
                p.withLight(light);
            }
            GameRegistry.registerBlock(p, MODID + "_" + name);
            ALL.add(p);
            ALL_NAMES.add(name);
            addCarvable(p, 1);
        }

        // ---- 褶皱金箔：跨 GW×GH 格连续，变体由组坐标哈希挑 ----
        for (Object[] d : FOIL_DEFS) {
            String name = (String) d[0];
            String[] texs = (String[]) d[1];
            int kind = (Integer) d[2];
            float hard = (Float) d[3];
            float res = (Float) d[4];
            int gx = (Integer) d[5];
            int gz = (Integer) d[6];
            Material mat = kind == IRON ? Material.iron : Material.rock;
            BlockPanel p = new BlockPanel(MODID + "." + name, texs, mat, hard, res,
                    kind == IRON, gx, gz);
            GameRegistry.registerBlock(p, MODID + "_" + name);
            ALL.add(p);
            ALL_NAMES.add(name);
            addCarvable(p, 1);
        }

        // ---- 线脚：四种形状，共用一张中性型材图，颜色全靠调色台 ----
        for (int i = 0; i < TRIM_NAMES.length; i++) {
            BlockTrim t = new BlockTrim(MODID + ".trim_" + TRIM_NAMES[i], i);
            GameRegistry.registerBlock(t, MODID + "_trim_" + TRIM_NAMES[i]);
            ALL.add(t);
            ALL_NAMES.add("trim_" + TRIM_NAMES[i]);
        }
        // 灯管：压条的形状 + 自发光型材。几何完全复用，只是自带满亮
        BlockTrim lamp = new BlockTrim(MODID + ".trim_light", BlockTrim.SHAPE_STRIP, "trim_lamp");
        lamp.withLight(1.0F);
        GameRegistry.registerBlock(lamp, MODID + "_trim_light");
        ALL.add(lamp);
        ALL_NAMES.add("trim_light");

        // ---- 表面覆板 / 地面标线：同一套薄片，有内嵌材质就画材质，没有就画自己的图案 ----
        for (Object[] d : FACADE_DEFS) {
            String name = (String) d[0];
            String tex = (String) d[1];
            BlockFacade f = new BlockFacade(MODID + "." + name, tex);
            GameRegistry.registerBlock(f, ItemBlockFacade.class, MODID + "_" + name);
            ALL.add(f);
            ALL_NAMES.add(name);
        }

        // ---- 材质过渡：一对材质一个方块，metadata 只表示档位 ----
        for (Object[] d : BLEND_DEFS) {
            String name = (String) d[0];
            String texA = (String) d[1];
            String texB = (String) d[2];
            int kind = (Integer) d[3];
            Material mat = kind == IRON ? Material.iron : Material.rock;
            BlockBlend bl = new BlockBlend(MODID + "." + name, texA, texB,
                    mat, 4.0F, 16.0F, kind == IRON);
            // 物品必须走 ItemBlockBlend：创造栏列的是 8 个过渡档，默认 ItemBlock 的
            // getMetadata 恒返回 0，挑到第 5 档放下去还是第 0 档（见 ItemBlockBlend）。
            GameRegistry.registerBlock(bl, ItemBlockBlend.class, MODID + "_" + name);
            ALL.add(bl);
            ALL_NAMES.add(name);
        }

        // ---- 节点桩：成组的小立柱，自动拉警戒线 ----
        NODE = new BlockNode();
        NODE.setCreativeTab(TAB);
        GameRegistry.registerBlock(NODE, ItemBlockNode.class, "node_post");

        // ---- 工具：边缘光笔（切换装饰方块的发光样式 / 照亮）----
        GameRegistry.registerItem(new ItemLightWand("light_wand"), "light_wand");
        // ---- 工具：标线笔（给方块表面加线框，CTM / 单方块 / 手动三种模式）----
        GameRegistry.registerItem(new ItemMarkWand("mark_wand"), "mark_wand");
        // ---- 工具：配置复制笔（复制一格的装饰配置，按单格/对角平面/对角立方体刷出去）----
        GameRegistry.registerItem(new ItemCopyWand("copy_wand"), "copy_wand");

        // Append only. Old saves must keep their original block registration order.
        Block anchor = new structura.agent.AnchorBlock(agent);
        GameRegistry.registerBlock(anchor, structura.agent.AnchorBlock.Item.class, MODID + "_agent_anchor");
        GameRegistry.addShapelessRecipe(new net.minecraft.item.ItemStack(anchor, 2),
                BASE, BASE, net.minecraft.init.Items.compass, net.minecraft.init.Items.redstone);
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(agent);

        if (event.getSide() == Side.CLIENT) {
            StructuraClient.init();
        }
    }

    @Mod.EventHandler
    public void serverStarting(cpw.mods.fml.common.event.FMLServerStartingEvent event) {
        event.registerServerCommand(new structura.agent.CommandAgentAccept(agent));
    }

    @Mod.EventHandler
    public void stopAgent(cpw.mods.fml.common.event.FMLServerStoppingEvent event) {
        agent.close();
    }

    /**
     * 原坯经济（0.73.0）：一条便宜配方 + 一个凿子组。
     *
     * <p>只给"构筑原坯"写配方，其余 80 多档建材通过凿子从它换出来 —— 这样
     * 配方表只有一条，新增材质也不用再补配方，新材质只要追加到
     * {@link #CARVABLE} 就自动进凿子清单。
     *
     * <p>为什么不把配方写成矿辞（{@code "sand"} / {@code "gravel"}）：
     * GTNH 里这两个矿辞底下挂着十几种粉和碎块，配方界面会变成一长串
     * "看起来都行、实际只有一个能用"的条目；原版的沙/砾/粘土球反而最直观。
     */
    private void registerBaseEconomy() {
        GameRegistry.addRecipe(new net.minecraft.item.ItemStack(BASE, 16),
                "SGS", "GCG", "SGS",
                'S', net.minecraft.init.Blocks.sand,
                'G', net.minecraft.init.Blocks.gravel,
                'C', net.minecraft.init.Items.clay_ball);

        boolean carved = false;
        if (Loader.isModLoaded("chisel")) {
            carved = ChiselCarving.install(CARVABLE);
        } else {
            FMLLog.info("[Structura] 没装凿子（chisel）：跳过可凿组登记");
        }
        if (!carved) {
            registerFallbackRecipes();
        }
    }

    /**
     * 汉麻装饰线（0.74.0）：一条料坯配方 + 第二个凿子组 {@code structura:hemp}。
     *
     * <p>原料是 Chisel 自带的白色汉麻混凝土（{@code ChiselBlocks.hempcrete} meta 0）。
     * 拿不到（没装凿子 / 字段改名）就整条线跳过 —— 汉麻混凝土本身就不存在，
     * 无中生有地给个配方反而会让玩家做出"没有原料也能合成"的怪东西。
     *
     * <p>1 : 2 的理由：原坯本身是 16 个/次、汉麻也不贵，1:1 会让玩家觉得"混一下
     * 白干活"；1:2 让这一步有正收益，又不至于让料坯变成白送。
     */
    private void registerHempEconomy() {
        net.minecraft.item.ItemStack white = ChiselCarving.hempStack();
        if (white == null) {
            FMLLog.info("[Structura] 没找到汉麻混凝土（chisel 未装或字段改名）：跳过汉麻线");
            return;
        }
        GameRegistry.addShapelessRecipe(new net.minecraft.item.ItemStack(HEMP_BASE, 2),
                white, new net.minecraft.item.ItemStack(BASE, 1, 0));

        if (!Loader.isModLoaded("chisel")) {
            return;
        }
        List<Object[]> entries = new ArrayList<Object[]>();
        entries.add(new Object[]{HEMP_BASE, new int[]{0}});
        for (BlockHempFace face : HEMP_FACES) {
            for (int v = 0; v < BlockHempFace.VARIANTS; v++) {
                // 只登记朝向 0（meta = 形态*4）：凿子的变体匹配是精确 block+meta，
                // 朝向 1/2/3 登记进去只会在 GUI 里变成三倍重复条目。
                entries.add(new Object[]{face, new int[]{BlockHempFace.metaOf(v, 0)}});
            }
        }
        ChiselCarving.installMetas(ChiselCarving.GROUP_HEMP, entries);

        // 自带扳手进通用矿辞，认矿辞的其它 Mod 扳手也能转
        net.minecraftforge.oredict.OreDictionary.registerOre("craftingToolWrench", WRENCH);
    }

    /**
     * 装饰板线（0.76.0）：空白定制板 + 无 AE 的合成台。
     *
     * <p>空板只是一层"三角对分的壳"，材质全靠 GUI 灌进去，所以配方给得便宜 ——
     * 玩家要反复试配色，材料贵了他做两块就不想动了。1 原坯 + 1 玻璃出 4 块：
     * 四块正好够铺一格地板看效果，又不至于白送到满地乱丢。
     *
     * <p>合成台落在"原坯 + 两个活塞 + 铁 + 红石"这个价位：它是纯装饰产线，
     * 不该跟真正的机器抢 GT 的铁。GTNH 里活塞本身要铁 + 木板 + 圆石，
     * 已经替我们压住了下限。
     *
     * <p>AE 版的配方在 {@code compat/ae2/Ae2Init} 里 —— 在这里引用 AE 材料会让
     * 没装 AE 的整合包在类加载阶段就炸（本类是最先被摸的那个）。
     */
    private void registerPanelEconomy() {
        GameRegistry.addShapelessRecipe(new net.minecraft.item.ItemStack(CUSTOM_PANEL, 4),
                new net.minecraft.item.ItemStack(BASE, 1, 0),
                new net.minecraft.item.ItemStack(net.minecraft.init.Blocks.glass, 1));
        GameRegistry.addRecipe(new net.minecraft.item.ItemStack(FABRICATOR, 1),
                "IRI", "PBP", "IRI",
                'I', net.minecraft.init.Items.iron_ingot,
                'R', net.minecraft.init.Items.redstone,
                'P', net.minecraft.init.Blocks.piston,
                'B', new net.minecraft.item.ItemStack(BASE, 1, 0));
    }

    /**
     * 没有凿子（或凿子 API 对不上）时的退化路径：1 原坯 → 1 档建材。
     *
     * <p>只在这种情况下注册 —— 有凿子时这些 1:1 合成会把 NEI 的合成表刷出
     * 一百多条同输入配方，玩家反而找不到凿子那条正路。没有凿子时它们是
     * 仅有的获取方式，宁可难看也不能让内容变成死物。
     */
    private void registerFallbackRecipes() {
        int n = 0;
        for (Object[] e : CARVABLE) {
            Block b = (Block) e[0];
            if (b == BASE) {
                continue;
            }
            int metas = ((Integer) e[1]).intValue();
            for (int m = 0; m < metas; m++) {
                GameRegistry.addShapelessRecipe(new net.minecraft.item.ItemStack(b, 1, m),
                        new net.minecraft.item.ItemStack(BASE, 1, 0));
                n++;
            }
        }
        FMLLog.info("[Structura] 凿子不可用，已登记 %d 条 1:1 兜底合成（原坯 -> 建材）", n);
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        registerBaseEconomy();
        registerHempEconomy();
        registerPanelEconomy();
        // 首批 64 个节点桩 —— 随机组号由 IRecipe 现生成，不能用原版有序配方
        net.minecraft.item.crafting.CraftingManager.getInstance().getRecipeList()
                .add(new RecipeNodeBatch(new net.minecraft.item.ItemStack(NODE)));
        // 补货：1 节点 + 2 铁 -> 8 个同组号。必须在首批之后注册（有序配方先匹配）
        net.minecraft.item.crafting.CraftingManager.getInstance().getRecipeList()
                .add(new RecipeNodeCopy(new net.minecraft.item.ItemStack(NODE)));
        // 区块跟踪事件 —— 0.33.0 的"重进世界不丢装饰"就靠它和
        // TileDecor#updateEntity 里那段自举配合，见 onChunkWatch。
        MinecraftForge.EVENT_BUS.register(this);

        // ---- AE2 配方：必须等到 init 才能碰 AEApi（0.76.1 的崩溃）----
        // preInit 阶段碰 AEApi.instance() 会把 AE2 的静态初始化链提前拉起来，
        // 那时 AELog 还没就绪 → NPE → AE2 被打成 UCE，整包起不来。
        // FML 保证所有 mod 的 preInit 跑完才有 init，所以这里一定安全。
        if (Loader.isModLoaded("appliedenergistics2")) {
            try {
                Class.forName("structura.compat.ae2.Ae2Init").getMethod("initRecipes").invoke(null);
            } catch (Throwable t) {
                FMLLog.info("[Structura] AE2 配方登记失败（已跳过）：" + t);
            }
        }
    }

    /**
     * 玩家开始"看到"一个区块时，把里面所有装饰方块的数据<b>补发一遍</b>（0.33.0）。
     *
     * <p><b>为什么必须在这里补。</b>1.7.10 里方块实体的数据只有一条路能到客户端：
     * {@code getDescriptionPacket} 被 {@code markBlockForUpdate} 触发，再由
     * {@code PlayerManager} 发给正在跟踪该区块的玩家。而<b>区块从存档读出来、
     * 或者玩家从远处走近一个早已加载的区块时，没有任何事件会去调
     * markBlockForUpdate</b>。
     *
     * <p>原版对此无所谓 —— 原版的箱子之类本来就只在"被打开"时改数据。
     * 但我们这里的数据是<b>常驻的装饰</b>（颜色/印记/标线），渲染全靠客户端
     * 手里那份副本；副本是空的，画面就是"什么都没刷"。用户看到的现象正是
     * "加了印记，退出存档重进就没了"—— 而存档里 {@code e} 键一直都在。
     *
     * <p>Angelica 2.2.43 还会把这件事放大：它的 {@code MixinChunk.fillChunk}
     * 在客户端收到区块后自己造一个<b>全新空实体</b>（{@code createTileEntity}），
     * 然后 {@code AwaitingDescriptor.begin} 等描述包，100 tick 等不到就把
     * {@code TileDecor} 整个类拉黑、以后连等都不等。日志里那句
     * {@code declares getDescriptionPacket() but never sent one} 就是它。
     */
    @SubscribeEvent
    public void onChunkWatch(ChunkWatchEvent.Watch e) {
        if (e.player == null || e.player.worldObj == null || e.player.worldObj.isRemote) {
            return;
        }
        Chunk chunk = e.player.worldObj.getChunkFromChunkCoords(e.chunk.chunkXPos, e.chunk.chunkZPos);
        if (chunk == null) {
            return;
        }
        int seen = 0;
        int sent = 0;
        // 直接遍历 chunk 的实体表：一块 16×16×256 里最多也就几十个，比扫全方块便宜得多
        for (Object o : chunk.chunkTileEntityMap.values()) {
            if (!(o instanceof TileEntity)) {
                continue;
            }
            TileEntity te = (TileEntity) o;
            if (te.isInvalid()) {
                continue;
            }
            // 节点桩不走装饰那套接口：它有自己的组记录与包
            if (te instanceof TileNode) {
                NodeSync.rebind(e.player.worldObj, (TileNode) te);
                NodeSync.sendTo(e.player.worldObj, (TileNode) te, e.player);
                e.player.worldObj.markBlockForUpdate(te.xCoord, te.yCoord, te.zCoord);
                sent++;
                continue;
            }
            // 定制装饰板同理：外观在方块实体里，S35 到不了客户端，走自家包补一次
            if (te instanceof TileCustomPanel) {
                ((TileCustomPanel) te).pushTo(e.player);
                e.player.worldObj.markBlockForUpdate(te.xCoord, te.yCoord, te.zCoord);
                sent++;
                continue;
            }
            if (!(o instanceof IDecorHost)) {
                continue;
            }
            seen++;
            // 0.38.0：这条才是真正管用的。原版描述包在 Angelica 接管区块后到不了客户端
            // （0.37.0 的 zzauto 验收证明：SRV desc 有、CLT readNBT 一条都没有），
            // 所以这里直接把整份数据用自家通道推过去。
            if (te instanceof TileDecor && ((TileDecor) te).shouldSync()) {
                Structura.NET.sendTo(new PacketDecorSync((TileDecor) te), e.player);
                sent++;
            }
            e.player.worldObj.markBlockForUpdate(te.xCoord, te.yCoord, te.zCoord);
        }
        DecorDiag.log("SRV watch chunk " + e.chunk.chunkXPos + "," + e.chunk.chunkZPos
                + " hosts=" + seen + " marked=" + sent
                + " mapSize=" + chunk.chunkTileEntityMap.size()
                + " cls=" + chunk.chunkTileEntityMap.getClass().getSimpleName());
    }
}
