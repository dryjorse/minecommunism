package io.github.dryjorse.minecommunism;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The site's state and the player's changes to it. Everything here runs on the game's main thread.
 * A change shows at once: it is a draft laid over the last answer of the site, sent half a second after the last click.
 */
public final class Store {
    private static final Store INSTANCE = new Store();
    public static Store get() { return INSTANCE; }

    public enum Phase { CONNECTING, FAILED, NEW, INVITE, PASSWORD, RESET, READY }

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

    private Api api;
    private Api.Live live;
    private Model.State server, view;
    private final Map<String, Draft> drafts = new HashMap<>();
    private final Map<String, ResourceLocation> icons = new HashMap<>();
    private Phase phase = Phase.CONNECTING;
    private String message = "";
    private boolean open, busy;
    private long asked, applied;
    private Consumer<String> onError = m -> {};

    public Phase phase() { return phase; }
    public String message() { return message; }
    public boolean busy() { return busy; }
    public boolean online() { return live != null && live.online; }
    public String site() { return api == null ? MineCommunism.SITE.get() : api.base; }
    public String nick() { return Minecraft.getInstance().getUser().getName(); }
    /** the site's state with unsent changes applied, or null before sign-in */
    public Model.State state() { return phase == Phase.READY ? view : null; }

    private static void main(Runnable r) { Minecraft.getInstance().execute(r); }

    // ---------- window opened and closed

    void opened(Consumer<String> onError) {
        this.onError = onError;
        open = true;
        sameAccount();
        if (phase == Phase.READY) { fetch(); listen(); } else if (!busy) connect();
    }

    /** Starts over when the nick in the game or the site's address has changed. */
    private void sameAccount() {
        String nick = nick(), site = MineCommunism.SITE.get().replaceAll("/+$", "");
        if (api != null && api.nick.equals(nick) && api.base.equals(site)) return;
        api = null; server = null; view = null; drafts.clear(); reports.clear(); phase = Phase.CONNECTING;
    }

    void closed() {
        open = false;
        onError = m -> {};
        for (Draft d : drafts.values()) d.due = 0;
        tick();
        if (live != null) { live.close(); live = null; }
    }

    private void listen() {
        if (!open || live != null) return;
        live = api.new Live(v -> main(() -> { if (server != null && v != server.v) fetch(); }));
    }

    // ---------- signing in: the nick comes from the game, this computer's key proves it is still the same player

    void connect() {
        phase = Phase.CONNECTING; message = "";
        try { if (api == null) api = new Api(MineCommunism.SITE.get(), nick()); }
        catch (RuntimeException e) { phase = Phase.FAILED; message = e instanceof Api.Failure ? e.getMessage() : "Неверный адрес сайта в настройках мода"; return; }
        Api a = api;
        busy = true;
        a.send("GET", "/api/state", null).whenComplete((s, e) -> main(() -> {
            if (a != api) return;
            busy = false;
            if (e != null) { phase = Phase.FAILED; message = Api.failure(e).getMessage(); }
            else if (s.me != null) enter(s);
            else login("", "", "", false);
        }));
    }

    /** account: the nick on the site when it differs from the one in the game */
    void login(String account, String password, String invite, boolean create) {
        if (busy) return;
        JsonObject b = new JsonObject();
        b.addProperty("name", api.nick);
        b.addProperty("secret", api.secret);
        if (!account.isBlank() && !Names.key(account).equals(Names.key(api.nick))) b.addProperty("account", account.trim());
        if (!password.isEmpty()) b.addProperty("password", password);
        if (!invite.isBlank()) b.addProperty("invite", invite.trim());
        if (create) b.addProperty("create", true);
        boolean asked = create || !password.isEmpty();
        Api a = api;
        busy = true; message = "";
        a.send("POST", "/api/mod/login", b).whenComplete((s, e) -> main(() -> {
            if (a != api) return;
            busy = false;
            if (e == null) { enter(s); return; }
            Api.Failure f = Api.failure(e);
            // a site from before the mod knows nothing about this address
            boolean old = !asked && f.need == null && (f.status == 401 || f.status == 404);
            message = old ? "Сайт ещё не обновлён. Админу нужно нажать Manual Deploy в Render." : f.getMessage();
            Phase next = switch (f.need == null ? "" : f.need) {
                case "new" -> Phase.NEW;
                case "invite" -> Phase.INVITE;
                case "password" -> Phase.PASSWORD;
                case "reset" -> Phase.RESET;
                default -> asked ? phase : Phase.FAILED;
            };
            if (next == Phase.NEW) message = "";
            phase = next;
        }));
    }

