package io.github.dryjorse.minecommunism;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The checklist as the server knows it and the player's changes to it. Everything here runs on the game's main thread.
 * A change shows at once: it is a draft laid over the last answer of the server, sent half a second after the last click.
 */
public final class Store {
    private static final Store INSTANCE = new Store();
    public static Store get() { return INSTANCE; }

    public enum Phase { CONNECTING, FAILED, READY }

    private static final long DELAY_MS = 500;

    private static final class Draft {
        final String url;
        Integer count;
        Boolean done;
        long due;
        int rev;
        boolean sending;
        Draft(String url) { this.url = url; }
    }

    /** changes when the player goes to another server: answers of the last one are dropped */
    private int visit;
    private Model.State server, view;
    private final Map<String, Draft> drafts = new HashMap<>();
    private final Map<String, ResourceLocation> icons = new HashMap<>();
    private Phase phase = Phase.CONNECTING;
    private String message = "";
    private boolean open, busy, watching;
    private long asked, applied;
    private Consumer<String> onError = m -> {};

    public Phase phase() { return phase; }
    public String message() { return message; }
    public boolean busy() { return busy; }
    String nick() { return Minecraft.getInstance().getUser().getName(); }
    /** the checklist with unsent changes applied, or null before the first answer */
    public Model.State state() { return phase == Phase.READY ? view : null; }

    private static void main(Runnable r) { Minecraft.getInstance().execute(r); }

    // ---------- the player comes and goes

    void joined() { left(); hello(); Cape.fetch(); MapBorders.fetch(); }
    void left() {
        visit++; Api.forget(); Cape.forget(); MapBorders.forget();
        server = null; view = null; drafts.clear(); icons.clear(); phase = Phase.CONNECTING; message = ""; busy = watching = false;
    }
    /** The first operator with the mod gives the server the Russian names it lacks. */
    private void hello() {
        if (!Api.present()) return;
        int at = visit;
        Api.ask("GET", "/api/hello", null).thenAccept(o -> main(() -> {
            if (at == visit && o.get("names").getAsBoolean()) Api.ask("POST", "/api/names", Names.forServer());
        }));
    }

    void opened(Consumer<String> onError) {
        this.onError = onError;
        open = true;
        if (phase == Phase.READY) fetch(); else if (!busy) connect();
    }

    void closed() {
        open = false;
        onError = m -> {};
        for (Draft d : drafts.values()) d.due = 0;
        tick();
        if (watching && Api.present()) Net.watch(false);
        watching = false;
    }

    void connect() {
        phase = Phase.CONNECTING; message = "";
        if (!Api.present()) {
            phase = Phase.FAILED;
            message = Minecraft.getInstance().getConnection() == null ? "Данные колонии хранятся на сервере Minecraft. Зайдите на сервер и откройте окно там." : "На этом сервере нет мода MineCommunism.";
            return;
        }
        int at = visit;
        long n = ++asked;
        busy = true;
        listen(); hello();
        Api.send("GET", "/api/state", null).whenComplete((s, e) -> main(() -> {
            if (at != visit) return;
            busy = false;
            if (e != null) { phase = Phase.FAILED; message = Api.failure(e).getMessage(); return; }
            phase = Phase.READY;
            accept(s, n);
        }));
    }
    private void listen() { if (open && !watching && Api.present()) { watching = true; Net.watch(true); } }
    void changed(long v) { if (phase == Phase.READY && server != null && v != server.v) fetch(); }

    // ---------- the server's answers

    /** Answers may arrive out of order: an older version is taken only from a request made after the last one applied. */
    private void accept(Model.State s, long n) {
        if (server != null && s.v < server.v && n < applied) return;
        applied = Math.max(applied, n);
        server = s;
        rebuild();
    }

    private void fetch() {
        listen();
        int at = visit;
        long n = ++asked;
        Api.send("GET", "/api/state", null).whenComplete((s, e) -> main(() -> {
            if (at != visit || phase != Phase.READY) return;
            if (e == null) accept(s, n);
            else onError.accept(Api.failure(e).getMessage());
        }));
    }

    /** A change made by the server first and shown after its answer. Errors are already reported to the window. */
    CompletableFuture<Model.State> act(String method, String path, Object body) { return write(method, path, body); }

    private CompletableFuture<Model.State> write(String method, String path, Object body) {
        int at = visit;
        long n = ++asked;
        CompletableFuture<Model.State> out = new CompletableFuture<>();
        Api.send(method, path, body).whenComplete((s, e) -> main(() -> {
            if (at != visit || phase != Phase.READY) { out.cancel(false); return; }
            if (e == null) { out.complete(s); accept(s, n); }
            else { out.completeExceptionally(e); onError.accept(Api.failure(e).getMessage()); fetch(); }
        }));
        return out;
    }

