package io.github.dryjorse.minecommunism.server;

import io.github.dryjorse.minecommunism.server.Crafting.Qty;
import io.github.dryjorse.minecommunism.server.Data.Build;
import io.github.dryjorse.minecommunism.server.Data.Colony;
import io.github.dryjorse.minecommunism.server.Data.Goal;
import io.github.dryjorse.minecommunism.server.Data.Recipe;
import io.github.dryjorse.minecommunism.server.Data.Share;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.dryjorse.minecommunism.server.Crafting.key;

/** Builds that follow the orders of MineColonies: a build appears when a builder takes an order, keeps its list up to date and closes with the order. */
final class Follow {
    /** A thing the builder needs: the game's id, our name, how many in all and how many the builder already has. */
    record Thing(String item, String name, int need, int have) {}
    /** A builder's hut and the order it works on. type: BUILD, UPGRADE, REPAIR, REMOVE. */
    record Hut(String hut, String at, int order, int level, String type, String name, int progress, List<Thing> items, String builder, int hutLevel) {}
    /** orders: every order of the colony, "id@x,y,z". levels: of the buildings, by place. */
    record Report(String key, Set<String> orders, List<Hut> huts, Map<String, Integer> levels) {}
    /** Recipes of the game for things that have none here. */
    interface Recipes { List<Recipe> of(List<Hut> huts); }

    private static final int GAME_RECIPES_MAX = 3000;
    private static final long TOUCH_MS = 5 * 60_000;

    private final Core core;
    /** how often numbers that matter to nobody but the builder go out */
    private final long calmMs;
    /** build id → when its order was last seen; Game.t moves less often, not to disturb everyone */
    private final Map<String, Long> seen = new HashMap<>();
    private long told;
    private boolean waiting;

    Follow(Core core, long calmMs) { this.core = core; this.calmMs = calmMs; }

    static String order(int id, String at) { return id + "@" + at; }

    private List<Build> of(String key) { return core.d.builds.stream().filter(b -> b.game != null && key.equals(b.game.key)).toList(); }
    private Build find(String key, Hut h) {
        for (Build b : core.d.builds) if (b.game != null && key.equals(b.game.key) && b.game.order == h.order && h.at.equals(b.game.at)) return b;
        return null;
    }

    /** Recipes of the game for things that have none here. */
    void learn(List<Recipe> offered, List<String> names) {
        if (offered.isEmpty()) return;
        List<Recipe> next = new ArrayList<>(core.d.recipes), all = new ArrayList<>(next);
        Set<String> known = new HashSet<>(core.d.noGame);
        for (Recipe r : next) known.add(key(r.name));
        all.addAll(offered);
        Set<String> used = Crafting.reachable(all, names);
        for (Recipe r : offered) {
            String k = key(r.name);
            if (known.contains(k) || !used.contains(k) || next.size() >= GAME_RECIPES_MAX) continue;
            next.add(r);
            if (Crafting.cycle(next, r.name) != null) { next.remove(next.size() - 1); continue; }
            r.id = Core.id(); r.game = true;
            for (Data.Amount a : r.from) a.name = core.canon(a.name);
            known.add(k);
        }
        if (next.size() == core.d.recipes.size()) return;
        core.undos.values().removeIf(u -> u.recipes != null);
        core.d.recipes = next;
        core.syncOutdated();
    }

