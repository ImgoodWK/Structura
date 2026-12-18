package structura.carve;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.item.ItemStack;
import net.minecraft.util.IIcon;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.StatCollector;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import org.lwjgl.opengl.GL11;
import structura.Structura;
import structura.text.Glyphs;

public final class PenControls extends Gui {
    // A held use button must never confirm its own preview.
    private static boolean waitingForRelease;

    @SubscribeEvent
    public void tick(cpw.mods.fml.common.gameevent.TickEvent.ClientTickEvent e) {
        if (!Minecraft.getMinecraft().gameSettings.keyBindUseItem.getIsKeyPressed()) waitingForRelease=false;
    }

    static boolean useAction(int op, boolean cancel, int x, int y, int z, int side) {
        if (waitingForRelease) return true;
        if (op==0) return false;
        waitingForRelease=true;
        Structura.NET.sendToServer(new PacketCarve(x,y,z,side,cancel?CarveEdits.CANCEL:op));
        return true;
    }

    static void design(ItemStack pen) {
        Minecraft.getMinecraft().displayGuiScreen(new structura.works.WorksGui(
                structura.works.WorksPacket.draft(pen)));
    }

    private final double[] vertex = new double[3];
    @SubscribeEvent
    public void outline(net.minecraftforge.client.event.DrawBlockHighlightEvent e) {
        ItemStack pen = InventoryCarve.tool(e.player);
        MovingObjectPosition h=e.target;
        if (pen==null || CarveEdits.mode(pen)!=0 || structura.works.WorksPacket.active(pen) || h==null || h.typeOfHit!=MovingObjectPosition.MovingObjectType.BLOCK
                || h.sideHit<0 || h.sideHit>5 || Minecraft.getMinecraft().gameSettings.hideGUI
                || e.player.worldObj.getBlock(h.blockX,h.blockY,h.blockZ).getRenderType()!=structura.StructuraRender.DECOR) return;
        int style = FaceStyle.pack(pen,FaceStyle.PROFILE,FaceStyle.LIGHT);
        boolean text = CarveCfg.textMode(pen);
        double padding=CarveCfg.get(pen,FaceStyle.MARGIN)/16D;
        float radius=CarveShape.cornerR(CarveCfg.shape(pen),CarveCfg.radius(pen));
        net.minecraft.entity.player.EntityPlayer p=e.player;
        double f=e.partialTicks;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_LINE_BIT | GL11.GL_DEPTH_BUFFER_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glTranslated(-(p.lastTickPosX+(p.posX-p.lastTickPosX)*f),
                    -(p.lastTickPosY+(p.posY-p.lastTickPosY)*f),-(p.lastTickPosZ+(p.posZ-p.lastTickPosZ)*f));
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDepthMask(false);
            GL11.glLineWidth(2F);
            GL11.glColor3f(.2F,1F,.84F);
            GL11.glBegin(GL11.GL_LINE_LOOP);
            for (int j=0;j<96;j++) {
                double a=Math.cos(j*Math.PI/48), b=Math.sin(j*Math.PI/48);
                double lo=0,hi=.72;
                for (int k=0;k<10;k++) {
                    double mid=(lo+hi)/2, u=.5+a*mid, v=.5+b*mid;
                    boolean inside=text ? Math.max(Math.abs(u-.5),Math.abs(v-.5))<.5-padding :
                            (style&7)!=0 ? FaceStyle.distance(style,u,v)>0 :
                            CarveShape.sdf((float)u,(float)v,.0625F,radius)<0;
                    if (inside) lo=mid; else hi=mid;
                }
                CarveMesh.place(vertex,h.sideHit,h.blockX,h.blockY,h.blockZ,.5+a*lo,.5+b*lo,.006);
                GL11.glVertex3d(vertex[0],vertex[1],vertex[2]);
            }
            GL11.glEnd();
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    @SubscribeEvent
    public void preview(RenderGameOverlayEvent.Post e) {
        if (e.type != RenderGameOverlayEvent.ElementType.ALL) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.currentScreen != null || mc.gameSettings.hideGUI || mc.theWorld == null) return;
        ItemStack pen = InventoryCarve.tool(mc.thePlayer);
        if (pen==null) return;
        int op=CarveEdits.mode(pen);
        if (op!=0 || structura.works.WorksPacket.active(pen)) {
            String label=StatCollector.translateToLocal(op==0?"structura.works.on":"structura.pen.action"+op);
            if (op!=0) label+=" · "+StatCollector.translateToLocal("structura.pen.actionHint");
            mc.fontRenderer.drawStringWithShadow(label,8,8,0x9DE7D4);
            return;
        }
        MovingObjectPosition hit = mc.objectMouseOver;
        if (pen == null || hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) return;
        int side = hit.sideHit, x = hit.blockX, y = hit.blockY, z = hit.blockZ;
        if (side < 0 || side > 5 || !(mc.theWorld.getTileEntity(x,y,z) instanceof ICarveHost)) return;
        Block base = mc.theWorld.getBlock(x, y, z);
        if (base.getRenderType() != structura.StructuraRender.DECOR) return;
        CarveData current = ((ICarveHost) mc.theWorld.getTileEntity(x,y,z)).carveData();
        ItemStack selected = new InventoryCarve(mc.thePlayer).getStackInSlot(CarveCfg.sel(pen));
        boolean text = CarveCfg.textMode(pen);
        Block fill = selected == null || text ? current.matBlock(side) : Block.getBlockFromItem(selected.getItem());
        int meta = selected == null || text ? current.matMeta(side) : selected.getItemDamage();
        IIcon outer = base.getIcon(side, mc.theWorld.getBlockMetadata(x,y,z));
        IIcon inner = fill == null ? outer : fill.getIcon(side, meta);
        if (inner == null || outer == null) return;
        int l = 10, top = (e.resolution.getScaledHeight() - 48) / 2;
        drawRect(l - 3, top - 3, l + 51, top + 67, 0xD012191F);
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
        GL11.glColor4f(1,1,1,1);
        drawTexturedModelRectFromIcon(l, top, outer, 48, 48);
        if (text) {
            long[] glyph = Glyphs.mask(Glyphs.index(CarveCfg.currentChar(pen)),CarveCfg.get(pen,FaceStyle.FONT));
            if (CarveCfg.currentChar(pen)=='▧') {
                int[] data=PacketDecal.read(pen);
                if (data!=null) {
                    glyph=new long[data.length];
                    for (int i=0;i<data.length;i++) glyph[i]=data[i]&0xffffffffL;
                }
            }
            if (glyph != null) {
                int ink = CarveCfg.textGlow(pen) ? 0xFFFFF2C6 : 0xFF232125;
                if (CarveCfg.get(pen,FaceStyle.TINT)!=0) ink=0xff000000|FaceStyle.rgb(FaceStyle.pack(pen,FaceStyle.RED,FaceStyle.BLUE));
                int size=glyph.length;
                for (int v = 0; v < size; v++) for (int u = 0; u < size; u++) {
                    if ((glyph[v] & (1L << u)) != 0)
                        drawRect(l+u*48/size,top+v*48/size,l+(u+1)*48/size,top+(v+1)*48/size,ink);
                }
            }
        } else {
            float rad = CarveShape.cornerR(CarveCfg.shape(pen), CarveCfg.radius(pen));
            float inset = Math.min(.45F, CarveShape.padInset(CarveCfg.mask(pen)));
            Tessellator t = Tessellator.instance;
            int style=FaceStyle.pack(pen,FaceStyle.PROFILE,FaceStyle.LIGHT);
            t.startDrawingQuads();
            for (int v = 0; v < 32; v++) {
                int u = 0;
                int end=32;
                if ((style&7)==0) {
                    while (u < 16 && CarveShape.sdf((u+.5F)/32,(v+.5F)/32,inset,Math.min(.5F-inset,rad)) > 0) u++;
                    end=32-u;
                } else {
                    double by=side<2?(v+.5)/32:1-(v+.5)/32;
                    boolean flip=side==2 || side==5;
                    while (u<32 && FaceStyle.distance(style,(flip?31.5-u:u+.5)/32,by)<0) u++;
                    while (end>u && FaceStyle.distance(style,(flip?32.5-end:end-.5)/32,by)<0) end--;
                }
                if (u>=end) continue;
                double a = l + u * 1.5, b = l + end * 1.5, y0 = top + v * 1.5;
                double u0 = inner.getInterpolatedU(u*.5), u1 = inner.getInterpolatedU(end*.5);
                double v0 = inner.getInterpolatedV(v*.5), v1 = inner.getInterpolatedV((v+1)*.5);
                t.addVertexWithUV(a, y0 + 1.5, 0, u0, v1);
                t.addVertexWithUV(b, y0 + 1.5, 0, u1, v1);
                t.addVertexWithUV(b, y0, 0, u1, v0);
                t.addVertexWithUV(a, y0, 0, u0, v0);
            }
            t.draw();
        }
        String info = StatCollector.translateToLocal("structura.pen.side" + side);
        if (!text && selected != null) info += " x" + selected.stackSize;
        mc.fontRenderer.drawString(info, l, top + 53, 0xB3F6E1);
        if (text && current.hasText(side)) {
            int group=current.layout(side);
            String hint=current.textLink(side)?group>0?
                    (group&127)+"×"+((group>>>7)&127)+"   "+(1+((group>>>14)&63))+","+(1+((group>>>20)&63)):
                    StatCollector.translateToLocal(group==0?"structura.pen.wait":"structura.pen.loose"):"";
            if (current.signal(side)) {
                int level=current.reading(side);
                hint=StatCollector.translateToLocal("structura.pen.opt31."+current.source(side))+"  "+(level<0?"?":level);
            }
            if (!hint.isEmpty()) {
                int width=Math.max(54,mc.fontRenderer.getStringWidth(hint)+6);
                drawRect(l-3,top+68,l-3+width,top+82,0xD012191F);
                mc.fontRenderer.drawString(hint,l,top+71,group<0?0xFFD07D:0x9DE7D4);
            }
        }
        GL11.glColor4f(1,1,1,1);
    }
}
