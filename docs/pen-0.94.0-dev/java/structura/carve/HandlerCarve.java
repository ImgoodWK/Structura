package structura.carve;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import structura.BlockB;
import structura.StructuraRender;

/**
 * 服务端处理雕刻请求（0.79.0）。
 *
 * <h3>三道校验，一道都不能省</h3>
 * <ol>
 *   <li><b>距离</b> —— 客户端可以撒谎，不校验就是"隔着半个世界改别人的墙"；</li>
 *   <li><b>渲染器必须是 DECOR</b> —— 薄板、线脚、覆板、框架、形状块各有自己的渲染器，
 *       {@link CarveMesh} 只在 {@code BlockBRenderer} 里被调用，收了数据也画不出来。
 *       与其"点了有反应但看不见"，不如直接拒绝；</li>
 *   <li><b>方块实体必须是 {@link ICarveHost}</b> —— 数据得有个地方存。</li>
 * </ol>
 *
 * <p>服务端改完调 {@link structura.carve.ICarveHost#setCarveData}，那边会自己
 * 广播 {@code PacketDecorSync} 给 64 格内的玩家（含发起者）—— 所以这里<b>不</b>另行发包，
 * 否则同一份数据会被推两遍。
 */
public class HandlerCarve implements IMessageHandler<PacketCarve, IMessage> {

    @Override
    public IMessage onMessage(PacketCarve m, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().playerEntity;
        if (player != null) CarveEdits.submit(player, m);
        return null;
    }