    /** The builder's list as it is now. What went to the builder is taken off what the players have gathered. */
    private void list(Build b, List<Thing> items, String heir) {
        List<Goal> goals = new ArrayList<>();
        Map<String, Integer> low = b.game.low == null ? Map.of() : b.game.low;
        for (Thing x : items) {
            Goal old = b.goals.stream().filter(g -> x.item.equals(g.item)).findFirst().orElse(null);
            if (old == null) old = b.goals.stream().filter(g -> items.stream().noneMatch(y -> y.item.equals(g.item)) && key(g.name).equals(key(x.name))).findFirst().orElse(null);
            String name = old != null ? old.name : core.canon(x.name);
            Goal same = goals.stream().filter(g -> key(g.name).equals(key(name))).findFirst().orElse(null);
            if (same != null) { same.qty += x.need; same.have += x.have; continue; } // two things with one name
            Goal g = new Goal();
            g.id = old != null ? old.id : Core.id(); g.item = x.item; g.name = name; g.qty = x.need; g.have = x.have;
            goals.add(g);
        }
        for (Goal g : goals) {
            Goal old = b.goals.stream().filter(o -> o.id.equals(g.id)).findFirst().orElse(null);
            if (old == null || old.ready == 0) continue;
            int was = old.qty - old.have, left = g.qty - g.have;
            g.ready = Math.max(0, Math.min(left, old.ready - Math.max(0, Math.min(was, low.getOrDefault("g:" + g.id, was)) - left)));
            g.made = g.ready;
        }
        // nothing new: the shares stay as they are, and what was just done to them can still be taken back
        boolean same = told(goals).equals(told(b.goals)) && !core.outdated(b);
        if (!same) { core.checkGoals(b, goals); b.goals = goals; }
        Map<String, Integer> want = new HashMap<>();
        for (Qty r : core.breakdown(b, Core.demand(goals)).roots()) want.put(key(r.name()), (int) r.qty());
        Map<String, List<Share>> mine = new HashMap<>();
        if (!same) for (Share i : core.itemsOf(b)) mine.computeIfAbsent(key(i.resource), k -> new ArrayList<>()).add(i);
        mine.forEach((k, its) -> {
            if (core.hasRecipe(b, k)) return; // sync turns these into ready things
            int was = Core.needed(its), gone = Math.min(was, low.getOrDefault(k, was)) - want.getOrDefault(k, 0);
            its.sort(Comparator.comparingInt(Share::got).reversed());
            for (Share i : its) {
                int cut = Math.min(Math.max(0, gone), i.got());
                gone -= cut; i.needed -= cut;
                i.gathered = i.done ? i.needed : i.gathered - cut;
            }
            core.drop(its.stream().filter(i -> i.needed <= 0).toList());
        });
        if (!same) core.sync(b, heir);
        Map<String, Integer> next = new HashMap<>();
        want.forEach((k, v) -> next.put(k, Math.min(v, low.getOrDefault(k, v))));
        for (Goal g : goals) next.put("g:" + g.id, Math.min(g.qty - g.have, low.getOrDefault("g:" + g.id, g.qty - g.have)));
        b.game.low = next;
    }

    private static List<List<Object>> told(List<Goal> goals) { return goals.stream().map(g -> List.<Object>of(g.id, String.valueOf(g.item), g.name, g.qty, g.have, g.ready)).toList(); }

    private void hut(Colony c, Build b, Hut h) {
        // empty: the server has restarted and the builder counts anew; till then the list and the progress stay as they were
        if (!h.items.isEmpty()) { list(b, h.items, b.colonyId.equals(c.id) ? c.owner : ""); b.game.progress = h.progress; }
        if (b.game.end != null) { b.game.end = null; b.off = null; }
        seen.put(b.id, System.currentTimeMillis());
        b.game.hut = h.hut; b.game.level = h.level; b.game.type = h.type;
        b.game.builder = h.builder; b.game.hutLevel = h.hutLevel;
    }

    /** A new build for the order, or null when its list is not known yet or too long. */
    Build start(Colony c, String key, Hut h) {
        if (h.items.isEmpty()) return null;
        Build b = new Build();
        b.id = Core.id(); b.name = h.name; b.created = Core.now(); b.colonyId = c.id; b.members = new ArrayList<>(c.members); b.picks = c.picks;
        b.game = new Data.Game();
        b.game.key = key; b.game.order = h.order; b.game.at = h.at; b.game.t = Core.now();
        try { hut(c, b, h); }
        catch (Core.Refuse e) { core.d.items.removeIf(i -> i.buildId.equals(b.id)); return null; }
        core.d.builds.add(b);
        return b;
    }

