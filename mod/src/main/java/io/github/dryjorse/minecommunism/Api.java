package io.github.dryjorse.minecommunism;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Requests to the server the player is on, and its answers. Used on the game's main thread; a request without an answer fails on another one. */
final class Api {
    private Api() {}

    static final Gson GSON = new Gson();
    private static final long PATIENCE_S = 20;

    static class Failure extends RuntimeException {
        final int status;
        Failure(int status, String message) { super(message); this.status = status; }
    }

    private static final Map<Integer, CompletableFuture<JsonObject>> waiting = new HashMap<>();
    private static int last;

    /** The player is on a server, and it has the mod. */
    static boolean present() {
        var c = Minecraft.getInstance().getConnection();
        return c != null && Net.CHANNEL.isRemotePresent(c.getConnection());
    }

    static CompletableFuture<JsonObject> ask(String method, String path, Object body) {
        CompletableFuture<JsonObject> f = new CompletableFuture<>();
        if (!present()) { f.completeExceptionally(new Failure(0, "Нет связи с сервером")); return f; }
        int n = ++last;
        waiting.put(n, f);
        Net.ask(n, method, path, body);
        f.orTimeout(PATIENCE_S, TimeUnit.SECONDS);
        return f;
    }
    static CompletableFuture<Model.State> send(String method, String path, Object body) {
        return ask(method, path, body).thenApply(o -> {
            Model.State s;
            try { s = GSON.fromJson(o, Model.State.class); } catch (RuntimeException e) { s = null; }
            if (s == null || !s.ok()) throw new Failure(200, "Сервер прислал непонятный ответ");
            return s;
        });
    }

    static void answered(JsonObject o) {
        CompletableFuture<JsonObject> f = waiting.remove(o.get("n").getAsInt());
        if (f == null) return;
        int code = o.get("c").getAsInt();
        JsonObject b = o.getAsJsonObject("b");
        if (code == 200) f.complete(b); else f.completeExceptionally(new Failure(code, b.has("error") ? b.get("error").getAsString() : "Ошибка на сервере"));
    }
    static void forget() { waiting.clear(); Net.forget(); }

    static Failure failure(Throwable e) {
        while (e instanceof CompletionException && e.getCause() != null) e = e.getCause();
        if (e instanceof Failure f) return f;
        if (!(e instanceof TimeoutException)) MineCommunism.LOG.warn("Checklist: {}", e.toString());
        return new Failure(0, "Сервер не отвечает");
    }
}