    // ---------- drafts

    private void rebuild() {
        Model.State s = new Model.State();
        s.v = server.v; s.me = server.me; s.colonies = server.colonies; s.recipes = server.recipes; s.players = server.players; s.icons = server.icons; s.places = server.places; s.looks = server.looks; s.awake = server.awake;
        s.items = new ArrayList<>(server.items.size());
        for (Model.Item i : server.items) {
            Draft d = drafts.get(i.id);
            if (d == null) { s.items.add(i); continue; }
            boolean done = d.done != null ? d.done : i.done;
            int g = d.count != null ? d.count : i.gathered;
            s.items.add(i.with(d.done != null && done ? Math.max(g, i.needed) : g, done));
        }
        s.builds = new ArrayList<>(server.builds.size());
        for (Model.Build b : server.builds) {
            if (b.goals.stream().noneMatch(g -> drafts.containsKey(g.id))) { s.builds.add(b); continue; }
            Model.Build c = new Model.Build();
            c.id = b.id; c.name = b.name; c.desc = b.desc; c.colonyId = b.colonyId; c.created = b.created; c.off = b.off; c.members = b.members; c.helpers = b.helpers; c.craft = b.craft; c.game = b.game; c.stock = b.stock; c.own = b.own; c.author = b.author; c.steps = b.steps; c.picks = b.picks; c.ways = b.ways; c.ask = b.ask;
            c.goals = new ArrayList<>();
            for (Model.Goal g : b.goals) {
                Model.Goal x = new Model.Goal();
                x.id = g.id; x.name = g.name; x.qty = g.qty; x.have = g.have;
                Draft d = drafts.get(g.id);
                x.made = d != null && d.count != null ? d.count : g.made;
                c.goals.add(x);
            }
            s.builds.add(c);
        }
        view = s;
    }

    private void draft(String id, String url, Integer count, Boolean done) {
        Draft d = drafts.computeIfAbsent(id, k -> new Draft(url));
        if (count != null) d.count = count;
        if (done != null) d.done = done;
        d.due = System.currentTimeMillis() + (done != null ? 0 : DELAY_MS);
        d.rev++;
        rebuild();
    }

    /** Runs every client tick, also while the window is closed, so nothing marked is lost. */
    void tick() {
        if (phase != Phase.READY || drafts.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (var e : List.copyOf(drafts.entrySet())) {
            String id = e.getKey();
            Draft d = e.getValue();
            if (d.sending || d.due > now) continue;
            d.sending = true;
            int rev = d.rev;
            boolean goal = d.url.endsWith("/made");
            JsonObject b = new JsonObject();
            if (d.count != null) b.addProperty(goal ? "made" : "gathered", d.count);
            if (d.done != null) b.addProperty("done", d.done);
            write("PATCH", d.url, b).whenComplete((v, x) -> {
                d.sending = false;
                if (x != null || d.rev == rev) { drafts.remove(id); if (server != null) rebuild(); }
            });
        }
    }

    void setGathered(Model.Item i, int gathered) { draft(i.id, "/api/items/" + i.id + "/progress", Math.max(0, Math.min(10_000_000, gathered)), null); }
    void setDone(Model.Item i, boolean done) { draft(i.id, "/api/items/" + i.id + "/progress", null, done); }
    void setMade(Model.Build b, Model.Goal g, int made) {
        draft(g.id, "/api/builds/" + b.id + "/goals/" + g.id + "/made", Math.max(0, Math.min(g.qty, made)), null);
    }
    void take(Model.Item i) { write("POST", "/api/items/" + i.id + "/take", null); }

    /** A decorated block as the game writes it down, or null. */
    String look(String name) { return view == null || view.looks == null ? null : view.looks.get(Names.key(name)); }

    // ---------- the admin's pictures, for things the game does not have

    /** The picture's texture, or null while it is loading or when there is none. */
    ResourceLocation icon(String name) {
        String hash = view == null ? null : view.icons.get(Names.key(name));
        if (hash == null) return null;
        if (icons.containsKey(hash)) return icons.get(hash);
        icons.put(hash, null);
        int at = visit;
        Api.ask("GET", "/api/icons/" + hash, null).whenComplete((o, e) -> main(() -> {
            if (e != null || at != visit) return;
            try {
                ResourceLocation id = new ResourceLocation(MineCommunism.ID, "icon/" + hash);
                Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(NativeImage.read(new java.io.ByteArrayInputStream(java.util.Base64.getDecoder().decode(o.get("png").getAsString())))));
                icons.put(hash, id);
            } catch (Exception x) { MineCommunism.LOG.warn("Picture {}: {}", hash, x.toString()); }
        }));
        return null;
    }
}
