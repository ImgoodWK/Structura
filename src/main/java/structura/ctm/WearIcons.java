package structura.ctm;

import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import structura.decor.DecorExtra;
import structura.render.SubIcon;

/** All passes use the same signed face coordinates, neighbour mask and material slot. */
public final class WearIcons {
    public static final int N = WearLayout.GRID;
    public static final int CRACK = 6;

    private static final class Sheet {
        final IIcon base;
        final IIcon[] tiles = new IIcon[WearLayout.COUNT];

        Sheet(IIcon icon, int type) {
            base = icon;
            float pad = (WearLayout.PAD + 0.5f) / WearLayout.pitch(type);
            for (int i = 0; i < tiles.length; i++) {
                int a = i % N, b = i / N;
                tiles[i] = new SubIcon(icon, (a + pad) / N, (a + 1 - pad) / N,
                        (b + pad) / N, (b + 1 - pad) / N);
            }
        }
    }

    private static Sheet[][] table() {
        return new Sheet[DecorExtra.WEAR_SLOTS][DecorExtra.WEAR_MAX + 1];
    }

    private static final Sheet[][] BASE = table(), MASK = table(), GLOW = table();
    private static final Sheet[] FLOOR_RUST = new Sheet[DecorExtra.WEAR_MAX + 1];
    public static volatile boolean filmByTesr;
    public static volatile int skippedByTesr;

    // Rendering can overlap a chunk worker. Never use another thread's active slot.
    private static final class Pass {
        int type, strength, slot;
        boolean glow;
    }
    private static final ThreadLocal<Pass> PASS = new ThreadLocal<Pass>() {
        @Override protected Pass initialValue() { return new Pass(); }
    };

    public static boolean active() { return PASS.get().slot != 0; }
    public static int slotOfActive() { return PASS.get().slot; }
    public static int effType() { return PASS.get().type; }
    public static void glow(boolean enabled) { PASS.get().glow = enabled; }
    public static boolean ready() { return BASE[1][1] != null; }
    public static boolean glowReady() { return GLOW[DecorExtra.WEAR_WATER][1] != null; }
    public static boolean maskReady() { return maskReady(DecorExtra.WEAR_WATER); }
    public static boolean maskReady(int t) { return valid(t, 1) && MASK[t][1] != null; }

    private static boolean valid(int t, int k) {
        return t > 0 && t < DecorExtra.WEAR_SLOTS && k > 0 && k <= DecorExtra.WEAR_MAX;
    }

    private static void register(Sheet[] row, int t, int k, IIcon icon) {
        // Multiple blocks register the same sprite. A resource reload replaces it.
        if (row[k] == null || row[k].base != icon) row[k] = new Sheet(icon, t);
    }
    public static void attach(int t, int k, IIcon icon) { register(BASE[t], t, k, icon); }
    public static void attachFloorRust(int k, IIcon icon) { register(FLOOR_RUST, 1, k, icon); }
    public static void attachMask(int t, int k, IIcon icon) { register(MASK[t], t, k, icon); }
    public static void attachGlow(int t, int k, IIcon icon) { register(GLOW[t], t, k, icon); }
    public static IIcon slotBase(int t, int k) {
        return valid(t, k) && BASE[t][k] != null ? BASE[t][k].base : null;
    }

    public static void begin(int type, int strength) { begin(type, strength, 0); }
    public static void begin(int type, int strength, int film) {
        Pass p = PASS.get();
        p.type = DecorExtra.effType(type, film);
        p.strength = strength;
        p.slot = valid(p.type, strength) ? DecorExtra.choiceOf(p.type, film) : 0;
        p.glow = false;
    }
    public static void end() {
        Pass p = PASS.get();
        p.slot = p.type = p.strength = 0;
        p.glow = false;
    }

    public static IIcon activeIcon(IBlockAccess w, int x, int y, int z, int side) {
        Pass p = PASS.get();
        return iconAt(w, x, y, z, side, p.type, p.strength);
    }

    public static IIcon iconAt(IBlockAccess w, int x, int y, int z, int side, int type, int k) {
        Pass p = PASS.get();
        int slot = p.type == type && p.slot > 0 ? p.slot
                : DecorExtra.choiceOf(type, DecorExtra.filmAt(w, x, y, z));
        return face(w, x, y, z, side, type, k, slot, false);
    }

    public static IIcon maskIcon(IBlockAccess w, int type, int k, int side, int x, int y, int z) {
        return face(w, x, y, z, side, type, k, type, true);
    }

    static IIcon face(IBlockAccess w, int x, int y, int z, int side, int type, int k,
                      int slot, boolean white) {
        if (!valid(slot, k) || side < 0 || side > 5) return null;
        Sheet sheet = white ? MASK[slot][k] : PASS.get().glow ? GLOW[slot][k]
                : slot == 1 && side < 2 ? FLOOR_RUST[k] : BASE[slot][k];
        if (sheet == null) return null;
        int mask = WearCut.mask(w, x, y, z, side, type);
        return sheet.tiles[WearLayout.tile(mask, type, side, x, y, z)];
    }

    private WearIcons() {}
}
