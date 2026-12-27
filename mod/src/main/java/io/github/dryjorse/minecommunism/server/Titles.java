package io.github.dryjorse.minecommunism.server;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.ModList;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Russian names of the game's things on the server. The game's server has only English ones, so the names of Minecraft itself
 * come once from an operator's game; other mods carry theirs in their files.
 */
public final class Titles {
    /** Names the checklist spells differently from the game. */
    private static final String[] ALIAS = {
        "дубовые бревна", "oak_log", "факелы", "torch", "железные слитки", "iron_ingot", "медные слитки", "copper_ingot",
        "золотые слитки", "gold_ingot", "редстоун", "redstone", "кварц", "quartz", "изумруды", "emerald", "алмазы", "diamond",
        "незерит", "netherite_ingot", "палки", "stick", "дубовые плиты", "oak_slab", "дубовые ступени", "oak_stairs",
        "приставная лестница", "ladder", "компостер", "composter", "кровать", "red_bed",
        "плиты из каменных кирпичей", "stone_brick_slab", "ступени из каменных кирпичей", "stone_brick_stairs",
        "булыжниковые плиты", "cobblestone_slab", "булыжниковые ступени", "cobblestone_stairs", "булыжниковая ограда", "cobblestone_wall",
        "кирпич (предмет)", "brick", "глиняный шарик", "clay_ball", "железные самородки", "iron_nugget",
        "повторитель", "repeater", "компаратор", "comparator", "слизь", "slime_ball", "стол зачарования", "enchanting_table",
    };

    /** Key of a name → the game's item; fills `titles` with the names themselves. */
    public static Map<String, Item> index(Map<String, String> lang, Map<Item, String> titles) {
        Map<String, Item> out = new HashMap<>();
        for (Item i : BuiltInRegistries.ITEM) {
            String n = lang.get(i.getDescriptionId());
            if (n == null || n.isBlank() || i == Items.AIR) continue;
            titles.put(i, n);
            // the game itself wins over other mods' things with the same name
            if (own(BuiltInRegistries.ITEM.getKey(i))) out.put(Crafting.key(n), i); else out.putIfAbsent(Crafting.key(n), i);
        }
        // names put together from others («Кирпич Extra») and things without a Russian name
        for (Item i : BuiltInRegistries.ITEM) {
            if (titles.containsKey(i) || i == Items.AIR) continue;
            String n;
            try { n = text(new ItemStack(i).getHoverName(), lang).trim(); } catch (RuntimeException e) { continue; }
            if (n.isEmpty()) continue;
            titles.put(i, n);
            out.putIfAbsent(Crafting.key(n), i);
        }
        for (int k = 0; k < ALIAS.length; k += 2) out.put(ALIAS[k], BuiltInRegistries.ITEM.get(new ResourceLocation(ALIAS[k + 1])));
        return out;
    }
    private static boolean own(ResourceLocation id) { return id.getNamespace().equals("minecraft"); }

    private final Core core;
    private final Map<String, String> brought = new HashMap<>(), lang = new HashMap<>();
    private final Map<Item, String> titles = new HashMap<>();
    private Map<String, Item> items = Map.of();
    private List<Data.Recipe> calledBy;
    private final Map<Item, String> called = new HashMap<>();

    private Object edition = new Object();

    Titles(Core core) { this.core = core; }

    /** another object each time the names have changed */
    Object edition() { return edition; }

    /** names: translation key → Russian name, "" where there is none. */
    void bring(Map<String, String> names) {
        brought.putAll(names);
        lang.clear(); titles.clear(); calledBy = null; edition = new Object();
        for (var mod : ModList.get().getMods()) {
            Path f = mod.getOwningFile().getFile().findResource("assets", mod.getModId(), "lang", "ru_ru.json");
            if (Files.exists(f)) try {
                JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
                for (var e : o.entrySet()) if (e.getValue().isJsonPrimitive()) lang.put(e.getKey(), e.getValue().getAsString());
            } catch (Exception e) { MineCommunism.LOG.warn("Cannot read {}: {}", f, e.toString()); }
        }
        brought.forEach((k, v) -> { if (!v.isBlank()) lang.put(k, v); });
        items = index(lang, titles);
    }
    Map<String, String> brought() { return brought; }
    boolean ready() { return !brought.isEmpty(); }
    /** Things have come with a new mod or a new version, or there are no names at all yet. */
    boolean wanting() { for (Item i : BuiltInRegistries.ITEM) if (!brought.containsKey(i.getDescriptionId())) return true; return false; }

