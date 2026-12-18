package structura.carve;

import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;

import structura.BlockB;
import structura.Structura;
import structura.StructuraRender;
import structura.WandHint;

/**
 * 雕刻工具（0.79.0，0.80.0 起按面板配置）—— 在方块的一面雕出"三层图案"：
 * 原表面 / 过渡环 / 内部区。
 *
 * <h3>操作</h3>
 * <ul>
 *   <li><b>右键方块某一面</b> —— 在这一面雕当前形状 / 过渡，
 *       洞底用当前料槽的方块（见 {@link CarveCfg}、{@link InventoryCarve}）。</li>
 *   <li><b>潜行右键方块</b> —— 清掉这一面。</li>
 *   <li><b>右键空气</b> —— 打开面板：形状 / 过渡 / 弧度 / 4 格耗材。</li>
 * </ul>
 *
 * <h3>世界里只有两个动作</h3>
 * 0.81.0 撤掉了 0.80.0 的「雕刻面板」键（默认 V）。玩家定的是：
 * <b>除了右键和潜行右键，世界里不再有第三个操作入口</b>，所有换档都进面板里做。
 * 于是"打开面板"只能落在右键空气上 —— 右键方块已经被"雕"占用，
 * 而右键空气在原版里本来就是空动作，不抢任何东西。
 *
 * <p>0.79.0 那两支"右键空气循环换档"也一并撤了："往空气上点四下才回到原来那档"
 * 在拿到面板之后就是纯粹的误操作来源。
 *
 * <h3>为什么设置存在物品 NBT 里</h3>
 * 见 {@link CarveCfg} 的类注释：面板要显示它、服务端要按料槽扣料、两把笔要能各有一套。
 */
public class ItemCarveTool extends Item {

    public ItemCarveTool(String name) {
        setMaxStackSize(1);
        setCreativeTab(Structura.TAB);
        setUnlocalizedName(Structura.MODID + "." + name);
        setTextureName(Structura.MODID + ":carve_tool");
    }

    /**
     * <b>这里只登记笔自己的图标 —— 绝不能在这里登记雕刻层的贴图</b>（0.91.1 修正）。
     *
     * <h3>0.88.0～0.91.0 的致命错误</h3>
     * 阴影图（{@link CarveShade}）和字形图（{@code Glyphs}）曾经都在这里登记，
     * 理由是"笔是这个功能里唯一有 {@code registerIcons} 的对象"。这句话是错的：
     * {@code Item#registerIcons} 拿到的是 <b>items 图集</b>（{@code textureMapItems}），
     * 而雕刻层渲染时绑的是 <b>blocks 图集</b>（{@code TextureMap.locationBlocksTexture}）。
     *
     * <p>精灵落在 items 图集里，UV 却是按 items 图集的宽高算出来的相对坐标，
     * 套到 blocks 图集上就落到了完全无关的位置 —— 采到什么颜色就画什么颜色。
     * 表现正是玩家报的两种情况：
     * <ul>
     *   <li>阴影图的 RGB 全是黑的 ⇒ 整面被涂成<b>一块纯黑</b>，底下的材质层看不见；</li>
     *   <li>字形图有黑有白 ⇒ 字的位置变成<b>一块纯色</b>（黑或白），字本身不出现。</li>
     * </ul>
     *
     * <p>现在阴影图改到 {@link structura.BlockB#registerBlockIcons} 里登记（那是 blocks
     * 图集），字形图干脆不进任何图集 —— 它是 1024×4096 的大图，塞进 blocks 图集会
     * 把整张图集撑大一倍，见 {@link structura.text.Glyphs}。
     */
    @Override
    public void registerIcons(net.minecraft.client.renderer.texture.IIconRegister reg) {
        super.registerIcons(reg);
    }

    public static String shapeName(ItemStack stack) {
        return StatCollector.translateToLocal("structura.carve.shape."
                + (CarveCfg.shape(stack) == CarveShape.ROUND ? "round" : "rect"));
    }

    public static String transName(ItemStack stack) {
        return StatCollector.translateToLocal("structura.carve.trans."
                + (CarveCfg.trans(stack) == CarveShape.TRANS_BEVEL ? "bevel" : "vert"));
    }

    /** 弧度只对圆角形状有意义 —— 直角时显示"——"，免得面板上写着"3px"却毫无变化。 */
    public static String radiusName(ItemStack stack) {
        if (CarveCfg.shape(stack) != CarveShape.ROUND) {
            return "--";
        }
        return CarveShape.radiusPx(CarveCfg.radius(stack)) + "px";
    }

    /** 形体：几何凹、几何凸、法线凹、法线凸。 */
    public static String reliefName(ItemStack stack) {
        String key;
        switch (CarveCfg.relief(stack) & 3) {
            case CarveShape.RELIEF_RISE:
                key = "structura.carve.relief.rise";
                break;
            case CarveShape.RELIEF_NORM_RECESS:
                key = "structura.carve.relief.normRecess";
                break;
            case CarveShape.RELIEF_NORM_RISE:
                key = "structura.carve.relief.normRise";
                break;
            default:
                key = "structura.carve.relief.recess";
                break;
        }
        return StatCollector.translateToLocal(key);
    }

    /** 遮罩宽度 —— 哪个形状都有效，所以不做置灰。 */
    public static String maskName(ItemStack stack) {
        return CarveShape.maskPx(CarveCfg.mask(stack)) + "px";
    }

