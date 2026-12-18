package structura.works;

import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.IIcon;
import net.minecraft.block.Block;
import net.minecraft.init.Blocks;

/** Analytic face-space primitives. Clip to the owning block only after constructing
 * the whole profile so chunk borders never become bevels or exposed end caps. */
public final class WorksMesh {
    private static final double EPS = 1e-8;

    private static final class V {
        final double x, y, z;
        V(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
        V at(double depth) { return new V(x, y, depth); }
        V toward(V p, double f) {
            return new V(x + (p.x-x)*f, y + (p.y-y)*f, z + (p.z-z)*f);
        }
    }

    private static V[] rect(double x, double y, double r, double b, double z) {
        return new V[]{new V(x,y,z), new V(r,y,z), new V(r,b,z), new V(x,b,z)};
    }

    // Convex polygon against a*x + b*y >= c. A vertical side wall can have
    // coincident xy vertices, so never deduplicate using only two coordinates.
    private static V[] clip(V[] poly, double a, double b, double c) {
        int inside = 0;
        for (V v : poly) if (a*v.x+b*v.y >= c-EPS) inside++;
        if (inside == poly.length) return poly;
        if (inside == 0) return EMPTY;
        V[] out = new V[inside+2];
        V prev = poly[poly.length-1];
        double d = a*prev.x+b*prev.y-c;
        int n = 0;
        for (V v : poly) {
            double e = a*v.x+b*v.y-c;
            if ((d >= -EPS) != (e >= -EPS) && Math.abs(e)>EPS && Math.abs(d)>EPS)
                out[n++] = prev.toward(v, d/(d-e));
            if (e >= -EPS) out[n++] = v;
            d = e;
            prev = v;
        }
        return n < 3 ? EMPTY : n == out.length ? out : java.util.Arrays.copyOf(out,n);
    }
    private static final V[] EMPTY = new V[0];

    private final Tessellator tess = Tessellator.instance;
    private double cellX, cellY;
    private V origin, ex, ey, ez;
    private boolean reverse;
    private final WorksPlan p;
    private final WorksTile tile;
    private final IIcon[] icons = new IIcon[36];
    private final boolean[] checked = new boolean[36];
    private final double front, back, bevel;
    private final boolean flat;
    private boolean emitted;
    private int light;

    private static V difference(double[] a, double[] b) {
        return new V(a[0]-b[0],a[1]-b[1],a[2]-b[2]);
    }
    private WorksMesh(WorksTile t) {
        tile=t;
        p=t.plan;
        flat=p.mode==2;
        back=p.mode==0?.5-p.depth/32.:0;
        front=p.mode==0?.5+p.depth/32.:flat?1./64:p.depth/16.;
        bevel=Math.min(p.bevel/32., flat?.08:(front-back)*.28);
        // Invert the orthogonal canvas transform at the block centre.
        double[] o=t.local(0,0), a=t.local(1,0), b=t.local(0,1);
        cellX=Math.floor((.5-o[0])*(a[0]-o[0])+(.5-o[1])*(a[1]-o[1]));
        cellY=Math.floor((.5-o[0])*(b[0]-o[0])+(.5-o[1])*(b[1]-o[1]));
        double[] v=t.point(cellX,cellY,0);
        origin=new V(v[0],v[1],v[2]);
        ex=difference(t.point(cellX+1,cellY,0),v);
        ey=difference(t.point(cellX,cellY+1,0),v);
        ez=difference(t.point(cellX,cellY,1),v);
        reverse=(ex.y*ey.z-ex.z*ey.y)*ez.x+(ex.z*ey.x-ex.x*ey.z)*ez.y+
                (ex.x*ey.y-ex.y*ey.x)*ez.z<0;
    }

