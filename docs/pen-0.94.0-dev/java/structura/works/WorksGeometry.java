package structura.works;

/** Coordinates are in blocks in the original, unrotated drawing, y down. */
public final class WorksGeometry {
    private WorksGeometry() {}
    static int samples(WorksPlan p) {
        return p.left<=1 || p.diag<=1 || p.bar<=1 || p.kind<=2 && p.right<=1 ||
                (p.kind>=3 && p.kind<=6 && Math.min(p.w,p.h)==1) ? 64 : 32;
    }
    static int height(WorksPlan p,int part) {
        if (part<0) return 0;
        if (p.kind<=2) return part>=4?38:100;
        if (part==3) return 30;
        if (p.kind==12) return 100;
        if (part==1) return 79;
        if (part==2) return 92;
        return 100;
    }

    private static double periodic(double a, double pitch) {
        return a - pitch * Math.floor(a/pitch + .5);
    }
    private static double rounded(double x, double y, double w, double h, double r) {
        double a=Math.abs(x-w*.5)-w*.5+r, b=Math.abs(y-h*.5)-h*.5+r;
        return Math.sqrt(Math.max(0,a)*Math.max(0,a)+Math.max(0,b)*Math.max(0,b))
                +Math.min(0,Math.max(a,b))-r;
    }

    // Whole-panel outlines in hundredths of the drawing. Gaps are measured
    // against the segments in block units so stretching a plate keeps its seams.
    private static final int[] A_TOP={0,0,66,0,66,10,59,21,38,21,33,28,0,28};
    private static final int[] A_BASE={0,76,34,76,39,83,59,83,65,91,65,100,0,100};
    private static final int[] A_LOCK={66,58,80,37,93,37,100,26,100,71,94,80,70,80,66,74};
    private static final int[] B_TOP={0,0,52,0,52,8,43,22,15,22,11,29,0,29};
    private static final int[] B_LEFT={0,0,70,0,70,6,49,37,40,37,29,54,23,54,16,65,0,65};
    private static final int[] B_RIGHT={25,85,44,56,51,56,64,36,68,36,82,15,82,0,100,0,100,32,86,53,79,53,70,67,70,82,58,100,25,100};
    private static final int[] B_FOOT={60,100,72,82,72,68,80,56,87,56,100,36,100,82,93,92,85,92,80,100};
    private static final int[] C_LEFT={0,0,37,0,42,8,42,19,37,27,16,27,12,33,0,33};
    private static final int[] C_RIGHT={44,0,100,0,100,32,94,32,89,25,57,25,53,19,44,19};
    private static final int[] D_WING={0,17,11,17,16,23,29,23,42,43,32,50,23,36,7,36,7,46,0,46};
    private static final int[] D_LEG={27,48,32,56,39,56,39,72,43,78,43,100,34,100,34,88,27,77};

