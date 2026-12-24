package io.github.dryjorse.minecommunism.server;

import com.google.gson.reflect.TypeToken;
import io.github.dryjorse.minecommunism.MineCommunism;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** The checklist's files, in the folder of the world: data.json, the same as it was when the server last started, names and pictures. */
final class Vault {
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{8,64}");
    private final Path dir;
    private final ExecutorService disk = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "minecommunism-disk"); t.setDaemon(true); return t; });

    Vault(Path dir) throws IOException { this.dir = dir; Files.createDirectories(dir.resolve("icons")); }

    private Path file() { return dir.resolve("data.json"); }
    private Path previous() { return dir.resolve("data.previous.json"); }

    Data load() throws IOException {
        for (Path f : new Path[]{file(), previous()}) {
            if (!Files.exists(f)) continue;
            try {
                Data d = Core.GSON.fromJson(Files.readString(f), Data.class);
                if (d == null) throw new IOException("empty");
                if (f.equals(file())) Files.copy(f, previous(), StandardCopyOption.REPLACE_EXISTING);
                return d;
            } catch (IOException | RuntimeException e) {
                Path kept = keep(f, "broken");
                MineCommunism.LOG.error("The checklist file {} cannot be read, kept as {}", f, kept, e);
            }
        }
        return new Data();
    }
    private Path keep(Path f, String why) throws IOException {
        return Files.copy(f, dir.resolve(why + "-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".json"), StandardCopyOption.REPLACE_EXISTING);
    }

    void save(Data d) { write(file(), Core.GSON.toJson(d)); }
    private void write(Path f, String text) {
        disk.execute(() -> {
            try {
                Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
                Files.writeString(tmp, text);
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) { MineCommunism.LOG.error("Cannot save {}", f, e); }
        });
    }
    /** Waits for the last file. */
    void close() {
        disk.shutdown();
        try { if (!disk.awaitTermination(20, TimeUnit.SECONDS)) MineCommunism.LOG.error("The checklist is still being saved"); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    Map<String, String> names() {
        Path f = dir.resolve("names.json");
        if (Files.exists(f)) try { return Core.GSON.fromJson(Files.readString(f), new TypeToken<HashMap<String, String>>() {}.getType()); }
        catch (IOException | RuntimeException e) { MineCommunism.LOG.warn("Cannot read {}: {}", f, e.toString()); }
        return Map.of();
    }
    void names(Map<String, String> names) { write(dir.resolve("names.json"), Core.GSON.toJson(names)); }

    static boolean isHash(String s) { return HASH.matcher(s).matches(); }
    /** A picture, or null. */
    byte[] icon(String hash) {
        Path f = isHash(hash) ? dir.resolve("icons").resolve(hash + ".png") : null;
        try { return f != null && Files.exists(f) ? Files.readAllBytes(f) : null; } catch (IOException e) { return null; }
    }
    void icon(String hash, byte[] png) throws IOException { if (isHash(hash)) Files.write(dir.resolve("icons").resolve(hash + ".png"), png); }
}
