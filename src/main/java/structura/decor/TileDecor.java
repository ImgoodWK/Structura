package structura.decor;

import net.minecraft.block.Block;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.Packet;
import net.minecraft.network.play.server.S35PacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;

import structura.ctm.MarkIcons;

import structura.ctm.MarkIcons;

/**
 * 每个建材方块身上的装饰数据（颜色 / 浓度 / 模式 / 边框样式），见 {@link DecorData}。
 *
 * <p><b>为什么是方块实体而不是别的</b>：逐方块的数据必须能<b>自己同步到客户端</b>，
 * 因为渲染在客户端跑。1.7.10 有三条路：
 * <ul>
 *   <li>metadata —— 只有 4 bit，装不下 RGB；</li>
 *   <li>WorldSavedData —— 只存在服务端，客户端渲染时读不到；</li>
 *   <li><b>方块实体</b> —— {@code getDescriptionPacket} 由区块同步机制自动发到客户端，
 *       玩家进服、走远再回来都会补发，不用自己写同步逻辑。</li>
 * </ul>
 *
 * <p><b>客户端怎么收到</b>：{@code NetHandlerPlayClient.handleUpdateTileEntity} 拿到
 * S35 包后直接调 {@code readFromNBT}（不是 {@code onDataPacket}），所以这里把
 * 反序列化和"触发重绘"都放在 {@code readFromNBT} 里。这样也顺带避开了
 * 某些精简过的开发环境里 {@code onDataPacket} 缺失的问题。
 */
public class TileDecor extends TileEntity implements IDecorHost {

    /** 空框架 / 普通建材方块：没有内嵌材质。 */
    public static final String NO_INNER = "";

    private int data;

    /** 第二组状态：流动 / 红石 / 印记。见 {@link DecorExtra}。 */
    private int extra;

    /** 第三组状态：标线（线框）。见 {@link DecorMark}。 */
    private int mark;

    /**
     * 第四组状态：水膜动不动。见 {@link DecorFilm}。
     * <p>只有一位有意义 —— 类型 5（水渍）配上是"水渍（动态）"，配不上就是老样子。
     * 单开一个 int 而不是借 {@link #extra} 里的空值，理由写在 {@link DecorFilm} 的类注释里。
     */
    private int film;

    /**
     * 第五组状态：线画在哪一侧（外侧 / 居中 / 内侧），见 {@link DecorPos}。
     * <p>独立于前四组 —— 它们都排满了 32 位，借位会被 withXxx 整组重打包抹掉。
     */
    private int pos;

    /**
     * 内嵌方块的注册名（{@code Block.blockRegistry} 里那串，如 {@code minecraft:stone}）。
     * 只有框架方块会写，普通建材方块恒为 {@link #NO_INNER}。
     * <p><b>存字符串而不是 id</b>：数字 id 会被别的 mod 复用，存档跨整合包就串了；
     * 注册名是 1.7.10 里唯一稳定的引用方式。
     */
    private String innerName = NO_INNER;
    private int innerMeta;

    /**
     * 配对材质 —— 材质过渡件（{@code BlockBlend}）的另一半。
     * <p>同样存注册名。绝大多数方块用不到，所以只在非空时才写 NBT。
     */
    private String pairName = NO_INNER;
    private int pairMeta;

    /**
     * 服务端刚改过数据、还没有对应的描述包发出去。
     * 用来区分"本来就没装饰"（不用发）和"刚被清空"（要发一个 data=0 的包让客户端跟着清）。
     */
    private boolean needsSync;

    public int data() {
        return data;
    }

