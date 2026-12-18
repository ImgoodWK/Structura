package structura.works;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import javax.imageio.ImageIO;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntConsumer;

import net.minecraft.block.Block;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.IIcon;
import net.minecraft.util.ResourceLocation;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.item.ItemStack;
import net.minecraft.util.StatCollector;
import org.lwjgl.opengl.GL11;
import structura.ToolUi;
import structura.carve.InventoryCarve;

import static structura.ToolUi.*;

/** The preview uses the same inverse transform and region numbers as construction. */
public final class WorksGui extends GuiScreen {
    private WorksPlan p;
    private final WorksPlan[] drafts=new WorksPlan[22];
    private final boolean[] links=new boolean[22];
    private final IIcon[] icons=new IIcon[17];
    private final int[] palette=new int[17], tint=new int[17];
    private final int[][] fills = new int[3*17][];
    private final List<Hit> hits = new ArrayList<>();
    private final ItemStack[] slots = new ItemStack[4];
    private boolean linked, grid = true, picker, dirty = true;
    private int target, tab, x, y, w, h, rx, rw, mx, my, category;
    private int pw, ph, slotY;
    private int[] pixels;
    private String tip;

    public WorksGui(WorksPlan plan) {
        p = plan;
        linked = p.left == p.right;
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    @Override public void initGui() {
        w = Math.min(480, width - 8);
        h = Math.min(316, height - 8);
        x = (width-w)/2;
        y = (height-h)/2;
        rw = Math.min(207, w/2+6);
        rx = x+w-rw-6;
        InventoryCarve bag = new InventoryCarve(mc.thePlayer);
        for (int i=0; i<4; i++) slots[i] = bag.getStackInSlot(i);
        readPalette();
        dirty = true;
        hits.clear();
    }

    private void readPalette() {
        WorksPlan swatch=new WorksPlan();
        Arrays.fill(icons,null);
        Arrays.fill(tint,0xffffff);
        for (int i=1;i<=16;i++) {
            swatch.paint[0]=i;
            palette[i]=swatch.color(0);
            try {
                if (i>=13) {
                    ItemStack stack=slots[i-13];
                    if (stack==null) continue;
                    swatch.bind(i-13,Block.getBlockFromItem(stack.getItem()),
                            stack.getItem().getMetadata(stack.getItemDamage()));
                }
                Block block=swatch.block(0);
                if (block==null) continue;
                int meta=swatch.meta(0);
                icons[i]=block.getIcon(3,meta);
                if (icons[i]==null) continue;
                tint[i]=block.getRenderColor(meta)&0xffffff;
                palette[i]=average(icons[i],tint[i],palette[i]);
            } catch (IOException | RuntimeException ignored) {
                // Generated sprites and custom renderers may have no standalone PNG.
            }
        }
    }

    // Static atlas frames may already be released. Sample the active resource pack once.
    private int average(IIcon icon,int color,int fallback) throws IOException {
        ResourceLocation id=new ResourceLocation(icon.getIconName());
        ResourceLocation file=new ResourceLocation(id.getResourceDomain(),"textures/blocks/"+id.getResourcePath()+".png");
        try (InputStream in=mc.getResourceManager().getResource(file).getInputStream()) {
            BufferedImage image=ImageIO.read(in);
            if (image==null) return fallback;
            long r=0,g=0,b=0,weight=0;
            int size=image.getWidth(), rows=Math.min(size,image.getHeight()), stride=Math.max(1,size/64);
            for (int j=0;j<rows;j+=stride) for (int i=0;i<size;i+=stride) {
                int sample=image.getRGB(i,j), alpha=sample>>>24;
                weight+=alpha;
                r+=alpha*((sample>>16)&255);
                g+=alpha*((sample>>8)&255);
                b+=alpha*(sample&255);
            }
            if (weight==0) return fallback;
            return (int)((r*(color>>16)/weight/255)<<16 | (g*((color>>8)&255)/weight/255)<<8
                    | b*(color&255)/weight/255);
        }
    }

    private void swatch(int i,int x,int y) {
        if (icons[i]==null) {
            drawRect(x,y,x+12,y+12,0xff000000|palette[i]);
            return;
        }
        int t=tint[i];
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        GL11.glColor4f((t>>16)/255f,((t>>8)&255)/255f,(t&255)/255f,1);
        drawTexturedModelRectFromIcon(x,y,icons[i],12,12);
        GL11.glColor4f(1,1,1,1);
    }

    private static String tr(String key) {
        return StatCollector.translateToLocal("structura.works.ui."+key);
    }

    private static final class Hit {
        final int x,y,w,h;
        final Runnable action;
        Hit(int x,int y,int w,int h,Runnable a) {
            this.x=x; this.y=y; this.w=w; this.h=h; action=a;
        }
        boolean contains(int a,int b) { return over(a,b,x,y,w,h); }
    }

    private void text(String s,int x,int y,int width,int color) {
        fontRendererObj.drawString(fit(fontRendererObj,s,width),x,y,color);
    }

    private void button(int x,int y,int width,String s,boolean active,Runnable action) {
        boolean hover = over(mx,my,x,y,width,16);
        drawRect(x,y,x+width,y+16,action==null?WELL:hover?HOVER:active?ON:CARD);
        if (active) drawRect(x,y+15,x+width,y+16,ACCENT);
        String label=fit(fontRendererObj,s,width-4);
        fontRendererObj.drawString(label,x+(width-fontRendererObj.getStringWidth(label))/2,y+4,
                action==null?EDGE:active?ACCENT:TEXT);
        if (hover && !s.equals(label)) tip=s;
        if (action!=null) hits.add(new Hit(x,y,width,16,action));
    }

    @Override protected void mouseClicked(int a,int b,int key) {
        if (key!=0 && !(key==1 && !picker && tab==1 && over(a,b,rx,slotY,rw,16))) return;
        for (Hit hit:hits) if (hit.contains(a,b)) {
            mx=a; my=b;
            int old = fillKey();
            int[] snapshot = old<0?null:Arrays.copyOfRange(p.paint,4,36);
            hit.action.run();
            if (old!=fillKey()) {
                if (old>=0) fills[old]=snapshot;
                int[] restore = fillKey()<0?null:fills[fillKey()];
                if (restore==null) Arrays.fill(p.paint,4,36,-1);
                else System.arraycopy(restore,0,p.paint,4,32);
                if (target>=4) target=3;
            }
            dirty=true;
            hits.clear();
            return;
        }
        if (picker) { picker=false; hits.clear(); }
    }

    private int fillKey() { return p.kind<3?p.kind*17+Math.min(16,p.count()):-1; }

    @Override protected void keyTyped(char c,int key) {
        if (key==1 && picker) { picker=false; hits.clear(); return; }
        super.keyTyped(c,key);
    }

    private void submit(int op) {
        WorksPacket.send(p,op);
        mc.displayGuiScreen(null);
    }

    @Override public void drawScreen(int mouseX,int mouseY,float ticks) {
        drawDefaultBackground();
        mx=mouseX; my=mouseY; tip=null; hits.clear();
        panel(x,y,w,h);
        int lx=x+6, lw=rx-lx-6;
        text(tr("title"),lx,y+9,lw-41,ACCENT);
        text(p.width()+" × "+p.height(),rx-45,y+9,40,DIM);
        int third=(rw+2)/3;
        for (int i=0;i<3;i++) {
            final int n=i;
            button(rx+i*third,y+5,third-2,tr("group"+n),(picker?category:group())==n,
                    ()->{category=n; picker=true;});
        }
        button(lx,y+26,17,"<",false,()->choose((p.kind+21)%22));
        button(lx+19,y+26,lw-38,tr("kind"+p.kind),true,()->{category=group(); picker=true;});
        button(lx+lw-17,y+26,17,">",false,()->choose((p.kind+1)%22));
        for (int i=0;i<3;i++) {
            final int n=i;
            button(rx+i*third,y+26,third-2,tr("tab"+n),tab==n,()->tab=n);
        }
        preview(lx,y+46,lw,h-111);
        int base=y+h-61;
        button(lx,base,39,p.turn*90+"°",p.turn!=0,()->p.turn=(p.turn+1)&3);
        button(lx+41,base,(lw-43)/2,tr("mirror"),p.flip,()->p.flip=!p.flip);
        button(lx+43+(lw-43)/2,base,(lw-43)/2,tr("grid"),grid,()->grid=!grid);
        if (tab==0) dimensions();
        else if (tab==1) materials();
        else surface();
        boolean valid=p.valid();
        String hint=tr(valid?"place":"invalid");
        text(hint,lx,base+21,w-12,valid?DIM:0xffffb573);
        if (over(mx,my,lx,base+18,w-12,13)) tip=hint;
        int col=(w-8)/3;
        button(lx,base+39,col-2,tr("normal"),false,()->submit(2));
        button(lx+col,base+39,col-2,tr("undo"),false,()->submit(1));
        button(lx+2*col,base+39,col-2,tr("save"),valid,valid?()->submit(0):null);
        if (over(mx,my,lx,base+39,col-2,16)) tip=tr("normalHint");
        if (over(mx,my,lx+col,base+39,col-2,16)) tip=tr("undoHint");
        if (over(mx,my,lx+2*col,base+39,col-2,16)) tip=tr(valid?"saveHint":"invalid");
        if (picker) presets();
        ToolUi.tip(fontRendererObj,tip,mx,my,width,height);
    }

    private int group() { return p.kind<3?0:p.kind<7?1:2; }
    private void choose(int kind) {
        drafts[p.kind]=p;
        links[p.kind]=linked;
        if (drafts[kind]==null) {
            WorksPlan next=new WorksPlan();
            next.kind=kind;
            if (kind>=3 && kind<=6) {
                next.w=next.h=3;
                next.paint[0]=1; next.paint[1]=2; next.paint[2]=8; next.paint[3]=5;
            } else if (kind>=7) {
                next.w=2;
                next.h=kind==7 || kind==8 || kind==11 || kind==14 || kind==15 || kind==21?4:2;
                next.mode=2;
                next.left=3;
                next.diag=kind==12?8:4;
                next.paint[0]=kind==12?11:kind==14 || kind==16 || kind==21?2:1;
                next.paint[1]=5;
                next.paint[2]=8;
                next.paint[3]=kind==16?4:0;
            }
            drafts[kind]=next;
            links[kind]=next.left==next.right;
        }
        p=drafts[kind];
        linked=links[kind];
        target=0;
        picker=false;
    }

    private void presets() {
        hits.subList(3,hits.size()).clear();
        tip=null;
        panel(x+4,y+23,w-8,h-27);
        int pitch=(w-14)/3;
        text(tr("group"+category),x+10,y+34,pitch*2,ACCENT);
        int start=category==0?0:category==1?3:7;
        int end=category==0?3:category==1?7:22;
        for (int i=start;i<end;i++) {
            final int n=i;
            int j=i-start;
            int col=category==2?j%3:0, line=category==2?j/3:j;
            button(x+8+pitch*col,y+56+line*24,category==2?pitch-2:w-16,
                    tr("kind"+i),i==p.kind,()->choose(n));
        }
        button(x+8+pitch*2,y+29,pitch-2,tr("back"),false,()->picker=false);
        drawRect(x+8,y+49,x+w-8,y+50,EDGE);
    }

    private int row(int n) { return y+46+n*(h-106)/7; }
    private void step(int index,String key,int value,int low,int high,int divisor,IntConsumer set) {
        int top=row(index), end=rx+rw;
        text(tr(key),rx+2,top+4,rw-87,DIM);
        button(end-82,top,17,"-",false,value>low?()->set.accept(value-1):null);
        String s=divisor==0 && value==0?tr("auto")+p.count():value+(divisor>1?"/"+divisor:"");
        text(s,end-60,top+4,42,TEXT);
        button(end-17,top,17,"+",false,value<high?()->set.accept(value+1):null);
    }

    private void dimensions() {
        step(0,"width",p.w,1,Math.min(8,64/p.h),1,v->p.w=v);
        step(1,"height",p.h,1,Math.min(16,64/p.w),1,v->p.h=v);
        int k=p.kind;
        if (k<3) {
            step(2,"segments",p.segments,0,16,0,v->p.segments=v);
            step(3,"left",p.left,1,16,32,v->{p.left=v;if(linked)p.right=v;});
            if (!linked) step(4,"right",p.right,1,16,32,v->p.right=v);
            else text(tr("right")+"    "+p.right+"/32",rx+2,row(4)+4,rw,DIM);
            step(5,"brace",p.diag,1,16,32,v->p.diag=v);
            if (k!=2) step(6,"bar",p.bar,1,16,32,v->p.bar=v);
            button(rx,row(7),rw,tr(linked?"linked":"unlinked"),linked,()->{
                linked=!linked;
                if (linked) p.right=p.left;
            });
        } else {
            int i=2;
            if (k!=12 && k!=17) step(i++,"line",p.left,1,16,32,v->p.left=v);
            if (k<=6 || k==8 || k==10 || k==12 || k==15 || k==16 || k==17 || k==21)
                step(i++,k==12?"stripe":"detail",p.diag,1,16,32,v->p.diag=v);
            if (k==11) step(i++,"segments",p.segments,0,16,0,v->p.segments=v);
            if (k>=4 && k<=6 || k==14 || k==19) step(i++,"bar",p.bar,1,16,32,v->p.bar=v);
            if (k<=6 || k==9 || k==10 || k==15) step(i,"radius",p.radius,0,8,16,v->p.radius=v);
            button(rx,row(7),rw,tr("tab1"),false,()->tab=1);
        }
    }

    private void surface() {
        for (int i=0;i<3;i++) {
            final int m=i;
            button(rx,row(i),rw,tr("mode"+m),p.mode==m,()->p.mode=m);
            if (over(mx,my,rx,row(i),rw,16)) tip=tr("modeHint"+m);
        }
        step(4,"depth",p.depth,1,8,16,v->p.depth=v);
        step(5,"bevel",p.bevel,0,4,32,v->p.bevel=v);
        text(tr("depthHint"),rx,row(7)+3,rw,DIM);
    }

    private String partName(int n) {
        if (n>=4) return tr("triangle")+" "+(n-3);
        return tr((p.kind<3?"rod":p.kind<7?"plate":"mark")+n);
    }

    private String materialName(int index) {
        if (index<0) return tr("inherit");
        if (index<13) return WorksPlan.label(index);
        ItemStack s=slots[index-13];
        return tr("slot")+(index-12)+" · "+(s==null?tr("empty"):s.getDisplayName());
    }

    private void materials() {
        int half=(rw+2)/2;
        for (int i=0;i<4;i++) {
            final int n=i;
            button(rx+(i%2)*half,row(i/2),half-2,partName(i),target==i,
                    p.kind==2 && i==2?null:()->target=n);
        }
        String label=partName(target)+"  /  "+materialName(p.paint[target]);
        text(label,rx,row(2)+4,rw,ACCENT);
        if (over(mx,my,rx,row(2),rw,16)) tip=label;
        int pitch=rw/6;
        int saved=p.paint[target];
        for (int i=1;i<=12;i++) {
            final int n=i;
            int a=rx+((i-1)%6)*pitch, b=row(3+(i-1)/6);
            drawRect(a,b,a+pitch-2,b+16,saved==i?ACCENT:over(mx,my,a,b,pitch-2,16)?TEXT:EDGE);
            drawRect(a+1,b+1,a+pitch-3,b+15,WELL);
            swatch(i,a+(pitch-14)/2,b+2);
            if (over(mx,my,a,b,pitch-2,16)) tip=materialName(i);
            hits.add(new Hit(a,b,pitch-2,16,()->p.paint[target]=n));
        }
        slotY=row(5);
        for (int i=0;i<4;i++) {
            final int n=13+i;
            int a=rx+i*(rw/4);
            button(a,slotY,rw/4-2,"",saved==n,slots[i]==null?null:()->p.paint[target]=n);
            text("#"+(i+1),a+3,slotY+4,rw/4-20,slots[i]==null?EDGE:TEXT);
            if (slots[i]!=null) swatch(n,a+rw/4-17,slotY+2);
            if (over(mx,my,a,row(5),rw/4-2,16)) tip=materialName(n);
        }
        button(rx,row(6),half-2,tr("air"),saved==0,()->p.paint[target]=0);
        button(rx+half,row(6),half-2,tr("reset"),false,p.kind<3 && target>=3?()->{
            if (target==3) Arrays.fill(p.paint,4,36,-1);
            else p.paint[target]=-1;
        }:null);
        if (p.kind<3) button(rx,row(7),rw,tr("match"),false,()->{
            int paint=p.paint[target<3?target:0];
            p.paint[0]=p.paint[1]=paint;
            if (p.kind!=2) p.paint[2]=paint;
        });
    }

    private int region(int a,int b) {
        double[] local=p.inverse((a+.5)*p.width()/pw,(b+.5)*p.height()/ph);
        return WorksGeometry.part(p,local[0],local[1]);
    }

    private void preview(int a,int b,int width,int height) {
        drawRect(a,b,a+width,b+height,WELL);
        double scale=Math.min((width-8.)/p.width(),(height-8.)/p.height());
        pw=(int)Math.round(scale*p.width());
        ph=(int)Math.round(scale*p.height());
        int ox=a+(width-pw)/2, oy=b+(height-ph)/2;
        if (dirty) {
            pixels=new int[pw*ph];
            for (int v=0;v<ph;v++) for (int u=0;u<pw;u++) {
                int part=region(u,v);
                int index=p.paint[part]<0?3:part;
                int rgb=p.paint[index]==0?(((u/5+v/5)&1)==0?0x1a272a:0x223438):palette[p.paint[index]];
                if (tab==1 && (part==target || target==3 && index==3))
                    rgb=((rgb&0xfefefe)>>1)+0x4e736a;
                pixels[v*pw+u]=rgb;
            }
            dirty=false;
        }
        drawRect(ox-1,oy-1,ox+pw+1,oy+ph+1,EDGE);
        drawPixels(ox,oy);
        if (grid) {
            for (int i=1;i<p.width();i++) {
                int gx=ox+i*pw/p.width();
                drawRect(gx,oy,gx+1,oy+ph,0x96ffb675);
            }
            for (int i=1;i<p.height();i++) {
                int gy=oy+i*ph/p.height();
                drawRect(ox,gy,ox+pw,gy+1,0x96ffb675);
            }
        }
        if (over(mx,my,ox,oy,pw,ph)) {
            int n=region(mx-ox,my-oy);
            tip=partName(n)+" · "+materialName(p.paint[n])+"  "+tr("select");
        }
        hits.add(new Hit(ox,oy,pw,ph,()->{ target=region(mx-ox,my-oy); tab=1; }));
    }

    // One quad per same-colour run. No texture allocations or per-pixel draw calls.
    private void drawPixels(int ox,int oy) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT|GL11.GL_CURRENT_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            Tessellator t=Tessellator.instance;
            t.startDrawingQuads();
            for (int v=0;v<ph;v++) for (int u=0;u<pw;) {
                int rgb=pixels[v*pw+u], end=u+1;
                while (end<pw && pixels[v*pw+end]==rgb) end++;
                t.setColorOpaque_I(rgb);
                t.addVertex(ox+u,oy+v+1,0);
                t.addVertex(ox+end,oy+v+1,0);
                t.addVertex(ox+end,oy+v,0);
                t.addVertex(ox+u,oy+v,0);
                u=end;
            }
            t.draw();
        } finally { GL11.glPopAttrib(); }
    }
}
