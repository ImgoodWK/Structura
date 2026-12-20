package structura;

import cpw.mods.fml.client.registry.RenderingRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.tileentity.TileEntity;
import structura.ctm.WearIcons;
import structura.decor.IDecorHost;
import structura.node.GuiNode;
import structura.node.NodeTesr;
import structura.node.TileNode;

/** 客户端初始化：注册渲染器、提供调色台入口。只在客户端调用。 */
public final class StructuraClient {

    private StructuraClient() {
    }

    public static void init(structura.agent.AgentBridge agent) {
        cpw.mods.fml.common.FMLCommonHandler.instance().bus().register(
                new structura.agent.GuiAnchorTeleport.Opener(agent));
        if (BlockShapeB.RENDER_ID < 0) {
            BlockShapeB.RENDER_ID = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new RenderShapeB());
        }
        if (BlockCable.RENDER_ID < 0) {
            BlockCable.RENDER_ID = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new RenderCable());
        }
        if (BlockPlate.RENDER_ID < 0) {
            BlockPlate.RENDER_ID = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new RenderPlate());
        }
        if (StructuraRender.DECOR <= 0) {
            StructuraRender.DECOR = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new BlockBRenderer());
        }
        if (StructuraRender.FRAME <= 0) {
            StructuraRender.FRAME = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new BlockFrameRenderer());
        }
        if (StructuraRender.PANEL <= 0) {
            StructuraRender.PANEL = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new PanelRenderer());
        }
        if (StructuraRender.CUSTOM <= 0) {
            StructuraRender.CUSTOM = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new structura.panel.CustomPanelRenderer());
        }
        // 汉麻装饰面：四个侧面的 UV 在原版标准渲染里有两个是镜像的，凹槽会读成凸条，
        // 只能自己发顶点。见 HempFaceRenderer 的类注释。
        if (StructuraRender.HEMP <= 0) {
            StructuraRender.HEMP = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new HempFaceRenderer());
        }
        // 定制装饰板的外观包可能比方块实体先到（区块分批填），每 10 tick 重试一次
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(new structura.panel.PacketPanelSync.Ticker());
        if (StructuraRender.TRIM <= 0) {
            StructuraRender.TRIM = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new TrimRenderer());
        }
        if (StructuraRender.FACADE <= 0) {
            StructuraRender.FACADE = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new FacadeRenderer());
        }
        if (StructuraRender.BLEND <= 0) {
            StructuraRender.BLEND = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new BlendRenderer());
        }
        // 节点桩：本体全部由 TESR 画，这个 handler 只"认领"格子（一个顶点都不发）
        if (StructuraRender.NODE <= 0) {
            StructuraRender.NODE = RenderingRegistry.getNextAvailableRenderId();
            RenderingRegistry.registerBlockHandler(new structura.node.RenderNode());
        }
        // 装饰数据是走自家包同步的（原版 S35 在 Angelica 接管区块后到不了客户端），
        // 包可能比方块实体先到，所以要有这个重试 ticker。
        cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                .register(new structura.decor.DecorSyncTicker());
        // ---- 水膜改走方块实体渲染器（0.40.0）----
        // ISBRH 那一段在 Angelica 下是**建网格**：建网格时开的 GL 混合对之后那次
        // draw 不生效，所以 0.29~0.39 的"半透明水"在实机上一直是实心板。
        // TESR 每帧现画，混合才是真的。
        //
        // 关于 {@code WearIcons.filmByTesr} 何时置位：0.40.0 是"先证明后让路"
        // （TileDecorRenderer 画出第一帧才置位），0.54.1 改成**从 init 就置位**，
        // 理由见下面那段注释 —— 简言之，那套自举留下的烘焙层会盖住 TESR 层。
        cpw.mods.fml.client.registry.ClientRegistry.bindTileEntitySpecialRenderer(
                structura.decor.TileDecor.class,
                new structura.decor.TileDecorRenderer());
        // ---- 节点桩：本体 + 头灯 + 连线，全部每帧现画（见 NodeTesr 类注释）----
        cpw.mods.fml.client.registry.ClientRegistry.bindTileEntitySpecialRenderer(
                TileNode.class, new NodeTesr());
        // ---- 0.72.6：按距离补画被引擎剔除的节点 ----
        // 引擎的方块实体剔除只看"这格在不在屏幕里"，节点刚滑出屏幕、连线还在画面里
        // 时整条线会跟着消失。RenderWorldLast 里把这一帧没被调用的节点补一遍，
        // 剔除规则就只剩 NodeTesr.RENDER（128 格）。详见 NodeRedraw 类注释。
        net.minecraftforge.common.MinecraftForge.EVENT_BUS
                .register(new structura.node.NodeRedraw());
        // ---- 水膜从第一帧起就归 TESR 画（0.54.1 改成默认）----
        //
        // 0.40.0 是"先证明再让路"：先让方块渲染器把水烘进网格（实心，但一定看得见），
        // TESR 画出第一帧之后才置位、再整包重建区块。想法很稳，代价在 0.54.0 暴露了：
        // 那些**已经烘进去的**水四边形属于区块网格，它们和底材是同一层、alpha 写死 255，
        // 用户看到的"水"其实是这一份 —— 于是 TESR 那层半透明膜被压在下面，
        // 无论怎么调颜色/亮度/混合都不动（0.54.1 排查时用洋红顶点色验证过：
        // 洋红一格都没露出来）。表现就是"加水渍没有任何效果"。
        //
        // 现在从 init 起就置位：网格里一个水四边形都不会有，画面上那层水只可能是 TESR。
        // 万一哪天 TESR 真的画不出来，结果会从"看不见水"变成"完全没水" ——
        // 这个风险用 {@code -Dstructura.wear.filmt=false} 可以随时退回试运行。
        WearIcons.filmByTesr =
                !"false".equalsIgnoreCase(System.getProperty("structura.wear.filmt", "true"));
        // 自动验收探针：游戏目录下有 structura_probe.flag 才注册（见 WaterProbe）。
        // 平时一个字节的代码都不会跑 —— 没有这个文件时连事件都不会挂上。
        if (structura.debug.WaterProbe.enabled()) {
            cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                    .register(new structura.debug.WaterProbe());
        }
        // 节点桩的自动验收：造测试世界 → 清旧节点 → 摆 4 个 → 截两张 → 拆干净。
        // 详见 NodeProbe 的类注释（两张图的组合能直接定位失败段）。
        if (structura.debug.NodeProbe.enabled()) {
            cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                    .register(new structura.debug.NodeProbe());
        }
        // 涂鸦（每格 2~3 朵簇）的自动验收：立一面墙、按用例写印记、三张机位各拍一张。
        if (structura.debug.GraffitiProbe.enabled()) {
            cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                    .register(new structura.debug.GraffitiProbe());
        }
        // 汉麻装饰面的自动验收：立一面墙、三种 lightmap 各拍一张（见 HempProbe）。
        if (structura.debug.HempProbe.enabled()) {
            cpw.mods.fml.common.FMLCommonHandler.instance().bus()
                    .register(new structura.debug.HempProbe());
        }
    }

    /** 打开节点桩的组属性面板。 */
    public static void openNodePanel(int x, int y, int z) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null) {
            return;
        }
        TileEntity te = mc.theWorld.getTileEntity(x, y, z);
        if (te instanceof TileNode) {
            // 面板顶部那行「节点 / 有效 / 基准」只有服务端数得出来，
            // 打开时主动问一次（PacketNodeAsk 的回应里带 PacketNodeInfo）。
            Structura.NET.sendToServer(new structura.node.PacketNodeAsk(x, y, z));
            // 渲染器一帧都没画出来时，面板里那些按钮点了也看不见东西 ——
            // 直接在聊天栏说清楚，省得反复"是不是我放错了"
            if (NodeTesr.drawnFrames() == 0) {
                mc.thePlayer.addChatMessage(new net.minecraft.util.ChatComponentText(
                        "§c[节点桩]§r 渲染器还没画出过任何几何，"
                                + "请把游戏目录下的 _node.log 发给作者"));
            }
            mc.displayGuiScreen(new GuiNode(x, y, z, (TileNode) te));
        }
    }

    /** 打开某一格的调色台。数据先取客户端本地那份方块实体，保证和画面一致。 */
    public static void openDyeTable(int x, int y, int z) {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null) {
            return;
        }
        int data = 0;
        int extra = 0;
        int mark = 0;
        int film = 0;
        int pos = 0;
        TileEntity te = mc.theWorld.getTileEntity(x, y, z);
        if (te instanceof IDecorHost) {
            IDecorHost h = (IDecorHost) te;
            data = h.decorData();
            extra = h.extraData();
            mark = h.markData();
            film = h.filmData();
            pos = h.posData();
        }
        mc.displayGuiScreen(new GuiDyeTable(x, y, z, data, extra, mark, film, pos));
    }
}
