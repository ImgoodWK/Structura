package structura.ctm;

import java.util.Arrays;

/**
 * Shared by the offline material baker and the client. Directions run clockwise in
 * texture space (N E S W). Bits 4..7 denote complete NE SE SW NW squares only.
 * Both owners of an edge hash its lower U/V endpoint, even across chunk boundaries.
 */
public final class WearLayout {
    // 22*24 and 22*32 are multiples of 16 for the game's four mip levels.
    public static final int GRID = 22;
    public static final int PAD = 2;
    public static int pitch(int slot) { return slot >= 6 ? 32 : 24; }
    public static final int COUNT = GRID * GRID;
    public static final int[] DU = {0, 1, 0, -1};
    public static final int[] DV = {-1, 0, 1, 0};
    private static final int[] START = new int[256];
    private static final int[] COPIES = new int[256];
    static {
        Arrays.fill(START, -1);
        int total = 0;
        for (int m = 0; m < 256; m++) {
            if (normalize(m) != m) continue;
            // Each joined edge has two independent crossing profiles. Spend the
            // remaining 51 cells on isolated marks, tips and straight runs.
            int degree = Integer.bitCount(m & 15);
            int copies = m == 0 ? 12 : degree == 1 ? 4 : m == 5 || m == 10 ? 3 : 1;
            COPIES[m] = copies;
            START[m] = total;
            total += copies << degree;
        }
        if (total != COUNT) throw new AssertionError(total);
    }

    private WearLayout() {}

    public static int normalize(int m) {
        int out = m & 15;
        for (int d = 0; d < 4; d++) {
            int two = (1 << d) | (1 << ((d + 1) & 3));
            if ((m & two) == two) out |= m & (16 << d);
        }
        return out;
    }

    /** The two ends of an edge, ordered in increasing U or V, independent of its owner. */
    public static int corners(int m, int d) {
        int first = d == 0 ? 3 : d == 1 ? 0 : d == 2 ? 2 : 3;
        int last = d == 0 ? 0 : d == 1 ? 1 : d == 2 ? 1 : 2;
        return ((m >> (first + 4)) & 1) | ((m >> (last + 3)) & 2);
    }

    public static int hash(int a, int b, int salt) {
        int h = a * 374761393 + b * 668265263 + salt * 1274126177;
        h = (h ^ (h >>> 13)) * 1274126177;
        return (h ^ (h >>> 16)) & 0x7fffffff;
    }

    public static int u(int side, int x, int z) {
        return side == 2 ? -x : side == 4 ? z : side == 5 ? -z : x;
    }

    public static int v(int side, int y, int z) {
        return side < 2 ? z : -y;
    }

    public static int tile(int mask, int type, int side, int x, int y, int z) {
        int a = u(side, x, z), b = v(side, y, z);
        int plane = side < 2 ? y : side < 4 ? z : x;
        int seed = hash(plane, side, type == 8 ? 7 : type);
        int bits = 0;
        for (int d = 0; d < 4; d++) {
            int h = hash(a + (d == 1 ? 1 : 0), b + (d == 2 ? 1 : 0), seed + (d & 1));
            bits |= (h & 1) << d;
        }
        return index(normalize(mask), bits, hash(a, b, seed + 2));
    }

    public static int copies(int m) { return COPIES[m]; }

    public static int index(int m, int bits, int variant) {
        int i = variant % COPIES[m];
        for (int d = 0; d < 4; d++) {
            if ((m & 1 << d) != 0) i = 2 * i + ((bits >> d) & 1);
        }
        return START[m] + i;
    }
}
