import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Random;
import static java.lang.Math.*;
import static structura.ctm.WearLayout.*;

/** Offline, headless material baker. See tools/wear/README.md. */
public final class BakeWear {
    static final int[] INK = {0x00cbd6,0xe92567,0x803bcb,0xffb415,0x00b585,0xfb5328,0xb2e726,0x202039,0xfff7c4};
    final int slot, kind, mask, bits, id, k, n, p;
    final boolean floor;
    final int[] rgba;
    final double[] height;
    final Random dice;
    final double scale;
    final Point[] gate = new Point[4];

    static final class Point {
        final double x, y, w;
        final int ink;
        Point(double x, double y, double w, int ink) {
            this.x = x; this.y = y; this.w = w; this.ink = ink;
        }
    }

    BakeWear(int slot, int k, boolean floor, int mask, int bits, int variant) {
        this.slot = slot;
        this.kind = slot == 8 ? 7 : slot;
        this.floor = floor;
        this.mask = mask;
        this.bits = bits;
        this.id = index(mask, bits, variant);
        this.k = k;
        p = pitch(slot);
        n = p - PAD * 2;
        rgba = new int[n*n];
        height = new double[n*n];
        dice = new Random(hash(id, kind, 93177));
        scale = .58 + .115*k;
        for (int d = 0; d < 4; d++) {
            if ((mask & (1 << d)) == 0) continue;
            int c = corners(mask,d);
            boolean alt = (bits & 1 << d) != 0;
            boolean horizontal = (d & 1) == 0;
            double t = c == 1 ? (alt ? .51 : .23) : c == 2 ? (alt ? .78 : .485) : alt ? .684 : .343;
            double w = c == 0 ? (alt ? .159 : .223) : c == 3 ? (alt ? .32 : .418) : .27;
            int ink = horizontal ? (alt || c == 1 ? 2 : 0) : (alt || c == 2 ? 1 : 4);
            if (kind == 7) {
                w = alt ? .145+.017*c : .328+.024*c;
                t = alt ? (c==1?.23:.72) : (c==2?.584:.428);
                ink = (horizontal ? 0 : 3) + (alt ? 1 : 0) + c*2;
                ink %= 7;
            }
            if (kind == 6) {
                t = c == 1 ? (alt ? .58 : .225) : c == 2 ? (alt ? .78 : .41)
                        : alt ? .776 : .255;
                w = c == 3 ? (alt ? .006 : .013) : .018;
            }
            gate[d] = new Point(horizontal ? t : d == 1 ? 1 : 0,
                    horizontal ? (d == 0 ? 0 : 1) : t, w, ink);
        }
    }

    double r() { return dice.nextDouble(); }
    double range(double a, double b) { return a + r()*(b-a); }
    static double sat(double v) { return max(0,min(1,v)); }
    static double mix(double a, double b, double t) { return a + (b-a)*t; }
    static double smooth(double t) { t = sat(t); return t*t*(3-2*t); }
    static double random(int x, int y, int s) { return hash(x,y,s)/2147483648.0; }
    static int byteOf(double x) { return max(0,min(255,(int)round(x))); }
    static int color(double a, double r, double g, double b) {
        return byteOf(a*255)<<24 | byteOf(r)<<16 | byteOf(g)<<8 | byteOf(b);
    }
    static int tint(int rgb, double a, double light) {
        return color(a,(rgb>>16&255)+light,(rgb>>8&255)+light,(rgb&255)+light);
    }
    static int blend(int a, int b, double t) {
        return color(mix(a>>>24,b>>>24,t)/255,mix(a>>16&255,b>>16&255,t),
                mix(a>>8&255,b>>8&255,t),mix(a&255,b&255,t));
    }
    double noise(double x, double y, double f, int salt) {
        x = x*f+.37; y = y*f+.69;
        int i = (int)floor(x), j = (int)floor(y);
        double a = smooth(x-i), b = smooth(y-j);
        int s = 197*id + salt + 319*kind;
        return mix(mix(random(i,j,s), random(i+1,j,s),a),
                mix(random(i,j+1,s),random(i+1,j+1,s),a),b)-.5;
    }

    double rim(double u, double v, int d) {
        return d==0 ? v : d==1 ? 1-u : d==2 ? 1-v : u;
    }

