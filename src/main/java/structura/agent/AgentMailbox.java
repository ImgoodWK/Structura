package structura.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** One local writer at a time. Never treat a file name, command or NBT payload as an operation. */
final class AgentMailbox {
    private final Path dir;
    private final Set<String> used = new HashSet<>();
    private JsonObject pending;
    final String session = UUID.randomUUID().toString();

    AgentMailbox(Path save) throws IOException {
        dir = save.resolve("structura-agent");
        if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS)) Files.createDirectory(dir);
        checkDirectory();
    }

    private void checkDirectory() throws IOException {
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid agent directory");
    }

    void publish(JsonObject status, boolean active) throws IOException {
        status.addProperty("protocol", 1);
        status.addProperty("session", session);
        status.addProperty("active", active);
        status.addProperty("updatedAt", System.currentTimeMillis());
        write("session.json", status);
    }

    private void write(String name, JsonObject data) throws IOException {
        checkDirectory();
        Path tmp = Files.createTempFile(dir, ".output-", ".tmp");
        try {
            Files.write(tmp, data.toString().getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp, dir.resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unavailable) {
                Files.move(tmp, dir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** Check the envelope before dispatch. Reserve the id even if the operation subsequently fails. */
    JsonObject reply(JsonObject request, Function<JsonObject, JsonObject> execute, long now) {
        JsonObject result;
        String id = "";
        try {
            id = Plot.text(request, "id");
            if (!UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException("Invalid id");
            if (!session.equals(Plot.text(request, "session"))) throw new IllegalArgumentException("Stale session");
            JsonElement expiry = request.get("expiresAt");
            if (expiry == null || !expiry.isJsonPrimitive() || !expiry.getAsJsonPrimitive().isNumber()
                    || !expiry.getAsString().matches("[0-9]{13}") || expiry.getAsLong() <= now
                    || expiry.getAsLong() > now + 30000) throw new IllegalArgumentException("Invalid or expired request");
            if (used.size() >= 16384) throw new IllegalArgumentException("Reselect the anchor to start a new session");
            if (!used.add(id)) throw new IllegalArgumentException("Duplicate request id");
            result = execute.apply(request);
            result.addProperty("ok", true);
        } catch (RuntimeException ex) {
            result = new JsonObject();
            result.addProperty("ok", false);
            result.addProperty("error", ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage());
        }
        result.addProperty("session", session);
        result.addProperty("id", id);
        result.addProperty("completedAt", System.currentTimeMillis());
        return result;
    }

    void poll(Function<JsonObject, JsonObject> execute) throws IOException {
        if (pending != null) {
            flush();
            return;
        }
        Path path = dir.resolve("request.json");
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return;
        checkDirectory();
        JsonObject request;
        try {
            if (Files.size(path) > 65536) throw new IllegalArgumentException();
            String raw = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            request = new JsonParser().parse(raw).getAsJsonObject();
        } catch (RuntimeException | StackOverflowError invalid) {
            request = new JsonObject();
        }
        // Consume before the first world mutation. A failed result write must never replay a build.
        Files.delete(path);
        pending = reply(request, execute, System.currentTimeMillis());
        flush();
    }

    // Windows readers can briefly lock the destination during replacement.
    void flush() throws IOException {
        if (pending == null) return;
        write("result.json", pending);
        pending = null;
    }
}