    private static int region(int[] points,double x,double y,double w,double h,double gap) {
        boolean in=false;
        double ax=points[points.length-2]*w, ay=points[points.length-1]*h;
        for(int i=0;i<points.length;i+=2) {
            double bx=points[i]*w, by=points[i+1]*h;
            if ((ay>y)!=(by>y) && x<ax+(bx-ax)*(y-ay)/(by-ay)) in=!in;
            if (x>=Math.min(ax,bx)-gap && x<=Math.max(ax,bx)+gap &&
                    y>=Math.min(ay,by)-gap && y<=Math.max(ay,by)+gap &&
                    !(ax==bx && (ax==0 || ax==100*w)) && !(ay==by && (ay==0 || ay==100*h))) {
                double dx=bx-ax,dy=by-ay,cross=dx*(y-ay)-dy*(x-ax);
                if (cross*cross<gap*gap*(dx*dx+dy*dy)) return -1;
            }
            ax=bx; ay=by;
        }
        return in?1:0;
    }
    private static int armour(WorksPlan p,double x,double y) {
        double w=p.w,h=p.h, u=100*x/w, v=100*y/h, side=Math.min(u,100-u);
        double gap=Math.min(3.6,.95+.23*p.diag), lamp=1.1+.24*p.bar;
        double size=1+.045*p.left, cut=p.radius*.82;
        if (side+Math.min(v,100-v)<cut) return 3;
        x*=100; y*=100;
        int a;
        switch (p.kind) {
            case 3:
                if (u>10 && u<27 && Math.abs(v-24)<size) return u<19?2:3;
                if (u>73 && u<93 && Math.abs(v-66)<4.5*size)
                    return u>75 && u<86 && Math.abs(v-66)<size?2:3;
                if (u>6 && u<12 && v>38 && v<46 && Math.abs(periodic(u,2.6))<.65) return 3;
                if (v>88 && v<92 && u>76 && u<82 && periodic(u+.28*v,2.5)>0) return 2;
                a=region(A_TOP,x,y,w,h,gap);
                if (a==0) a=region(A_BASE,x,y,w,h,gap);
                if (a==0) a=region(A_LOCK,x,y,w,h,gap);
                return a<0?3:a==1?1:0;
            case 4: {
                double spine=u+v*.66;
                if (u<20 && Math.abs(v-48+Math.max(0,u-13)*1.5)<lamp) return 2;
                if (v>8 && v<28 && Math.abs(spine-101)<lamp) return 2;
                if (u>37 && u<53 && Math.abs(v-58-Math.max(0,47-u)*1.5)<lamp) return 2;
                if (v>82 && v<94 && u>4 && u<19) return periodic(v,3)<0?1:3;
                if (v>84 && v<91 && u>50 && u<64 && periodic(spine,3)<0) return 3;
                a=region(B_TOP,x,y,w,h,gap);
                if (a!=0) return a==1?1:3;
                a=region(B_LEFT,x,y,w,h,gap);
                if (a==0) a=region(B_RIGHT,x,y,w,h,gap);
                if (a!=0) return a==1?0:3;
                if (Math.abs(spine-76)<size && v>11 && v<77) return 1;
                return region(B_FOOT,x,y,w,h,gap)==1 || (spine<71 && v<75)?1:3;
            }
            case 5: {
                if (v>37 && v<66) {
                    if (side>20 && side<42) return periodic(v,Math.max(3.2,2.3*size))<0?1:3;
                    if (side<16 && side>3 && v>40 && v<63) {
                        if (Math.abs(side-9.5)<3.3 && Math.abs(v-51)<5) return 0;
                        return Math.abs(side-9.5)>5 || Math.abs(v-51)>9?1:3;
                    }
                    if (side>48 && v>43 && v<56 && periodic(v,4.6)<0) return 2;
                    return 3;
                }
                if (v<37) {
                    if (v>12 && v<18 && u>61 && u<84 && periodic(u+v*.32,3.6)<0) return 2;
                    if (u<20 && Math.abs(v-21-Math.max(0,u-14)*1.3)<lamp) return 2;
                    if (region(C_LEFT,x,y,w,h,gap)==1) return 0;
                    return region(C_RIGHT,x,y,w,h,gap)==1?1:3;
                }
                if (u>84 && u<90 && v>77 && v<83 && periodic(u,2.5)>0) return 2;
                if (u>13 && u<30 && v>81 && v<90) return v>83 && v<88?1:3;
                if (v<Math.min(76,67+Math.max(0,side-8)*1.5)) return 3;
                double seam=47+Math.max(0,84-v)*.72;
                return Math.abs(u-seam)<gap/w?3:u<seam?0:1;
            }
            default: {
                if (v<32-Math.min(19,Math.max(0,40-side)*1.45)) {
                    if (side>34+v*.64 && v>3 && v<20) return periodic(v,3.1)>0?1:3;
                    return side>21?1:0;
                }
                if (v>37 && v<56 && side>34+Math.abs(v-46)*1.04)
                    return side>42 && Math.abs(v-46)<lamp?2:1;
                if (side>44 && v>59) return side>48 && periodic(v,4.6)<0?0:1;
                if (region(D_WING,side*w,y,w,h,gap)==1)
                    return v>24 && v<28 && side>15 && side<28?2:0;
                if (region(D_LEG,side*w,y,w,h,gap)==1) return 0;
                if (side>7 && side<25 && v>38 && v<76) return periodic(v,2.5*size)<0?1:3;
                if (v>Math.min(92,78+Math.max(0,side-21)*1.6) && side<29)
                    return side>8 && side<13 && v<94?2:1;
                return 3;
            }
        }
    }

