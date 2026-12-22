package io.github.dryjorse.minecommunism;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.TypeAdapter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Reads a neural network's answer with the list of things, the same way as src/lib/importList.ts on the site. */
final class ListImport {
    private ListImport() {}

    static final int MAX_ROWS = 200;
    /** JsonParser would take “name” in curly quotes as a bare word */
    private static final TypeAdapter<JsonElement> STRICT = new Gson().getAdapter(JsonElement.class);
    private static final Pattern NUMBER = Pattern.compile("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?");

    static final class Row {
        final String name;
        int qty;
        boolean unsure;
        Row(String name, int qty, boolean unsure) { this.name = name; this.qty = qty; this.unsure = unsure; }
    }
    /** either an error or the rows */
    record Parsed(String error, String build, List<Row> rows) {}
    private static Parsed error(String s) { return new Parsed(s, "", List.of()); }

    private static String cut(String s, char open, char close) {
        int a = s.indexOf(open), b = s.lastIndexOf(close);
        return a >= 0 && b > a ? s.substring(a, b + 1) : "";
    }

    private static JsonElement json(String text) {
        String t = text.replaceAll("[“”„«»]", "\"").replace('\u00a0', ' ');
        // as is first: the quote fix could break names that contain such quotes
        for (String s : List.of(text, t)) for (String part : List.of(s, cut(s, '{', '}'), cut(s, '[', ']'))) {
            for (String v : List.of(part, part.replaceAll(",(\\s*[}\\]])", "$1"))) {
                try {
                    JsonElement e = STRICT.fromJson(v);
                    if (e != null && (e.isJsonObject() || e.isJsonArray())) return e;
                } catch (IOException | JsonParseException | IllegalStateException ignored) { /* try the next reading */ }
            }
        }
        return null;
    }

    private static String string(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }
    private static String cutTo(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }

    /** Rows with a bad number stay with quantity 0, to be fixed by hand. */
    static Parsed parse(String text) {
        JsonElement v = json(text);
        if (v == null) return error(text.contains("{") || text.contains("[")
                ? "Ответ не читается: похоже, он скопирован не до конца. Скопируйте его целиком."
                : "В буфере нет списка в нужном формате. Скопируйте ответ нейросети целиком.");
        JsonElement items = v.isJsonArray() ? v : v.getAsJsonObject().get("items");
        if (items == null || !items.isJsonArray()) return error("В ответе нет списка «items». Отправьте нейросети промпт ещё раз.");
        Map<String, Row> rows = new LinkedHashMap<>();
        for (JsonElement e : (JsonArray) items) {
            if (!e.isJsonObject()) continue;
            JsonObject x = e.getAsJsonObject();
            String name = string(x, "name");
            name = name == null ? "" : cutTo(name.strip(), 60);
            if (name.isEmpty()) continue;
            JsonElement q = x.get("qty");
            String raw = q != null && q.isJsonPrimitive() ? q.getAsString().replaceAll("[\\s\u00a0\u202f]", "") : "";
            double n = NUMBER.matcher(raw).matches() ? Double.parseDouble(raw) : 0;
            int qty = n > 0 && n <= 1e7 ? (int) Math.ceil(n) : 0;
            JsonElement u = x.get("unsure");
            boolean unsure = qty == 0 || u != null && u.isJsonPrimitive() && u.getAsString().equals("true");
            Row same = rows.get(Names.key(name));
            if (same == null) rows.put(Names.key(name), new Row(name, qty, unsure));
            else { same.qty += qty; same.unsure |= unsure; }
        }
        if (rows.isEmpty()) return error("Список пуст: в нём нет ни одного предмета.");
        if (rows.size() > MAX_ROWS) return error("В списке " + rows.size() + " строк, а можно до " + MAX_ROWS + ". Разделите его на части.");
        String build = v.isJsonObject() ? string(v.getAsJsonObject(), "build") : null;
        return new Parsed(null, build == null ? "" : cutTo(build.strip(), 80), new ArrayList<>(rows.values()));
    }
}
