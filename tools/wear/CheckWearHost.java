import java.lang.reflect.Proxy;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;
import structura.ctm.WearCut;
import structura.ctm.WearIcons;
import structura.ctm.WearLayout;
import structura.decor.DecorExtra;
import structura.decor.DecorFilm;
import structura.decor.IDecorHost;

/** Headless fixture. Exercises the compiled host query and material sampling, with no client or save. */
public final class CheckWearHost {
    static class Host extends TileEntity implements IDecorHost {
        int extra,film;
        Host(int type,int k,int flags) {
            extra=DecorExtra.withWearStrength(DecorExtra.withWear(0,type),k);
            film=flags;
        }
        public int extraData(){ return extra; }
        public void setExtraData(int value){ extra=value; }
        public int filmData(){ return film; }
        public void setFilmData(int value){ film=value; }
        public int decorData(){ return 0; }
        public void setDecorData(int value){}
        public int markData(){ return 0; }
        public void setMarkData(int value){}
        public int posData(){ return 0; }
        public void setPosData(int value){}
    }
    static class Icon implements IIcon {
        final String name;
        Icon(String name){ this.name=name; }
        public float getMinU(){ return 0; }
        public float getMaxU(){ return 1; }
        public float getMinV(){ return 0; }
        public float getMaxV(){ return 1; }
        public float getInterpolatedU(double p){ return (float)(p/16); }
        public float getInterpolatedV(double p){ return (float)(p/16); }
        public int getIconWidth(){ return 1; }
        public int getIconHeight(){ return 1; }
        public String getIconName(){ return name; }
    }
    static final int X=-17,Y=64,Z=15;
    static final Host[] cells=new Host[27];
    static int at(int dx,int dy,int dz){
        if(Math.abs(dx)>1 || Math.abs(dy)>1 || Math.abs(dz)>1)
            throw new AssertionError("probe outside one-block radius");
        return 13+dx+dy*3+dz*9;
    }
    static void check(boolean ok,String reason){
        if(!ok) throw new AssertionError(reason);
    }
    static boolean near(double a,double b){return Math.abs(a-b)<.000001;}
    static void sample(IIcon icon,String name,int tile,int type){
        int p=WearLayout.pitch(type);
        int size=p*WearLayout.GRID;
        double u=(tile%WearLayout.GRID)*p, v=(tile/WearLayout.GRID)*p;
        double pad=WearLayout.PAD+.5;
        check(name.equals(icon.getIconName()) && near(icon.getMinU(),(u+pad)/size)
                && near(icon.getMaxU(),(u+p-pad)/size) && near(icon.getMinV(),(v+pad)/size)
                && near(icon.getMaxV(),(v+p-pad)/size),"UV window "+name);
    }
    public static void main(String[] args) {
        IBlockAccess world=(IBlockAccess) Proxy.newProxyInstance(CheckWearHost.class.getClassLoader(),
                new Class<?>[]{IBlockAccess.class}, (obj, method, params)->{
                    if(!method.getName().equals("getTileEntity")) throw new AssertionError(method.getName());
                    return cells[at((int)params[0]-X,(int)params[1]-Y,(int)params[2]-Z)];
                });
        Host plain=new Host(7,1,0), glow=new Host(7,5,DecorFilm.GLOW);
        Host other=new Host(2,5,0);
        cells[13]=plain;
        for(Host excluded:new Host[]{other,null,new Host(7,0,0),new Host(0,3,0)}) {
            cells[14]=excluded;
            check(!WearCut.same(world,X+1,Y,Z,7),"invalid neighbour");
        }
        check(!WearCut.same(world,X,-1,Z,7) && !WearCut.same(world,X,256,Z,7),"world height");
        WearIcons.attach(7,1,new Icon("day"));
        WearIcons.attach(8,5,new Icon("night"));
        WearIcons.attach(5,3,new Icon("water"));
        WearIcons.attachMask(5,3,new Icon("reflection"));
        WearIcons.attach(1,3,new Icon("rust"));
        WearIcons.attachFloorRust(3,new Icon("floor"));
        Host water=new Host(5,3,0);
        int checks=0;
        for(int side=0;side<6;side++){
            java.util.Arrays.fill(cells,null);
            cells[13]=plain;
            int rust=WearLayout.tile(0,1,side,X,Y,Z);
            sample(WearIcons.iconAt(world,X,Y,Z,side,1,3),side<2?"floor":"rust",rust,1);
            for(int m=0;m<256;m++){
                for(int d=0;d<8;d++){
                    int a=CheckWear.offsets[d][0], b=CheckWear.offsets[d][1];
                    int dx=side==2?-a:side>=4?0:a;
                    int dy=side<2?0:-b;
                    int dz=side<2?b:side==4?a:side==5?-a:0;
                    cells[at(dx,dy,dz)]=(m&1<<d)==0?((m+d)%2==0?null:other):d%2==0?plain:glow;
                }
                check(WearCut.mask(world,X,Y,Z,side,7)==WearLayout.normalize(m),"face "+side+" mask "+m);
                int tile=WearLayout.tile(m,7,side,X,Y,Z);
                for(Host host:new Host[]{plain,glow}) {
                    cells[13]=host;
                    int k=DecorExtra.wearStrength(host.extra);
                    WearIcons.begin(7,k,host.film);
                    try { sample(WearIcons.activeIcon(world,X,Y,Z,side),host==plain?"day":"night",tile,7); }
                    finally { WearIcons.end(); }
                    check(!WearIcons.active(),"leaked pass");
                }
                for(int i=0;i<cells.length;i++) cells[i]=cells[i]==other?null:cells[i]==null?null:water;
                int wet=WearLayout.tile(m,5,side,X,Y,Z);
                sample(WearIcons.iconAt(world,X,Y,Z,side,5,3),"water",wet,5);
                sample(WearIcons.maskIcon(world,5,3,side,X,Y,Z),"reflection",wet,5);
                checks++;
            }
        }
        System.out.println("PASS "+checks+" neighbour masks and UV windows: day/glow, mixed strengths, water, reflection, rust");
    }
}