    /** Brings the colony's builds up to what its builders do now. add: orders without a build get one. */
    void follow(Colony c, Report r, Recipes recipes, boolean add) {
        long now = System.currentTimeMillis();
        String before = signature(r.key, false), plain = signature(r.key, true);
        if (c.skip != null) {
            List<String> skip = c.skip.stream().filter(r.orders::contains).toList();
            if (skip.size() != c.skip.size()) { c.skip = skip.isEmpty() ? null : skip; core.dirty = true; }
        }
        List<Hut> huts = r.huts.stream().filter(h -> r.orders.contains(order(h.order, h.at))
                && (find(r.key, h) != null || add && !h.items.isEmpty() && (c.skip == null || !c.skip.contains(order(h.order, h.at))))).toList();
        learn(recipes.of(huts), huts.stream().flatMap(h -> h.items.stream()).map(Thing::name).toList());
        for (Hut h : huts) {
            Build b = find(r.key, h);
            if (b == null) { start(c, r.key, h); continue; }
            try { hut(c, b, h); } catch (Core.Refuse e) { continue; }
            if (now - b.game.t > TOUCH_MS || !signature(r.key, false).equals(before)) b.game.t = now;
        }
        for (Build b : of(r.key)) close(b, r, now);
        String after = signature(r.key, false);
        // a working builder changes the numbers every few seconds: what matters to the players goes out at once, the rest now and then
        if (!signature(r.key, true).equals(plain)) { waiting = true; told = 0; }
        else if (!after.equals(before)) waiting = true;
        if (waiting && now - told >= calmMs) { told = now; waiting = false; core.save(); }
    }

    /** Takes away what was once made for these huts: before 0.7.3 the shafts of miners were followed too. */
    void forget(String key, Set<String> huts) {
        List<Build> gone = of(key).stream().filter(b -> huts.contains(b.game.hut)).toList();
        if (gone.isEmpty()) return;
        for (Build b : gone) {
            core.d.items.removeIf(i -> i.buildId.equals(b.id));
            core.dropUndo(b.id);
            seen.remove(b.id);
        }
        core.d.builds.removeAll(gone);
        core.save();
    }

    private void close(Build b, Report r, long now) {
        Data.Game g = b.game;
        if ("done".equals(g.end) || r.orders.contains(order(g.order, g.at))) return;
        Integer level = r.levels.get(g.at);
        boolean known = level != null && ("BUILD".equals(g.type) || "UPGRADE".equals(g.type));
        if (g.end != null) { // the new level of a building may show after its order is gone
            if (known && level >= g.level && now - g.t < TOUCH_MS) { g.end = "done"; g.progress = 100; }
            return;
        }
        boolean built = known ? level >= g.level : g.progress >= 95 || b.goals.stream().allMatch(x -> x.qty <= x.have);
        g.end = built ? "done" : now - seen.getOrDefault(b.id, (long) g.t) < 120_000 ? "cancel" : "gone";
        if (built) g.progress = 100;
        g.t = now;
        b.off = true;
    }

    /** plain: only what is left to bring, without how much of it is already placed. */
    private String signature(String key, boolean plain) {
        List<Build> mine = of(key);
        Set<String> ids = new HashSet<>();
        List<Object> out = new ArrayList<>(List.of(core.d.recipes.size()));
        for (Build b : mine) {
            ids.add(b.id);
            if (!plain) { out.add(b); continue; }
            out.add(b.id + b.off + b.game.end);
            for (Goal g : b.goals) if (g.qty > g.have) out.add(g.name + "|" + (g.qty - g.have) + "|" + g.ready);
        }
        for (Share i : core.d.items) if (ids.contains(i.buildId)) out.add(i);
        return Core.GSON.toJson(out);
    }
}