    // Distance to the nearest unpainted square, including the reentrant corners of an L.
    double edge(double u, double v) {
        double limit = 2;
        for (int d = 0; d < 4; d++) {
            double a = rim(u,v,d);
            if (gate[d] == null) limit = min(limit,a);
            else if ((mask & (16<<d)) == 0) {
                double b = rim(u,v,(d+1)&3);
                limit = min(limit,sqrt(a*a+b*b));
            }
        }
        return limit;
    }

    // Fluid and deposits. Independent centres pull towards contiguous 2x2 areas.
    // A narrow unbroken path survives the dry islands cut by the larger noise fields.
    void stain() {
        double cx = range(.26,.74), cy = range(.25,.75), radius = range(.215,.39);
        double qx=0,qy=0;
        for (int d=0; d<4; d++) if ((mask & 16<<d)!=0) {
            qx += d<2 ? 1 : -1;
            qy += d==1 || d==2 ? 1 : -1;
        }
        cx = max(.21,min(.79,cx+.13*signum(qx)));
        cy = max(.21,min(.79,cy+.13*signum(qy)));
        double[] pool = {range(.31,.73),range(.31,.73),range(.31,.73),range(.31,.73)};
        double[] dist = new double[n*n];
        for (int j=0; j<n; j++) for (int i=0; i<n; i++) {
            double u = (double)i/(n-1), v = (double)j/(n-1);
            double a = noise(u,v,1.65,41), b = noise(u,v,3.7,49), c = noise(u,v,7.9,132);
            double f = noise(u,v,15,191), grain = random(i,j,id+143)-.5;
            double x = u+.257*noise(u,v,2.48,782)+.124*noise(u,v,4.7,736);
            double y = v+.242*noise(u,v,2.71,319)+.101*noise(u,v,6.5,379);
            double detail = .32*a+.245*b+.155*c+.062*f+.031*grain;
            double body = radius*scale-hypot(x-cx,y-cy);
            double trace = .098*scale-hypot(u-cx,v-cy);
            double pond = -1;
            for (int d=0; d<4; d++) {
                Point g = gate[d];
                if (g==null) continue;
                double dx=g.x-cx, dy=g.y-cy, len=dx*dx+dy*dy;
                double z = sat(((x-cx)*dx+(y-cy)*dy)/len);
                body = max(body,mix(radius,g.w,z)*scale-hypot(x-cx-dx*z,y-cy-dy*z));
                double t = sat(((u-cx)*dx+(v-cy)*dy)/len);
                trace = max(trace,.079*scale-hypot(u-cx-dx*t,v-cy-dy*t));
                if ((mask & 16<<d)!=0)
                    pond = max(pond,pool[d]*scale-hypot(rim(x,y,d),rim(x,y,(d+1)&3)));
            }
            double wet = max(body+detail,pond+.55*detail);
            double island = (kind==5 ? .157 : kind==4 ? .185 : .246)*scale + .62*noise(x,y,1.97,807)+.31*b+.13*c+.09*f;
            double bank = edge(u,v) - max(.045,.14 + .18*noise(u,v,2.1,814)+.12*c+.05*f);
            double flat = min(min(wet,island),bank);
            double delta = kind == 1 ? -.072 : kind == 2 ? .021 : kind == 3 ? .065 : 0;
            double z = max(trace+.025*c,min(flat+delta,edge(u,v)-.042));
            if (kind == 1) z += .063*grain+.036*f;
            if (kind == 4) z += .125*grain+.1*f;
            // The edge profile is a function of shared endpoints only, so a missing
            // diagonal opens a notch, while four touching cells can carry a pool.
            for (int d=0; d<4; d++) {
                Point g=gate[d];
                if (g==null) continue;
                double depth = rim(u,v,d);
                if (depth>.185) continue;
                double t = (d&1)==0 ? u : v, centre = (d&1)==0 ? g.x : g.y;
                int ends = corners(mask,d);
                double profile = g.w*scale-abs(t-centre)+delta;
                if ((ends&1)!=0) profile = max(profile,.29*scale-t);
                if ((ends&2)!=0) profile = max(profile,.29*scale-1+t);
                if (kind==1) profile = .135*scale-abs(t-centre);
                double rough = (random((int)round(t*100),ends,d&1)-.5)*(kind==4?.135:.052);
                z = mix(profile+rough,z,smooth(depth/.185));
            }
            dist[j*n+i] = min(z,edge(u,v)-.036);
        }

        for (int j=0;j<n;j++) for (int i=0;i<n;i++) {
            int pos=j*n+i;
            double u=(double)i/(n-1), v=(double)j/(n-1), d=dist[pos];
            double x=noise(u,v,2.1,531), y=noise(u,v,6.42,827), f=noise(u,v,13.2,47);
            double grain=random(i,j,id+80)-.5;
            double cranny = exp(-min(min(u,1-u),min(v,1-v))*20);
            double striation = noise(u*.26,v,10,741)+.55*noise(u*.31,v,19,92);
            double wet = smooth((d+.014)/.038), core = smooth(d/.19);
            int col;
            if (kind==1) {
                double oxide=56*x+39*y+57*grain+34*f-72*core;
                double a = smooth((d+.093)/.12)*(.81+.18*grain);
                col=color(a,178+oxide,87+oxide*.73,37+oxide*.45);
                if (grain>.35 && wet>.12) col=tint(0x592a17,.96,grain*35);
            } else if (kind==2) {
                double m=smooth((x+.04+.22*y)*3.2)*smooth((.17-d)*9);
                double phase=24*x+7*y+15*d+2*u;
                double l=26+12*y+9*f+7*grain-6*core;
                col=color(.97*wet,l+5+m*(48+39*sin(phase)),l+2+m*(42+41*sin(phase+2.1)),
                        l+4+m*(51+48*sin(phase+4.2)));
            } else if (kind==3) {
                double coverage=sat(smooth((d+.12)/.32)*(.5+.079*k+.28*grain+.27*striation+.16*cranny));
                double l=162+24*x+14*y+23*grain-29*cranny-14*core-22*striation;
                col=color(coverage,l+10,l,l-15);
            } else if (kind==4) {
                double l=51+42*y+25*x+52*f+38*grain-12*cranny;
                col=color(smooth((d+.05)/.076),l*.94,26+l,13+l*.33);
                if (grain>.31 && d>-.024) col=tint(0x92a637,1,42*f);
            } else {
                double shine=smooth(1-abs(d-.018)/.05);
                double light=25*x+17*y+11*f+7*grain-11*core+shine*(11+38*y);
                col=color((.49+.042*k+.09*core+.05*x)*wet+.105*smooth((d+.06)/.064),
                        62+light,81+light,99+light);
            }
            rgba[pos]=col;
            height[pos]=(col>>>24)/255.0*(.23+core*.5+grain*(kind==1?.4:.07));
        }
        if (kind==1 && !floor) {
            // Gravity acts along +V on all four walls.
            for(int i=2;i<n-2;i++) {
                if (r()>.13+.035*k) continue;
                int base=0;
                for(int j=2;j<n-3;j++) if(dist[j*n+i]>.03) base=j;
                if(base==0) continue;
                int len=min(n-3-base,(int)range(4,7+2*k));
                for(int j=0;j<len;j++) {
                    rgba[(base+j)*n+i]=tint(0x854021,.86-.38*j/len,range(-21,18));
                    if (j==len-1) rgba[(base+j)*n+i]=0xdc6e3319;
                }
            }
        }
        int specks=kind==3 ? 14 : kind==4 || kind==1 ? 24 : 3+k;
        for(int l=0;l<specks;l++) {
            int i=2+dice.nextInt(n-4), j=2+dice.nextInt(n-4);
            double d=dist[j*n+i];
            if (d>0 || d<-.24) continue;
            int[] paint={0,0xb89c4c20,0xd02d252c,0x55b9a58b,0xd15b742e,0x95496270};
            dot(i,j,.44+pow(r(),3)*(kind==5 ? .84 : .67),paint[kind]);
        }
    }

