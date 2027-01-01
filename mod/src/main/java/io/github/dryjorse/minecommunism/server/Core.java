package io.github.dryjorse.minecommunism.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;
import io.github.dryjorse.minecommunism.server.Crafting.Qty;
import io.github.dryjorse.minecommunism.server.Data.Build;
import io.github.dryjorse.minecommunism.server.Data.Colony;
import io.github.dryjorse.minecommunism.server.Data.Goal;
import io.github.dryjorse.minecommunism.server.Data.Recipe;
import io.github.dryjorse.minecommunism.server.Data.Share;
import io.github.dryjorse.minecommunism.server.Data.User;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.ToIntFunction;

import static io.github.dryjorse.minecommunism.server.Crafting.key;

/** The rules of the checklist: builds, players' shares, recipes, undo. Knows nothing of Minecraft; runs on one thread, the server's. */
final class Core {
    /** An action that cannot be done; the message is shown to the player. */
    static final class Refuse extends RuntimeException {
        final int code;
        Refuse(int code, String message) { super(message, null, false, false); this.code = code; }
    }

    static final int MAX_NEED = 10_000_000, STACK = 64;
    static final String TOO_MUCH = "Слишком большое количество";
    static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    static final Collator RU = Collator.getInstance(Locale.forLanguageTag("ru"));
    private static final SecureRandom RANDOM = new SecureRandom();

    /** name, colour, weight: how hard it is to gather */
    private record Preset(String name, double weight) {}
    private static final List<Preset> PRESETS = new ArrayList<>();
    static final Set<String> PLACES = new HashSet<>();
    static {
        for (JsonElement e : resource("resources.json")) { JsonArray r = e.getAsJsonArray(); PRESETS.add(new Preset(r.get(0).getAsString(), r.get(2).getAsDouble())); }
        for (JsonElement e : resource("places.json")) PLACES.add(e.getAsJsonObject().get("id").getAsString());
    }
    private static JsonArray resource(String name) {
        try (Reader in = new InputStreamReader(Core.class.getResourceAsStream("/assets/minecommunism/" + name), StandardCharsets.UTF_8)) { return JsonParser.parseReader(in).getAsJsonArray(); }
        catch (Exception e) { throw new IllegalStateException(name, e); }
    }

    Data d;
    /** not on the disk yet */
    boolean dirty;
    final Map<String, Snap> undos = new HashMap<>();
    /** colony id → key of a thing → how many are in its warehouse, as last seen */
    final Map<String, Map<String, Integer>> stock = new HashMap<>();
    /** id of a build → what the workers of its colony do about it themselves; not kept */
    Map<String, Hands> hands = Map.of();
    /** who of the players here needs the night: with nobody one sleeper is enough */
    List<String> awake = List.of();
    /** how the game makes a thing, or null; set when there is a game to ask */
    Function<Recipe, Crafting.Layout> layouts = r -> null;
    final Choices choices = new Choices(this);
    /** keys of the colonies the game has now: a linked one that is not here may be deleted */
    final Set<String> present = new HashSet<>();
    private List<Recipe> indexed;
    private int indexedSize;
    private Map<String, Recipe> byKey;

    Core(Data data) { load(data); }

    void load(Data data) {
        data.repair();
        d = data;
        undos.clear(); indexed = null;
        if (d.recipes == null) {
            d.recipes = GSON.fromJson(resource("recipes.json"), new TypeToken<ArrayList<Recipe>>() {}.getType());
            for (Recipe r : d.recipes) r.id = id();
        }
        syncOutdated();
        dirty = true;
    }

    void save() { d.v++; dirty = true; }

    // ---------- helpers