    static IMessage apply(EntityPlayerMP player, PacketCarve m) {
        if (player == null) {
            return null;
        }
        World world = player.worldObj;
        if (world == null || !world.blockExists(m.x, m.y, m.z)) {
            return null;
        }
        // 8 格：雕刻是"手上活"，站在方块旁边才能雕；比原版 6 格放一点，
        // 挪半步就够不到的体验很差，放太宽又等于没校验。
        if (player.getDistanceSq(m.x + 0.5D, m.y + 0.5D, m.z + 0.5D) > 64.0D) {
            return null;
        }
        Block block = world.getBlock(m.x, m.y, m.z);
        if (!(block instanceof BlockB) || block.getRenderType() != StructuraRender.DECOR) {
            return null;
        }
        TileEntity te = world.getTileEntity(m.x, m.y, m.z);
        if (!(te instanceof ICarveHost)) {
            return null;
        }
        ICarveHost host = (ICarveHost) te;
        int side = m.side;
        if (side < 0 || side >= CarveData.FACES) {
            return null;
        }
        // 手上必须是笔：料槽是"这把笔的"，没笔就无从取料。
        ItemStack tool = player.getCurrentEquippedItem();
        if (tool == null || !(tool.getItem() instanceof ItemCarveTool)) {
            return null;
        }
        // 先拷一份再改：CarveData 是宿主手里的活对象，就地改会让 sameAs 判据永远为真，
        // 于是 setCarveData 直接 return，客户端一个包都收不到。
        CarveData next = new CarveData();
        next.copyFrom(host.carveData());
        Material mat = Material.of(player, tool);
        boolean refill = false;
        if (m.op == PacketCarve.OP_CARVE) {
            int shape = m.shape & 3;
            if (shape == CarveShape.NONE) {
                return null;
            }
            next.carve(side, shape, m.trans & 1, m.radius & 7, m.mask & 7);
            // 0.89.0 的三个开关跟着面走：独立 / 形体（凹·凸）/ 发光。
            // 和形状一样"重雕即覆盖"，不沿用上一次 —— 否则改开关再雕同一面会"改不掉"。
            //
            // 0.91.8：这个位从"连接"翻成"<b>独立</b>"。默认（0）= 自动和相邻同面拼成一整块；
            // 打开 = 这一面保持自己完整的一圈凹槽。老存档里 link=1 的格子读出来是
            // {@code separate}=0 → 自动连，正好是玩家要的样子。
            next.setSeparate(side, (m.link & 1) != 0);
            next.setRelief(side, m.relief & 3);
            next.setGlow(side, (m.glow & 1) != 0);
            next.setStyle(side,FaceStyle.pack(tool,FaceStyle.PROFILE,FaceStyle.LIGHT));
            // 洞底用当前料槽的方块；料槽空着就退回自凿自填（洞底 = 这一格自己）。
            // 只有"真的要换料"才扣 —— 同一块料换个形状重雕不该再吃一个方块。
            //
            // 材质<b>只写这一面</b>：别的面已经定下的料一概不碰。这条是 0.81.0 的核心修正，
            // 之前整块共用一份，给第二面换料会让第一面跟着变色。
            if (mat.name.length() > 0) {
                if (!mat.name.equals(next.matName(side)) || mat.meta != next.matMeta(side)) {
                    next.setMatName(side, mat.name, mat.meta);
                    refill = true;
                }
            } else if (!next.hasMat(side)) {
                next.setMat(side, block, world.getBlockMetadata(m.x, m.y, m.z));
            }
        } else if (m.op == PacketCarve.OP_CLEAR_ALL) {
            next.clearAll();
        } else if (m.op == PacketCarve.OP_CLEAR) {
            next.clear(side);
        } else if (m.op == PacketCarve.OP_TEXT) {
            // 刻字：不扣料（字是同一份料的明暗，不铺第二块方块）
            if (m.glyph < 0 || m.glyph>PacketDecal.GLYPH || (m.glyph==PacketDecal.GLYPH && PacketDecal.read(tool)==null)) {
                return null;
            }
            next.setText(side, m.glyph, m.tier, m.relief & 1,
                    (m.glow & 1) != 0, (m.link & 1) != 0);
            next.setInk(side,FaceStyle.pack(tool,FaceStyle.RED,FaceStyle.MARGIN));
            if (m.glyph==PacketDecal.GLYPH) next.setDecal(side,PacketDecal.read(tool));
            next.setSignal(side,CarveCfg.get(tool,FaceStyle.SIGNAL));
            // 打字队列：落一个字，光标前进一格；印章模式停在原地，点到哪都是同一个字。
            // 光标在服务端推，客户端只读 —— 否则两端各推一次会差一个字。
            if (!CarveCfg.textStamp(tool)) {
                String s = CarveCfg.text(tool);
                if (s.length() > 0) {
                    CarveCfg.setCursor(tool, (CarveCfg.cursor(tool) + 1) % s.length());
                    if (player.inventoryContainer != null) {
                        player.inventoryContainer.detectAndSendChanges();
                    }
                }
            }
        } else if (m.op == PacketCarve.OP_TEXT_CLEAR) {
            next.clearText(side);
        } else {
            return null;
        }
        host.setCarveData(next);
        if (refill && !player.capabilities.isCreativeMode) {
            mat.consume();
        }
        return null;
    }

    /** 当前料槽里的那份料（"要从哪一格扣"这件事一起带着）。 */
    private static final class Material {

        final InventoryCarve bag;
        final int slot;
        final String name;
        final int meta;

        private Material(InventoryCarve bag, int slot, String name, int meta) {
            this.bag = bag;
            this.slot = slot;
            this.name = name;
            this.meta = meta;
        }

        static Material of(EntityPlayerMP player, ItemStack tool) {
            InventoryCarve bag = new InventoryCarve(player);
            int slot = CarveCfg.sel(tool);
            ItemStack stack = bag.getStackInSlot(slot);
            if (stack == null || !(stack.getItem() instanceof ItemBlock)) {
                return new Material(bag, slot, "", 0);
            }
            Block b = Block.getBlockFromItem(stack.getItem());
            if (b == null) {
                return new Material(bag, slot, "", 0);
            }
            String n = Block.blockRegistry.getNameForObject(b);
            return new Material(bag, slot, n == null ? "" : n, stack.getItemDamage());
        }

        void consume() {
            bag.decrStackSize(slot, 1);
        }
    }
}