    void dot(double x, double y, double radius, int paint) {
        for (int j=max(1,(int)(y-radius));j<=min(n-2,(int)(y+radius));j++)
            for (int i=max(1,(int)(x-radius));i<=min(n-2,(int)(x+radius));i++)
                if (hypot(i-x,j-y)<=radius) rgba[j*n+i]=paint;
    }

    // Draw a rough fracture recursively. A branch tapers to a chipped tip.
    void split(double x, double y, double u, double v, double w, double end, int depth) {
        double dx=u-x, dy=v-y;
        if (depth==0 || dx*dx+dy*dy<4) {
            double len=max(1,ceil(hypot(dx,dy)*2));
            for (int t=0;t<=len;t++) {
                double z=t/len;
                double cx=x+z*dx, cy=y+z*dy;
                double size=mix(w,end,z);
                if (size<.25 && r()>.55) continue;
                dot(cx,cy,max(.62,size),tint(0x241e1b,min(1,.45+size),range(-17,20)));
                if (r()<.095) dot(cx+range(-2.5,2.5),cy+range(-2,2),.74,0x8d655340);
            }
            return;
        }
        double f=range(-.237,.237);
        double a=(x+u)*.5-dy*f, b=(y+v)*.5+dx*f, m=(w+end)*.5;
        split(x,y,a,b,w,m,depth-1);
        split(a,b,u,v,m,end,depth-1);
        if (depth>=3 && r()<.16+k*.066) {
            double dir=r()<.5 ? 1 : -1;
            split(a,b,max(2,min(n-3,a+dx*.33+dy*dir*.47)),
                    max(2,min(n-3,b+dy*.33-dx*dir*.47)),m*.72,.09,depth-2);
        }
    }

