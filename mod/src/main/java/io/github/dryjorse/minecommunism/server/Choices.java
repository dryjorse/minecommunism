package io.github.dryjorse.minecommunism.server;

import io.github.dryjorse.minecommunism.server.Core.Refuse;
import io.github.dryjorse.minecommunism.server.Crafting.Qty;
import io.github.dryjorse.minecommunism.server.Data.Amount;
import io.github.dryjorse.minecommunism.server.Data.Build;
import io.github.dryjorse.minecommunism.server.Data.Colony;
import io.github.dryjorse.minecommunism.server.Data.Recipe;
import io.github.dryjorse.minecommunism.server.Data.Share;
import io.github.dryjorse.minecommunism.server.Data.User;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.stream.IntStream;

import static io.github.dryjorse.minecommunism.server.Crafting.key;

/** One thing, several ways to make it: gray dye out of a flower or out of bones and ink. The players choose for each build; what they chose stays in {@link Build#picks}. */
final class Choices {
    /** more: recipes that are lacking for what goes in. swap: the usual recipe with another wood, another stone. */
    record Option(Recipe recipe, List<Recipe> more, boolean swap) {
        String id() {
            TreeSet<String> in = new TreeSet<>();
            for (Amount a : recipe.from) in.add(key(a.name) + "=" + a.qty);
            return recipe.out + "|" + in;
        }
    }
    /** What a player sees of an option. from: of one craft. raw: what is to be gathered for all that is needed.
     *  loses: gathered things that would be of no use any more. busy: somebody else gathers what would change, and this player does not manage the build. */
    record Variant(String id, int out, List<Amount> from, Crafting.Layout layout, boolean now, boolean easy, long need, List<Raw> raw, List<Amount> loses, String busy) {}
    record Raw(String name, long qty, int stock, Hands.Way way) {}

    private final Core core;
    Choices(Core core) { this.core = core; }

    /** All ways the game knows, by a thing's name and the recipes there are; null while it cannot tell. */
    BiFunction<String, Map<String, Recipe>, List<Option>> source = (name, have) -> null;
    /** Who of a colony (its id) makes or brings a thing. */
    BiFunction<String, String, Hands.Way> helper = (colony, name) -> null;

    private record Kept(Map<String, Recipe> by, Map<String, List<Option>> lists) {}
    private final Map<Build, Kept> kept = new WeakHashMap<>();

    /** The ways that differ in what has to be gathered, the present one first; empty when there is nothing to choose. */
    List<Option> list(Build b, String name) {
        String k = key(name);
        Map<String, Recipe> by = core.by(b);
        Recipe now = by.get(k);
        if (now == null || core.d.looks.containsKey(k)) return List.of();
        Kept c = kept.get(b);
        if (c == null || c.by != by) kept.put(b, c = new Kept(by, new HashMap<>()));
        List<Option> known = c.lists.get(k);
        if (known != null) return known;
        List<Option> found = source.apply(now.name, by);
        if (found == null) return List.of();
        List<Option> all = new ArrayList<>(List.of(new Option(now, List.of(), false)));
        Recipe common = core.common(k);
        if (common != null && common != now) all.add(new Option(common, List.of(), false));
        all.addAll(found);
        List<Option> out = new ArrayList<>();
        Set<Set<String>> seen = new HashSet<>();
        for (Option o : all) {
            Map<String, Recipe> with = with(by, o);
            if (Crafting.cycle(with, now.name) != null) continue;
            Set<String> raw = new HashSet<>();
            for (Qty q : Crafting.breakdown(with, List.of(new Qty(now.name, 1))).roots()) raw.add(key(q.name()));
            if (seen.add(raw)) out.add(o);
        }
        out = out.size() < 2 ? List.of() : List.copyOf(out);
        c.lists.put(k, out);
        return out;
    }
    private static Map<String, Recipe> with(Map<String, Recipe> by, Option o) {
        Map<String, Recipe> top = new HashMap<>();
        for (Recipe r : o.more) if (!by.containsKey(key(r.name))) top.put(key(r.name), r);
        top.put(key(o.recipe.name), o.recipe);
        return Crafting.over(by, top);
    }

    private static final double WORKERS = .1; // what the colony gathers itself is hardly any work

    /** The present way, then from the easiest to the hardest. */
    List<Variant> tell(User u, Build b, String name) {
        List<Option> options = list(b, name);
        Crafting.Step step = core.breakdown(b, Core.demand(b.goals)).steps().stream().filter(s -> key(s.name()).equals(key(name))).findFirst().orElse(null);
        if (options.isEmpty() || step == null) throw new Refuse(409, "Выбирать больше не из чего: вещь уже не нужна или рецепт изменился");
        Map<String, Integer> stock = core.stock.getOrDefault(b.colonyId, Map.of());
        List<Variant> out = new ArrayList<>();
        double[] work = new double[options.size()];
        int best = 0;
        for (int i = 0; i < work.length; i++) {
            Option o = options.get(i);
            List<Raw> raw = new ArrayList<>();
            for (Qty q : Crafting.breakdown(with(core.by(b), o), List.of(new Qty(step.name(), step.qty()))).roots()) {
                Raw r = new Raw(q.name(), q.qty(), stock.getOrDefault(key(q.name()), 0), b.colonyId.isEmpty() ? null : helper.apply(b.colonyId, q.name()));
                raw.add(r);
                boolean theirs = r.way != null && (r.way.kind().equals("gather") || r.way.kind().equals("craft"));
                work[i] += Math.max(0, r.qty - r.stock) * Core.weight(r.name) * (theirs ? WORKERS : 1);
            }
            if (work[i] < work[best]) best = i;
            out.add(new Variant(o.id(), o.recipe.out, o.recipe.from, core.layouts.apply(o.recipe), i == 0, false, step.qty(), raw, i == 0 ? List.of() : loses(b, o), i == 0 ? "" : busy(u, b, o)));
        }
        boolean even = false; // nothing to recommend
        for (int i = 0; i < work.length; i++) even |= i != best && work[i] <= work[best];
        Variant v = out.get(best);
        if (!even) out.set(best, new Variant(v.id, v.out, v.from, v.layout, v.now, true, v.need, v.raw, v.loses, v.busy));
        return IntStream.range(0, work.length).boxed().sorted(Comparator.comparingDouble(i -> i == 0 ? -1 : work[i])).map(out::get).toList();
    }