    /** Always returns a part index, including when the selected part is air. */
    public static int part(WorksPlan p, double x, double y) {
        double w=p.w, h=p.h, l=p.left/32., r=w-p.right/32.;
        double d=p.diag/32., t=p.bar/32.;
        if (p.kind<=2) {
            if (x<=l || x>=r || r<=l) return 0;
            int n=Math.max(1,p.count());
            double pitch=h/n;
            int i=Math.max(0,Math.min(n-1,(int)Math.floor(y/pitch)));
            double v=y-i*pitch;
            if (p.kind!=2 && Math.min(v,pitch-v)<=t*.5) return 2;
            double m=pitch/(r-l), delta=v-m*((i&1)==0?x-l:r-x);
            if (Math.abs(delta)<=d*.5*Math.sqrt(1+m*m)) return 1;
            return 4+(p.kind==2?i:2*i)+(delta>0?1:0);
        }
        double u=x-w*.5, v=y-h*.5, a=Math.abs(u), b=Math.abs(v);
        double sx=w*.5-a, sy=h*.5-b, small=Math.min(w,h);
        double line=Math.min(l,small*.21), rad=Math.min(p.radius/16.,small*.49);
        double band=Math.min(.30*w,line*.85+Math.max(.045,d*.5));
        switch (p.kind) {
            case 3: case 4: case 5: case 6: return armour(p,x,y);
            case 7: return a<line*.5 ? 0:3;
            case 8: return Math.abs(a-band)<line*.5 ? 0:3;
            case 9: case 10: {
                // Quarter circle with straight tangent extensions for non-square canvases.
                double arc=Math.max(.5*small-rad,Math.min(small*.5,band+line*.5));
                double tx=Math.max(0,arc-u), ty=Math.max(0,arc-v);
                double dist=Math.sqrt(tx*tx+ty*ty)-arc;
                if (p.kind==10) dist=Math.abs(dist)-Math.min(band,arc*.55);
                return Math.abs(dist)<line*.5?0:3;
            }
            case 11: return a<line*.5 && Math.abs(periodic(y,h/Math.max(1,p.count())))<.30*h/Math.max(1,p.count())?0:3;
            case 12: return Math.abs(periodic((x+y)*.70710678,2*d))<d*.5 ? 0:1;
            case 13: {
                if (y<.42*h) return a<y*w/h ? 0:3;
                return a<Math.min(.23*w,line) && y<h*.94 ? 0:3;
            }
            case 14:
                if (Math.abs(a-.29*w)<line*.5) return 0;
                return a<.4*w && Math.abs(periodic(y,Math.max(.35,2*t)))<t*.5 ? 1:3;
            case 15: {
                double e=-rounded(x,y,w,h,Math.min(small*.49,rad+line));
                return e>=0 && (e<line || (e>=line+d && e<2*line+d)) ? 0:3;
            }
            case 16:
                if (sx<line || sy<line) return 0;
                return Math.abs(periodic(y-x*.16,Math.max(.16,1.65*d)))<d*.5?1:3;
            case 17: {
                double pitch=Math.max(.33,d*3.6), row=pitch*.8660254038;
                double px=periodic(x,pitch), py=periodic(y,2*row);
                double qx=periodic(x-pitch*.5,pitch), qy=periodic(y-row,2*row);
                if (px*px+py*py>qx*qx+qy*qy) { px=qx; py=qy; }
                return Math.max(Math.abs(px),.5*Math.abs(px)+.8660254038*Math.abs(py))>(pitch-d)*.5?0:3;
            }
            case 18: return a<line*.5 || b<line*.5?0:3;
            case 19: return (a<line*.5 && v>=0) || (b<t*.5 && a<w*.43)?0:3;
            case 20: {
                // Offset two parallel runs using a mitred 45-degree bend.
                double shift=.25*small;
                double centre=Math.max(-shift,Math.min(shift,-v));
                return Math.abs(u-centre)<line*(b<shift?.70710678:.5)?0:3;
            }
            case 21:
                if (a<line*.5 && sy>line) return 2;
                return a<line*.5+d && sy>d*.25?0:3;
            default: return 3;
        }
    }
}