    void fracture() {
        int degree=Integer.bitCount(mask&15);
        double x=range(.23,.77)*(n-1),y=range(.19,.81)*(n-1);
        // In a large fractured surface, stagger the two forks along a fault.
        // The thin secondary fissure can fade before meeting the main one.
        if (degree>2 && (mask&240)!=0) {
            int first=dice.nextInt(4);
            int partner=(first+1)&3;
            if (gate[first]==null) first=(first+2)&3;
            if (gate[partner]==null) partner=(partner+2)&3;
            Point a=gate[first], b=gate[partner];
            double w=.48+.105*k;
            split(a.x*(n-1),a.y*(n-1),x,y,a.w*n,w,5);
            split(b.x*(n-1),b.y*(n-1),x,y,b.w*n,w,5);
            for (int d=0;d<4;d++) {
                Point g=gate[d];
                if (g==null || d==first || d==partner) continue;
                double f=range(.22,.84);
                double ex=mix(g.x*(n-1),x,f)+range(-.1,.1)*n;
                double ey=mix(g.y*(n-1),y,f)+range(-.1,.1)*n;
                split(g.x*(n-1),g.y*(n-1),ex,ey,g.w*n,.13,4);
            }
        } else {
            for (Point g : gate) if (g!=null)
                split(g.x*(n-1),g.y*(n-1),x,y,g.w*n,.65+.125*k,5);
        }
        for (int i=0;i<(degree==0 ? 3 : degree==1 ? 2 : degree>=3 ? 0 : 1)+k/4;i++) {
            double a=range(0,6.283),len=range(.23,.57)*n;
            split(x,y,max(3,min(n-4,x+len*cos(a))),max(3,min(n-4,y+len*sin(a))),.52+.105*k,0,4);
        }
        for(int i=1;i<n-1;i++) for(int j=1;j<n-1;j++) {
            int t=j*n+i;
            if ((rgba[t]>>>24)>152) height[t]=-.58;
            else if ((rgba[t+n+1]>>>24)>152) rgba[t]=0x8effefcf;
        }
    }

    // Two sides sample one off-centre splat in shared texture coordinates.
    double splashRadius(double x,double y,double phase) {
        double a=atan2(y,x);
        double ray=max(0,cos(11*a+phase+1.7*sin(4*a-phase)));
        return 1+.145*sin(3*a+phase)+.115*cos(5*a-phase)+.08*sin(8*a+phase)
                +.26*ray*ray*ray*ray;
    }

    int crossing(int d,double along,double depth,int i) {
        Point p=gate[d];
        double shift=along-((d&1)==0?p.x:p.y);
        double phase=p.ink*1.83+p.w*17;
        double x=(d&1)==0?shift:(d==1?-depth:depth);
        double y=(d&1)==0?(d==2?-depth:depth):shift;
        double offset=p.w*(p.ink%2==0?.32:-.46)*scale;
        if((d&1)==0) y+=offset; else x+=offset;
        double grain=random(i,(int)round(depth*(n-1)),p.ink)-.5;
        double rad=p.w*scale*splashRadius(x,y,phase);
        if(hypot(x,y)>rad+.042*grain || min(along,1-along)<.045) return 0;
        return tint(INK[p.ink],.98,grain*26);
    }

