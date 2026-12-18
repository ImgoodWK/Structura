package structura.carve;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;

import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.world.World;
import structura.BlockB;
import structura.StructuraRender;
import structura.text.Glyphs;

/** Server tick owns selections, history and changes. Presets store settings only. */
public final class CarveEdits {
    public static final int UNDO = 5, REDO = 6, PICK = 7, AREA = 8, CANCEL = 9,
            SAVE = 10, LOAD = 11, LOCK = 12, SCAN=13, PRINT=14, REPLACE=15, SURFACE=16, TRIM=17,
            THEME=18, SELECT=19;

    private static boolean selectable(int op) {
        return op==PICK || op==AREA || (op>=SCAN && op<=THEME);
    }

    static int mode(ItemStack pen) {
        int op=pen!=null && pen.hasTagCompound()?pen.getTagCompound().getByte("penAction"):0;
        return selectable(op)?op:0;
    }
    private Blueprint blueprint;
    private static final ArrayBlockingQueue<Runnable> JOBS = new ArrayBlockingQueue<>(256);
    private static final WeakHashMap<EntityPlayerMP, CarveEdits> USERS = new WeakHashMap<>();
    private final ArrayDeque<List<Change>> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private PacketCarve first, last;
    private int dimension;
    private long until;
    private ItemStack estimate;
    private int cost;
    private List<Change> preview;

    static void submit(EntityPlayerMP player, PacketCarve request) {
        enqueue(player,pen->USERS.computeIfAbsent(player,k->new CarveEdits()).edit(player,pen,request));
    }

    public static void enqueue(EntityPlayerMP player, java.util.function.Consumer<ItemStack> action) {
        int slot = player.inventory.currentItem, dim = player.dimension;
        JOBS.offer(() -> {
            if (player.isDead || player.dimension != dim || player.inventory.currentItem != slot
                    || !player.worldObj.playerEntities.contains(player)) return;
            ItemStack pen = InventoryCarve.tool(player);
            if (pen != null) {
                action.accept(pen);
                player.inventory.markDirty();
            }
        });
    }

