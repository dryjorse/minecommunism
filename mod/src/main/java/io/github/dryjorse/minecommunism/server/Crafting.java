package io.github.dryjorse.minecommunism.server;

import java.util.AbstractMap;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Crafting maths, no state: one recipe per thing. The same as shared/crafting.js of the site. */
final class Crafting {
    private Crafting() {}

    private static final long CAP = 1_000_000_000_000L; // keeps absurd chains from overflowing

    record Qty(String name, long qty) {}
    /** out: how many one craft gives */
    record Step(String name, long qty, long made, int out, List<Qty> from) {}
    /** How a thing is made in the game. at: table, stonecutter, furnace, cutter (the architect's). cells: what lies where, row by row, "" is empty; no cells when only the place is known. */
    record Layout(String at, int width, List<String> cells) {}
    record Result(List<Step> steps, List<Qty> roots) {}

    static String key(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT).replace('ё', 'е'); }

    static Map<String, Data.Recipe> index(List<Data.Recipe> recipes) {
        Map<String, Data.Recipe> m = new HashMap<>();
        for (Data.Recipe r : recipes) m.put(key(r.name), r);
        return m;
    }

    /** Names on a loop reachable from `name`, or null. */
    static List<String> cycle(List<Data.Recipe> recipes, String name) { return cycle(index(recipes), name); }
    static List<String> cycle(Map<String, Data.Recipe> by, String name) { return walk(by, new HashSet<>(), new ArrayList<>(), name); }

    /** The recipes of `under` with some of them replaced; for looking up only. */
    static Map<String, Data.Recipe> over(Map<String, Data.Recipe> under, Map<String, Data.Recipe> top) {
        return new AbstractMap<>() {
            @Override public Data.Recipe get(Object k) { Data.Recipe r = top.get(k); return r != null ? r : under.get(k); }
            @Override public boolean containsKey(Object k) { return top.containsKey(k) || under.containsKey(k); }
            @Override public Set<Entry<String, Data.Recipe>> entrySet() { throw new UnsupportedOperationException(); }
        };
    }

    private static List<String> walk(Map<String, Data.Recipe> by, Set<String> done, List<String> path, String n) {
        String k = key(n);
        for (int at = 0; at < path.size(); at++) if (key(path.get(at)).equals(k)) {
            List<String> loop = new ArrayList<>(path.subList(at, path.size()));
            loop.add(n);
            return loop;
        }
        Data.Recipe r = by.get(k);
        if (r == null || done.contains(k)) return null;
        path.add(r.name);
        for (Data.Amount f : r.from) { List<String> c = walk(by, done, path, f.name); if (c != null) return c; }
        path.remove(path.size() - 1);
        done.add(k);
        return null;
    }

    /** Break goals down to things without a recipe. Each thing is handled after everything that uses it, so its whole demand is summed first and rounded up once. */
    static Result breakdown(Map<String, Data.Recipe> by, List<Qty> goals) {
        Map<String, String> names = new HashMap<>();
        List<String> order = new ArrayList<>();
        Map<String, Long> need = new HashMap<>();
        for (Qty g : goals) { visit(by, names, order, g.name); add(need, g.name, g.qty); }
        List<Step> steps = new ArrayList<>();
        List<Qty> roots = new ArrayList<>();
        Collections.reverse(order);
        for (String k : order) {
            Data.Recipe r = by.get(k);
            long qty = need.getOrDefault(k, 0L);
            if (r == null) { roots.add(new Qty(names.get(k), qty)); continue; }
            long crafts = (qty + r.out - 1) / r.out;
            List<Qty> from = new ArrayList<>();
            for (Data.Amount f : r.from) from.add(new Qty(f.name, Math.min(CAP, f.qty * crafts)));
            for (Qty f : from) add(need, f.name, f.qty);
            steps.add(new Step(r.name, qty, crafts * r.out, r.out, from));
        }
        return new Result(steps, roots);
    }
    private static void add(Map<String, Long> need, String n, long q) { need.merge(key(n), q, (a, b) -> Math.min(CAP, a + b)); }
    private static void visit(Map<String, Data.Recipe> by, Map<String, String> names, List<String> order, String n) {
        String k = key(n);
        if (names.containsKey(k)) return;
        Data.Recipe r = by.get(k);
        names.put(k, r == null ? n : r.name);
        if (r != null) for (Data.Amount f : r.from) visit(by, names, order, f.name);
        order.add(k);
    }

    /** Keys of everything that goes into these things, themselves included. */
    static Set<String> reachable(List<Data.Recipe> recipes, Collection<String> names) {
        Map<String, Data.Recipe> by = index(recipes);
        Set<String> seen = new HashSet<>();
        ArrayDeque<String> todo = new ArrayDeque<>();
        for (String n : names) todo.push(key(n));
        while (!todo.isEmpty()) {
            String k = todo.pop();
            Data.Recipe r = by.get(k);
            if (seen.add(k) && r != null) for (Data.Amount f : r.from) todo.push(key(f.name));
        }
        return seen;
    }
}
