package structura.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.nbt.NBTTagCompound;

import gcewing.architecture.common.tile.TileShape;
import structura.decor.IDecorHost;
import structura.decor.DecorPos;

/**
 * 让建筑师工艺的构建也能背一份装饰数据 —— <b>AC 的 jar 一行没改</b>。
 * <p>
 * 为什么必须挂在这里：构建的方块实体是 AC 自己的 {@code TileShape}，
 * 我们没有它的字段。1.7.10 里逐方块的数据只有三条路能出现在客户端：
 * metadata（4 bit，装不下 RGB）、{@code WorldSavedData}（客户端读不到）、
 * 方块实体（靠描述包同步）。前两条都走不通，所以只能是"往它的方块实体上加一个字段"。
 *
 * <p><b>同步链路是现成的</b>：AC 的
 * {@code TileArchitecture.func_145844_m()}（{@code getDescriptionPacket}）里的
 * {@code syncWithClient()} 恒为 true，所以只要调 {@code markBlockForUpdate()}
 * 它就会把 {@code func_145841_b} 写出的整份 NBT 打成 S35 发出去；
 * 客户端收到后走 {@code func_145839_a}（或 {@code onDataPacket}），
 * 我们在这里读出字段。不需要自己写包，也就不会漏掉"玩家走远再回来"的补发。
 */
@Mixin(TileShape.class)
public abstract class TileShapeMixin implements IDecorHost {

    /** 位布局与 {@code structura.decor.DecorData} 完全一致，和本 mod 的建材方块共用调色台。 */
    @Unique
    private int structura$decor;

    /** 第二组状态（流动 / 红石 / 印记），位布局见 {@code structura.decor.DecorExtra}。 */
    @Unique
    private int structura$extra;

    /** 第三组状态（标线 / 线框），位布局见 {@code structura.decor.DecorMark}。 */
    @Unique
    private int structura$mark;

    /** 第四组状态（水膜静态 / 动态），位布局见 {@code structura.decor.DecorFilm}。 */
    @Unique
    private int structura$film;

    /** 第五组状态（线的位置），位布局见 {@code structura.decor.DecorPos}。 */
    @Unique
    private int structura$pos;

    @Override
    public int decorData() {
        return structura$decor;
    }

    @Override
    public int extraData() {
        return structura$extra;
    }

    @Override
    public void setExtraData(int extra) {
        if (structura$extra == extra) {
            return;
        }
        structura$extra = extra;
        TileShape self = (TileShape) (Object) this;
        self.markDirty();
        self.markBlockForUpdate();
    }

    @Override
    public int markData() {
        return structura$mark;
    }

    @Override
    public void setMarkData(int mark) {
        if (structura$mark == mark) {
            return;
        }
        structura$mark = mark;
        TileShape self = (TileShape) (Object) this;
        self.markDirty();
        self.markBlockForUpdate();
    }

    @Override
    public int filmData() {
        return structura$film;
    }

    @Override
    public void setFilmData(int film) {
        if (structura$film == film) {
            return;
        }
        structura$film = film;
        TileShape self = (TileShape) (Object) this;
        self.markDirty();
        // AC 自己会把整份 NBT 打成 S35 发下去，所以客户端也能立刻拿到这一位
        self.markBlockForUpdate();
    }

    @Override
    public int posData() {
        return structura$pos;
    }

    @Override
    public void setPosData(int p) {
        int v = DecorPos.of(p);
        if (structura$pos == v) {
            return;
        }
        structura$pos = v;
        TileShape self = (TileShape) (Object) this;
        self.markDirty();
        self.markBlockForUpdate();
    }

