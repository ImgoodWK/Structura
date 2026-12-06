package structura.panel;

import net.minecraft.block.Block;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;

/**
 * 定制装饰板的两格材质（0.76.0）。
 *
 * <h3>为什么只有"方块名 + meta"，不存图标</h3>
 * 1.7.10 的方块图标是<b>客户端</b>才有的对象（{@code IIcon} 来自贴图图集），
 * 服务端根本没有。服务端只认"哪个方块的第几档"，等客户端要画的时候再解析成图标。
 * 这也顺带让存档、物品 NBT、网络包三处用同一份数据。
 *
 * <h3>为什么用方块注册名而不是数字 id</h3>
 * 数字 id 在 1.7.10 里跨存档是会变的（模组加载顺序、动态 id 分配）。注册名
 * （{@code modid:name}）才是稳定键，{@link Block#getBlockFromName(String)} 直接能反查。
 *
 * <p>两格 = 一块 64×64 沿对角线对分的两个三角形，和汉麻装饰板的几何一致：
 * 格 0 是右上那一半，格 1 是左下那一半。
 */
public final class PanelData {

    /** 格数。以后要出 2×2 四格的版本，改这里 + 渲染器的三角形表。 */
    public static final int CELLS = 2;

    private final String[] name;
    private final int[] meta;
    private final boolean[] glow;

    public PanelData() {
        name = new String[CELLS];
        meta = new int[CELLS];
        glow = new boolean[CELLS];
        for (int i = 0; i < CELLS; i++) {
            name[i] = "";
        }
    }

    // ------------------------------------------------------------ 读
    /** 这一格有没有材质。 */
    public boolean filled(int cell) {
        return cell >= 0 && cell < CELLS && name[cell].length() > 0;
    }

    /** 方块注册名，空格返回空串（不是 null，方便直接拼 NBT）。 */
    public String name(int cell) {
        return name[cell] == null ? "" : name[cell];
    }

    public int meta(int cell) {
        return meta[cell];
    }

    public boolean glow(int cell) {
        return glow[cell];
    }

    /**
     * 解析成方块。
     * <p>返回 null 的情况有三种，都要当"这格是空的"处理：注册名是空的、
     * 那个模组被卸了、方块被删了。渲染器不能因为存档里留了个不存在的 id 就崩。
     */
    public Block block(int cell) {
        if (!filled(cell)) {
            return null;
        }
        Block b = Block.getBlockFromName(name[cell]);
        return b == net.minecraft.init.Blocks.air ? null : b;
    }

    // ------------------------------------------------------------ 写
    public void set(int cell, Block block, int m, boolean g) {
        if (cell < 0 || cell >= CELLS) {
            return;
        }
        String n = block == null ? "" : Block.blockRegistry.getNameForObject(block);
        name[cell] = n == null ? "" : n;
        meta[cell] = name[cell].length() == 0 ? 0 : m;
        glow[cell] = name[cell].length() > 0 && g;
    }

    public void clear(int cell) {
        set(cell, null, 0, false);
    }

    public void copyFrom(PanelData o) {
        for (int i = 0; i < CELLS; i++) {
            name[i] = o.name(i);
            meta[i] = o.meta(i);
            glow[i] = o.glow(i);
        }
    }

    /** 两格都空 = 空白板。 */
    public boolean isBlank() {
        for (int i = 0; i < CELLS; i++) {
            if (filled(i)) {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------ NBT
    public void write(NBTTagCompound tag) {
        for (int i = 0; i < CELLS; i++) {
            tag.setString("c" + i + "i", name(i));
            tag.setInteger("c" + i + "m", meta[i]);
            tag.setBoolean("c" + i + "g", glow[i]);
        }
    }

    public void read(NBTTagCompound tag) {
        for (int i = 0; i < CELLS; i++) {
            name[i] = tag.hasKey("c" + i + "i") ? tag.getString("c" + i + "i") : "";
            meta[i] = tag.hasKey("c" + i + "m") ? tag.getInteger("c" + i + "m") : 0;
            glow[i] = tag.hasKey("c" + i + "g") && tag.getBoolean("c" + i + "g");
        }
    }

    // ------------------------------------------------------------ 物品
    /** 从物品 NBT 取一份；没有 NBT 就是空白板（不返回 null，省得每处判空）。 */
    public static PanelData of(ItemStack stack) {
        PanelData d = new PanelData();
        if (stack != null && stack.hasTagCompound()) {
            d.read(stack.getTagCompound());
        }
        return d;
    }

    /** 把这份数据写进物品 NBT。空白板也要写（否则"清空"之后旧的格子会留在 NBT 里）。 */
    public void applyTo(ItemStack stack) {
        if (stack == null) {
            return;
        }
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null) {
            tag = new NBTTagCompound();
            stack.setTagCompound(tag);
        }
        write(tag);
    }
}