    void choosePassword() { phase = Phase.PASSWORD; message = ""; }

    private void enter(Model.State s) {
        server = null;
        phase = Phase.READY; message = "";
        accept(s, ++asked);
        listen();
    }

    // ---------- the site's answers

    /** Answers may arrive out of order: an older version is taken only from a request made after the last one applied. */
    private void accept(Model.State s, long n) {
        if (server != null && s.v < server.v && n < applied) return;
        if (s.me == null) { server = null; view = null; drafts.clear(); connect(); return; } // unbound by the admin
        applied = Math.max(applied, n);
        server = s;
        rebuild();
    }

    private void fetch() {
        Api a = api;
        long n = ++asked;
        a.send("GET", "/api/state", null).whenComplete((s, e) -> main(() -> {
            if (a != api || phase != Phase.READY) return;
            if (e == null) accept(s, n);
            else onError.accept(Api.failure(e).getMessage());
        }));
    }

    /** A change made by the site first and shown after its answer. Errors are already reported to the window. */
    CompletableFuture<Model.State> act(String method, String path, Object body) { return write(method, path, body); }

    private CompletableFuture<Model.State> write(String method, String path, Object body) {
        Api a = api;
        long n = ++asked;
        CompletableFuture<Model.State> out = new CompletableFuture<>();
        a.send(method, path, body).whenComplete((s, e) -> main(() -> {
            if (a != api || phase != Phase.READY) { out.cancel(false); return; }
            if (e == null) { out.complete(s); accept(s, n); }
            else { out.completeExceptionally(e); onError.accept(Api.failure(e).getMessage()); fetch(); }
        }));
        return out;
    }

    // ---------- drafts