    public static boolean render(WorksTile t, RenderBlocks rb) {
        if (t==null || t.plan==null || rb.blockAccess==null) return false;
        WorksMesh mesh=new WorksMesh(t);
        try {
            mesh.light=t.getBlockType().getMixedBrightnessForBlock(rb.blockAccess,t.xCoord,t.yCoord,t.zCoord);
            mesh.tess.setBrightness(mesh.light);
            // With individual rods removed, the cut sides depend on the
            // neighbouring part. Reuse the exposed-edge path for those plans.
            if (mesh.p.kind<=2 && mesh.icon(0)!=null && mesh.icon(1)!=null &&
                    (mesh.p.kind==2 || mesh.icon(2)!=null)) mesh.truss();
            else mesh.pattern();
            return mesh.emitted;
        } finally {
            mesh.tess.setColorOpaque_F(1,1,1);
            mesh.tess.setNormal(0,1,0);
        }
    }
    private IIcon icon(int part) {
        if (!checked[part]) {
            checked[part]=true;
            Block block=p.block(part);
            if (block!=null) {
                try {
                    icons[part]=block.getIcon(tile.side,p.meta(part));
                } catch (RuntimeException ignored) {
                    // Some third-party icons are world-only.
                }
                if (icons[part]==null || icons[part].getIconWidth()<=0)
                    icons[part]=Blocks.iron_block.getIcon(tile.side,0);
            }
        }
        return icons[part];
    }

    private void rear(V[] polygon, IIcon icon, double z) {
        if (p.mode!=0 || icon==null) return;
        V[] q=new V[polygon.length];
        for (int i=0;i<q.length;i++) q[q.length-1-i]=polygon[i].at(z);
        face(q,icon,.88,null);
    }
    private void wall(V a,V b,double bottom,IIcon icon) {
        if (!flat && a.z>bottom+EPS)
            face(new V[]{b,a,a.at(bottom),b.at(bottom)},icon,.83,null);
    }
    private void panel(V[] q,int material) {
        IIcon texture=icon(material);
        face(q,texture,1,null);
        rear(q,texture,back);
        for (int i=0;i<q.length;i++) {
            V a=q[i], b=q[(i+1)%q.length];
            if ((a.x==b.x && (a.x==0 || a.x==p.w)) ||
                    (a.y==b.y && (a.y==0 || a.y==p.h))) wall(a,b,back,texture);
        }
    }
    private void truss() {
        double l=p.left/32., r=p.w-p.right/32.;
        int n=Math.max(1,p.count());
        double pitch=(double)p.h/n, m=pitch/(r-l);
        double off=p.diag/64.*Math.sqrt(1+m*m), t=p.kind==2?0:p.bar/64.;
        if (l>=r || t*2+off>=pitch) return;
        panel(rect(0,0,l,p.h,front),0);
        panel(rect(r,0,p.w,p.h,front),0);
        for (int i=0;i<=n;i++) {
            double y=i*pitch;
            if (t>0 && y+t>=cellY && y-t<=cellY+1)
                panel(rect(l,Math.max(0,y-t),r,Math.min(p.h,y+t),front),2);
            if (p.kind==0 && y+.19>=cellY && y-.19<=cellY+1) {
                joint(0,l,y,pitch);
                joint(r,p.w,y,pitch);
            }
            if (i==n || y+pitch<cellY || y>cellY+1) continue;
            // Signed vertical displacement from the centreline. 'off' corrects
            // for the slope so the physical width is invariant under stretching.
            double k=(i&1)==0?m:-m, c=y-k*(k>0?l:r);
            V[] bay=rect(l,y+t,r,y+pitch-t,front);
            panel(clip(clip(bay,-k,1,c-off),k,-1,-c-off),1);
            int id=4+(p.kind==2?i:i*2);
            opening(clip(bay,k,-1,-c+off),id,y);
            opening(clip(bay,-k,1,c+off),id+1,y+pitch);
        }
    }