    public void setData(int d) {
        if (data == d) {
            return;
        }
        DecorDiag.log(DecorDiag.side(worldObj != null && worldObj.isRemote)
                + "setData " + xCoord + "," + yCoord + "," + zCoord
                + " 0x" + Integer.toHexString(data) + " -> 0x" + Integer.toHexString(d));
        data = d;
        needsSync = true;
        markDirty();
        if (worldObj != null && !worldObj.isRemote) {
            // 让区块把描述包（getDescriptionPacket）发给正在看这块的玩家
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        } else if (worldObj != null) {
            // 客户端（拖滑块时的即时预览）要立刻重画，否则只能等服务器回包
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }

    // ------------------------------------------------------------ IDecorHost
    @Override
    public int decorData() {
        return data;
    }

    @Override
    public void setDecorData(int d) {
        setData(d);
    }

    // ------------------------------------------------------------ 第二组状态
    public int extra() {
        return extra;
    }

    @Override
    public int extraData() {
        return extra;
    }

    @Override
    public void setExtraData(int e) {
        setExtra(e);
    }

    public void setExtra(int e) {
        if (extra == e) {
            return;
        }
        DecorDiag.log(DecorDiag.side(worldObj != null && worldObj.isRemote)
                + "setExtra " + xCoord + "," + yCoord + "," + zCoord
                + " 0x" + Integer.toHexString(extra) + " -> 0x" + Integer.toHexString(e));
        extra = e;
        needsSync = true;
        markDirty();
        if (worldObj != null && !worldObj.isRemote) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        } else if (worldObj != null) {
            // 拖滑块时客户端要立刻看到变化，不然要等区块重建
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }

    // ------------------------------------------------------------ 第三组状态
    public int mark() {
        return mark;
    }

    @Override
    public int markData() {
        return mark;
    }

    @Override
    public void setMarkData(int m) {
        setMark(m);
    }

    public void setMark(int m) {
        if (mark == m) {
            return;
        }
        mark = m;
        // 标线的掩码是跨格算的，渲染期按坐标缓存了一份 —— 数据变了必须让它重算，
        // 否则坐标没变但内容变了，会拿上一份掩码画（表现为"点了没反应"）
        MarkIcons.invalidate();
        needsSync = true;
        markDirty();
        if (worldObj != null && !worldObj.isRemote) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        } else if (worldObj != null) {
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }

    // ------------------------------------------------------------ 第五组状态
    public int pos() {
        return pos;
    }

    @Override
    public int posData() {
        return pos;
    }

    @Override
    public void setPosData(int p) {
        setPos(p);
    }

    public void setPos(int p) {
        p = DecorPos.of(p);
        if (pos == p) {
            return;
        }
        pos = p;
        needsSync = true;
        markDirty();
        if (worldObj != null && !worldObj.isRemote) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        } else if (worldObj != null) {
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }

    // ------------------------------------------------------------ 第四组状态
    public int film() {
        return film;
    }

    @Override
    public int filmData() {
        return film;
    }

    @Override
    public void setFilmData(int f) {
        setFilm(f);
    }

    /**
     * 写水膜形态。
     *
     * <p>和 {@link #setExtra} 一样要置 {@code needsSync} 并 markDirty：这一位决定的
     * 是渲染（要不要荡漾），客户端拿不到就会一直画成静态，而存档里"看着是对的"，
     * 属于最难查的那类不同步。
     *
     * <p>客户端侧走 {@code markBlockRangeForRenderUpdate}：调色台一点"水渍（动态）"，
     * 画面当帧就该开始荡漾，不能等服务器回包再重建区块。
     */
    public void setFilm(int f) {
        if (film == f) {
            return;
        }
        film = f;
        needsSync = true;
        markDirty();
        if (worldObj != null && !worldObj.isRemote) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        } else if (worldObj != null) {
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }

    // ------------------------------------------------------------ 配对材质
    public boolean hasPair() {
        return pairName != null && pairName.length() > 0;
    }

    public String pairName() {
        return pairName == null ? NO_INNER : pairName;
    }

    public int pairMeta() {
        return pairMeta;
    }

    public Block pairBlock() {
        if (!hasPair()) {
            return null;
        }
        return Block.getBlockFromName(pairName);
    }

    /** {@code name} 传 null 或空串表示清空。 */
    public void setPair(String name, int meta) {
        String n = (name == null) ? NO_INNER : name;
        if (n.equals(pairName) && meta == pairMeta) {
            return;
        }
        pairName = n;
        pairMeta = n.length() == 0 ? 0 : meta;
        needsSync = true;
        markDirty();
        if (worldObj != null && !worldObj.isRemote) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        } else if (worldObj != null) {
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }

    // ------------------------------------------------------------ 内嵌材质
    public boolean hasInner() {
        return innerName != null && innerName.length() > 0;
    }

    public String innerName() {
        return innerName == null ? NO_INNER : innerName;
    }

    public int innerMeta() {
        return innerMeta;
    }

    /**
     * 客户端渲染用：把注册名解回 Block。服务端的注册表里也有同一张表，
     * 但服务端不需要图标，所以这个只在客户端被调到。
     */
    public Block innerBlock() {
        if (!hasInner()) {
            return null;
        }
        return Block.getBlockFromName(innerName);
    }

    /** {@code name} 传 null 或空串表示清空内嵌材质，退回空框架。 */
    public void setInner(String name, int meta) {
        String n = (name == null) ? NO_INNER : name;
        if (n.equals(innerName) && meta == innerMeta) {
            return;
        }
        innerName = n;
        innerMeta = n.length() == 0 ? 0 : meta;
        needsSync = true;
        markDirty();
        if (worldObj != null && !worldObj.isRemote) {
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        } else if (worldObj != null) {
            // 客户端本地放置时立即重画，不然要等区块重建才看得见
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }

    /**
     * 这一格身上有没有值得发给客户端的东西。
     * <p>{@code needsSync} 也算 —— 它是"刚被清空过"，数据是 0 但客户端还留着旧值。
     */
    private boolean hasAnyData() {
        return data != 0 || extra != 0 || mark != 0 || film != 0 || pos != 0
                || needsSync || hasInner() || hasPair();
    }

    /** 服务端用：这一格有没有值得主动推给客户端的东西（和 {@link #hasAnyData} 同义，
     * 只是 {@code needsSync} 对客户端没意义，别把它算进"要推"的判据里）。 */
    public boolean shouldSync() {
        return data != 0 || extra != 0 || mark != 0 || film != 0 || pos != 0
                || hasInner() || hasPair();
    }

    /**
     * 客户端收到 {@link PacketDecorSync} 后整份覆盖（0.38.0）。
     *
     * <p>不调 {@link #setData}/{@link #setExtra}：那三个 setter 会置 {@code needsSync}
     * 并 markDirty —— 客户端上这些都没有意义，而且 {@code needsSync} 一旦为真，
     * 客户端的 {@code getDescriptionPacket} 就会参与原版那套同步，白白多一条错路。
     * 这里直接写字段，只留一次重绘。
     */
    public void applySync(PacketDecorSync m) {
        data = m.data;
        extra = m.extra;
        mark = m.mark;
        film = m.film;
        pos = DecorPos.of(m.pos);
        MarkIcons.invalidate();
        innerName = (m.inner == null || m.inner.length() == 0) ? NO_INNER : m.inner;
        innerMeta = m.innerMeta;
        pairName = (m.pair == null || m.pair.length() == 0) ? NO_INNER : m.pair;
        pairMeta = m.pairMeta;
        DecorDiag.log("CLT sync " + xCoord + "," + yCoord + "," + zCoord
                + " d=0x" + Integer.toHexString(data) + " e=0x" + Integer.toHexString(extra)
                + " m=0x" + Integer.toHexString(mark));
        if (worldObj != null && worldObj.isRemote) {
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }

    /**
     * 区块刚加载的那几 tick，主动把数据往客户端推一次（0.33.0）。
     *
     * <p><b>为什么必须有这一段。</b>1.7.10 里方块实体的数据只有一条路能到客户端：
     * {@code getDescriptionPacket} 被 {@code markBlockForUpdate} 触发，由
     * {@code WorldServer} 的待发列表发出。而<b>区块从磁盘重新加载时，没有任何
     * 事件会去调 {@code markBlockForUpdate}</b> —— 世界一存一读，客户端手里就
     * 只剩一个空实体。
     *
     * <p>Angelica（本整合包 2.2.43）把这件事放大了：它的 {@code MixinChunk.fillChunk}
     * 在客户端收到区块后自己 {@code block.createTileEntity(...)} 造一个<b>全新空实体</b>，
     * 然后 {@code AwaitingDescriptor.begin} 等 100 tick 内来的描述包；
     * 等不到就 {@code NEVER_SENT.add(类)} 把这个类拉黑、以后连等都不等
     * （日志里的 {@code TileDecor declares getDescriptionPacket() but never sent one}）。
     * 于是"退出存档重进，印记/染色/标线全没了"—— 而存档里 {@code e} 键明明还在。
     *
     * <p>修法就是补上那段"没人调"的触发：新实体头几 tick 自己喊一次。只对
     * {@link #hasAnyData()} 为真的格发，所以满世界没装饰的方块仍然一个包不发。
     * 走远再回来时实体是新实例、计数归零，会自然重发一次。
     */
    @Override
    public void updateEntity() {
        super.updateEntity();
        if (worldObj == null || worldObj.isRemote || bootTicks > 2) {
            return;
        }
        bootTicks++;
        if (hasAnyData()) {
            DecorDiag.log("SRV boot " + xCoord + "," + yCoord + "," + zCoord
                    + " d=0x" + Integer.toHexString(data) + " e=0x" + Integer.toHexString(extra)
                    + " tick" + bootTicks);
            worldObj.markBlockForUpdate(xCoord, yCoord, zCoord);
        }
    }

    /** 从"新实体"起算的 tick 数，只用来卡住上面那段自举，不进 NBT。 */
    private int bootTicks;

    @Override
    public Packet getDescriptionPacket() {
        // 绝大多数方块没有装饰，data 也一直是 0 —— 这些一个包都不发。
        // 只有"现在有装饰"、"刚被清空过"、"内嵌了材质"或"有第二组状态"才发。
        // 框架块即使一点装饰都没加也必须发，否则客户端根本不知道里面塞了什么。
        if (!hasAnyData()) {
            return null;
        }
        needsSync = false;
        NBTTagCompound tag = new NBTTagCompound();
        writeToNBT(tag);
        DecorDiag.log("SRV desc " + xCoord + "," + yCoord + "," + zCoord
                + " d=0x" + Integer.toHexString(data) + " e=0x" + Integer.toHexString(extra)
                + (tag.hasKey("e") ? " [has e]" : " [NO e]"));
        return new S35PacketUpdateTileEntity(xCoord, yCoord, zCoord, 1, tag);
    }

    @Override
    public void writeToNBT(NBTTagCompound tag) {
        super.writeToNBT(tag);
        tag.setInteger("d", data);
        if (extra != 0) {
            tag.setInteger("e", extra);
        }
        if (mark != 0) {
            tag.setInteger("m", mark);
        }
        if (film != 0) {
            tag.setInteger("f", film);
        }
        if (pos != 0) {
            tag.setInteger("p", pos);
        }
        if (hasInner()) {
            tag.setString("bi", innerName);
            tag.setInteger("bm", innerMeta);
        }
        if (hasPair()) {
            tag.setString("pi", pairName);
            tag.setInteger("pm", pairMeta);
        }
    }

    @Override
    public void readFromNBT(NBTTagCompound tag) {
        super.readFromNBT(tag);
        data = tag.getInteger("d");        // 旧存档没有这个键 -> 0 -> "不流动、不接红石、没印记"，和 0.13.0 行为一致
        extra = tag.hasKey("e") ? tag.getInteger("e") : 0;
        mark = tag.hasKey("m") ? tag.getInteger("m") : 0;
        film = tag.hasKey("f") ? tag.getInteger("f") : 0;
        pos = tag.hasKey("p") ? DecorPos.of(tag.getInteger("p")) : DecorPos.OUTER;
        MarkIcons.invalidate();
        MarkIcons.invalidate();
        innerName = tag.hasKey("bi") ? tag.getString("bi") : NO_INNER;
        innerMeta = tag.hasKey("bm") ? tag.getInteger("bm") : 0;
        pairName = tag.hasKey("pi") ? tag.getString("pi") : NO_INNER;
        pairMeta = tag.hasKey("pm") ? tag.getInteger("pm") : 0;
        DecorDiag.log(DecorDiag.side(worldObj != null && worldObj.isRemote)
                + "readNBT " + xCoord + "," + yCoord + "," + zCoord
                + " d=0x" + Integer.toHexString(data) + " e=0x" + Integer.toHexString(extra)
                + " m=0x" + Integer.toHexString(mark) + " f=0x" + Integer.toHexString(film)
                + " inner=" + innerName);
        // 客户端收到 S35 后也会走这里，得让它把这块重画一遍，
        // 否则要等区块因为别的原因重建才看得到效果
        if (worldObj != null && worldObj.isRemote) {
            DecorSyncTicker.markAround(worldObj, xCoord, yCoord, zCoord);
        }
    }
}