    void graffiti() {
        int s=n-1;
        double cx=range(.39,.61),cy=range(.39,.61),phase=range(0,6.28);
        double size=range(.283,.335);
        int main=dice.nextInt(7);
        int bursts=14;
        if(mask!=0) {
            double pick=r();
            size=pick<.22 ? range(.125,.179) : pick<.58 ? range(.186,.276) : range(.295,.407);
            double inset=min(.43,size+.086);
            cx=range(inset,1-inset);
            cy=range(inset,1-inset);
            bursts=5+dice.nextInt(14);
            if(pick<.22) {
                int d=Integer.numberOfTrailingZeros(mask);
                cx=mix(cx,gate[d].x,.42);
                cy=mix(cy,gate[d].y,.42);
            }
        }
        for(int j=1;j<s;j++) for(int i=1;i<s;i++) {
            double u=(double)i/s,v=(double)j/s;
            int h=j*n+i,paint=0;
            double closest=2,priority=-1;
            for(int d=0;d<4;d++) if(gate[d]!=null) {
                double depth=rim(u,v,d);
                if(depth>.65) continue;
                int c=crossing(d,(d&1)==0?u:v,depth,(d&1)==0?i:j);
                if(c!=0 && gate[d].w-depth>priority) {
                    paint=c; closest=depth; priority=gate[d].w-depth;
                }
            }
            double x=u-cx,y=v-cy,grain=random(i,j,186+id)-.5;
            double radius=size*scale*splashRadius(x,y,phase);
            double border=min(min(u,v),min(1-u,1-v));
            double gap=radius-hypot(x,y)+.046*grain;
            if(gap>0 && border>.042 && (closest>.19 || gap>.11)) {
                paint=tint(INK[main],.99,grain*26+noise(u,v,4,73)*21);
                if(gap<.045 && grain>.29) paint=tint(paint,.87,-54);
                if(random(i,j,id+967)>.987) paint=tint(INK[8],.88,0);
            }
            // Secondary splashes sit away from the dominant impact.
            if(mask!=0 && size<.28 && paint==0 && border>.047) {
                double dx=u-(cx<.5?.73:.27),dy=v-(cy<.5?.76:.24);
                if(hypot(dx,dy)<(.29-size*.55)*scale*splashRadius(dx,dy,phase+2)+.038*grain)
                    paint=tint(INK[(main+4)%7],.97,grain*29);
            }
            rgba[h]=paint;
            height[h]=paint==0?0:.34;
        }
        // Detached droplets follow a few uneven bursts, with occasional overspray.
        for(int q=0;q<bursts;q++) {
            double a=range(0,2*PI),reach=size*scale*range(1.05,1.85);
            int paint=tint(INK[q%5==0?(main+3)%7:main],.93,range(-28,16));
            for(int z=0;z<3;z++) {
                double x=(cx+reach*cos(a))*s,y=(cy+reach*sin(a))*s;
                if(x>1 && y>1 && x<s-1 && y<s-1)
                    dot(x,y,z==0?range(.55,1.26):.62,paint);
                reach+=.081;
                a+=range(-.16,.16);
            }
        }
        for(int h=0;h<rgba.length;h++) if(rgba[h]!=0 && height[h]==0) height[h]=.18;
    }

    // Exact common boundary texels and two extruded guard pixels avoid seams and
    // bleeding from unrelated neighbours in the texture atlas.
    void seam(int d, int i) {
        int s=n-1;
        int h=d==0?i:d==1?i*n+s:d==2?s*n+i:i*n;
        Point g=gate[d];
        int ends=corners(mask,d);
        if(g==null || (i==0 && (ends&1)==0) || (i==s && (ends&2)==0)) {
            rgba[h]=0; height[h]=0; return;
        }
        double t=(double)i/s, centre=(d&1)==0?g.x:g.y;
        double distance=abs(t-centre)*s;
        double f=random(i,ends,d&1)-.5;
        int c;
        if(kind==7) {
            c=crossing(d,t,0,i);

        } else if(kind==6) {
            c=distance<max(.59,g.w*52*(.75+.07*k)) ? 0xff271f1c : 0;
        } else {
            double z=g.w*scale-abs(t-centre)+(kind==1?-.072:kind==2?.021:kind==3?.065:0);
            if((ends&1)!=0) z=max(z,.29*scale-t);
            if((ends&2)!=0) z=max(z,.29*scale-1+t);
            if(kind==1) z=.135*scale-abs(t-centre);
            z+=f*(kind==4?.135:.052);
            double a=smooth((z+.014)/.038), body=smooth(z/.19);
            switch(kind) {
                case 1:c=tint(0xb65522,.83*smooth((z+.093)/.12),52*f-57*body);break;
                case 2:c=tint(0x211e23,.97*a,8*f-5*body);break;
                case 3:c=tint(0x968774,smooth((z+.14)/.34)*(.56+.079*k+.2*f),19*f);break;
                case 4:c=tint(0x465d1c,smooth((z+.05)/.076),54*f);break;
                default:c=tint(0x42566a,(.49+.042*k+.09*body)*a+.105*smooth((z+.06)/.064),6*f-11*body);
            }
        }
        if(i==0 || i==s) {
            int[] corner={0,0,0xf21d1b20,0xb08f826c,0xdb49601e,0xc2374d5e,0,0};
            c=corner[kind];
        }
        rgba[h]=c;
        height[h]=(c>>>24)/510.;
    }