    private void opening(V[] q,int id,double fold) {
        if (q.length<3) return;
        // The two halves of a C opening contract about the same centre on
        // the fold, and have no horizontal edge treatment at that line.
        double cx=0,cy=0,total=0;
        // A triangle's incenter gives a true constant-width offset even
        // for shallow diagonals. Use the full mirrored triangle at a C fold.
        for (int i=0;i<q.length;i++) {
            V v=q[i], a=q[(i+1)%q.length], b=q[(i+2)%q.length];
            double weight=q.length==3?Math.hypot(a.x-b.x,a.y-b.y):1;
            if (p.kind==2) {
                if (Math.abs(v.y-fold)>EPS) weight=0;
                else if (Math.abs(a.x-b.x)<EPS) weight=Math.abs(a.y-b.y);
                else weight=Math.hypot(a.x-b.x,a.y-b.y);
            }
            cx+=weight*v.x;
            cy+=weight*v.y;
            total+=weight;
        }
        if (total<EPS) return;
        cx/=total;
        cy=p.kind==2?fold:cy/total;
        V centre=new V(cx,cy,front);
        double min=Double.MAX_VALUE;
        for(int i=0;i<q.length;i++) {
            V a=q[i], b=q[(i+1)%q.length];
            if (p.kind==2 && a.y==b.y) continue;
            double dx=b.x-a.x, dy=b.y-a.y;
            min=Math.min(min,Math.abs(dx*(cy-a.y)-dy*(cx-a.x))/Math.max(EPS,Math.hypot(dx,dy)));
        }
        double width=Math.min(bevel,min*.29), f=min>EPS?width/min:0;
        double z=front-(flat?0:width);
        IIcon fill=icon(id);
        double base=fill==null?back:flat?front:back+.38*(front-back);
        V[] inset=new V[q.length];
        for(int i=0;i<q.length;i++) inset[i]=q[i].toward(centre,f).at(z);
        for(int i=0;i<q.length;i++) {
            int j=(i+1)%q.length;
            V a=q[i], b=q[j], u=inset[i], v=inset[j];
            if (p.kind==2 && a.y==b.y) {
                if (fold==0 || fold==p.h) {
                    wall(u.at(base),v.at(base),back,fill);
                    if (!flat) {
                        V[] cap={u,a,a.at(back),u.at(back)};
                        V[] end={b,v,v.at(back),b.at(back)};
                        face(cap,icon(a.x==p.left/32.||a.x==p.w-p.right/32.?0:1),.82,null);
                        face(end,icon(b.x==p.left/32.||b.x==p.w-p.right/32.?0:1),.82,null);
                    }
                }
                continue;
            }
            IIcon mat=icon(a.x==b.x?0:a.y==b.y?2:1);
            double dx=b.x-a.x, dy=b.y-a.y, len=Math.max(EPS,Math.hypot(dx,dy));
            if (f>0) face(new V[]{a,b,v,u},mat,1.12,flat?new V(-dy/len,dx/len,1):null);
            wall(v,u,base,mat);
            if (p.mode==0 && f>0)
                face(new V[]{b.at(back),a.at(back),u.at(back),v.at(back)},mat,.84,null);
        }
        if (fill!=null) {
            V[] field=new V[q.length];
            for(int i=0;i<field.length;i++) field[i]=inset[i].at(base);
            face(field,fill,.81,null);
            rear(field,fill,back);
        }
    }

    private void joint(double left,double right,double y,double pitch) {
        double h=Math.min(.175,pitch*.46), w=right-left;
        y=Math.max(h*.5,Math.min(p.h-h*.5,y));
        double z=front+(flat?.0007:.012);
        V[] plate=rect(left,y-h*.5,right,y+h*.5,z);
        face(plate,icon(0),.72,null);
        for(int i=0;i<4;i++) wall(plate[i],plate[(i+1)%4],front,icon(0));
        double radius=Math.min(.021,Math.min(w*.32,h*.18));
        for(int row=-1;row<=1;row+=2) {
            double x=(left+right)*.5, yy=y+row*h*.24;
            V[] bolt=new V[8];
            for(int k=0;k<8;k++) {
                double angle=k*Math.PI/4;
                bolt[k]=new V(x+radius*Math.cos(angle),yy+radius*Math.sin(angle),z+(flat?.0007:.009));
            }
            face(bolt,icon(0),1.36,null);
            for(int k=0;k<8;k++) wall(bolt[k],bolt[(k+1)%8],z,icon(0));
        }
    }

