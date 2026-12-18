package structura.carve;

import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import structura.decor.DecorData;
import structura.decor.DecorMark;

/** Pen-only preferences. A preset contains neither inventory nor locks. */
public final class PenDesign {
    private PenDesign() {}
    public static final int SHAPE=1, SLOT=2, INK=4, LABEL=8;
    public static int locks(ItemStack pen) {
        NBTTagCompound tag=pen==null?null:pen.getTagCompound();
        return tag==null?0:tag.hasKey("pins")?tag.getByte("pins")&15:tag.getBoolean("lockShape")?SHAPE:0;
    }
    static int toggle(ItemStack pen,int index) {
        int next=locks(pen)^(1<<index);
        CarveCfg.tagOf(pen).setByte("pins",(byte)next);
        return next;
    }
    static boolean locked(int locks,int field) {
        if (field==CarveCfg.F_SEL) return (locks&SLOT)!=0;
        if (field>=FaceStyle.RED && field<=FaceStyle.TINT) return (locks&INK)!=0;
        if (field==CarveCfg.F_MODE || field==FaceStyle.TRIM || field==FaceStyle.BRUSH) return false;
        if (field<CarveCfg.F_TEXT_TIER || field>=FaceStyle.PROFILE && field<=FaceStyle.LIGHT)
            return (locks&SHAPE)!=0;
        return (locks&LABEL)!=0;
    }
    public static int rgb(ItemStack pen) {
        return FaceStyle.rgb(FaceStyle.pack(pen,FaceStyle.RED,FaceStyle.BLUE));
    }
    public static int source(CarveData face,int side,int decor,int mark) {
        if (face.hasText(side) && !face.signal(side) && (face.ink(side)&0x1000000)!=0)
            return FaceStyle.rgb(face.ink(side));
        if (!DecorMark.off(mark)) return DecorMark.rgb(mark);
        return DecorData.isPlain(decor)?-1:DecorData.rgb(decor);
    }
    // A colour match never creates a new layer and never changes lighting or physical materials.
    static boolean recolor(CarveData face,int[] decor,int from,int to) {
        boolean changed=false;
        if (!DecorData.isPlain(decor[0]) && DecorData.rgb(decor[0])==from) {
            decor[0]=DecorData.withRgb(decor[0],to);
            changed=true;
        }
        if (!DecorMark.off(decor[2]) && DecorMark.rgb(decor[2])==from) {
            decor[2]=DecorMark.withRgb(decor[2],to);
            changed=true;
        }
        for (int i=0;i<6;i++) {
            int ink=face.ink(i);
            if (face.hasText(i) && !face.signal(i) && (ink&0x1000000)!=0 && FaceStyle.rgb(ink)==from) {
                face.setInk(i,(ink&~0xffffff)|FaceStyle.rgb(to));
                changed=true;
            }
        }
        return changed;
    }
    public static String hex(int rgb) { return String.format("#%06X",rgb&0xffffff); }

    // Mirror before turning clockwise, matching the blueprint cell transform.
    static int[] transformStamp(int[] rows,int turn,boolean mirror) {
        if (rows==null || (turn==0 && !mirror)) return rows;
        int n=rows.length;
        int[] result=new int[n];
        for (int y=0;y<n;y++) for (int x=0;x<n;x++) if ((rows[y]&(1<<x))!=0) {
            int a=mirror?n-1-x:x, b=y;
            for (int r=0;r<turn;r++) { int tmp=a; a=n-1-b; b=tmp; }
            result[b]|=1<<a;
        }
        return result;
    }
    static int transformMark(int mark,int turn,boolean mirror) {
        if (DecorMark.mode(mark)!=DecorMark.MODE_MANUAL) return mark;
        int edges=DecorMark.edges(mark),mapped=0;
        for (int i=0;i<4;i++) if ((edges&(1<<i))!=0) mapped|=1<<(((mirror?-i:i)+turn)&3);
        return DecorMark.withEdges(mark,mapped);
    }
}
