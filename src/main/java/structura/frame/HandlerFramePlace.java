package structura.frame;

import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;

import structura.BlockFrame;
import structura.ItemBlockFacade;
import structura.ItemBlockFrame;
import structura.decor.TileDecor;

/**
 * 服务端收"装框架"请求。整条链路上唯一真正动世界的地方。
 *
 * <p>校验和 {@link structura.decor.HandlerDecor} 同一个尺度：距离、手持物、目标方块、
 * 落点可放。四条都查了，客户端就算乱发包也只能在自己的视野里放框架，
 * 放不出"内嵌一个不存在的方块"这种数据（注册名直接取自服务端自己的注册表）。
 */
public class HandlerFramePlace implements IMessageHandler<PacketFramePlace, IMessage> {

    @Override
    public IMessage onMessage(PacketFramePlace msg, MessageContext ctx) {
        EntityPlayerMP player = ctx.getServerHandler().playerEntity;
        if (player == null) {
            return null;
        }
        if (player.getDistanceSq(msg.x + 0.5D, msg.y + 0.5D, msg.z + 0.5D) > 100.0D) {
            return null;
        }
        World world = player.worldObj;
        if (!world.blockExists(msg.x, msg.y, msg.z)) {
            return null;
        }

        // 手上必须真拿着对应的物品 —— 不然这个包等于"凭空造方块"
        ItemStack held = player.getCurrentEquippedItem();
        if (held == null) {
            return null;
        }

        boolean facade = msg.kind == PacketFramePlace.KIND_FACADE;
        Block placeBlock;
        int placeMeta;
        if (facade) {
            if (!(held.getItem() instanceof ItemBlockFacade)) {
                return null;
            }
            placeBlock = ((ItemBlockFacade) held.getItem()).facadeBlock();
            // 覆板贴哪一面，就是被点的那一面
            placeMeta = msg.side;
        } else {
            if (!(held.getItem() instanceof ItemBlockFrame)) {
                return null;
            }
            placeBlock = ((ItemBlockFrame) held.getItem()).frameBlock();
            placeMeta = 0;
        }

        Block target = world.getBlock(msg.x, msg.y, msg.z);
        int targetMeta = world.getBlockMetadata(msg.x, msg.y, msg.z);
        boolean hostable = facade
                ? ItemBlockFacade.canHost(target)
                : ItemBlockFrame.canHost(target);
        if (!hostable) {
            return null;
        }
        String innerName = Block.blockRegistry.getNameForObject(target);
        if (innerName == null) {
            // 没在注册表里的方块没法用名字引用，客户端重新进服就找不回来了
            return null;
        }

        // 落点：被点那一面的外侧
        int nx = msg.x;
        int ny = msg.y;
        int nz = msg.z;
        switch (msg.side) {
            case 0: ny--; break;
            case 1: ny++; break;
            case 2: nz--; break;
            case 3: nz++; break;
            case 4: nx--; break;
            case 5: nx++; break;
            default: return null;
        }
        if (ny < 0 || ny > 255) {
            return null;
        }
        if (!world.blockExists(nx, ny, nz)) {
            return null;
        }
        // 空位或者草 / 雪片这类可替换方块才放
        Block dest = world.getBlock(nx, ny, nz);
        if (dest != null && !dest.getMaterial().isReplaceable()) {
            return null;
        }

        if (!world.setBlock(nx, ny, nz, placeBlock, placeMeta, 3)) {
            return null;
        }
        TileEntity te = world.getTileEntity(nx, ny, nz);
        if (te instanceof TileDecor) {
            ((TileDecor) te).setInner(innerName, targetMeta);
        }

        if (!player.capabilities.isCreativeMode) {
            held.stackSize--;
            if (held.stackSize <= 0) {
                player.inventory.setInventorySlotContents(player.inventory.currentItem, null);
            }
        }
        // 音效取自"里面装的那个方块"，贴上去的手感才像在延伸那面材质
        Block snd = target != null ? target : placeBlock;
        world.playSoundEffect(nx + 0.5D, ny + 0.5D, nz + 0.5D,
                snd.stepSound.func_150496_b(),
                (snd.stepSound.getVolume() + 1.0F) / 2.0F,
                snd.stepSound.getPitch() * 0.8F);
        return null;
    }
}