    private double relativeHeight(int part) {
        return WorksGeometry.height(p,part)/100.;
    }
    private double level(int part) {
        if (part<0) return back;
        if (flat) return front;
        return back+(front-back)*relativeHeight(part);
    }
    private int stride;
    private int[] step;
    private int edgeMask(int[] grid,int i) {
        int mask=0, id=grid[i];
        for(int k=0;k<4;k++) {
            int other=grid[i+step[k]];
            if (relativeHeight(other)<relativeHeight(id))
                mask|=1<<k;
        }
        return mask;
    }

    // Four cells share this grid vertex. Derive the drop from all four so a
    // corner next to a stair step gets the same height from either flat run.
    private double corner(int[] grid,int i,int part) {
        double top=level(part);
        if (flat || bevel==0 || part<0) return top;
        double low=Math.min(Math.min(level(grid[i]),level(grid[i-1])),
                Math.min(level(grid[i-stride]),level(grid[i-stride-1])));
        return top-Math.min(bevel,Math.max(0,top-low)*.36);
    }

    private int cornerKey(int[] grid,int i,int part) {
        if (flat || bevel==0) return 0;
        int a=grid[i], b=grid[i-1], c=grid[i-stride], d=grid[i-stride-1];
        int low=level(a)<level(b)?a:b;
        if (level(c)<level(low)) low=c;
        if (level(d)<level(low)) low=d;
        return level(low)<level(part)?low+2:0;
    }

    private void pattern() {
        final int N=WorksGeometry.samples(p), STRIDE=N+2;
        stride=STRIDE;
        step=new int[]{-STRIDE,1,STRIDE,-1};
        // One-cell halo for boundary tests prevents false grooves at chunk borders.
        int[] grid=new int[STRIDE*STRIDE], keys=new int[grid.length];
        for(int y=0;y<STRIDE;y++) for(int x=0;x<STRIDE;x++) {
            double a=cellX+(x-.5)/N, b=cellY+(y-.5)/N;
            int part=a<0 || b<0 || a>=p.w || b>=p.h ? -1:WorksGeometry.part(p,a,b);
            grid[y*STRIDE+x]=part<0 || icon(part)==null?-1:part;
        }
        for(int y=1;y<=N;y++) for(int x=1;x<=N;x++) {
            int i=y*STRIDE+x;
            if (grid[i]<0) continue;
            int mask=edgeMask(grid,i), key=grid[i]+1;
            for(int k=0;k<4;k++) if ((mask&(1<<k))!=0)
                key|=(Math.min(4,grid[i+step[k]])+2)<<(6+3*k);
            key|=Math.min(6,cornerKey(grid,i,grid[i]))<<18 | Math.min(6,cornerKey(grid,i+1,grid[i]))<<21 |
                    Math.min(6,cornerKey(grid,i+1+STRIDE,grid[i]))<<24 | Math.min(6,cornerKey(grid,i+STRIDE,grid[i]))<<27;
            keys[i]=key;
        }
        for(int y=1;y<=N;y++) for(int x=1;x<=N;x++) {
            int i=y*STRIDE+x, key=keys[i];
            if (key==0) continue;
            int w=1, h=1;
            while(x+w<=N && keys[i+w]==key) w++;
            next: while(y+h<=N) {
                for(int c=0;c<w;c++) if (keys[i+h*STRIDE+c]!=key) break next;
                h++;
            }
            for(int row=0;row<h;row++) java.util.Arrays.fill(keys,i+row*STRIDE,i+row*STRIDE+w,0);
            int id=grid[i], mask=edgeMask(grid,i);
            double z=level(id);
            V[] q=rect(cellX+(x-1.)/N,cellY+(y-1.)/N,cellX+(x+w-1.)/N,cellY+(y+h-1.)/N,z);
            int[] corners={i,i+w,i+h*STRIDE+w,i+h*STRIDE};
            V normal=null;
            if (bevel>0) {
                if (flat) normal=new V(((mask&2)!=0?1:0)-((mask&8)!=0?1:0),
                        ((mask&4)!=0?1:0)-((mask&1)!=0?1:0),1);
                else for(int j=0;j<4;j++) q[j]=q[j].at(corner(grid,corners[j],id));
            }
            IIcon texture=icon(id);
            boolean lit=p.kind==21 && id==2;
            if (lit) tess.setBrightness(0xF000F0);
            double tone=id==3?.74:mask==0?1:.94;
            if (flat && id!=3) tone*=.55+.45*relativeHeight(id);
            face(q,texture,lit?1.3:tone,normal);
            rear(q,texture,back);
            if (!flat) for(int j=0;j<4;j++) if ((mask&(1<<j))!=0) {
                int other=grid[i+step[j]], k=(j+1)%4;
                face(new V[]{q[k],q[j],q[j].at(corner(grid,corners[j],other)),
                        q[k].at(corner(grid,corners[k],other))},texture,.83,null);
            }
            if (lit) tess.setBrightness(light);
        }
        if (p.kind==0 && icon(0)!=null) {
            double pitch=p.h/(double)p.count();
            for(int i=0;i<=p.count();i++) {
                double y=i*pitch;
                if (y+.19<cellY || y-.19>cellY+1) continue;
                joint(0,p.left/32.,y,pitch);
                joint(p.w-p.right/32.,p.w,y,pitch);
            }
        }
    }

