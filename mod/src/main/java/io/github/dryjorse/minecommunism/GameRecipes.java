package io.github.dryjorse.minecommunism;

import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Recipes of the game, other mods' included, for things the site has no recipe for. */
final class GameRecipes {
    private GameRecipes() {}

    /** The field names are the JSON names. */
    record Part(String name, int qty) {}
    record Recipe(String name, int out, List<Part> from) {}

    private static final int MAX = 600;
    /** Found or dropped by mobs, though the game can also make them out of something else. */
    private static final Set<String> GATHERED = Set.of("andesite", "diorite", "granite", "deepslate", "white_wool", "string", "leather", "slime_ball", "coal", "diamond", "emerald",
            "lapis_lazuli", "redstone", "quartz", "raw_iron", "raw_gold", "raw_copper", "amethyst_shard", "bone", "wheat", "clay_ball", "snowball", "glowstone_dust", "gravel", "sand",
            "red_sand", "dirt", "cobblestone", "netherrack", "nether_wart", "dried_kelp", "honey_bottle", "bamboo", "ice", "sponge", "charcoal", "gunpowder", "ender_pearl");

    /** One way to make a thing: every slot with the items that fit it. */
    private record Way(ResourceLocation id, int kind, int out, List<Item[]> slots) {}

    private static Level level;
    private static int size;
    private static final Map<Item, List<Way>> WAYS = new HashMap<>();
    /** how many decorated blocks (Domum Ornamentum) the architect's cutter gives for one of each material */
    private static final Map<ResourceLocation, Integer> CUTTER = new HashMap<>();

    private static String path(Item i) { return BuiltInRegistries.ITEM.getKey(i).getPath(); }

    private static void load(Level now) {
        var all = now.getRecipeManager().getRecipes();
        if (now == level && all.size() == size) return;
        level = now; size = all.size();
        WAYS.clear(); CUTTER.clear();
        boolean domum = ModList.get().isLoaded("domum_ornamentum");
        for (var r : all) {
            if (domum && Domum.take(r)) continue;
            int kind = r.getType() == RecipeType.CRAFTING ? 0 : r.getType() == RecipeType.STONECUTTING ? 1 : r.getType() == RecipeType.SMELTING ? 2 : -1;
            if (kind < 0 || r.isSpecial()) continue;
            ItemStack out = r.getResultItem(now.registryAccess());
            if (out.isEmpty() || out.hasTag()) continue;
            List<Item[]> slots = new ArrayList<>();
            boolean ok = true;
            for (Ingredient g : r.getIngredients()) {
                if (g.isEmpty()) continue;
                Item[] fit = Arrays.stream(g.getItems()).map(ItemStack::getItem).filter(i -> i != Items.AIR && i != Items.BARRIER).distinct().toArray(Item[]::new);
                if (fit.length == 0) ok = false;
                slots.add(fit);
            }
            if (ok && !slots.isEmpty()) WAYS.computeIfAbsent(out.getItem(), k -> new ArrayList<>()).add(new Way(r.getId(), kind, out.getCount(), slots));
        }
    }

    /** Touched only with Domum Ornamentum installed. */
    private static final class Domum {
        static boolean take(Object r) {
            if (!(r instanceof ArchitectsCutterRecipe a)) return false;
            if (a.getBlockName() != null) CUTTER.merge(a.getBlockName(), a.getCount(), Math::max);
            return true;
        }
    }

    /** The materials of a decorated block, or an empty list. */
    static List<Item> materials(ItemStack s) {
        CompoundTag t = s.getTag() == null ? null : s.getTag().getCompound("textureData");
        if (t == null || t.isEmpty()) return List.of();
        List<Item> out = new ArrayList<>();
        for (String k : new java.util.TreeSet<>(t.getAllKeys())) {
            ResourceLocation id = ResourceLocation.tryParse(t.getString(k));
            Item i = id == null ? Items.AIR : BuiltInRegistries.BLOCK.get(id).asItem();
            if (i != Items.AIR) out.add(i);
        }
        return out;
    }

    /** Recipes missing on the site for these things and everything that goes into them. */
    static List<Recipe> forThings(List<ItemStack> things, List<Model.Recipe> site, Level now) {
        load(now);
        Map<String, Recipe> out = new LinkedHashMap<>();
        Map<String, Model.Recipe> have = new HashMap<>();
        for (Model.Recipe r : site) have.put(Names.key(r.name), r);
        Set<Item> done = new HashSet<>();
        for (ItemStack s : things) {
            List<Item> parts = materials(s);
            if (parts.isEmpty()) { expand(s.getItem(), site, have, out, done, new HashSet<>()); continue; }
            Integer count = CUTTER.get(BuiltInRegistries.ITEM.getKey(s.getItem()));
            String name = Names.of(s, site);
            if (count == null) continue; // stays whole
            if (!have.containsKey(Names.key(name))) add(out, name, Math.max(count, parts.size()), parts, site);
            for (Item i : parts) expand(i, site, have, out, done, new HashSet<>());
        }
        return List.copyOf(out.values());
    }

