package structura.agent;

import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import structura.agent.Plot.Pos;
import structura.compat.ArchSlope;

/** Expand bounded, declarative drawing operations without touching the world. */
final class Plan {
    static final class Material {
        final String id;
        final int meta, direction; // -1 for an ordinary full block
        Material(String id, int meta, int direction) {
            this.id = id;
            this.meta = meta;
            this.direction = direction;
        }
        String label() {
            return id + "@" + meta + (direction < 0 ? "" : "/" + ArchSlope.rise(direction)
                    + (ArchSlope.upper(direction) ? "/upper" : "/lower"));
        }
    }

    final Map<Pos, Material> cells = new LinkedHashMap<>();
    private final Plot plot;

    Plan(Plot plot, JsonObject request) {
        this.plot = plot;
        JsonElement ops = request.get("ops");
        if (ops == null || !ops.isJsonArray() || ops.getAsJsonArray().size() < 1
                || ops.getAsJsonArray().size() > Plot.BUILD_LIMIT)
            throw new IllegalArgumentException("Expected 1..512 ops");
        for (JsonElement op : ops.getAsJsonArray()) {
            if (!op.isJsonObject()) throw new IllegalArgumentException("Invalid op");
            expand(op.getAsJsonObject());
        }
    }

    private void emit(Pos p, Material material) {
        plot.check(p);
        if (plot.marker(p)) throw new IllegalArgumentException("Anchor at offset " + p.offset(plot.a));
        if (cells.put(p, material) != null)
            throw new IllegalArgumentException("Overlapping ops at offset " + p.offset(plot.a));
        if (cells.size() > Plot.BUILD_LIMIT) throw new IllegalArgumentException("Split build into <=512 cells");
    }

    private void expand(JsonObject op) {
        String kind = Plot.text(op, "op"), id = Plot.text(op, "block");
        int meta = op.has("meta") ? Plot.number(op.get("meta"), 0, 15) : 0;
        Material full = new Material(id, meta, -1);
        Pos from = plot.position(op, "from");
        switch (kind) {
            case "place":
                Plot.fields(op, "op", "block", "meta", "from");
                emit(from, full);
                break;
            case "fill":
            case "line":
                Plot.fields(op, "op", "block", "meta", "from", "to");
                Pos to = plot.position(op, "to");
                Pos lo = from.min(to), hi = from.max(to);
                if ("fill".equals(kind)) {
                    if (Plot.volume(lo,hi) > Plot.BUILD_LIMIT) throw new IllegalArgumentException("Fill exceeds 512 cells");
                    for (int y=lo.y; y<=hi.y; y++) for (int z=lo.z; z<=hi.z; z++)
                        for (int x=lo.x; x<=hi.x; x++) emit(new Pos(x,y,z), full);
                } else {
                    Pos d = to.offset(from);
                    int steps = Math.max(Math.abs(d.x), Math.max(Math.abs(d.y), Math.abs(d.z)));
                    if (steps >= Plot.BUILD_LIMIT) throw new IllegalArgumentException("Line exceeds 512 cells");
                    for (int i=0; i<=steps; i++) {
                        double t = i / (double)Math.max(1,steps);
                        emit(from.add((int)Math.round(t*d.x), (int)Math.round(t*d.y), (int)Math.round(t*d.z)), full);
                    }
                }
                break;
            case "slope":
            case "beam":
                boolean beam = "beam".equals(kind);
                if (beam) Plot.fields(op, "op", "block", "meta", "from", "length", "rise");
                else Plot.fields(op, "op", "block", "meta", "from", "length", "rise", "upper");
                int length = Plot.number(op.get("length"), 1, 256);
                String rise = Plot.text(op, "rise");
                Material lower = new Material(id, meta, ArchSlope.direction(rise, false));
                Material upper = new Material(id, meta, ArchSlope.direction(rise, true));
                int dx = "east".equals(rise) ? 1 : "west".equals(rise) ? -1 : 0;
                int dz = "south".equals(rise) ? 1 : "north".equals(rise) ? -1 : 0;
                // An upper wedge below a lower wedge joins the next step along a full edge.
                for (int i=0; i<length; i++) {
                    Pos p = from.add(i*dx, i, i*dz);
                    emit(p, beam || Plot.flag(op,"upper") ? upper : lower);
                    if (beam) emit(p.add(0,1,0), lower);
                }
                break;
            default: throw new IllegalArgumentException("Unknown op " + kind);
        }
    }
}
