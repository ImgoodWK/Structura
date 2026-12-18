import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;
import static structura.ctm.WearLayout.*;

public final class CheckWear {
    static File root;
    static int[][] offsets = {{0,-1},{1,0},{0,1},{-1,0},{1,-1},{1,1},{-1,1},{-1,-1}};
    static boolean on(int m,int x,int y) {
        return x>=0 && y>=0 && x<3 && y<3 && (m & 1<<(y*3+x))!=0;
    }
    static int local(int m,int i,int j) {
        int mask=0;
        for(int d=0;d<8;d++) if(on(m,i+offsets[d][0],j+offsets[d][1])) mask|=1<<d;
        return normalize(mask);
    }
    static int id(int m,int i,int j,int type,int side,int a,int b,int plane) {
        int x=side>=4?plane:side==2?-a:a, y=side<2?plane:-b;
        int z=side<2?b:side<4?plane:side==4?a:-a;
        if(u(side,x,z)!=a || v(side,y,z)!=b) throw new AssertionError("face orientation");
        return tile(local(m,i,j),type,side,x,y,z);
    }
    static BufferedImage load(String path) throws Exception {
        return ImageIO.read(new File(root,path+".png"));
    }
    static final int[] masks = new int[COUNT];
    static final int[] profiles = new int[COUNT];
    static int files, comparisons, mixed;
    // Bits correspond to visible pixels along one shared edge, up to 28 pixels.
    static final int[][][] coverage = new int[9][5][16];
    static void layout() {
        int count=0;
        java.util.Arrays.fill(masks,-1);
        for(int m=0;m<256;m++) if(normalize(m)==m) {
            count++;
            for(int bits=0;bits<16;bits++) if((bits&~(m&15))==0)
                for(int v=0;v<copies(m);v++) {
                    int tile=index(m,bits,v);
                    if(masks[tile]!=-1) throw new AssertionError("duplicate tile "+tile);
                    masks[tile]=m;
                    profiles[tile]=bits;
                }
        }
        if(count!=47) throw new AssertionError("mask count "+count);
        for(int m:masks) if(m<0) throw new AssertionError("unused tile");
    }
    static BufferedImage read(String path,int p) throws Exception {
        BufferedImage img=load(path);
        if(img==null || img.getWidth()!=GRID*p || img.getHeight()!=GRID*p)
            throw new AssertionError("bad atlas "+path);
        files++;
        return img;
    }
    static void joins(int slot,boolean floor,int[][][] edges) {
        int[][] origins={{15,-70,7},{-17,-65,-3},{-1,-17,25},{31,-81,-17}};
        int[] chosen=new int[9];
        for(int face=0;face<6;face++) {
            if(slot==1 && (face<2)!=floor) continue;
            for(int[] o:origins) for(int m=0;m<512;m++) {
                for(int j=0;j<3;j++) for(int i=0;i<3;i++) if(on(m,i,j)) {
                    int a=o[0]+i,b=o[1]+j,plane=face<2?68:o[2];
                    int t=id(m,i,j,slot,face,a,b,plane);
                    if(t!=id(m,i,j,slot==8?7:slot,face,a,b,plane) || masks[t]!=local(m,i,j))
                        throw new AssertionError("unstable selection or wrong topology");
                    chosen[3*j+i]=t;
                    for(int d:new int[]{0,3}) if(on(m,i+offsets[d][0],j+offsets[d][1])) {
                        int other=chosen[3*j+i-(d==0?3:1)];
                        if(!java.util.Arrays.equals(edges[t][d],edges[other][d^2]))
                            throw new AssertionError("edge mismatch: "+slot+"/"+face+" mask "+m+" tiles "+t+","+other);
                        comparisons++;
                    }
                }
            }
        }
    }
    static void sheet(int slot, int k, boolean floor) throws Exception {
        String name=slot+(floor?"_flat":"")+"/"+k;
        int p=pitch(slot), n=p-PAD*2;
        BufferedImage base=read(name,p);
        BufferedImage normal=slot==3 || slot==4 ? null : read(name+"_n",p);
        BufferedImage spec=slot==1 || slot==2 || slot==5 || slot==8 ? read(name+"_s",p) : null;
        BufferedImage white=slot==2 || slot==5 ? read(slot+"_white/"+k,p) : null;
        BufferedImage day=slot==8 ? load("7/"+k) : null;
        // Verify both sides of every allowed edge profile, including rarely occurring shapes.
        int[][][] edges=new int[COUNT][4][n];
        int[][] samples=new int[16][];
        for(int t=0;t<COUNT;t++) {
            int ox=(t%GRID)*p+PAD,oy=(t/GRID)*p+PAD;
            int visible=0;
            for(int j=-PAD;j<n+PAD;j++) for(int i=-PAD;i<n+PAD;i++) {
                int x=ox+i,y=oy+j;
                int pixel=base.getRGB(x,y), a=pixel>>>24;
                if(day!=null && day.getRGB(x,y)>>>24!=a) throw new AssertionError("glow shape "+name);
                if(spec!=null && spec.getRGB(x,y)>>>24!=(slot==8 && a>0?254:255))
                    throw new AssertionError("emissive "+name);
                if(white!=null) {
                    int c=white.getRGB(x,y);
                    if((c&0xffffff)!=0xffffff || (slot==5 ? c>>>24!=a : c>>>24>a))
                        throw new AssertionError("film "+name);
                }
                if(j<0 || j>=n || i<0 || i>=n) {
                    int xi=ox+Math.max(0,Math.min(n-1,i)),yi=oy+Math.max(0,Math.min(n-1,j));
                    if(pixel!=base.getRGB(xi,yi) || normal!=null && normal.getRGB(x,y)!=normal.getRGB(xi,yi))
                        throw new AssertionError("padding "+name+" "+t);
                } else if(a>=32) visible++;
            }
            if(slot>=7 && masks[t]==0 && visible<n*n*(.06+.025*k))
                throw new AssertionError("sparse paint impact "+name+" tile "+t);
            if(visible==0) throw new AssertionError("empty "+name+" tile "+t);
            for(int d=0;d<4;d++) {
                int[] edge=edges[t][d];
                int peak=0;
                for(int i=0;i<n;i++) {
                    int x=ox+(d==1?n-1:d==3?0:i),y=oy+(d==0?0:d==2?n-1:i);
                    edge[i]=base.getRGB(x,y);
                    peak=Math.max(peak,edge[i]>>>24);
                }
                if((masks[t]&1<<d)==0) {
                    if(peak!=0) throw new AssertionError("spill "+name+" "+t+"/"+d);
                } else {
                    if(peak<32) throw new AssertionError("missing join "+name+" "+t+"/"+d);
                    int key=(d&1)*8+corners(masks[t],d)*2+((profiles[t]>>d)&1);
                    if(samples[key]==null) samples[key]=edge;
                    else if(!java.util.Arrays.equals(samples[key],edge)) throw new AssertionError("inconsistent profile "+name);
                }
            }
        }
        int[][] levels=coverage[floor?0:slot];
        for(int key=0;key<samples.length;key++) {
            int[] edge=samples[key];
            if(edge==null) throw new AssertionError("unused edge profile "+key);
            int bits=0;
            for(int i=0;i<n;i++) if((edge[i]>>>24)>=32) bits |= 1<<i;
            for(int prev=0;prev<k-1;prev++) {
                if((bits & levels[prev][key])==0)
                    throw new AssertionError("no mixed-strength overlap "+name+" with "+(prev+1)+" profile "+key);
                mixed++;
            }
            levels[k-1][key]=bits;
        }
        joins(slot,floor,edges);
    }
    static void verify() throws Exception {
        layout();
        for(int k=1;k<=5;k++) {
            for(int type=1;type<=8;type++) sheet(type,k,false);
            sheet(1,k,true);
        }
        if(files!=115) throw new AssertionError("file count "+files);
        System.out.println("PASS: "+files+" PNGs, 47 masks, "+COUNT+" windows, 512 layouts, 6 faces, 4 origins, "
                +comparisons+" adjacent edge pairs, "+mixed+" mixed-strength profiles");
    }
    static void drawForm(Graphics2D g,BufferedImage atlas,int slot,int m,int start,int ox,int oy,int size) {
        int p=pitch(slot);
        for(int j=0;j<3;j++) for(int i=0;i<3;i++) if(on(m,i,j)) {
            int a=id(m,i,j,slot,3,start+i,-70+j,7);
            int u=(a%GRID)*p+PAD,v=(a/GRID)*p+PAD;
            g.drawImage(atlas,ox+i*size/3,oy+j*size/3,ox+(i+1)*size/3,oy+(j+1)*size/3,
                    u,v,u+p-2*PAD,v+p-2*PAD,null);
        }
        g.setColor(new Color(0x30303137,true));
        for(int i=0;i<=3;i++) {
            g.drawLine(ox+i*size/3,oy,ox+i*size/3,oy+size);
            g.drawLine(ox,oy+i*size/3,ox+size,oy+i*size/3);
        }
    }
    static void preview(File dest) throws Exception {
        int size=164;
        BufferedImage sheet=new BufferedImage(1176,897,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(new Color(0xf6f5f1));g.fillRect(0,0,1176,897);
        g.setColor(new Color(0x223634));g.setFont(new Font("Microsoft YaHei",Font.BOLD,28));
        g.drawString("跨格印记    /    游戏材质离线拼图",27,50);
        g.setFont(new Font("Microsoft YaHei",Font.PLAIN,16));
        g.drawString("L 形     ·     十字     ·     九宫格          浓度 4 / 5          不含游戏光照和反射",619,49);
        int[] forms={457,186,511};
        String[] names={"","锈迹","油污","积尘","苔藓","水渍","裂纹","涂鸦","荧光涂鸦"};
        for(int row=0;row<8;row++) {
            int slot=row+1;
            int x=28+(row%2)*576, y=89+row/2*202;
            g.setColor(new Color(0x27423f));g.setFont(new Font("Microsoft YaHei",Font.BOLD,17));
            g.drawString(names[slot],x,y);
            BufferedImage atlas=load(slot+"/4");
            for (int q=0;q<3;q++) {
                int ox=x+q*181,oy=y+10,m=forms[q];
                g.setColor(new Color(slot==8?0x272837:0xd3d0ca));
                g.fillRect(ox,oy,size,size);
                drawForm(g,atlas,slot,m,15,ox,oy,size);
            }
        }
        g.dispose();
        ImageIO.write(sheet,"PNG",dest);
    }
    static void variation(File dest) throws Exception {
        int[] forms={457,186,511,495,443};
        String[] labels={"L 形","十字","九宫格","擦掉中心","折线与分叉"};
        int[] slots={5,5,7,7}, start={15,-17,15,-17};
        int size=159;
        BufferedImage sheet=new BufferedImage(1040,843,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=sheet.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setColor(new Color(0xf6f5f1));g.fillRect(0,0,sheet.getWidth(),sheet.getHeight());
        g.setColor(new Color(0x223634));g.setFont(new Font("Microsoft YaHei",Font.BOLD,27));
        g.drawString("同一组选格，换个位置",26,46);
        g.setFont(new Font("Microsoft YaHei",Font.PLAIN,15));
        g.drawString("取自开发包同款贴图    /    南墙 · 浓度 4 级 · 离线拼图",637,45);
        g.setFont(new Font("Microsoft YaHei",Font.BOLD,17));
        for(int i=0;i<forms.length;i++) g.drawString(labels[i],202+i*178-g.getFontMetrics().stringWidth(labels[i])/2,92);
        for(int row=0;row<slots.length;row++){
            int slot=slots[row],oy=109+row*179+(row>1?12:0);
            g.setColor(new Color(0x27423f));g.setFont(new Font("Microsoft YaHei",Font.BOLD,21));
            g.drawString(slot==5?"水渍":"涂鸦",28,oy+70);
            g.setFont(new Font("Microsoft YaHei",Font.PLAIN,15));
            g.drawString("位置 "+(row%2==0?"A":"B"),28,oy+96);
            BufferedImage atlas=load(slot+"/4");
            for(int q=0;q<forms.length;q++) {
                int ox=123+q*178, m=forms[q];
                g.setColor(new Color(0xd8d5cf));g.fillRect(ox,oy,size,size);
                drawForm(g,atlas,slot,m,start[row],ox,oy,size);
            }
        }
        g.dispose();
        ImageIO.write(sheet,"PNG",dest);
    }
    static void scatter(File dest) throws Exception {
        BufferedImage sheet=new BufferedImage(928,480,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=sheet.createGraphics();
        g.setColor(new Color(0xf6f5f1));g.fillRect(0,0,928,480);
        g.setFont(new Font("Microsoft YaHei",Font.BOLD,17));
        BufferedImage atlas=load("7/4");
        int[] starts={15,-17,39,68};
        for(int q=0;q<4;q++) {
            int x=12+q*230;
            g.setColor(new Color(0x223634));
            g.drawString("位置 "+(char)('A'+q),x+79,26);
            for(int row=0;row<2;row++){
                int y=38+row*223;
                g.setColor(new Color(0xd8d5cf));g.fillRect(x,y,213,213);
                drawForm(g,atlas,7,row==0?186:511,starts[q],x,y,213);
            }
        }
        g.dispose();
        ImageIO.write(sheet,"PNG",dest);
    }
    static void splash(File dest) throws Exception {
        BufferedImage sheet=new BufferedImage(930,480,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=sheet.createGraphics();
        g.setColor(new Color(0xf6f5f1)); g.fillRect(0,0,930,480);
        g.setFont(new Font("Microsoft YaHei",Font.BOLD,18));
        int[] forms={1,457,186,511};
        String[] labels={"单格","L 形","十字","九宫格"};
        for(int q=0;q<4;q++) {
            int x=102+205*q;
            g.setColor(new Color(0x223634));
            g.drawString(labels[q],x+96-g.getFontMetrics().stringWidth(labels[q])/2,29);
            for(int row=0;row<2;row++) {
                int y=44+214*row, slot=7+row;
                g.setColor(new Color(0x223634));
                g.drawString(row==0?"普通":"荧光",32,y+100);
                g.setColor(new Color(row==0?0xd8d5cf:0x292737));g.fillRect(x,y,192,192);
                BufferedImage atlas=load(slot+"/4");
                if(q==0){
                    int t=id(1,0,0,slot,3,15,-70,7),p=pitch(slot);
                    int u=(t%GRID)*p+PAD,v=(t/GRID)*p+PAD;
                    g.drawImage(atlas,x,y,x+192,y+192,u,v,u+p-2*PAD,v+p-2*PAD,null);
                } else drawForm(g,atlas,slot,forms[q],15,x,y,192);
            }
        }
        g.dispose();
        ImageIO.write(sheet,"PNG",dest);
    }
    public static void main(String[] args) throws Exception {
        ImageIO.setUseCache(false);
        root=new File(args[0]);
        verify();
        File dest=new File(args[1]);
        if(dest.getParentFile()!=null) java.nio.file.Files.createDirectories(dest.getParentFile().toPath());
        preview(dest);
        scatter(new File(dest.getParentFile(),"actual-scatter.png"));
        splash(new File(dest.getParentFile(),"actual-splash.png"));
        variation(new File(dest.getParentFile(),"actual-variation.png"));
    }
}
