package structura.carve;

import net.minecraft.item.ItemStack;

/** Optional per-face controls. Zero retains the original surface and ink. */
public final class FaceStyle {
    public static final int PROFILE=15, TURN=16, FLIP=17, DEPTH=18, RIM=19, LIGHT=20,
            RED=21, GREEN=22, BLUE=23, TINT=24, FONT=25, MARGIN=26, ALIGN=27, FLOW=28;
    public static final int BRUSH=29, TRIM=30, SIGNAL=31;
    public static final int[] LIMIT = {7,4,2,4,5,3,256,256,256,2,3,5,3,3,8,8,6};
    private static final int[] SHIFT = {0,3,5,6,8,11,0,8,16,24,25,27,0,0};
    private FaceStyle() {}

    public static int pack(ItemStack pen, int start, int end) {
        int v = 0;
        for (int i = start; i <= end; i++) v |= CarveCfg.get(pen,i) << SHIFT[i-PROFILE];
        return v;
    }
    static void restore(ItemStack pen, int bits, int start, int end) {
        for (int i=start; i<=end; i++) {
            int n = LIMIT[i-PROFILE];
            int mask = Integer.highestOneBit(n-1)*2-1;
            CarveCfg.set(pen,i,(bits >>> SHIFT[i-PROFILE]) & mask);
        }
    }
    public static double depth(int style) {
        switch ((style >> 6) & 3) {
            case 1: return .4;
            case 2: return .72;
            case 3: return 1.35;
            default: return 1;
        }
    }
    public static int rgb(int ink) {
        return (ink & 255) << 16 | (ink & 65280) | (ink >>> 16 & 255);
    }
    public static double distance(int style, double a, double b) {
        double x = a - .5, y = b - .5;
        if ((style & 32) != 0) x = -x;
        for (int i=0;i<((style>>3)&3);i++) {
            double t=x; x=-y; y=t;
        }
        double u=Math.abs(x), v=Math.abs(y);
        double h=.4375, box=h-Math.max(u,v);
        switch (style & 7) {
            case 1: return Math.min(h-v, .428-u*.8660254-v*.5);
            case 2: return Math.min(box,h-(u+v)*.70710678);
            case 3: return (h-u-v)*.70710678;
            case 4: return .24-Math.hypot(Math.max(0,u-.1975),v);
            case 5: return Math.min(box,.165-Math.min(u,v));
            case 6: return Math.min(box,(.60-x-y)*.70710678);
            default: return box;
        }
    }
}
