package structura.ctm;

import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.IBlockAccess;
import structura.decor.DecorExtra;
import structura.decor.IDecorHost;

/** Read only the visible plane's one-cell halo. No world state survives a redraw. */
public final class WearCut {
    private WearCut() {}

    public static boolean known(int type) {
        return type > 0 && type < DecorExtra.WEAR_COUNT;
    }

    public static boolean same(IBlockAccess world, int x, int y, int z, int type) {
        if (world == null || y < 0 || y >= 256 || !known(type)) return false;
        TileEntity te = world.getTileEntity(x, y, z);
        if (!(te instanceof IDecorHost)) return false;
        IDecorHost host = (IDecorHost) te;
        int extra = host.extraData(), film = host.filmData();
        int level = DecorExtra.wearStrength(extra);
        return level>=1 && level<=DecorExtra.WEAR_MAX && DecorExtra.effTypeOf(extra, film)==type;
    }

    public static int mask(IBlockAccess world, int x, int y, int z, int side, int type) {
        int[] u = BorderIcons.uDir(side), v = BorderIcons.vDir(side);
        int m = 0;
        for (int d = 0; d < 8; d++) {
            int i = d & 3, j = (i + 1) & 3;
            int a = WearLayout.DU[i], b = WearLayout.DV[i];
            if (d >= 4) {
                int pair = (1 << i) | (1 << j);
                if ((m & pair) != pair) continue;
                a += WearLayout.DU[j];
                b += WearLayout.DV[j];
            }
            if (same(world, x + a * u[0] + b * v[0], y + a * u[1] + b * v[1],
                    z + a * u[2] + b * v[2], type)) m |= 1 << d;
        }
        return m;
    }
}
