package structura.carve;

import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Optional;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

/** Server-side, read-only access to an adjacent status source. -1 denotes no usable input. */
public final class StatusInput {
    private StatusInput() {}
    private static final Class<?>[] EMPTY={};
    private static final Class<?>[] SIDE={ForgeDirection.class};
    // Resolve the public contracts lazily. A method name alone also matches unrelated
    // devices (e.g. AE2 TileWireless.isActive). Never initialize an optional mod here.
    private static Method apiMethod(String type,String method) {
        try {
            return Class.forName(type,false,StatusInput.class.getClassLoader()).getMethod(method);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }
    private static final class GT {
        static final Method ACTIVE=apiMethod("gregtech.api.interfaces.tileentity.IMachineProgress","isActive");
    }
    private static final class OC {
        static final Method MACHINE=apiMethod("li.cil.oc.api.machine.MachineHost","machine");
        static final Method RUNNING=apiMethod("li.cil.oc.api.machine.Machine","isRunning");
    }
    private static Object readApi(Object target,Method method) throws ReflectiveOperationException {
        return method!=null && method.getDeclaringClass().isInstance(target) ? method.invoke(target) : null;
    }
    private static final ClassValue<ConcurrentHashMap<String,Optional<Method>>> METHODS =
        new ClassValue<ConcurrentHashMap<String,Optional<Method>>>() {
            protected ConcurrentHashMap<String,Optional<Method>> computeValue(Class<?> type) {
                return new ConcurrentHashMap<>();
            }
        };
    private static Object read(Object target,String name,ForgeDirection dir) throws ReflectiveOperationException {
        if (target==null) return null;
        Class<?> cls=target.getClass();
        Method m=METHODS.get(cls).computeIfAbsent(name,key->{
            try { return Optional.of(cls.getMethod(key,dir==null?EMPTY:SIDE)); }
            catch (NoSuchMethodException e) { return Optional.empty(); }
        }).orElse(null);
        return m==null?null:dir==null?m.invoke(target):m.invoke(target,dir);
    }
    public static int machine(Object tile,int mode,ForgeDirection face) {
        try {
            Object state;
            if (mode==2) state=readApi(tile,GT.ACTIVE);
            else if (mode==3) {
                Object node=read(tile,"getActionableNode",null);
                if (node==null) node=read(tile,"getGridNode",face);
                state=read(node,"isActive",null);
            } else if (mode==4) state=readApi(readApi(tile,OC.MACHINE),OC.RUNNING);
            else return -1;
            return state instanceof Boolean ? ((Boolean)state?15:0) : -1;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) { return -1; }
    }
    public static boolean refresh(World w,int x,int y,int z,CarveData cd) {
        boolean changed=false;
        int power=-1;
        for (int i=0;i<6;i++) {
            int mode=cd.source(i);
            if (mode==0) continue;
            int value=-1;
            if (mode==1 || mode==5) {
                if (power<0) power=w.getStrongestIndirectPower(x,y,z);
                value=power;
            } else {
                ForgeDirection dir=ForgeDirection.getOrientation(i);
                int a=x-dir.offsetX,b=y-dir.offsetY,c=z-dir.offsetZ;
                if (w.blockExists(a,b,c)) {
                    TileEntity te=w.getTileEntity(a,b,c);
                    if (te!=null && !te.isInvalid()) value=machine(te,mode,dir);
                }
            }
            changed|=cd.updatePower(i,value);
        }
        return changed;
    }
}