    private void rebuild() {
        Model.State s = new Model.State();
        s.v = server.v; s.me = server.me; s.colonies = server.colonies; s.recipes = server.recipes; s.players = server.players; s.icons = server.icons; s.places = server.places;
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
            c.id = b.id; c.name = b.name; c.desc = b.desc; c.colonyId = b.colonyId; c.created = b.created; c.off = b.off; c.members = b.members; c.craft = b.craft; c.game = b.game;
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
        if (++ticks % 40 == 0) { reportColonies(); reportBuilders(); }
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

    // ---------- the player's own colony goes to the site by itself, also while the window is closed

    static final class Sent {
        Colonies.Report now;
        /** linked, waiting, ignored; empty until the site has answered */
        String status = "", error = "";
        private Colonies.Report sent;
        private long next, seen;
        private boolean sending;
    }
    private final Map<String, Sent> reports = new LinkedHashMap<>();
    private int ticks;
    private long retry;

    List<Sent> colonies() { return List.copyOf(reports.values()); }

    private void reportColonies() {
        List<Colonies.Report> mine = Colonies.mine(nick());
        // forgotten when the player leaves the world, so the next visit reports again
        reports.keySet().removeIf(k -> mine.stream().noneMatch(r -> r.key().equals(k)));
        if (mine.isEmpty()) return;
        sameAccount();
        for (Colonies.Report r : mine) reports.computeIfAbsent(r.key(), k -> new Sent()).now = r;
        long now = System.currentTimeMillis();
        if (phase != Phase.READY) { quietly(now); return; }
        for (Sent x : reports.values()) {
            // with the window open, a change on the site may be the admin's answer
            boolean ask = !x.now.equals(x.sent) || open && server.v != x.seen;
            if (x.sending || now < x.next || !ask) continue;
            Colonies.Report r = x.now;
            Api a = api;
            long n = ++asked;
            x.sending = true;
            a.send("POST", "/api/mod/colony", r).whenComplete((s, e) -> main(() -> {
                x.sending = false;
                x.next = System.currentTimeMillis() + (e == null ? 10_000 : 60_000);
                if (a != api || phase != Phase.READY) return;
                if (e != null) { x.error = Api.failure(e).getMessage(); return; }
                x.sent = r; x.seen = s.v; x.error = ""; x.status = s.status == null ? "" : s.status;
                accept(s, n);
            }));
        }
    }

    /** Sign in without the window; whatever needs the player's answer waits for it. */
    private void quietly(long now) {
        if (!busy && !open && now >= retry && (api == null || phase == Phase.FAILED)) { retry = now + 120_000; connect(); }
    }

    // ---------- what the colony's builders need goes to the site while the player is in the colony

    private static final long SETTLE_MS = 15_000, STEADY_MS = 6_000, REFRESH_MS = 10_000, ALIVE_MS = 60_000;
    private static final Model.State NO_SITE = new Model.State();
    static { NO_SITE.recipes = List.of(); }
    private Builders.Report told;
    private String at = "";
    private List<String> orders = List.of();
    private long entered, steady, refreshed, nextTold, toldAt;
    private boolean telling;

    private void reportBuilders() {
        long now = System.currentTimeMillis();
        boolean refresh = now - refreshed >= REFRESH_MS;
        Builders.Report r = Builders.here(nick(), server == null ? NO_SITE : server, refresh);
        if (r == null) { at = ""; told = null; return; }
        if (refresh) refreshed = now;
        if (!r.key().equals(at)) { at = r.key(); entered = now; orders = r.orders(); steady = now; told = null; }
        // orders and huts come from the server one by one: a half-read colony would close builds that are still going
        if (!r.orders().equals(orders)) { orders = r.orders(); steady = now; }
        if (now - entered < SETTLE_MS || now - steady < STEADY_MS || telling || now < nextTold) return;
        if (r.equals(told) && now - toldAt < ALIVE_MS) return;
        if (told == null && r.orders().isEmpty() && (server == null || server.builds.stream().noneMatch(Model.Build::led))) return;
        sameAccount();
        if (phase != Phase.READY) { quietly(now); return; }
        Api a = api;
        long n = ++asked;
        telling = true;
        a.send("POST", "/api/mod/builders", r).whenComplete((s, e) -> main(() -> {
            telling = false;
            long t = System.currentTimeMillis();
            // 404: the site is older than this mod
            nextTold = t + (e != null ? Api.failure(e).status == 404 ? 300_000 : 60_000 : "linked".equals(s.status) ? 5_000 : 60_000);
            if (a != api || phase != Phase.READY) return;
            if (e != null) { MineCommunism.LOG.warn("Builders were not sent: {}", Api.failure(e).getMessage()); return; }
            told = r; toldAt = t;
            accept(s, n);
        }));
    }

    // ---------- the admin's pictures, for things the game does not have

    /** The picture's texture, or null while it is loading or when there is none. */
    ResourceLocation icon(String name) {
        String hash = view == null ? null : view.icons.get(Names.key(name));
        if (hash == null) return null;
        if (icons.containsKey(hash)) return icons.get(hash);
        icons.put(hash, null);
        api.icon(hash).whenComplete((png, e) -> main(() -> {
            if (e != null) return;
            try {
                ResourceLocation id = new ResourceLocation(MineCommunism.ID, "icon/" + hash);
                Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(NativeImage.read(new java.io.ByteArrayInputStream(png))));
                icons.put(hash, id);
            } catch (Exception x) { MineCommunism.LOG.warn("Picture {}: {}", hash, x.toString()); }
        }));
        return null;
    }
}