    private static void add(Map<String, Recipe> out, String name, int count, List<Item> from, List<Model.Recipe> site) {
        Map<String, Integer> sum = new LinkedHashMap<>();
        for (Item i : from) sum.merge(Names.of(new ItemStack(i), site), 1, Integer::sum);
        if (out.size() >= MAX || sum.keySet().stream().anyMatch(n -> Names.key(n).equals(Names.key(name)))) return;
        out.putIfAbsent(Names.key(name), new Recipe(name, count, sum.entrySet().stream().map(e -> new Part(e.getKey(), e.getValue())).toList()));
    }

    /** `above`: what this is being made for, so nothing is made out of itself. */
    private static void expand(Item i, List<Model.Recipe> site, Map<String, Model.Recipe> have, Map<String, Recipe> out, Set<Item> done, Set<Item> above) {
        if (!done.add(i)) return;
        above.add(i);
        String name = Names.of(new ItemStack(i), site);
        Model.Recipe known = have.get(Names.key(name));
        List<Item> next = new ArrayList<>();
        if (known != null) for (Model.Amount a : known.from) { Item x = Names.exact(a.name); if (x != null) next.add(x); }
        else {
            List<Item> best = null;
            Way way = null;
            for (Way w : gathered(i) ? List.<Way>of() : WAYS.getOrDefault(i, List.of())) {
                List<Item> parts = pick(w, i, site, above);
                if (parts != null && (way == null || compare(i, w, parts, way, best) < 0)) { way = w; best = parts; }
            }
            if (way != null) { add(out, name, way.out, best, site); next.addAll(new HashSet<>(best)); }
        }
        for (Item x : next) expand(x, site, have, out, done, above);
        above.remove(i);
    }

    private static boolean gathered(Item i) { return "minecraft".equals(BuiltInRegistries.ITEM.getKey(i).getNamespace()) && GATHERED.contains(path(i)); }

    /** What to put in: of the things that fit a slot, one the site knows, then the first. Null when this way is no use. */
    private static List<Item> pick(Way w, Item made, List<Model.Recipe> site, Set<Item> above) {
        List<Item> out = new ArrayList<>();
        for (Item[] fit : w.slots) {
            Item best = null;
            for (Item i : fit) {
                if (above.contains(i)) continue;
                if (Names.isKnown(i, site)) { best = i; break; }
                if (best == null) best = i;
            }
            if (best == null) return null;
            out.add(best);
        }
        String p = path(made), first = path(out.get(0));
        if (w.kind == 2 && (first.endsWith("_ore") || new ItemStack(out.get(0)).isDamageableItem())) return null;
        if (p.endsWith("_ingot") && w.kind == 0 && new HashSet<>(out).size() == 1) return null; // out of nuggets or a block
        // unpacking: a thing out of the block that is itself made of it
        if (out.size() == 1 && w.kind == 0 && !p.endsWith("_nugget"))
            for (Way back : WAYS.getOrDefault(out.get(0), List.of()))
                if (back.kind == 0 && back.slots.size() >= 4 && back.slots.stream().allMatch(s -> Arrays.asList(s).contains(made))) return null;
        return out;
    }

    /** Simplest first: the crafting table, then few different things, then few pieces. */
    private static int compare(Item i, Way a, List<Item> pa, Way b, List<Item> pb) {
        if (path(i).endsWith("_ingot")) { // smelted from raw metal
            int x = Boolean.compare(path(pb.get(0)).startsWith("raw_"), path(pa.get(0)).startsWith("raw_"));
            if (x != 0) return x;
        }
        int c = Integer.compare(a.kind, b.kind);
        if (c == 0) c = Boolean.compare(!own(i, a), !own(i, b));
        if (c == 0) c = Integer.compare(new HashSet<>(pa).size(), new HashSet<>(pb).size());
        if (c == 0) c = Double.compare((double) pa.size() / a.out, (double) pb.size() / b.out);
        return c == 0 ? a.id.compareTo(b.id) : c;
    }
    private static boolean own(Item i, Way w) { return w.id.getNamespace().equals(BuiltInRegistries.ITEM.getKey(i).getNamespace()); }
}