    /** The item with exactly this name, or null. */
    Item exact(String name) { return items.get(Crafting.key(name)); }

    /** «Панель (domum_ornamentum:panel)», «Камень (stone)»: things of one name are told apart by their id. */
    public static Item bySuffix(String name) {
        int at = name.lastIndexOf(" (");
        ResourceLocation id = at < 0 || !name.endsWith(")") ? null : ResourceLocation.tryParse(name.substring(at + 2, name.length() - 1));
        Item i = id == null ? Items.AIR : BuiltInRegistries.ITEM.get(id);
        return i == Items.AIR ? null : i;
    }
    /** The item behind a name of the checklist, or null. */
    Item find(String name) { Item i = exact(name); return i != null ? i : bySuffix(name); }

    /** What the checklist calls the game's items: its own resources first, then names from recipes. */
    private Map<Item, String> called() {
        if (calledBy == core.d.recipes) return called;
        calledBy = core.d.recipes;
        called.clear();
        for (String n : Core.presets()) put(n);
        for (Data.Recipe r : calledBy) { put(r.name); for (Data.Amount a : r.from) put(a.name); }
        return called;
    }
    private void put(String name) { Item i = exact(name); if (i != null) called.putIfAbsent(i, name); }
    boolean isKnown(Item i) { return called().containsKey(i); }

    private static final int LONGEST = 60;

    /** Our name for a thing of the game. Different things get different names. */
    String of(ItemStack s) {
        List<Item> parts = GameRecipes.materials(s);
        if (!parts.isEmpty()) { // a decorated block: «Framed Дубовые доски (Камень + Дубовые доски)»
            StringBuilder b = new StringBuilder(text(s.getHoverName()).trim());
            for (int k = 0; k < parts.size(); k++) b.append(k == 0 ? " (" : " + ").append(of(parts.get(k)));
            return cut(b.append(')').toString(), id(s));
        }
        return of(s.getItem());
    }
    String of(Item i) {
        String known = called().get(i);
        if (known != null) return known;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(i);
        String t = titles.get(i);
        if (t == null) t = text(new ItemStack(i).getHoverName()).trim();
        Item same = exact(t);
        if (t.isEmpty()) t = id.toString();
        else if (same != null && same != i) t += " (" + (own(id) ? id.getPath() : id) + ")";
        return cut(t, id.toString());
    }
    private static String cut(String s, String id) { return s.length() <= LONGEST ? s : s.substring(0, LONGEST - 6).trim() + " " + String.format("%05x", id.hashCode() & 0xFFFFF); }

    /** Tells things apart whatever language the game is in. */
    static String id(ItemStack s) {
        String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
        return s.hasTag() && !s.isDamageableItem() ? id + "#" + Integer.toHexString(s.getTag().toString().hashCode()) : id;
    }

    private static final Pattern HOLE = Pattern.compile("%(?:(\\d+)\\$)?([a-zA-Z%])");

    /** The text in Russian, whatever language the server speaks. */
    String text(Component c) { return text(c, lang); }
    private static String text(Component c, Map<String, String> lang) {
        StringBuilder out = new StringBuilder();
        if (c.getContents() instanceof TranslatableContents t) {
            String form = lang.get(t.getKey());
            if (form == null) form = Language.getInstance().getOrDefault(t.getKey(), t.getFallback() == null ? t.getKey() : t.getFallback());
            Matcher m = HOLE.matcher(form);
            int next = 0;
            while (m.find()) {
                String put = "%";
                if (!m.group(2).equals("%")) {
                    int k = m.group(1) == null ? next++ : Integer.parseInt(m.group(1)) - 1;
                    Object a = k >= 0 && k < t.getArgs().length ? t.getArgs()[k] : "";
                    put = a instanceof Component x ? text(x, lang) : String.valueOf(a);
                }
                m.appendReplacement(out, Matcher.quoteReplacement(put));
            }
            m.appendTail(out);
        } else out.append(c.plainCopy().getString());
        for (Component x : c.getSiblings()) out.append(text(x, lang));
        return out.toString();
    }
}