    /** What has to be gathered for the whole build if the option is taken. */
    private Map<String, Long> roots(Build b, Option o) {
        Map<String, Long> m = new HashMap<>();
        for (Qty q : Crafting.breakdown(with(core.by(b), o), Core.demand(b.goals)).roots()) m.put(key(q.name()), q.qty());
        return m;
    }
    private List<Amount> loses(Build b, Option o) {
        Map<String, Long> then = roots(b, o);
        Map<String, Amount> got = new LinkedHashMap<>();
        for (Share i : core.itemsOf(b)) got.computeIfAbsent(key(i.resource), k -> new Amount(i.resource, 0)).qty += i.got();
        List<Amount> out = new ArrayList<>();
        got.forEach((k, a) -> { long over = a.qty - then.getOrDefault(k, 0L); if (over > 0) out.add(new Amount(a.name, (int) over)); });
        return out;
    }
    /** Who else would have to gather something else, "" when the player may choose. */
    private String busy(User u, Build b, Option o) {
        if (core.canManage(u, b)) return "";
        Map<String, Long> then = roots(b, o);
        for (Share i : core.itemsOf(b)) {
            if (i.assignee.isEmpty() || i.assignee.equals(u.id) || then.getOrDefault(key(i.resource), 0L) >= Core.needed(core.shares(b, key(i.resource)))) continue;
            User other = core.user(i.assignee);
            if (other != null) return other.name;
        }
        return "";
    }

    /** Who gathers what there will be less of: what is needed instead is theirs too. "" when it is nobody's or several players'. */
    private String heir(Build b, Option o) {
        Map<String, Long> then = roots(b, o);
        Set<String> who = new HashSet<>();
        for (Share i : core.itemsOf(b)) if (then.getOrDefault(key(i.resource), 0L) < Core.needed(core.shares(b, key(i.resource)))) who.add(i.assignee);
        return who.size() == 1 ? who.iterator().next() : "";
    }

    /** Takes an option in force for the build; returns the word that takes it back. Who manages a colony's build chooses for its later ones as well. */
    String choose(User u, Build b, String name, String id) {
        if (!core.canMark(u, b)) throw new Refuse(403, "Выбирать могут участники постройки");
        Option o = list(b, name).stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow(() -> new Refuse(409, "Варианты изменились, откройте их ещё раз"));
        String busy = busy(u, b, o);
        if (!busy.isEmpty()) throw new Refuse(403, "Это сырьё уже добывает " + busy + ". Сменить рецепт может владелец постройки");
        String heir = heir(b, o);
        Core.Snap s = core.snapshot(b);
        s.by = u.id;
        Map<String, Recipe> before = b.picks;
        b.picks = taken(before, o);
        if (core.tooMuch(b, b.goals)) { b.picks = before; throw new Refuse(400, Core.TOO_MUCH); }
        core.sync(b, heir);
        Colony c = b.isOwn() || !core.canManage(u, b) ? null : core.colony(b.colonyId);
        if (c != null) { s.usual = true; s.was = c.picks; c.picks = taken(c.picks, o); }
        return core.undoable(b, s, true);
    }

    private Map<String, Recipe> taken(Map<String, Recipe> picks, Option o) {
        Map<String, Recipe> m = picks == null ? new LinkedHashMap<>() : new LinkedHashMap<>(picks);
        String k = key(o.recipe.name);
        if (o.recipe == core.common(k)) m.remove(k); else m.put(k, copy(o.recipe, null));
        for (Recipe r : o.more) m.putIfAbsent(key(r.name), copy(r, true));
        // what was needed only for an earlier choice goes
        List<Recipe> all = new ArrayList<>(core.d.recipes);
        all.addAll(m.values());
        Set<String> used = Crafting.reachable(all, m.values().stream().filter(r -> r.game == null).map(r -> r.name).toList());
        m.entrySet().removeIf(e -> e.getValue().game != null && !used.contains(e.getKey()));
        return m.isEmpty() ? null : m;
    }
    private Recipe copy(Recipe r, Boolean game) {
        Recipe c = new Recipe();
        c.id = Core.id(); c.name = r.name; c.out = r.out; c.game = game;
        for (Amount a : r.from) c.from.add(new Amount(core.canon(a.name), a.qty));
        return c;
    }
}
