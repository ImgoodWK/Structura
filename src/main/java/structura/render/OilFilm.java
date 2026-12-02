package structura.render;

/**
 * 油污的薄膜虹彩（0.61.0，0.62.0 起默认关闭）。
 *
 * <p><b>0.62.0 现状</b>：实机上这一层每帧 TESR 加法在 Angelica/Iris 下把 GL
 * 状态搞坏（日志刷 {@code GL_INVALID_ENUM}）而肉眼看不到效果，所以
 * {@code TileDecorRenderer} 默认不再调用它。油膜色改由 {@code gen_wear_big.py}
 * 直接烘进 {@code ctm_wear/2/*} 的 albedo。本类保留供
 * {@code -Dstructura.wear.irid=true} 显式开启时再试，不是现役渲染路径。
 *
 * <h3>为什么能不做着色器</h3>
 * 1.7.10 + Iris 下没法给单一方块塞一段自定义 GLSL，但油污主体是烘进网格的、
 * <b>虹彩可以另画一遍</b>：借水渍那条 TESR 路，每帧现发顶点，颜色在 Java 里按
 * 顶点位置、面法线和相机位置算。顶点色再乘一张 RGB 全白的遮罩，加法混合叠在
 * 原有油污上 —— 于是转动视角时色带会真的滑动，而不是一张固定彩虹贴图。
 *
 * <h3>物理近似</h3>
 * 薄膜干涉的反射峰满足 {@code 2·n·d·cosθt = (m+½)λ}。这里按三个波长
 * （680/545/440nm）各算一个余弦，再去掉三色重叠产生的灰底。厚度场在**世界坐标**
 * 上连续，所以相邻方块共享边缘的膜厚，不会一格一格跳色。
 *
 * <p>离线标定（{@code buildj/tmp/oilfilm_tune.py}）：380~900nm、相位偏移
 * 0/0.8/1.8、去饱和 0.82 这组最像自然油膜 —— 掠射偏青紫、俯视出金红，
 * 没有色轮方案那种"彩虹旗"感。数值别随手改，那张对比图是四组里选出来的。
 */
public final class OilFilm {

    private static final double PI = Math.PI;
    private static final double N_FILM = 1.38D;
    private static final double LAMBDA_R = 680.0D;
    private static final double LAMBDA_G = 545.0D;
    private static final double LAMBDA_B = 440.0D;
    private static final double PHASE_G = 0.80D;
    private static final double PHASE_B = 1.80D;
    /** 去饱和：三色都高的地方要么灰白、要么荧光，压掉共同分量只留色差。 */
    private static final float SAT = 0.82F;
    /** 加法混合前的强度。0.62 是离线对比图里"看得见但不发光"的档位。 */
    private static final float GAIN = 0.62F;

    private OilFilm() {
    }

    /**
     * 世界坐标上的膜厚（0..1）。三层 value noise：格尺度、半格尺度、纹尺度。
     * 坐标按世界取，不做 5 格取模 —— 那样会在 5 格边界上突然换一整套色带。
     */
    public static float thickness(double x, double y, double z) {
        return (float) (0.55D * noise(x, y, z, 0.46D, 0)
                + 0.30D * noise(x, y, z, 0.21D, 3)
                + 0.15D * noise(x, y, z, 0.11D, 7));
    }

    /**
     * 算这一点的虹彩颜色，写进 {@code out[0..2]}（0..1）。
     *
     * @param side 面号 0 下 / 1 上 / 2 北 / 3 南 / 4 西 / 5 东
     * @param camX/camY/camZ 相机世界坐标（TESR 里由 {@code x-dx} 还原）
     */
    public static void color(double px, double py, double pz, int side,
                             float thick, double camX, double camY, double camZ,
                             float[] out) {
        double nx = 0.0D, ny = 0.0D, nz = 0.0D;
        switch (side) {
            case 0: ny = -1.0D; break;
            case 1: ny = 1.0D; break;
            case 2: nz = -1.0D; break;
            case 3: nz = 1.0D; break;
            case 4: nx = -1.0D; break;
            default: nx = 1.0D; break;
        }
        double vx = camX - px;
        double vy = camY - py;
        double vz = camZ - pz;
        double len = Math.sqrt(vx * vx + vy * vy + vz * vz);
        double ci = len > 1.0E-5D ? (nx * vx + ny * vy + nz * vz) / len : 1.0D;
        if (ci < 0.0D) {
            ci = 0.0D;
        } else if (ci > 1.0D) {
            ci = 1.0D;
        }
        // Snell：sinθt = sinθi / n。掠射时 cosθt 仍有 0.72，所以色带不会在边上糊掉。
        double sin2 = 1.0D - ci * ci;
        double ct = Math.sqrt(Math.max(0.02D, 1.0D - sin2 / (N_FILM * N_FILM)));
        double d = 380.0D + 520.0D * thick;
        // 小幅方位项：绕着同一片油膜走时，俯视角没变也能看到一点色带滑动。
        double phase = 4.0D * PI * N_FILM * d * ct
                + (len > 1.0E-5D ? Math.atan2(vz, vx) * 0.25D : 0.0D);

        float r = (float) (0.5D + 0.5D * Math.cos(phase / LAMBDA_R));
        float g = (float) (0.5D + 0.5D * Math.cos(phase / LAMBDA_G + PHASE_G));
        float b = (float) (0.5D + 0.5D * Math.cos(phase / LAMBDA_B + PHASE_B));
        float lo = Math.min(r, Math.min(g, b));
        out[0] = (lo + (r - lo) * SAT) * GAIN;
        out[1] = (lo + (g - lo) * SAT) * GAIN;
        out[2] = (lo + (b - lo) * SAT) * GAIN;
    }

    private static float h2(int x, int y, int z, int seed) {
        int n = x * 374761393 + y * 668265263 + z * 1442695041 + seed * 1274126177;
        n = (n >>> 13) ^ n;
        n = (int) (n * 2246822519L);
        return (float) (((n >>> 16) & 0xffff) / 65535.0D);
    }

    private static float noise(double x, double y, double z, double scale, int seed) {
        double fx = x / scale;
        double fy = y / scale;
        double fz = z / scale;
        int ix = (int) Math.floor(fx);
        int iy = (int) Math.floor(fy);
        int iz = (int) Math.floor(fz);
        double tx = fx - ix, ty = fy - iy, tz = fz - iz;
        double sx = tx * tx * (3.0D - 2.0D * tx);
        double sy = ty * ty * (3.0D - 2.0D * ty);
        double sz = tz * tz * (3.0D - 2.0D * tz);
        double acc = 0.0D;
        for (int dz = 0; dz < 2; dz++) {
            double wz = dz == 0 ? 1.0D - sz : sz;
            for (int dy = 0; dy < 2; dy++) {
                double wy = dy == 0 ? 1.0D - sy : sy;
                for (int dx = 0; dx < 2; dx++) {
                    double wx = dx == 0 ? 1.0D - sx : sx;
                    acc += wx * wy * wz * h2(ix + dx, iy + dy, iz + dz, seed);
                }
            }
        }
        return (float) acc;
    }
}
