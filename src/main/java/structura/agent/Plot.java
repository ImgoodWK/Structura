package structura.agent;

import java.util.Arrays;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/** Inclusive bounds. All agent offsets are relative to the first click, never the smaller corner. */
final class Plot {
    static final int RADIUS = 16, READ_LIMIT = 32768, BUILD_LIMIT = 512;
    final Pos a, b, min, max;

    static final class Pos {
        final int x, y, z;
        Pos(int x, int y, int z) { this.x = x; this.y = y; this.z = z; }
        Pos add(int dx, int dy, int dz) { return new Pos(x + dx, y + dy, z + dz); }
        Pos offset(Pos a) { return add(-a.x, -a.y, -a.z); }
        Pos min(Pos p) { return new Pos(Math.min(x,p.x), Math.min(y,p.y), Math.min(z,p.z)); }
        Pos max(Pos p) { return new Pos(Math.max(x,p.x), Math.max(y,p.y), Math.max(z,p.z)); }
        JsonArray json() {
            JsonArray row = new JsonArray();
            row.add(new JsonPrimitive(x));
            row.add(new JsonPrimitive(y));
            row.add(new JsonPrimitive(z));
            return row;
        }
        @Override public String toString() { return "(" + x + ", " + y + ", " + z + ")"; }
        @Override public boolean equals(Object obj) {
            if (!(obj instanceof Pos)) return false;
            Pos p = (Pos)obj;
            return p.x == x && p.y == y && p.z == z;
        }
        @Override public int hashCode() { return (x * 31 + y) * 31 + z; }
    }

    Plot(Pos a, Pos b, int height) {
        this.a = a;
        this.b = b;
        min = b == null ? a.add(-RADIUS, -RADIUS, -RADIUS).max(new Pos(-30000000,0,-30000000)) : a.min(b);
        max = b == null ? a.add(RADIUS, RADIUS, RADIUS).min(new Pos(29999999,height-1,29999999)) : a.max(b);
    }

    boolean marker(Pos p) { return p.equals(a) || p.equals(b); }
    Pos size() { return max.offset(min).add(1,1,1); }

    void check(Pos p) {
        if (p.x < min.x || p.y < min.y || p.z < min.z || p.x > max.x || p.y > max.y || p.z > max.z)
            throw new IllegalArgumentException("Outside selection at offset " + p.offset(a));
    }

    Pos position(JsonObject o, String key) {
        JsonElement v = o.get(key);
        if (v == null || !v.isJsonArray() || v.getAsJsonArray().size() != 3)
            throw new IllegalArgumentException(key + " must be [dx,dy,dz]");
        JsonArray t = v.getAsJsonArray();
        Pos p = a.add(number(t.get(0),-60000000,60000000), number(t.get(1),-255,255),
                number(t.get(2),-60000000,60000000));
        check(p);
        return p;
    }

    static long volume(Pos lo, Pos hi) {
        return (long)(hi.x-lo.x+1) * (hi.y-lo.y+1) * (hi.z-lo.z+1);
    }

    Pos[] scan(JsonObject o) {
        Pos lo = min, hi = max;
        if (o.has("from") || o.has("to")) {
            Pos start = position(o, "from"), end = position(o, "to");
            lo = start.min(end);
            hi = start.max(end);
        } else if (b == null) {
            lo = a.add(-6,-6,-6).max(min);
            hi = a.add(6,6,6).min(max);
        }
        if (volume(lo,hi) > READ_LIMIT) throw new IllegalArgumentException("Split inspect into <=32768 cells using from/to");
        return new Pos[]{lo,hi};
    }

    static int number(JsonElement v, int lo, int hi) {
        if (v != null && v.isJsonPrimitive() && v.getAsJsonPrimitive().isNumber()) {
            String s = v.getAsString();
            if (s.length() <= 10 && s.matches("-?[0-9]+")) {
                long n = Long.parseLong(s);
                if (n >= lo && n <= hi) return (int)n;
            }
        }
        throw new IllegalArgumentException("Expected an integer in [" + lo + "," + hi + "]");
    }

    static boolean flag(JsonObject o, String key) {
        JsonElement v = o.get(key);
        if (v == null) return false;
        if (!v.isJsonPrimitive() || !v.getAsJsonPrimitive().isBoolean())
            throw new IllegalArgumentException(key + " must be boolean");
        return v.getAsBoolean();
    }

    static String text(JsonObject o, String key) {
        JsonElement v = o.get(key);
        if (v == null || !v.isJsonPrimitive() || !v.getAsJsonPrimitive().isString()
                || v.getAsString().isEmpty() || v.getAsString().length() > 160)
            throw new IllegalArgumentException("Invalid or missing " + key);
        return v.getAsString();
    }

    static void fields(JsonObject o, String... allowed) {
        for (Map.Entry<String, JsonElement> e : o.entrySet())
            if (!Arrays.asList(allowed).contains(e.getKey()))
                throw new IllegalArgumentException("Unexpected field " + e.getKey());
    }
}
