package io.github.dryjorse.minecommunism;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.dryjorse.minecommunism.server.Titles;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.TagParser;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/** Names on the checklist are plain Russian words. Here they get colours and the game's items. */
final class Names {
    private Names() {}

    private static final Map<String, Integer> COLORS = new LinkedHashMap<>();
    private static final List<String> PRESETS = new ArrayList<>();
    private static Map<String, Item> items;
    private static final Map<String, ItemStack> FOUND = new HashMap<>(), LOOKS = new HashMap<>();

    static String key(String s) { return s.trim().toLowerCase(Locale.ROOT).replace('ё', 'е'); }

    /** The game's item for a name, or an empty stack. The Russian names are used whatever language the game is in. */
    static ItemStack item(String name) {
        String look = Store.get().look(name);
        if (look != null) {
            ItemStack s = LOOKS.computeIfAbsent(look, k -> {
                try { return ItemStack.of(TagParser.parseTag(k)); } catch (CommandSyntaxException | RuntimeException e) { MineCommunism.LOG.warn("Cannot read {}: {}", k, e.toString()); return ItemStack.EMPTY; }
            });
            if (!s.isEmpty()) return s;
        }
        return FOUND.computeIfAbsent(key(name), k -> {
            if (items == null) items = loadItems();
            Item i = items.get(k);
            if (i == null) i = Titles.bySuffix(k);
            if (i == null) { // «Земля (временные блоки)» → «Земля»
                String best = "";
                for (String n : items.keySet()) if (n.length() > best.length() && k.startsWith(n + " (")) best = n;
                i = items.get(best);
            }
            return i == null ? ItemStack.EMPTY : new ItemStack(i);
        });
    }

    /** The game's Russian names, whatever language it is in: translation key → name. */
    private static Map<String, String> language() {
        Map<String, String> lang = new HashMap<>();
        var rm = Minecraft.getInstance().getResourceManager();
        for (String ns : rm.getNamespaces()) {
            for (Resource r : rm.getResourceStack(new ResourceLocation(ns, "lang/ru_ru.json"))) {
                try (Reader in = new InputStreamReader(r.open(), StandardCharsets.UTF_8)) {
                    JsonObject o = JsonParser.parseReader(in).getAsJsonObject();
                    for (var e : o.entrySet()) if (e.getValue().isJsonPrimitive()) lang.put(e.getKey(), e.getValue().getAsString());
                } catch (Exception e) {
                    MineCommunism.LOG.warn("Cannot read ru_ru of {}: {}", ns, e.toString());
                }
            }
        }
        return lang;
    }
    private static Map<String, Item> loadItems() { return Titles.index(language(), TITLES); }

    /** Names of everything the game has, for a server that has none in Russian; "" where there is no Russian name. */
    static Map<String, String> forServer() {
        Map<String, String> lang = language(), out = new HashMap<>();
        for (Item i : BuiltInRegistries.ITEM) out.put(i.getDescriptionId(), lang.getOrDefault(i.getDescriptionId(), ""));
        for (var b : BuiltInRegistries.BLOCK) out.put(b.getDescriptionId(), lang.getOrDefault(b.getDescriptionId(), ""));
        return out;
    }

    private static final Map<Item, String> TITLES = new HashMap<>();

    /** Every name the checklist knows: raw resources, crafted things and their ingredients. */
    static List<String> known(List<Model.Recipe> recipes) {
        if (COLORS.isEmpty()) loadColors();
        Set<String> out = new TreeSet<>(Collator.getInstance(Locale.forLanguageTag("ru")));
        out.addAll(PRESETS);
        for (Model.Recipe r : recipes) { out.add(r.name); for (Model.Amount a : r.from) out.add(a.name); }
        return List.copyOf(out);
    }

    /** The names above, then the game's other items, for hints while typing. */
    static List<String> hints(Collection<String> known) {
        List<String> out = new ArrayList<>(known);
        Set<Item> have = new HashSet<>();
        for (String n : known) have.add(item(n).getItem());
        TITLES.entrySet().stream().filter(e -> !have.contains(e.getKey())).map(Map.Entry::getValue).distinct().sorted().forEach(out::add);
        return out;
    }

    /** The coloured block shown for things without a picture. */
    static int color(String name) {
        if (COLORS.isEmpty()) loadColors();
        String s = name.trim().toLowerCase(Locale.ROOT), best = "";
        Integer exact = COLORS.get(s);
        if (exact != null) return exact;
        for (String n : COLORS.keySet()) if (n.length() > best.length() && s.startsWith(n)) best = n;
        return best.isEmpty() ? hsl(hue(name), .42f, .52f) : COLORS.get(best);
    }

    private static void loadColors() {
        COLORS.put("\0", 0);
        try (Reader in = new InputStreamReader(Names.class.getResourceAsStream("/assets/minecommunism/resources.json"), StandardCharsets.UTF_8)) {
            for (JsonElement e : JsonParser.parseReader(in).getAsJsonArray()) {
                JsonArray r = e.getAsJsonArray();
                PRESETS.add(r.get(0).getAsString());
                COLORS.put(r.get(0).getAsString().toLowerCase(Locale.ROOT), hex(r.get(1).getAsString()));
            }
        } catch (Exception e) {
            MineCommunism.LOG.warn("Cannot read colours: {}", e.toString());
        }
    }

    static int hex(String s) {
        try { return 0xFF000000 | Integer.parseInt(s.substring(1), 16); } catch (RuntimeException e) { return 0xFF5B8C32; }
    }

    static int player(String name) { return hsl(hue(name), .55f, .42f); }

    private static int hue(String s) {
        int h = 0;
        for (int i = 0; i < s.length(); i++) h = (h * 31 + s.charAt(i)) % 360;
        return h;
    }

    private static int hsl(int h, float s, float l) {
        float c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs(h / 60f % 2 - 1)), m = l - c / 2;
        float[] v = switch (h / 60) {
            case 0 -> new float[]{c, x, 0};
            case 1 -> new float[]{x, c, 0};
            case 2 -> new float[]{0, c, x};
            case 3 -> new float[]{0, x, c};
            case 4 -> new float[]{x, 0, c};
            default -> new float[]{c, 0, x};
        };
        return 0xFF000000 | Math.round((v[0] + m) * 255) << 16 | Math.round((v[1] + m) * 255) << 8 | Math.round((v[2] + m) * 255);
    }
}
