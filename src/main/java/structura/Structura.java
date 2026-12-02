package structura;

import java.util.ArrayList;
import java.util.List;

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

/**
 * Structura —— 纯建材向 Mod。
 * <p>
 * 设计取向：只做方块的"表面质感"，不做玩法。所有方块 64x 贴图 +
 * 自带 _n / _s，交给 Angelica 的 PBR 管线；自发光走 _s 的 alpha 通道。
 * <p>
 * 所有方块由一张静态表声明，顺序即创造栏顺序，也是验收探针的展示顺序。
 */
@Mod(modid = Structura.MODID, name = "Structura", version = Structura.VERSION,
        acceptedMinecraftVersions = "[1.7.10]")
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
    public static final String VERSION = "0.72.29";

    public static CreativeTabs TAB;

    /** 客户端改装饰 -> 服务端的唯一通道。服务端不主动发，数据同步走方块实体的描述包。 */
    public static SimpleNetworkWrapper NET;

    /** 框架方块。孪生体（点亮 7 级）在 preInit 里建，两实例共享同一批图标。 */
    public static BlockFrame FRAME;

    /** 节点桩：成组连线的小立柱。 */
    public static BlockNode NODE;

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
            GameRegistry.registerBlock(bl, MODID + "_" + name);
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

        if (event.getSide() == Side.CLIENT) {
            StructuraClient.init();
        }
    }

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        // 首批 64 个节点桩 —— 随机组号由 IRecipe 现生成，不能用原版有序配方
        net.minecraft.item.crafting.CraftingManager.getInstance().getRecipeList()
                .add(new RecipeNodeBatch(new net.minecraft.item.ItemStack(NODE)));
        // 补货：1 节点 + 2 铁 -> 8 个同组号。必须在首批之后注册（有序配方先匹配）
        net.minecraft.item.crafting.CraftingManager.getInstance().getRecipeList()
                .add(new RecipeNodeCopy(new net.minecraft.item.ItemStack(NODE)));
        // 区块跟踪事件 —— 0.33.0 的"重进世界不丢装饰"就靠它和
        // TileDecor#updateEntity 里那段自举配合，见 onChunkWatch。
        MinecraftForge.EVENT_BUS.register(this);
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