    void render(BufferedImage[] maps) {
        if(kind==7) graffiti();
        else if(kind==6) fracture();
        else stain();
        for(int d=0;d<4;d++) for(int i=0;i<n;i++) seam(d,i);
        for(int yy=0;yy<p;yy++) for(int xx=0;xx<p;xx++) {
            int i=max(0,min(n-1,xx-PAD)),j=max(0,min(n-1,yy-PAD));
            int h=j*n+i, x=id%GRID*p+xx, y=id/GRID*p+yy;
            int c=rgba[h], a=c>>>24;
            if(slot==8 && a!=0) {
                int r=c>>16&255,g=c>>8&255,b=c&255;
                c=color(a/255.,r*1.27+7,g*1.29+8,b*1.32+13);
            }
            maps[0].setRGB(x,y,c);
            if(maps[1]!=null) {
                boolean edge=i==0 || j==0 || i==n-1 || j==n-1;
                double power=kind==5?14:kind==6?74:37;
                double dx=edge?0:(height[h-1]-height[h+1])*power;
                double dy=edge?0:(height[h-n]-height[h+n])*power;
                maps[1].setRGB(x,y,color(1,128+dx,128+dy,255+min(0,height[h])*92));
            }
            if(maps[2]!=null) {
                int smooth=slot==1?57:slot==2?222:slot==5?239:111;
                maps[2].setRGB(x,y,a==0?0xff000000:((slot==8?254:255)<<24)|(smooth<<16)|0xc00);
            }
            if(maps[3]!=null) {
                int alpha=slot==5?a:byteOf(a*sat(((c>>16&255)+(c>>8&255)+(c&255)-54)/175.));
                maps[3].setRGB(x,y,alpha<<24|0xffffff);
            }
        }
    }

    static void bake(File root,int slot,int k,boolean floor) throws Exception {
        int size=GRID*pitch(slot);
        boolean normal=slot!=3 && slot!=4;
        boolean spec=slot==1 || slot==2 || slot==5 || slot==8;
        boolean[] need={true,normal,spec,slot==2 || slot==5};
        BufferedImage[] maps=new BufferedImage[4];
        for(int i=0;i<4;i++) if(need[i]) maps[i]=new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
        for(int m=0;m<256;m++) if(normalize(m)==m)
            for(int bits=0;bits<16;bits++) if((bits&~m)==0)
                for(int v=0;v<copies(m);v++) new BakeWear(slot,k,floor,m,bits,v).render(maps);
        String[] suffix={"","_n","_s",""};
        for(int j=0;j<4;j++) if(need[j]) {
            File path=new File(root,slot+(floor?"_flat":j==3?"_white":""));
            if(!path.isDirectory() && !path.mkdirs()) throw new java.io.IOException(path.toString());
            ImageIO.write(maps[j],"PNG",new File(path,k+suffix[j]+".png"));
        }
    }

    public static void main(String[] args) throws Exception {
        ImageIO.setUseCache(false);
        File root=new File(args[0]);
        if(args.length>2 && !"graffiti".equals(args[2])) throw new IllegalArgumentException(args[2]);
        for(int k=1;k<=5;k++) if(args.length<2 || "all".equals(args[1]) || k==Integer.parseInt(args[1])) {
            boolean splash=args.length>2 && "graffiti".equals(args[2]);
            for(int type=splash?7:1;type<=8;type++) bake(root,type,k,false);
            if(!splash) bake(root,1,k,true);
            System.out.println("Baked strength "+k);
        }
    }
}
