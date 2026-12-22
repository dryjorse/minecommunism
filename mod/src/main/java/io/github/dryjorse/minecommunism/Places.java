package io.github.dryjorse.minecommunism;

import com.google.gson.Gson;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** Where things are gathered, in the order a player goes for them. The rules and the list are the site's: src/lib/places.ts, shared/places.json. */
final class Places {
    private Places() {}

    static final class Place { String id = "", name = "", hint = ""; List<List<String>> words = List.of(); String title() { return hint.isEmpty() ? name : name + ", " + hint; } }
    /** place, and the order inside it */
    record At(int place, int order) {}
    record Part<T>(Place place, List<T> list) {}

    private static Place[] all;
    private static final Map<String, At> FOUND = new HashMap<>();

    static Place[] all() {
        if (all == null) try (Reader in = new InputStreamReader(Places.class.getResourceAsStream("/assets/minecommunism/places.json"), StandardCharsets.UTF_8)) {
            all = new Gson().fromJson(in, Place[].class);
        } catch (Exception e) {
            all = new Place[]{new Place()};
        }
        return all;
    }

    private static String key(String s) { return s.trim().toLowerCase(Locale.ROOT).replace('ё', 'е'); }

    /** A word matches at the start of any word of the name ("=" in front: only the whole name). The longest match wins, then the later place. */
    private static At find(String k) {
        At best = new At(all().length - 1, 0);
        int len = 0;
        for (int a = 0; a < all().length; a++) for (int b = 0; b < all()[a].words.size(); b++) for (String w : all()[a].words.get(b)) {
            boolean whole = w.startsWith("=");
            int l = whole ? 99 : w.length();
            if (l >= len && (whole ? k.equals(w.substring(1)) : (" " + k).contains(" " + w))) { best = new At(a, b); len = l; }
        }
        return best;
    }

    static At of(String name, Map<String, String> chosen) {
        String k = key(name);
        At auto = FOUND.computeIfAbsent(k, x -> find(x.replaceAll("[()«»\",/]", " ")));
        String id = chosen == null ? null : chosen.get(k);
        if (id != null) for (int a = 0; a < all().length; a++) if (all()[a].id.equals(id)) return a == auto.place ? auto : new At(a, 1000);
        return auto;
    }

    /** Lists split by place, in gathering order; empty places are left out. */
    static <T> List<Part<T>> split(List<T> list, Function<T, String> name, Map<String, String> chosen) {
        Collator ru = Collator.getInstance(Locale.forLanguageTag("ru"));
        List<T> sorted = new ArrayList<>(list);
        sorted.sort((x, y) -> {
            At a = of(name.apply(x), chosen), b = of(name.apply(y), chosen);
            return a.place != b.place ? a.place - b.place : a.order != b.order ? a.order - b.order : ru.compare(name.apply(x), name.apply(y));
        });
        List<Part<T>> out = new ArrayList<>();
        for (T x : sorted) {
            Place p = all()[of(name.apply(x), chosen).place];
            if (out.isEmpty() || out.get(out.size() - 1).place != p) out.add(new Part<>(p, new ArrayList<>()));
            out.get(out.size() - 1).list.add(x);
        }
        return out;
    }
}
