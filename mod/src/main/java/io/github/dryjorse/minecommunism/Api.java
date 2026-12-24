package io.github.dryjorse.minecommunism;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.LongConsumer;
import java.util.stream.Stream;

/** Talks to the site. Nothing here touches the game, so it may run on any thread. */
final class Api {
    static final Gson GSON = new Gson();
    /** the free hosting falls asleep and needs up to a minute to wake up */
    private static final Duration PATIENCE = Duration.ofSeconds(100);

    static class Failure extends RuntimeException {
        final int status;
        /** what the site wants from the player at sign-in: new, password, invite, reset */
        final String need;
        Failure(int status, String message, String need) { super(message); this.status = status; this.need = need; }
    }

    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(30)).build();
    final String base, nick, secret;

    Api(String base, String nick) {
        // Forge must see these classes first on the game's own thread: on the web client's threads it cannot find their parents
        GSON.getAdapter(Model.State.class);
        this.base = base.replaceAll("/+$", "");
        this.nick = nick;
        this.secret = secret(URI.create(this.base).getAuthority() + "|" + nick.toLowerCase(Locale.ROOT));
    }

    /**
     * The key that signs this computer in. It lives in the user's home folder, not in the game's: people share
     * their mods and config folders, and every launcher on this computer should find the same key.
     */
    private static synchronized String secret(String who) {
        Path file = Path.of(System.getProperty("user.home"), ".minecommunism", "keys.json");
        try {
            JsonObject o = Files.exists(file) ? GSON.fromJson(Files.readString(file), JsonObject.class) : new JsonObject();
            if (o == null) o = new JsonObject();
            if (o.has(who)) return o.get(who).getAsString();
            byte[] b = new byte[32];
            new SecureRandom().nextBytes(b);
            o.addProperty(who, HexFormat.of().formatHex(b));
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling("keys.json.tmp");
            Files.writeString(tmp, GSON.toJson(o));
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            return o.get(who).getAsString();
        } catch (IOException | RuntimeException e) {
            throw new Failure(0, "Не удалось прочитать ключ в папке .minecommunism", null);
        }
    }

    private HttpRequest.Builder to(String path) {
        return HttpRequest.newBuilder(URI.create(base + path)).header("Authorization", "Bearer " + secret);
    }

    CompletableFuture<Model.State> send(String method, String path, Object body) {
        HttpRequest.Builder b = to(path).timeout(PATIENCE);
        if (method.equals("GET")) b.GET();
        else b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(GSON.toJson(body == null ? new JsonObject() : body)));
        return http.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)).thenApply(r -> {
            if (r.statusCode() != 200) {
                JsonObject o = null;
                try { o = GSON.fromJson(r.body(), JsonObject.class); } catch (RuntimeException ignored) { /* not our server's answer */ }
                String text = o != null && o.has("error") ? o.get("error").getAsString() : "Сайт не отвечает (" + r.statusCode() + ")";
                throw new Failure(r.statusCode(), text, o != null && o.has("need") ? o.get("need").getAsString() : null);
            }
            Model.State s;
            try { s = GSON.fromJson(r.body(), Model.State.class); } catch (RuntimeException e) { s = null; }
            if (s == null || !s.ok()) throw new Failure(200, "Сайт прислал непонятный ответ", null);
            return s;
        });
    }

    CompletableFuture<byte[]> icon(String hash) {
        return http.sendAsync(to("/api/icons/" + hash).timeout(PATIENCE).GET().build(), HttpResponse.BodyHandlers.ofByteArray()).thenApply(r -> {
            if (r.statusCode() != 200) throw new Failure(r.statusCode(), "Нет картинки", null);
            return r.body();
        });
    }

    static Failure failure(Throwable e) {
        while (e instanceof CompletionException && e.getCause() != null) e = e.getCause();
        if (e instanceof Failure f) return f;
        MineCommunism.LOG.warn("Checklist site: {}", e.toString());
        return new Failure(0, "Нет связи с сайтом", null);
    }

    /** Live updates: calls back with the version number of every change until closed. Reconnects by itself. */
    final class Live implements AutoCloseable {
        private volatile boolean closed;
        volatile boolean online;
        private volatile Stream<String> lines;

        Live(LongConsumer onVersion) {
            Thread t = new Thread(() -> {
                while (!closed) {
                    try {
                        var r = http.send(to("/api/events").GET().build(), HttpResponse.BodyHandlers.ofLines());
                        try (Stream<String> s = r.body()) {
                            lines = s;
                            if (closed) return;
                            if (r.statusCode() == 200) {
                                online = true;
                                s.forEach(l -> { if (!closed && l.startsWith("data: ")) onVersion.accept(Long.parseLong(l.substring(6).trim())); });
                            }
                        }
                    } catch (IOException | RuntimeException e) {
                        if (!closed) MineCommunism.LOG.debug("Live updates: {}", e.toString());
                    } catch (InterruptedException e) { return; }
                    online = false;
                    if (closed) return;
                    try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
                }
            }, "minecommunism-live");
            t.setDaemon(true);
            t.start();
            thread = t;
        }
        private final Thread thread;

        @Override public void close() {
            closed = true;
            Stream<String> s = lines;
            if (s != null) s.close();
            thread.interrupt();
        }
    }
}