    private static double uv(double f) {
        return 16.0 * Math.max(0, Math.min(1, f));
    }
    private void vertex(V p, IIcon icon, int projection) {
        double a=p.x-cellX, b=p.y-cellY;
        double u = projection == 1 ? b : a;
        double v = projection == 0 ? b : p.z;
        tess.addVertexWithUV(origin.x+ex.x*a+ey.x*b+ez.x*p.z,
                origin.y+ex.y*a+ey.y*b+ez.y*p.z,
                origin.z+ex.z*a+ey.z*b+ez.z*p.z,
                icon.getInterpolatedU(uv(u)), icon.getInterpolatedV(uv(v)));
    }

    // Input is counter-clockwise in local xyz. Flat relief can supply a
    // non-geometric normal for the bevel while keeping all positions coplanar.
    private void face(V[] poly, IIcon icon, double tone, V normal) {
        if (icon == null || poly.length < 3) return;
        V[] q = clip(clip(clip(clip(poly,1,0,cellX),-1,0,-cellX-1),0,1,cellY),0,-1,-cellY-1);
        if (q.length < 3) return;
        double x=0, y=0, z=0;
        V a=q[q.length-1];
        for (V b : q) {
            x+=(a.y-b.y)*(a.z+b.z);
            y+=(a.z-b.z)*(a.x+b.x);
            z+=(a.x-b.x)*(a.y+b.y);
            a=b;
        }
        if (x*x+y*y+z*z < 1e-20) return;
        emitted=true;
        int projection = Math.abs(z)>1e-12 ? 0 : Math.abs(x)>Math.abs(y) ? 1 : 2;
        if (normal != null) { x=normal.x; y=normal.y; z=normal.z; }
        double scale=1/Math.sqrt(x*x+y*y+z*z);
        float nx=(float)((x*ex.x+y*ey.x+z*ez.x)*scale);
        float ny=(float)((x*ex.y+y*ey.y+z*ez.y)*scale);
        float nz=(float)((x*ex.z+y*ey.z+z*ez.z)*scale);
        float f=(float)Math.min(1,tone*(.78+.19*ny-.10*nx*nx+.055*nz));
        tess.setNormal(nx,ny,nz);
        tess.setColorOpaque_F(f,f,f);
        // Split the closing edge in the middle for odd fans. The first three
        // vertices must span an area for shader packs deriving tangent frames.
        for (int i=1; i+1<q.length; i+=2) {
            V b=q[i], c=q[i+1], d=q[Math.min(i+2,q.length-1)];
            V first=q[0],second=reverse?d:b,third=reverse && d==c?b:c;
            V last=d==c?third.toward(first,.5):reverse?b:d;
            vertex(first,icon,projection);
            vertex(second,icon,projection);
            vertex(third,icon,projection);
            vertex(last,icon,projection);
        }
    }
}