    @Override
    public void setDecorData(int data) {
        if (structura$decor == data) {
            return;
        }
        structura$decor = data;
        TileShape self = (TileShape) (Object) this;
        self.markDirty();
        // AC 自己的 markBlockForUpdate → World.markBlockForUpdate：
        // 服务端会把这个 TE 的整份 NBT 打成 S35 发下去，客户端会触发这一格重绘。
        // 两端同一条调用，不需要分辨 isRemote —— 也就不用去碰 worldObj
        // （它在 TileEntity 里是 protected，跨包只能 @Shadow，而 @Shadow 出来的
        //  字段引用在 reobf 时 owner 会指向 mixin 类本身，映射不到 field_145850_b）。
        self.markBlockForUpdate();
    }

    // ------------------------------------------------------------ 存档 / 同步

    @Inject(method = "func_145841_b", at = @At("TAIL"))
    private void structura$writeDecor(NBTTagCompound tag, CallbackInfo ci) {
        if (structura$decor != 0) {
            tag.setInteger("structura_d", structura$decor);
        }
        if (structura$extra != 0) {
            tag.setInteger("structura_e", structura$extra);
        }
        if (structura$mark != 0) {
            tag.setInteger("structura_m", structura$mark);
        }
        if (structura$film != 0) {
            tag.setInteger("structura_f", structura$film);
        }
        if (structura$pos != 0) {
            tag.setInteger("structura_p", structura$pos);
        }
    }

    @Inject(method = "func_145839_a", at = @At("TAIL"))
    private void structura$readDecor(NBTTagCompound tag, CallbackInfo ci) {
        // 0 不能省：清空装饰时服务端写的是"没有这个键"，读回 0 才是对的
        structura$decor = tag.getInteger("structura_d");
        structura$extra = tag.hasKey("structura_e") ? tag.getInteger("structura_e") : 0;
        structura$mark = tag.hasKey("structura_m") ? tag.getInteger("structura_m") : 0;
        structura$film = tag.hasKey("structura_f") ? tag.getInteger("structura_f") : 0;
        structura$pos = tag.hasKey("structura_p") ? DecorPos.of(tag.getInteger("structura_p")) : DecorPos.OUTER;
        TileShape self = (TileShape) (Object) this;
        // 客户端收到 S35 后也会走这里，得让它重绘这一格。
        // AC 的 onDataPacket 自己也会调一次，重复调是无害的 ——
        // 但 NetHandlerPlayClient 有几条路径是直接调 readFromNBT 的，不能只指望它。
        self.markBlockForUpdate();
    }

    // ------------------------------------------------------------ 物品栈搬运
    /**
     * 搬起 / 放下构建时装饰跟着走。
     * <p>不接这两条的话，用扳手把做好的楼梯拆下来再放回去，灯条就没了 ——
     * 而"先摆一排再统一调色"恰恰是这套东西最常见的用法。
     */
    @Inject(method = "writeToItemStackNBT", at = @At("TAIL"))
    private void structura$writeItemDecor(NBTTagCompound tag, CallbackInfo ci) {
        if (structura$decor != 0) {
            tag.setInteger("structura_d", structura$decor);
        }
        if (structura$extra != 0) {
            tag.setInteger("structura_e", structura$extra);
        }
        if (structura$mark != 0) {
            tag.setInteger("structura_m", structura$mark);
        }
        if (structura$film != 0) {
            tag.setInteger("structura_f", structura$film);
        }
        if (structura$pos != 0) {
            tag.setInteger("structura_p", structura$pos);
        }
    }

    @Inject(method = "readFromItemStackNBT", at = @At("TAIL"))
    private void structura$readItemDecor(NBTTagCompound tag, CallbackInfo ci) {
        structura$decor = tag.getInteger("structura_d");
        structura$extra = tag.hasKey("structura_e") ? tag.getInteger("structura_e") : 0;
        structura$mark = tag.hasKey("structura_m") ? tag.getInteger("structura_m") : 0;
        structura$film = tag.hasKey("structura_f") ? tag.getInteger("structura_f") : 0;
        structura$pos = tag.hasKey("structura_p") ? DecorPos.of(tag.getInteger("structura_p")) : DecorPos.OUTER;
    }
}
