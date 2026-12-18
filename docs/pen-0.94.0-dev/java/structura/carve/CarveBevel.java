package structura.carve;

import net.minecraft.client.renderer.Tessellator;

import cpw.mods.fml.common.FMLLog;

/**
 * 雕刻这一刻的坡面法线。
 *
 * <p>凹槽和凸台的几何贴在宿主面上，只外推 {@link CarveMesh#EPS}。
 * 真把洞底推进方块里，会被不透明的宿主面挡住。所以凹凸的「高度」写在法线上：
 * 槽壁朝洞内偏、垫子外圈朝外偏，洞底和垫子顶保持面法线。
 * 材质自己的 labPBR {@code _n} 仍跟反照图走，这里是额外的一整面坡度。
 *
 * <p>{@code RenderBlocks.renderFaceXxx} 不调用 {@code setNormal}，
 * 四个顶点沿用调用前设好的那条法线（{@code addVertex} 当时把 {@code normal} 字段抄进缓冲）。
 * 所以画每一块之前设一次就行，不必换 {@code Tessellator} 实例。
 * 没开坡面时调用方改回这条面自己的法线，避免槽壁的倾斜漏到下一块。
 */
public final class CarveBevel {

    /** 坡面相对面法线的偏角强度。约 40°，光影下能读出凹或凸。 */
    public static final float SLOPE = 0.85F;

    private static boolean active;
    private static float nx = 0.0F;
    private static float ny = 1.0F;
    private static float nz = 0.0F;
    private static boolean logged;

    private CarveBevel() {
    }

    /** 这一批四边形用这条法线（不必单位长度）。 */
    public static void use(float x, float y, float z) {
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        if (len < 1.0E-5F) {
            active = false;
            return;
        }
        nx = x / len;
        ny = y / len;
        nz = z / len;
        active = true;
    }

    /** 这一批用方块自己的面法线。 */
    public static void face() {
        active = false;
    }

    public static boolean active() {
        return active;
    }

    /** 把当前坡面法线写进正在用的 Tessellator。没开坡面时什么也不做。 */
    public static void apply() {
        if (!active) {
            return;
        }
        Tessellator.instance.setNormal(nx, ny, nz);
        if (!logged) {
            logged = true;
            FMLLog.info("[Structura] 雕刻坡面法线已挂上");
        }
    }
}