    @SubscribeEvent
    public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (int i = 0; i < 64; i++) {
            Runnable job = JOBS.poll();
            if (job == null) return;
            job.run();
        }
    }

    private static void message(EntityPlayerMP p, String key, Object... args) {
        p.addChatMessage(new ChatComponentTranslation("structura.pen." + key, args));
    }

    private static boolean global(EntityPlayerMP p) {
        return p.capabilities.isCreativeMode && p.canCommandSenderUseCommand(2,"fill");
    }

    private static ICarveHost editable(EntityPlayerMP p, int x, int y, int z, int side) {
        return editable(p,x,y,z,side,false);
    }

    private static ICarveHost editable(EntityPlayerMP p, int x, int y, int z, int side,boolean wide) {
        World w = p.worldObj;
        if (side < 0 || side > 5 || y < 0 || y >= 256 || (!wide && p.getDistanceSq(x + .5, y + .5, z + .5) > 64)
                || !w.blockExists(x, y, z) || !p.canPlayerEdit(x, y, z, side, p.getHeldItem())
                || !w.canMineBlock(p, x, y, z)) return null;
        Block b = w.getBlock(x, y, z);
        if (!(b instanceof BlockB) || b.getRenderType() != StructuraRender.DECOR) return null;
        TileEntity te = w.getTileEntity(x, y, z);
        return te instanceof ICarveHost && te instanceof structura.decor.IDecorHost ? (ICarveHost) te : null;
    }

    private static final class Change {
        boolean wide;
        final int x, y, z, side, dimension;
        final java.lang.ref.WeakReference<ICarveHost> host;
        final CarveData before = new CarveData(), after = new CarveData();
        final int[] original, result;
        private static int[] decor(ICarveHost host) {
            structura.decor.IDecorHost h=(structura.decor.IDecorHost)host;
            return new int[]{h.decorData(),h.extraData(),h.markData(),h.filmData(),h.posData()};
        }
        boolean matches(ICarveHost h, boolean applied) {
            return h.carveData().sameAs(applied?after:before) && java.util.Arrays.equals(decor(h),applied?result:original);
        }
        void apply(boolean forward) {
            ICarveHost h=host.get();
            if (!java.util.Arrays.equals(original,result)) {
                int[] v=forward?result:original;
                structura.decor.IDecorHost d=(structura.decor.IDecorHost)h;
                d.setDecorData(v[0]); d.setExtraData(v[1]); d.setMarkData(v[2]);
                d.setFilmData(v[3]); d.setPosData(v[4]);
            }
            CarveData next=forward?after:before;
            if (h.carveData().sameAs(next)) {
                TileEntity te=(TileEntity)h;
                structura.decor.DecorOps.pushToNearby(te.getWorldObj(),te);
            } else h.setCarveData(next);
        }

        Change(EntityPlayerMP p, ICarveHost h, int x, int y, int z, int side) {
            this.x = x; this.y = y; this.z = z; this.side = side;
            dimension = p.dimension;
            host = new java.lang.ref.WeakReference<>(h);
            original=decor(h);
            result=original.clone();
            before.copyFrom(h.carveData());
            after.copyFrom(before);
        }
    }

    private void remember(List<Change> changes) {
        if (changes.isEmpty()) return;
        redo.clear();
        undo.push(changes);
        if (undo.size() > 16) undo.removeLast();
    }

    private void replay(EntityPlayerMP p, boolean back) {
        ArrayDeque<List<Change>> src = back ? undo : redo;
        if (src.isEmpty()) { message(p, "empty"); return; }
        List<Change> changes = src.peek();
        for (Change c : changes) {
            ICarveHost h = editable(p, c.x, c.y, c.z, c.side,c.wide && global(p));
            if (p.dimension != c.dimension || h == null || c.host.get() != h
                    || !c.matches(h,back)) {
                message(p, "changed");
                return;
            }
        }
        for (Change c : changes) c.apply(!back);
        (back ? redo : undo).push(src.pop());
        message(p, back ? "undo" : "redo", changes.size());
    }

    private static void preset(EntityPlayerMP p, ItemStack pen, int index, boolean save) {
        if (index < 0 || index >= 4) return;
        NBTTagCompound root = CarveCfg.tagOf(pen);
        String key = "design" + index;
        if (!save && !root.hasKey(key)) { message(p, "empty"); return; }
        NBTTagCompound data = save ? new NBTTagCompound() : root.getCompoundTag(key);
        int pins=PenDesign.locks(pen);
        for (int i = 0; i <= CarveCfg.F_MAX; i++) {
            if (i == 2) continue;
            if (save) data.setByte("f" + i, (byte) CarveCfg.get(pen, i));
            else if (!PenDesign.locked(pins,i)) CarveCfg.set(pen, i, data.getByte("f" + i)&255);
        }
        if (save) {
            data.setString("label", CarveCfg.text(pen));
            int[] stamp=PacketDecal.read(pen);
            if (stamp!=null) data.setIntArray("stencil",stamp);
            root.setTag(key, data);
        } else if ((pins&PenDesign.LABEL)==0) {
            CarveCfg.setText(pen, data.getString("label"));
            if (data.hasKey("stencil")) root.setIntArray("stencil",data.getIntArray("stencil").clone());
            else root.removeTag("stencil");
        }
        message(p, save ? "saved" : "loaded", index + 1);
    }

    private static void pick(EntityPlayerMP p, ItemStack pen, CarveData data, int side) {
        boolean text = data.hasText(side) && (CarveCfg.textMode(pen) || data.shape(side) == 0);
        if (!text && data.shape(side) == 0) { message(p, "empty"); return; }
        int pins=PenDesign.locks(pen);
        if (text) {
            if ((pins&PenDesign.INK)==0) FaceStyle.restore(pen,data.ink(side),FaceStyle.RED,FaceStyle.TINT);
            if ((pins&PenDesign.LABEL)==0) {
            CarveCfg.setText(pen, String.valueOf(Glyphs.charAt(data.glyphIndex(side))));
            if (data.decal(side)!=null) PacketDecal.save(pen,data.decal(side));
            CarveCfg.set(pen, CarveCfg.F_TEXT_RELIEF, data.textRelief(side));
            CarveCfg.set(pen, CarveCfg.F_TEXT_GLOW, data.textGlow(side) ? 1 : 0);
            CarveCfg.set(pen, CarveCfg.F_TEXT_LINK, data.textLink(side) ? 1 : 0);
            CarveCfg.set(pen, CarveCfg.F_TEXT_STAMP, 1);
            FaceStyle.restore(pen,data.ink(side),FaceStyle.FONT,FaceStyle.MARGIN);
            CarveCfg.set(pen,FaceStyle.SIGNAL,data.source(side));
            }
        } else {
            if ((pins&PenDesign.SHAPE)==0) {
                CarveCfg.set(pen, CarveCfg.F_SHAPE, data.shape(side));
                CarveCfg.set(pen, CarveCfg.F_TRANS, data.trans(side));
                CarveCfg.set(pen, CarveCfg.F_RADIUS, data.radius(side));
                CarveCfg.set(pen, CarveCfg.F_MASK, data.mask(side));
                CarveCfg.set(pen, CarveCfg.F_LINK, data.separate(side) ? 1 : 0);
                CarveCfg.set(pen, CarveCfg.F_RELIEF, data.relief(side));
                CarveCfg.set(pen, CarveCfg.F_GLOW, data.glow(side) ? 1 : 0);
                FaceStyle.restore(pen,data.style(side),FaceStyle.PROFILE,FaceStyle.LIGHT);
            }
            if ((pins&PenDesign.SLOT)==0) {
            InventoryCarve bag = new InventoryCarve(p);
            boolean match = false;
            for (int i = 0; i < InventoryCarve.SLOTS; i++) {
                ItemStack item = bag.getStackInSlot(i);
                if (item != null && item.getItem() instanceof ItemBlock
                        && Block.getBlockFromItem(item.getItem()) == data.matBlock(side)
                        && item.getItemDamage() == data.matMeta(side)) {
                    CarveCfg.set(pen, CarveCfg.F_SEL, i);
                    match = true;
                    break;
                }
            }
            if (!match && data.hasMat(side)) message(p, "noMat", data.matName(side));
            }
        }
        CarveCfg.set(pen, CarveCfg.F_MODE, text ? 1 : 0);
        message(p, "picked");
    }

    private void reset() { first = last = null; estimate = null; preview = null; }

    private boolean unchanged(List<Change> current) {
        if (preview == null || current.size()!=preview.size()) return false;
        for (int i=0;i<current.size();i++) {
            Change now=current.get(i), old=preview.get(i);
            if (now.host.get()!=old.host.get() || !now.before.sameAs(old.before)
                    || !now.after.sameAs(old.after) || !java.util.Arrays.equals(now.original,old.original)
                    || !java.util.Arrays.equals(now.result,old.result)) return false;
        }
        return true;
    }

    public void edit(EntityPlayerMP p, ItemStack pen, PacketCarve m) {
        int op = m.op;
        if (first!=null && first.op!=op) reset();
        if (op == SELECT || op == CANCEL) {
            int next=op==CANCEL?0:m.side;
            if (next!=0 && !selectable(next)) return;
            reset();
            structura.works.WorksPacket.carve(pen);
            if (next!=0) pen.getTagCompound().setByte("penAction",(byte)next);
            message(p, op==CANCEL?"cancel":"action"+next);
            return;
        }
        if (op == UNDO || op == REDO) { replay(p, op == UNDO); return; }
        if (op == SAVE || op == LOAD) { preset(p, pen, m.side, op == SAVE); return; }
        if (op == LOCK) {
            if (m.side<0 || m.side>=4) return;
            int pins=PenDesign.toggle(pen,m.side);
            message(p, (pins&(1<<m.side))!=0?"pinned":"released",
                    new ChatComponentTranslation("structura.pen.pin"+m.side));
            return;
        }
        ICarveHost host = editable(p, m.x, m.y, m.z, m.side);
        if (host == null) { message(p, "invalid"); return; }
        if (op == PICK) { pick(p, pen, host.carveData(), m.side); return; }
        if (op == THEME) { theme(p,pen,m,host); return; }
        if (op == AREA || (op>=SCAN && op<=TRIM)) { area(p, pen, m); return; }
        CarveData before = new CarveData();
        before.copyFrom(host.carveData());
        HandlerCarve.apply(p, m);
        if (!before.sameAs(host.carveData())) {
            Change c = new Change(p, host, m.x, m.y, m.z, m.side);
            c.before.copyFrom(before);
            remember(java.util.Collections.singletonList(c));
        }
    }

    // Match only existing colours in loaded chunks. Do not load chunks or edit saved regions.
    private void theme(EntityPlayerMP p, ItemStack pen, PacketCarve m, ICarveHost anchor) {
        if (!global(p)) { reset(); message(p,"creative"); return; }
        int[] layers=Change.decor(anchor);
        int from=PenDesign.source(anchor.carveData(),m.side,layers[0],layers[2]);
        int to=PenDesign.rgb(pen);
        if (from<0 || CarveCfg.get(pen,FaceStyle.TINT)==0) { reset(); message(p,"chooseColor"); return; }
        if (from==to) { reset(); message(p,"same"); return; }
        List<Change> changes=new ArrayList<>();
        for (Object obj:p.worldObj.loadedTileEntityList) {
            if (!(obj instanceof ICarveHost && obj instanceof structura.decor.IDecorHost)) continue;
            TileEntity tile=(TileEntity)obj;
            if (tile.isInvalid()) continue;
            ICarveHost h=(ICarveHost)obj;
            int[] state=Change.decor(h);
            if (structura.decor.DecorData.rgb(state[0])!=from && structura.decor.DecorMark.rgb(state[2])!=from
                    && !h.carveData().anyText()) continue;
            Change c=new Change(p,h,tile.xCoord,tile.yCoord,tile.zCoord,m.side);
            if (!PenDesign.recolor(c.after,c.result,from,to) || editable(p,c.x,c.y,c.z,m.side,true)!=h) continue;
            c.wide=true;
            changes.add(c);
            if (changes.size()>512) { reset(); message(p,"limit"); return; }
        }
        if (changes.isEmpty()) { reset(); message(p,"same"); return; }
        changes.sort(java.util.Comparator.comparingInt((Change c)->c.x).thenComparingInt(c->c.y).thenComparingInt(c->c.z));
        long now=p.worldObj.getTotalWorldTime();
        if (first==null || dimension!=p.dimension || first.x!=m.x || first.y!=m.y || first.z!=m.z
                || first.side!=m.side || now>until || !ItemStack.areItemStacksEqual(estimate,pen) || !unchanged(changes)) {
            reset();
            dimension=p.dimension; first=m; preview=changes; estimate=pen.copy(); until=now+200;
            message(p,"theme",changes.size(),PenDesign.hex(from),PenDesign.hex(to));
            return;
        }
        for (Change c:changes) c.apply(true);
        remember(changes);
        reset();
        message(p,"applied",changes.size(),0);
    }

    private void area(EntityPlayerMP p, ItemStack pen, PacketCarve end) {
        long now = p.worldObj.getTotalWorldTime();
        boolean paste=end.op==PRINT;
        int turn=CarveCfg.get(pen,FaceStyle.TURN);
        boolean flip=CarveCfg.get(pen,FaceStyle.FLIP)!=0;
        if (paste && blueprint==null) { message(p,"empty"); return; }
        if (first == null || dimension != p.dimension || now > until || (paste &&
                (first.x!=end.x || first.y!=end.y || first.z!=end.z || first.side!=end.side))) {
            reset();
            first = end; dimension = p.dimension; until = now + 1200;
            if (!paste) { message(p, "corner", end.x, end.y, end.z); return; }
        }
        int side = first.side;
        if (editable(p,first.x,first.y,first.z,side)==null) {
            reset(); message(p,"invalid"); return;
        }
        int dx = Math.abs(end.x - first.x), dy = Math.abs(end.y - first.y), dz = Math.abs(end.z - first.z);
        if (end.side != side || (side < 2 ? dy : side < 4 ? dz : dx) != 0
                || (dx + 1) * (dy + 1) * (dz + 1) > 64) {
            message(p, "plane"); return;
        }
        int slot = CarveCfg.sel(pen);
        InventoryCarve bag = new InventoryCarve(p);
        ItemStack mat = bag.getStackInSlot(slot);
        Block fill = mat == null ? null : Block.getBlockFromItem(mat.getItem());
        int available = mat == null ? 0 : mat.stackSize, need = 0, cursor = CarveCfg.cursor(pen);
        boolean text = CarveCfg.textMode(pen);
        String label = CarveCfg.text(pen);
        List<Change> changes = new ArrayList<>();
        int[] a = CarveLink.axisA(side), b = CarveLink.axisB(side);
        int na = dx * a[0] + dz * a[2], nb = dy * b[1] + dz * b[2];
        int flow=CarveCfg.get(pen,FaceStyle.FLOW);
        char[] layout=null;
        if (paste) {
            na=((turn&1)==0?blueprint.width:blueprint.height)-1;
            nb=((turn&1)==0?blueprint.height:blueprint.width)-1;
        }
        Blueprint scan=end.op==SCAN?new Blueprint(na+1,nb+1,side):null;
        int[] quantities=new int[InventoryCarve.SLOTS];
        if (text && flow!=0 && end.op==AREA) {
            layout=SignLayout.compose(label,na+1,nb+1,flow,CarveCfg.get(pen,FaceStyle.ALIGN));
            if (layout==null || label.isEmpty()) { message(p,"layout"); return; }
        }
        int sa = side < 4 ? Integer.compare(end.x, first.x) : Integer.compare(end.z, first.z);
        int sb = side < 2 ? Integer.compare(end.z, first.z) : Integer.compare(end.y, first.y);
        if (paste) { sa=side==2 || side==5?-1:1; sb=side<2?1:-1; }
        for (int row = 0; row <= nb; row++) for (int col = 0; col <= na; col++) {
            int x = first.x + a[0] * col * sa, y = first.y + b[1] * row * sb;
            int z = first.z + a[2] * col * sa + b[2] * row * sb;
            ICarveHost h = editable(p, x, y, z, side);
            if (h == null) { message(p, "invalid"); return; }
            Change c = new Change(p, h, x, y, z, side);
            CarveData d = c.after;
            if (scan!=null) {
                scan.cells[row*(na+1)+col]=c;
                continue;
            } else if (paste) {
                Change src=blueprint.cell(col,row,turn,flip);
                int s=blueprint.side;
                CarveData face=src.before;
                if (face.face(s)!=0) {
                    Block material=face.matBlock(s);
                    int meta=face.matMeta(s);
                    if (material==null) { message(p,"invalid"); return; }
                    if (!p.capabilities.isCreativeMode && (material!=d.matBlock(side) || meta!=d.matMeta(side))
                            && (material!=p.worldObj.getBlock(x,y,z) || meta!=p.worldObj.getBlockMetadata(x,y,z))) {
                        int i=0;
                        for (;i<quantities.length;i++) {
                            ItemStack stack=bag.getStackInSlot(i);
                            if (stack!=null && stack.stackSize>quantities[i] && stack.getItemDamage()==meta
                                    && Block.getBlockFromItem(stack.getItem())==material) break;
                        }
                        if (i==quantities.length) { message(p,"noMat",face.matName(s)); return; }
                        quantities[i]++; need++;
                    }
                    d.carve(side,face.shape(s),face.trans(s),face.radius(s),face.mask(s));
                    d.setMat(side,material,meta);
                    d.setSeparate(side,face.separate(s));
                    d.setGlow(side,face.glow(s));
                    d.setRelief(side,face.relief(s));
                    int bits=face.style(s);
                    int rotation=((bits>>3)&3)+((((bits&32)!=0)^flip)?-turn:turn);
                    d.setStyle(side,((bits&~24)|((rotation&3)<<3))^(flip?32:0));
                } else d.clear(side);
                if (face.hasText(s)) {
                    d.setText(side,face.glyphIndex(s),face.textTier(s),face.textRelief(s),face.textGlow(s),face.textLink(s));
                    d.setInk(side,face.ink(s));
                    d.setDecal(side,PenDesign.transformStamp(face.decal(s),turn,flip));
                    d.setSignal(side,face.source(s));
                } else d.clearText(side);
                System.arraycopy(src.original,0,c.result,0,5);
                c.result[2]=PenDesign.transformMark(c.result[2],turn,flip);
                c.result[0]=structura.decor.DecorData.withLit(c.result[0],structura.decor.DecorData.lit(c.original[0]));
            } else if (end.op==REPLACE) {
                if (d.face(side)!=0 && fill!=null && (fill!=d.matBlock(side) || mat.getItemDamage()!=d.matMeta(side))) {
                    need++;
                    d.setMat(side,fill,mat.getItemDamage());
                }
                if (CarveCfg.get(pen,FaceStyle.TINT)!=0) {
                    int ink=FaceStyle.pack(pen,FaceStyle.RED,FaceStyle.TINT);
                    int rgb=FaceStyle.rgb(ink);
                    if (d.hasText(side)) d.setInk(side,(d.ink(side)&~0x1ffffff)|ink);
                    c.result[0]=structura.decor.DecorData.withRgb(c.original[0],rgb);
                    if (c.original[2]!=0) c.result[2]=structura.decor.DecorMark.withRgb(c.original[2],rgb);
                }
            } else if (end.op==SURFACE || end.op==TRIM) {
                SurfaceBrush.paint(pen,p.worldObj,x,y,z,side,end.op==TRIM,c.result);
            } else if (text) {
                char ch=layout==null ? (label.isEmpty()?0:label.charAt(cursor)) : layout[row*(na+1)+col];
                if (layout!=null && ch==0) continue;
                int glyph = Glyphs.index(ch);
                if (glyph==PacketDecal.GLYPH && PacketDecal.read(pen)==null) { message(p,"glyph"); return; }
                if (glyph < 0) { message(p, "glyph"); return; }
                d.setText(side, glyph, 1, CarveCfg.textRelief(pen), CarveCfg.textGlow(pen), CarveCfg.textLink(pen));
                d.setInk(side,FaceStyle.pack(pen,FaceStyle.RED,FaceStyle.MARGIN));
                if (glyph==PacketDecal.GLYPH) d.setDecal(side,PacketDecal.read(pen));
                d.setSignal(side,CarveCfg.get(pen,FaceStyle.SIGNAL));
                if (layout==null && !CarveCfg.textStamp(pen)) cursor = (cursor + 1) % label.length();
            } else {
                d.carve(side, CarveCfg.shape(pen), CarveCfg.trans(pen), CarveCfg.radius(pen), CarveCfg.mask(pen));
                d.setSeparate(side, CarveCfg.link(pen));
                d.setRelief(side, CarveCfg.relief(pen));
                d.setGlow(side, CarveCfg.glow(pen));
                d.setStyle(side,FaceStyle.pack(pen,FaceStyle.PROFILE,FaceStyle.LIGHT));
                if (fill != null) {
                    if (d.matBlock(side) != fill || d.matMeta(side) != mat.getItemDamage()) need++;
                    d.setMat(side, fill, mat.getItemDamage());
                } else if (!d.hasMat(side)) {
                    d.setMat(side, p.worldObj.getBlock(x,y,z), p.worldObj.getBlockMetadata(x,y,z));
                }
            }
            if (!d.sameAs(c.before) || !java.util.Arrays.equals(c.original,c.result)) changes.add(c);
        }
        if (scan!=null) {
            blueprint=scan; reset(); message(p,"scan",na+1,nb+1); return;
        }
        if (paste) {
            available=0;
            for (int i=0;i<quantities.length;i++) if (quantities[i]>0) available+=bag.getStackInSlot(i).stackSize;
        }
        if (p.capabilities.isCreativeMode) need = 0;
        if (changes.isEmpty()) { reset(); message(p, "same"); return; }
        if (last == null || last.x != end.x || last.y != end.y || last.z != end.z
                || cost != need || !unchanged(changes) || !ItemStack.areItemStacksEqual(estimate, pen) || need > available) {
            preview=changes;
            cost = need; estimate = pen.copy(); last = end;
            if (need>available) message(p,"short",changes.size(),need,available);
            else message(p,"preview",changes.size(),need,available);
            if (paste) for (int i=0;i<quantities.length;i++) if (quantities[i]>0) {
                ItemStack stack=bag.getStackInSlot(i);
                message(p,"quantity",i+1,stack.getDisplayName(),quantities[i],stack.stackSize);
            }
            return;
        }
        if (paste) {
            for (int i=0;i<quantities.length;i++) if (quantities[i]>0) bag.decrStackSize(i,quantities[i]);
        } else if (need>0) bag.decrStackSize(slot,need);
        for (Change c : changes) c.apply(true);
        if (text && end.op==AREA) CarveCfg.setCursor(pen, cursor);
        remember(changes);
        reset();
        message(p, "applied", changes.size(), need);
    }

    private static final class Blueprint {
        final int width,height,side;
        final Change[] cells;
        Blueprint(int w,int h,int s) { width=w; height=h; side=s; cells=new Change[w*h]; }
        Change cell(int col,int row,int turn,boolean flip) {
            int u=col,v=row;
            if (turn==1) { u=row; v=height-1-col; }
            if (turn==2) { u=width-1-col; v=height-1-row; }
            if (turn==3) { u=width-1-row; v=col; }
            return cells[v*width+(flip?width-1-u:u)];
        }
    }
}