    private static String onOff(boolean on) {
        return StatCollector.translateToLocal(on ? "structura.carve.on" : "structura.carve.off");
    }

    @Override
    @SuppressWarnings("unchecked")
    public void addInformation(ItemStack stack, EntityPlayer player, List list, boolean advanced) {
        boolean building=structura.works.WorksPacket.active(stack);
        int op=building?-1:CarveEdits.mode(stack);
        list.add(EnumChatFormatting.AQUA + StatCollector.translateToLocal("structura.tooltip.carve.panel"));
        list.add(EnumChatFormatting.AQUA + StatCollector.translateToLocal("structura.works.key"));
        list.add(EnumChatFormatting.YELLOW + StatCollector.translateToLocal("structura.pen.action"+op));
        if (op!=0) {
            list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal(
                    building?"structura.works.ui.place":"structura.pen.hint"+op));
            list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal(
                    building?"structura.works.ui.normalHint":"structura.pen.keys2"));
            return;
        }
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.carve.use"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.tooltip.carve.clear"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocal("structura.pen.keys"));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.shape", shapeName(stack)));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.relief", reliefName(stack)));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.trans", transName(stack)));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.radius", radiusName(stack)));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.mask", maskName(stack)));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.linkglow",
                onOff(CarveCfg.link(stack)), onOff(CarveCfg.glow(stack))));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.sel", CarveCfg.sel(stack) + 1));
        // 0.90.0：文字
        String t = CarveCfg.text(stack);
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.mode", onOff(CarveCfg.textMode(stack))));
        list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                "structura.tooltip.carve.text", t.length() == 0 ? "--" : t));
        if (t.length() > 0) {
            list.add(EnumChatFormatting.GRAY + StatCollector.translateToLocalFormatted(
                    "structura.tooltip.carve.cursor",
                    CarveCfg.cursor(stack) + 1, t.length(),
                    String.valueOf(CarveCfg.currentChar(stack))));
        }
    }

    @Override
    public boolean onItemUse(ItemStack stack, EntityPlayer player, World world,
                             int x, int y, int z, int side,
                             float hitX, float hitY, float hitZ) {
        if (structura.works.WorksPacket.active(stack))
            return structura.works.WorksPacket.use(player,stack,x,y,z,side);
        if (world.isRemote && PenControls.useAction(CarveEdits.mode(stack),player.isSneaking(),x,y,z,side))
            return true;
        if (!world.isRemote && CarveEdits.mode(stack)!=0) return true;
        Block block = world.getBlock(x, y, z);
        // 雕刻层只在 BlockBRenderer 里被画，而那个渲染器只服务 DECOR 这一支。
        // 薄板 / 线脚 / 覆板 / 框架 / 形状块 / 玻璃各有自己的渲染器 —— 收了数据也画不出来。
        boolean host = block instanceof BlockB && block.getRenderType() == StructuraRender.DECOR;
        if (!host || side < 0 || side > 5) {
            WandHint.noHost(world, player);
            // <b>这里必须返回 true</b>。返回 false 的话，原版会认为"这一下没被用掉"，
            // 接着去调 {@link #onItemRightClick} —— 于是"右键一块不能雕的方块"
            // 会弹出雕刻面板。返回 true 就是"这一下我吃下了，什么也没发生"。
            return true;
        }
        if (!world.isRemote) {
            // 客户端发包，服务端那一侧什么都不做（同标线笔：避免两端各改一次）
            return false;
        }
        if (player.isSneaking()) {
            // 潜行右键只清"当前这一种"：文字模式清字、图形模式清形状。
            // 两边一起清会把另一层辛苦摆好的东西顺手抹掉。
            Structura.NET.sendToServer(new PacketCarve(x, y, z, side,
                    CarveCfg.textMode(stack) ? PacketCarve.OP_TEXT_CLEAR : PacketCarve.OP_CLEAR));
            return true;
        }
        if (CarveCfg.textMode(stack)) {
            char ch = CarveCfg.currentChar(stack);
            int glyph = ch == 0 ? -1 : structura.text.Glyphs.index(ch);
            if (glyph < 0) {
                WandHint.noGlyph(world, player);
                return true;
            }
            // 字号恒 1：0.91.0 起尺寸由连通格数自动决定（CarveText#group），
            // 这个字段只为兼容旧存档保留，画的时候已经不读了。
            Structura.NET.sendToServer(PacketCarve.text(x, y, z, side, glyph,
                    1, CarveCfg.textRelief(stack),
                    CarveCfg.textGlow(stack) ? 1 : 0, CarveCfg.textLink(stack) ? 1 : 0));
            return true;
        }
        Structura.NET.sendToServer(PacketCarve.carve(x, y, z, side,
                CarveCfg.shape(stack), CarveCfg.trans(stack),
                CarveCfg.radius(stack), CarveCfg.mask(stack),
                CarveCfg.link(stack) ? 1 : 0, CarveCfg.relief(stack),
                CarveCfg.glow(stack) ? 1 : 0));
        return true;
    }

    @Override
    public ItemStack onItemRightClick(ItemStack stack, World world, EntityPlayer player) {
        // 右键空气 = 打开面板。只在客户端发包：服务端如果也走一遍 openGui，
        // 客户端会收到两次 OpenGui 消息，第二个容器把第一个顶掉、windowId 再对不上。
        if (world.isRemote) {
            if (player.isSneaking()) PenControls.design(stack);
            else Structura.NET.sendToServer(new PacketCarveGui());
        }
        return stack;
    }
}