    static String id() { return String.format("%012x", RANDOM.nextLong() & 0xFFFFFFFFFFFFL); }
    static String lc(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT); }
    static double now() { return System.currentTimeMillis(); }

    User user(String id) { for (User u : d.users) if (u.id.equals(id)) return u; return null; }
    Share item(String id) { for (Share i : d.items) if (i.id.equals(id)) return i; return null; }
    Build build(String id) { for (Build b : d.builds) if (b.id.equals(id)) return b; return null; }
    Colony colony(String id) { for (Colony c : d.colonies) if (c.id.equals(id)) return c; return null; }
    Colony linked(String key) { for (Colony c : d.colonies) if (c.link != null && c.link.key.equals(key)) return c; return null; }
    boolean inGame(Colony c) { return c.link != null && present.contains(c.link.key); }
    List<Share> itemsOf(Build b) { return d.items.stream().filter(i -> i.buildId.equals(b.id)).toList(); }

    /** The account of a nick in the game: the one bound to it, else one simply called that. */
    User byNick(String nick) {
        for (User u : d.users) if (u.mc != null && lc(u.mc).equals(lc(nick))) return u;
        for (User u : d.users) if (u.mc == null && lc(u.name).equals(lc(nick))) return u;
        return null;
    }
    /** The same, made if there is none yet. */
    User meet(String nick) {
        User u = byNick(nick);
        if (u != null) return u;
        u = new User();
        u.id = id(); u.mc = nick; u.created = now();
        String name = nick; // somebody from the site may be called so and play under another nick
        for (int n = 2; ; n++) { String q = name; if (d.users.stream().noneMatch(x -> lc(x.name).equals(lc(q)))) break; name = nick + " " + n; }
        u.name = name;
        d.users.add(u);
        for (Colony c : d.colonies) if (c.link != null) applyRoster(c);
        save();
        return u;
    }

    private Map<String, Recipe> recipes() {
        if (indexed != d.recipes || indexedSize != d.recipes.size()) { indexed = d.recipes; indexedSize = indexed.size(); byKey = Crafting.index(indexed); }
        return byKey;
    }
    private record Own(Map<String, Recipe> common, Map<String, Recipe> picks, Map<String, Recipe> by) {}
    private final Map<Build, Own> owns = new WeakHashMap<>();
    /** The recipes this build is counted by: the common ones and what was chosen for it. The same object until something of it changes. */
    Map<String, Recipe> by(Build b) {
        Map<String, Recipe> common = recipes();
        if (b.picks == null) return common;
        Own o = owns.get(b);
        if (o != null && o.common == common && o.picks == b.picks) return o.by;
        Map<String, Recipe> top = new HashMap<>(), by = Crafting.over(common, top);
        for (boolean chosen : new boolean[]{true, false}) b.picks.forEach((k, r) -> {
            if (chosen == Boolean.TRUE.equals(r.game) || !chosen && by.containsKey(k)) return;
            top.put(k, r);
            if (Crafting.cycle(by, r.name) != null) top.remove(k); // the common recipes have changed since
        });
        owns.put(b, new Own(common, b.picks, by));
        return by;
    }
    Recipe common(String k) { return recipes().get(k); }
    boolean hasRecipe(Build b, String k) { return by(b).containsKey(k); }
    Crafting.Layout layout(Build b, String name) { Recipe r = by(b).get(key(name)); return r == null ? null : layouts.apply(r); }
    Crafting.Result breakdown(Build b, List<Qty> goals) { return Crafting.breakdown(by(b), goals); }

    static double weight(String name) {
        String s = lc(name), best = "";
        double w = 1.5;
        for (Preset p : PRESETS) if (lc(p.name).equals(s)) return p.weight;
        for (Preset p : PRESETS) if (p.name.length() > best.length() && s.startsWith(lc(p.name))) { best = p.name; w = p.weight; }
        return w;
    }
    static List<String> presets() { return PRESETS.stream().map(Preset::name).toList(); }

    /** One spelling per thing: the preset's, else the one used in recipes. */
    String canon(String n) {
        String k = key(n);
        for (Preset p : PRESETS) if (key(p.name).equals(k)) return p.name;
        for (Recipe r : d.recipes) {
            if (key(r.name).equals(k)) return r.name;
            for (Data.Amount a : r.from) if (key(a.name).equals(k)) return a.name;
        }
        return n;
    }

    // ---------- who sees and manages what
    // Three kinds. Own: its author and whom they invite, not even the admin. Of a colony (colonyId): that colony, the build's helpers and
    // the admin who asked to see all. Otherwise it is everybody's.

    boolean seesAll(User u) { return u.admin && Boolean.TRUE.equals(u.all); }

    boolean partOf(Build b, String pid) {
        if (b.helpers != null && b.helpers.contains(pid)) return true;
        if (b.isOwn()) return pid.equals(b.author);
        if (b.colonyId.isEmpty()) return true;
        Colony c = colony(b.colonyId);
        return c != null && c.members.contains(pid);
    }
    boolean canSee(User u, Build b) { return b != null && (seesAll(u) && !b.isOwn() || partOf(b, u.id)); }
    boolean canManage(User u, Build b) {
        if (b.isOwn()) return u.id.equals(b.author);
        if (u.admin) return true;
        Colony c = b.colonyId.isEmpty() ? null : colony(b.colonyId);
        return c != null && c.owner.equals(u.id);
    }
    boolean canMark(User u, Build b) { return canManage(u, b) || canSee(u, b) && b.members.contains(u.id); }
    /** may this player hold shares of the build */
    boolean eligible(Build b, String pid) { return user(pid) != null && partOf(b, pid); }

    // ---------- a build's goals are all it needs; its shares are the raw resources for them and always add up to what the goals break down to.
    // A goal without a recipe is its own raw resource: what is gathered of it counts for the goal.

    static List<Qty> demand(List<Goal> goals) { return goals.stream().map(g -> new Qty(g.name, g.left())).filter(g -> g.qty() > 0).toList(); }

    static String signature(List<Qty> roots) {
        List<Object[]> l = new ArrayList<>(roots.stream().map(r -> new Object[]{key(r.name()), r.qty()}).toList());
        l.sort(Comparator.comparing(a -> a[0] + "," + a[1]));
        return GSON.toJson(l);
    }

    void checkGoals(Build b, List<Goal> goals) { if (tooMuch(b, goals)) throw new Refuse(400, TOO_MUCH); }
    boolean tooMuch(Build b, List<Goal> goals) {
        return goals.stream().anyMatch(g -> g.qty > MAX_NEED || g.qty < 0) || breakdown(b, demand(goals)).roots().stream().anyMatch(r -> r.qty() > MAX_NEED);
    }

    List<Share> shares(Build b, String k) { return d.items.stream().filter(i -> i.buildId.equals(b.id) && key(i.resource).equals(k)).toList(); }
    static int needed(List<Share> its) { int n = 0; for (Share i : its) n += i.needed; return n; }
    static int got(List<Share> its) { int n = 0; for (Share i : its) n += i.got(); return n; }
    Share share(Build b, String name, int needed, String assignee) {
        Share s = new Share();
        s.id = id(); s.buildId = b.id; s.resource = canon(name); s.needed = needed; s.assignee = assignee; s.created = now();
        return s;
    }

    /** Make shares `its` of one thing add up to `total`. Grows as a free share; gathered and handed-in parts are cut last. */
    private void fit(Build b, List<Share> its, String name, int total) {
        int diff = total - needed(its);
        if (diff > 0) {
            for (Share i : its) if (i.assignee.isEmpty() && !i.done) { i.needed += diff; return; }
            d.items.add(share(b, name, diff, ""));
            return;
        }
        List<Share> order = new ArrayList<>(its);
        order.sort(Comparator.<Share>comparingInt(i -> (i.done ? 4 : 0) + (i.gathered > 0 ? 2 : 0) + (i.assignee.isEmpty() ? 0 : 1)).thenComparing(Comparator.<Share>comparingDouble(i -> i.created).reversed()));
        List<ToIntFunction<Share>> kept = List.of(i -> i.done ? i.needed : i.gathered, i -> 0);
        for (ToIntFunction<Share> keep : kept) for (Share i : order) {
            if (diff >= 0) break;
            int cut = Math.min(-diff, Math.max(0, i.needed - keep.applyAsInt(i)));
            if (cut == 0) continue;
            i.needed -= cut; diff += cut;
            i.gathered = Math.min(i.gathered, i.needed);
        }
        drop(its.stream().filter(i -> i.needed <= 0).toList());
    }
    void drop(List<Share> its) { if (!its.isEmpty()) { Set<Share> gone = new HashSet<>(its); d.items.removeIf(gone::contains); } }

    /** Bring the shares in line with the goals. heir: the player who gets whatever is needed on top, or "". */
    void sync(Build b, String heir) {
        if (heir.isEmpty() && b.isOwn()) heir = b.author; // what one needs for oneself is not left free
        List<Share> before = itemsOf(b).stream().map(Share::copy).toList();
        for (Goal g : b.goals) {
            String k = key(g.name);
            List<Share> its = hasRecipe(b, k) ? shares(b, k) : List.of();
            if (its.isEmpty()) continue;
            // it was raw before and has a recipe now: what is gathered counts as made
            int got = Math.min(got(its), g.left());
            if (got > 0) { g.ready += got; g.made = Math.min(g.qty, g.made + got); }
            drop(its);
        }
        List<Goal> lost = b.goals.stream().filter(g -> (g.made > 0 || g.ready > 0) && !hasRecipe(b, key(g.name))).toList();
        for (Goal g : lost) g.ready = 0;
        List<Qty> roots = breakdown(b, demand(b.goals)).roots();
        Map<String, Qty> want = new LinkedHashMap<>();
        for (Qty r : roots) want.put(key(r.name()), r);
        List<Share> mine = itemsOf(b);
        Set<String> keys = new LinkedHashSet<>(want.keySet());
        for (Share i : mine) keys.add(key(i.resource));
        for (String k : keys) {
            Qty w = want.get(k);
            fit(b, mine.stream().filter(i -> key(i.resource).equals(k)).toList(), w == null ? "" : w.name(), w == null ? 0 : (int) w.qty());
        }
        if (heir.isEmpty()) passOn(b, before, want); else giveGrown(b, before, want, heir);
        // the other way round: its recipe is gone, so what was made counts as gathered
        for (Goal g : lost) {
            for (Share i : shares(b, key(g.name))) {
                int add = i.done ? 0 : Math.min(g.made, Math.max(0, i.needed - i.gathered));
                i.gathered += add; g.made -= add;
            }
            g.made = 0;
        }
        b.craftRoots = signature(roots);
        if (b.game != null) b.game.low = null; // counted by other recipes; follow sets it again
        dropUndo(b.id);
    }
    /** One raw resource gave way to another (a recipe changed): if all that was left to gather of it was one player's, the new one is theirs too. */
    private void passOn(Build b, List<Share> before, Map<String, Qty> want) {
        Set<String> who = new HashSet<>();
        for (Share i : before) if (!want.containsKey(key(i.resource)) && !i.done && i.gathered < i.needed) who.add(i.assignee);
        if (who.size() == 1 && !who.contains("")) giveGrown(b, before, want, who.iterator().next());
    }
    private void giveGrown(Build b, List<Share> before, Map<String, Qty> want, String pid) {
        for (var e : want.entrySet()) {
            int grown = (int) e.getValue().qty() - needed(before.stream().filter(i -> key(i.resource).equals(e.getKey())).toList());
            Share free = grown <= 0 ? null : shares(b, e.getKey()).stream().filter(i -> i.assignee.isEmpty() && !i.done).findFirst().orElse(null);
            if (free == null) continue;
            addMember(b, pid);
            if (free.needed <= grown) free.assignee = pid;
            else cutOff(b, free, grown, pid);
        }
    }
    private void cutOff(Build b, Share free, int amount, String pid) {
        free.needed -= amount; free.gathered = Math.min(free.gathered, free.needed);
        d.items.add(share(b, free.resource, amount, pid));
    }

    /** The shares were counted by other recipes than the ones there are now. */
    boolean outdated(Build b) {
        return !signature(breakdown(b, demand(b.goals)).roots()).equals(b.craftRoots) || b.goals.stream().anyMatch(g -> (g.made > 0 || g.ready > 0) && !hasRecipe(b, key(g.name)));
    }
    /** Recount builds without an undo to offer; a build where gathered things would vanish keeps «Пересчитать». */
    void syncOutdated() {
        for (Build b : d.builds) {
            if (!outdated(b) || tooMuch(b, b.goals)) continue;
            Map<String, Long> want = new HashMap<>();
            for (Qty r : breakdown(b, demand(b.goals)).roots()) want.put(key(r.name()), r.qty());
            Set<String> keys = new HashSet<>();
            for (Share i : itemsOf(b)) keys.add(key(i.resource));
            boolean loses = keys.stream().anyMatch(k -> !(hasRecipe(b, k) && b.goals.stream().anyMatch(g -> key(g.name).equals(k))) && got(shares(b, k)) > want.getOrDefault(k, 0L));
            if (!loses) sync(b, "");
        }
    }

    // ---------- recipes

    record Changed(String undo, int recounted) {}
    /** Put new recipes in force in every build. Nothing changes when it refuses. */
    Changed setRecipes(List<Recipe> next) {
        List<Recipe> old = d.recipes;
        d.recipes = next;
        List<Build> hit = d.builds.stream().filter(this::outdated).toList();
        for (Build b : hit) if (tooMuch(b, b.goals)) { d.recipes = old; throw new Refuse(400, TOO_MUCH + (b.isOwn() ? " в чьей-то личной постройке" : " в постройке «" + b.name + "»")); }
        undos.values().removeIf(u -> u.recipes != null); // an older list would wipe this change
        List<Snap> parts = new ArrayList<>();
        for (Build b : hit) {
            Snap s = snapshot(b);
            sync(b, "");
            remember(b, s);
            parts.add(s);
        }
        Snap all = new Snap();
        all.recipes = old; all.parts = parts;
        return new Changed(keep(all), hit.size());
    }
    void undoRecipes(String token) {
        Snap u = undos.get(token);
        if (u == null || u.recipes == null || u.old()) throw new Refuse(409, "Отменить уже нельзя");
        undos.remove(token);
        d.recipes = u.recipes;
        for (Snap part : u.parts) { Build b = build(part.bid); if (b != null) putBack(b, part); }
        for (Build b : d.builds) if (outdated(b) && !tooMuch(b, b.goals)) sync(b, ""); // changed since, so there was no snapshot to put back
    }

    /** Checks a recipe: `self` is the one it replaces, or null. */
    Recipe recipe(String name, Integer out, List<Data.Amount> from, Recipe self) {
        if (name == null) throw new Refuse(400, "Название: до 60 символов");
        if (out == null || out < 1) throw new Refuse(400, "Сколько штук выходит: от 1");
        if (from == null || from.isEmpty() || from.size() > 9) throw new Refuse(400, "Нужно от 1 до 9 ингредиентов");
        Recipe r = new Recipe();
        r.id = id(); r.out = out;
        for (Data.Amount f : from) {
            if (f.name == null || f.qty < 1) throw new Refuse(400, "У каждого ингредиента нужны название и количество");
            Data.Amount same = r.from.stream().filter(x -> key(x.name).equals(key(f.name))).findFirst().orElse(null);
            if (same != null) same.qty += f.qty; else r.from.add(new Data.Amount(canon(f.name), f.qty));
        }
        List<Recipe> others = new ArrayList<>(d.recipes);
        others.remove(self);
        if (others.stream().anyMatch(x -> key(x.name).equals(key(name)))) throw new Refuse(400, "Рецепт этой вещи уже есть");
        r.name = canon(name);
        others.add(r);
        List<String> loop = Crafting.cycle(others, r.name);
        if (loop != null) throw new Refuse(400, "Рецепты идут по кругу: " + String.join(" → ", loop));
        return r;
    }

    // ---------- the list of a build

    /** Add `qty` of a thing; a raw one can go straight to a player. */
    void addGoal(Build b, String name, int qty, String assignee) {
        String k = key(name);
        List<Goal> goals = new ArrayList<>(b.goals.stream().map(Goal::copy).toList());
        put(goals, name, qty, false);
        checkGoals(b, goals);
        b.goals = goals;
        // in an own build what is added for another player is theirs at once, not the author's
        sync(b, b.isOwn() && !hasRecipe(b, k) ? assignee : "");
        if (assignee.isEmpty() || hasRecipe(b, k)) return;
        Share free = shares(b, k).stream().filter(i -> i.assignee.isEmpty() && !i.done && i.needed >= qty).findFirst().orElse(null);
        if (free == null) return;
        if (free.needed == qty) free.assignee = assignee; else cutOff(b, free, qty, assignee);
        addMember(b, assignee);
    }
    private void put(List<Goal> goals, String name, int qty, boolean replace) {
        for (Goal g : goals) if (key(g.name).equals(key(name))) { g.qty = replace ? qty : g.qty + qty; return; }
        Goal g = new Goal();
        g.id = id(); g.name = canon(name); g.qty = qty;
        goals.add(g);
    }
    /** A whole list at once. Changes nothing when it refuses. */
    void applyList(Build b, List<Data.Amount> list, boolean replace) {
        List<Goal> goals = new ArrayList<>(b.goals.stream().map(Goal::copy).toList());
        for (Data.Amount x : list) put(goals, x.name, x.qty, replace);
        checkGoals(b, goals);
        b.goals = goals;
        sync(b, "");
    }

    // ---------- crafting step by step

    /** The step is made, or not after all. A goal of a build kept by hand is made with it. */
    void mark(Build b, User u, String name, boolean done) {
        String k = key(name);
        List<Crafting.Step> now = breakdown(b, demand(b.goals)).steps();
        Map<String, Data.Mark> marks = b.steps == null ? new LinkedHashMap<>() : new LinkedHashMap<>(b.steps);
        Goal g = b.led() ? null : b.goals.stream().filter(x -> key(x.name).equals(k)).findFirst().orElse(null);
        if (done) {
            Crafting.Step s = now.stream().filter(x -> key(x.name()).equals(k)).findFirst().orElseThrow(() -> new Refuse(409, "Этот шаг уже не нужен"));
            Data.Mark old = marks.get(k), m = new Data.Mark();
            m.by = u.id; m.n = s.qty(); m.was = old != null ? old.was : g == null ? 0 : g.made;
            marks.put(k, m);
            if (g != null) g.made = g.qty;
        } else {
            Data.Mark m = marks.remove(k);
            if (g != null && g.made >= g.qty) g.made = m == null || m.was >= g.qty ? 0 : m.was;
        }
        Set<String> real = new HashSet<>();
        for (Crafting.Step s : now) real.add(key(s.name()));
        marks.keySet().retainAll(real);
        b.steps = marks.isEmpty() ? null : marks;
    }

    private static final int LOOKS_MAX = 2000;
    /** What a decorated block looks like. Says whether that is news. */
    boolean look(String name, String item) {
        if (item.equals(d.looks.get(key(name)))) return false;
        if (d.looks.size() >= LOOKS_MAX) { // of builds long gone
            Set<String> used = new HashSet<>();
            for (Build b : d.builds) for (Goal g : b.goals) used.add(key(g.name));
            d.looks.keySet().retainAll(used);
        }
        d.looks.put(key(name), item);
        return true;
    }

    // ---------- members and shares

    List<String> membersOf(Build b) { return b.members.stream().filter(p -> eligible(b, p)).toList(); }
    /** Someone from outside the colony becomes a helper: callers check that whoever adds them manages the build. */
    void addMember(Build b, String pid) {
        if (pid.isEmpty() || user(pid) == null) return;
        if (!partOf(b, pid)) { b.helpers = b.helpers == null ? new ArrayList<>() : new ArrayList<>(b.helpers); b.helpers.add(pid); }
        if (!b.members.contains(pid)) { b.members = new ArrayList<>(b.members); b.members.add(pid); }
    }
    void dropHelper(Build b, String pid) {
        if (b.helpers == null) return;
        b.helpers = new ArrayList<>(b.helpers);
        b.helpers.remove(pid);
        if (b.helpers.isEmpty()) b.helpers = null;
    }
    void dropMember(Build b, String pid) { b.members = new ArrayList<>(b.members); b.members.remove(pid); }
    /** Shares of players who may no longer see the build become free, handed-in ones stay. */
    void dropOutsiders(Build b) {
        b.members = new ArrayList<>(membersOf(b));
        for (Share i : itemsOf(b)) if (!i.assignee.isEmpty() && !i.done && !eligible(b, i.assignee)) i.assignee = "";
        dropUndo(b.id); // an old snapshot would hand shares back to someone who left
    }

    /**
     * Distribute a build among its members, balanced by remaining work × weight of the resource. all: also every untouched share, not only the free ones.
     * Untouched shares of one resource are pooled and handed out in whole stacks, so each member ends up with one share per resource.
     * Free shares that already have progress move as they are; other shares with progress count as their owner's load.
     */
    int distribute(Build b, boolean all) {
        List<String> mem = membersOf(b);
        if (mem.isEmpty()) throw new Refuse(400, "В постройке нет участников");
        List<Share> pooled = new ArrayList<>(), movers = new ArrayList<>();
        Map<String, Double> load = new LinkedHashMap<>();
        for (String p : mem) load.put(p, 0d);
        for (Share i : itemsOf(b)) {
            if (i.done) continue;
            boolean free = i.assignee.isEmpty() || user(i.assignee) == null;
            if (i.gathered == 0 && (free || all)) pooled.add(i);
            else if (free) movers.add(i);
            else load.computeIfPresent(i.assignee, (p, w) -> w + work(i));
        }
        movers.sort(Comparator.comparingDouble(Core::work).reversed());
        for (Share i : movers) { String p = least(load); load.merge(p, work(i), Double::sum); i.assignee = p; }
        Map<String, Share> pools = new LinkedHashMap<>();
        for (Share i : pooled) {
            Share p = pools.get(key(i.resource));
            if (p == null) pools.put(key(i.resource), i.copy());
            else { p.needed += i.needed; p.created = Math.min(p.created, i.created); }
        }
        drop(pooled);
        int n = movers.size();
        List<Share> order = new ArrayList<>(pools.values());
        order.sort(Comparator.comparingDouble((Share p) -> p.needed * weight(p.resource)).reversed());
        for (Share p : order) {
            double w = weight(p.resource);
            Map<String, Integer> got = new LinkedHashMap<>();
            for (int rest = p.needed; rest > 0; ) {
                int chunk = Math.min(STACK, rest);
                String who = least(load);
                got.merge(who, chunk, Integer::sum); load.merge(who, chunk * w, Double::sum); rest -= chunk;
            }
            int k = 0;
            for (var e : got.entrySet()) {
                Share s = share(b, p.resource, e.getValue(), e.getKey());
                s.resource = p.resource; s.created = p.created + k++ / 100d;
                d.items.add(s);
                n++;
            }
        }
        return n;
    }
    private static double work(Share i) { return Math.max(0, i.needed - i.gathered) * weight(i.resource); }
    private static String least(Map<String, Double> load) {
        String best = null;
        for (String p : load.keySet()) if (best == null || load.get(p) < load.get(best)) best = p;
        return best;
    }

    void split(Build b, Share i) {
        List<User> ps = new ArrayList<>(membersOf(b).stream().map(this::user).toList());
        ps.sort((x, y) -> RU.compare(x.name, y.name));
        int k = ps.size(), n = i.needed;
        if (k < 2) throw new Refuse(400, "Нужно хотя бы 2 участника постройки");
        int unit = n >= STACK * k ? STACK : 1, units = n / unit, base = units / k, extra = units % k, g = i.gathered;
        if (base < 1) throw new Refuse(400, "Слишком мало, чтобы делить на всех");
        double created = i.created;
        for (int j = 0; j < k; j++) {
            int part = (base + (j < extra ? 1 : 0)) * unit + (j == k - 1 ? n - units * unit : 0), take = Math.min(g, part);
            g -= take;
            Share s = j == 0 ? i : i.copy();
            if (j > 0) { s.id = id(); d.items.add(s); }
            s.needed = part; s.gathered = take; s.assignee = ps.get(j).id; s.done = false; s.created = created + j / 10d;
        }
    }

    /** Cut `amount` off a share into a new one; gathered stays with the original, any excess moves to the new share. */
    void carve(Share i, int amount, String assignee) {
        if (i.done) throw new Refuse(400, "Доля уже сдана");
        if (amount < 1 || amount >= i.needed) throw new Refuse(400, "Можно отделить от 1 до " + (i.needed - 1) + " шт.");
        int keep = i.needed - amount, kept = Math.min(i.gathered, keep);
        Share s = i.copy();
        s.id = id(); s.needed = amount; s.assignee = assignee; s.gathered = i.gathered - kept; s.created = i.created + .01;
        d.items.add(s);
        i.needed = keep; i.gathered = kept;
    }

    // ---------- colonies of the game

    /** Bring members in line with the game. Returns whether anything changed. */
    boolean applyRoster(Colony c) {
        List<String> want = new ArrayList<>();
        for (String nick : c.link.roster) { User u = byNick(nick); if (u != null && !want.contains(u.id)) want.add(u.id); }
        User o = byNick(c.link.owner);
        String owner = o != null && want.contains(o.id) ? o.id : "";
        boolean left = !want.containsAll(c.members);
        if (!left && c.members.containsAll(want) && c.owner.equals(owner)) return false;
        List<String> next = new ArrayList<>(c.members);
        next.retainAll(want);
        List<String> came = want.stream().filter(p -> !next.contains(p)).toList();
        next.addAll(came);
        // whoever joins the colony also takes part in what its builders are at
        for (Build b : d.builds) if (b.led() && b.colonyId.equals(c.id)) {
            b.members = new ArrayList<>(b.members);
            for (String p : came) if (!b.members.contains(p)) b.members.add(p);
        }
        c.members = next; c.owner = owner;
        if (left) for (Build b : d.builds) if (b.colonyId.equals(c.id)) dropOutsiders(b);
        return true;
    }
    /** What the game says about a colony; a new one is added by itself. */
    Colony report(String key, String name, String owner, List<String> roster) {
        present.add(key);
        Colony c = linked(key);
        boolean changed = c == null;
        if (c == null) c = d.colonies.stream().filter(x -> x.link == null && lc(x.name).equals(lc(name))).findFirst().orElse(null);
        if (c == null) {
            c = new Colony();
            c.id = id(); c.created = now(); c.name = name;
            if (named(name, null)) c.name = name + " (" + key.substring(key.lastIndexOf('|') + 1) + ")";
            d.colonies.add(c);
        }
        Data.Link l = new Data.Link();
        l.key = key; l.owner = owner; l.roster = List.copyOf(roster);
        changed |= c.link == null || !c.link.owner.equals(owner) || !c.link.roster.equals(l.roster);
        c.link = l;
        if (!c.name.equals(name) && !named(name, c)) { c.name = name; changed = true; }
        changed |= applyRoster(c);
        if (changed) save();
        return c;
    }
    private boolean named(String name, Colony but) { return d.colonies.stream().anyMatch(x -> x != but && lc(x.name).equals(lc(name))); }

    /** The colony is gone from the game: what is left to bring becomes an ordinary list. */
    void unlink(Colony c) {
        for (Build b : d.builds) {
            if (!b.led() || !b.game.key.equals(c.link.key)) continue;
            List<Goal> goals = new ArrayList<>();
            for (Goal g : b.goals) { g.qty -= g.have; g.have = 0; g.item = null; if (g.qty > 0) goals.add(g); }
            b.goals = goals; b.game = null;
            dropUndo(b.id);
        }
        c.link = null; c.skip = null;
        save();
    }

    // ---------- undo: a snapshot of the build's shares and members, kept in memory for a short while

    private static final long UNDO_MS = 20_000; // the message shows for 15 s; a little slack
    static final class Snap {
        Map<String, Recipe> picks;
        /** a choice has changed what the colony starts new builds with */
        boolean usual; Map<String, Recipe> was;
        /** a player who may take it back without managing the build */
        String by;
        String bid; final long t = System.currentTimeMillis();
        List<String> members, helpers; List<Goal> goals; String craftRoots; List<Share> items;
        /** counts the action itself left, by id of a share or a goal: another count means a player marked something since */
        final Map<String, Integer> after = new HashMap<>();
        List<Recipe> recipes; List<Snap> parts;
        boolean old() { return System.currentTimeMillis() - t > UNDO_MS; }
    }
    void dropUndo(String bid) {
        undos.values().removeIf(u -> bid.equals(u.bid));
        for (Snap u : undos.values()) if (u.parts != null) u.parts.removeIf(x -> x.bid.equals(bid));
    }
    Snap snapshot(Build b) {
        Snap s = new Snap();
        s.bid = b.id; s.members = b.members; s.helpers = b.helpers; s.craftRoots = b.craftRoots; s.picks = b.picks;
        s.goals = b.goals.stream().map(Goal::copy).toList();
        s.items = itemsOf(b).stream().map(Share::copy).toList();
        return s;
    }
    /** Remembers the counts the action has just left. */
    private void remember(Build b, Snap s) {
        for (Share i : itemsOf(b)) s.after.put(i.id, i.gathered);
        for (Goal g : b.goals) s.after.put(g.id, g.made);
    }
    private String keep(Snap s) {
        undos.values().removeIf(Snap::old);
        String token = id();
        undos.put(token, s);
        return token;
    }
    /** For after the action: returns the word that takes it back. */
    String undoable(Build b, Snap s, boolean counted) { if (counted) remember(b, s); return keep(s); }

    void restore(Build b, String token) {
        Snap u = undos.get(token);
        if (u != null && u.recipes != null) { undoRecipes(token); return; } // a recipe added from this build: every build goes back
        if (u == null || !b.id.equals(u.bid) || u.old()) throw new Refuse(409, "Отменить уже нельзя");
        undos.remove(token);
        putBack(b, u);
    }
    private void putBack(Build b, Snap u) {
        Map<String, Share> now = new HashMap<>();
        for (Share i : itemsOf(b)) now.put(i.id, i);
        List<Share> back = new ArrayList<>();
        for (Share i : u.items) { // shares that still exist keep what players marked in the meantime
            Share s = i.copy(), c = now.get(i.id);
            if (c != null && !Integer.valueOf(c.gathered).equals(u.after.get(i.id))) { s.gathered = c.gathered; s.done = c.done; }
            back.add(s);
        }
        d.items.removeIf(i -> i.buildId.equals(b.id));
        d.items.addAll(back);
        Map<String, Integer> made = new HashMap<>();
        for (Goal g : b.goals) if (!Integer.valueOf(g.made).equals(u.after.get(g.id))) made.put(g.id, g.made);
        List<Goal> goals = new ArrayList<>();
        for (Goal g : u.goals) { Goal x = g.copy(); x.made = made.getOrDefault(g.id, g.made); goals.add(x); }
        b.helpers = u.helpers; b.members = u.members; b.goals = goals; b.craftRoots = u.craftRoots; b.picks = u.picks;
        if (b.game != null) b.game.low = null;
        Colony c = u.usual ? colony(b.colonyId) : null;
        if (c != null) c.picks = u.was;
    }
}
