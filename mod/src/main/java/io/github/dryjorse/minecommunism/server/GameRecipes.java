package io.github.dryjorse.minecommunism.server;

import com.ldtteam.domumornamentum.recipe.architectscutter.ArchitectsCutterRecipe;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.crafting.IShapedRecipe;
import net.minecraftforge.fml.ModList;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Recipes of the game, other mods' included, for things the checklist has no recipe for. */
final class GameRecipes {
    private final Core core;
    private final Titles titles;
    GameRecipes(Core core, Titles titles) { this.core = core; this.titles = titles; }

    private static final int MAX = 600;
    /** Found or dropped by mobs, though the game can also make them out of something else. */
    private static final Set<String> GATHERED = Set.of("andesite", "diorite", "granite", "deepslate", "white_wool", "string", "leather", "slime_ball", "coal", "diamond", "emerald",
            "lapis_lazuli", "redstone", "quartz", "raw_iron", "raw_gold", "raw_copper", "amethyst_shard", "bone", "wheat", "clay_ball", "snowball", "glowstone_dust", "gravel", "sand",
            "red_sand", "dirt", "cobblestone", "netherrack", "nether_wart", "dried_kelp", "honey_bottle", "bamboo", "ice", "sponge", "charcoal", "gunpowder", "ender_pearl");

    /** One way to make a thing: every slot with the items that fit it. cells: the slots as they lie, width in a row, -1 is empty. */
    private record Way(ResourceLocation id, int kind, int out, List<Item[]> slots, int width, int[] cells) {}
    private static final String[] AT = {"table", "stonecutter", "furnace"};

    private RecipeManager level;
    private int size;
    private final Map<Item, List<Way>> ways = new HashMap<>();
    /** how many decorated blocks (Domum Ornamentum) the architect's cutter gives for one of each material */
    private final Map<ResourceLocation, Integer> cutter = new HashMap<>();

    private static String path(Item i) { return BuiltInRegistries.ITEM.getKey(i).getPath(); }

    private void load(Level now) {
        var all = now.getRecipeManager().getRecipes();
        if (now.getRecipeManager() == level && all.size() == size) return;
        level = now.getRecipeManager(); size = all.size();
        ways.clear(); cutter.clear(); layouts.clear();
        boolean domum = ModList.get().isLoaded("domum_ornamentum");
        for (var r : all) {
            if (domum && Domum.take(r, cutter)) continue;
            int kind = r.getType() == RecipeType.CRAFTING ? 0 : r.getType() == RecipeType.STONECUTTING ? 1 : r.getType() == RecipeType.SMELTING ? 2 : -1;
            if (kind < 0 || r.isSpecial()) continue;
            ItemStack out = r.getResultItem(now.registryAccess());
            if (out.isEmpty() || out.hasTag()) continue;
            List<Item[]> slots = new ArrayList<>();
            List<Integer> cells = new ArrayList<>();
            boolean ok = true;
            for (Ingredient g : r.getIngredients()) {
                cells.add(g.isEmpty() ? -1 : slots.size());
                if (g.isEmpty()) continue;
                Item[] fit = Arrays.stream(g.getItems()).map(ItemStack::getItem).filter(i -> i != Items.AIR && i != Items.BARRIER).distinct().toArray(Item[]::new);
                if (fit.length == 0) ok = false;
                slots.add(fit);
            }
            if (ok && !slots.isEmpty()) ways.computeIfAbsent(out.getItem(), k -> new ArrayList<>()).add(new Way(r.getId(), kind, out.getCount(), slots,
                    r instanceof IShapedRecipe<?> s ? s.getRecipeWidth() : slots.size() == 1 ? 1 : slots.size() <= 4 ? 2 : 3, cells.stream().mapToInt(c -> c).toArray()));
        }
    }

    /** by recipe; a changed one is another object */
    private final Map<Data.Recipe, Crafting.Layout> layouts = new IdentityHashMap<>();
    private Object named;

    /** How the game makes what this recipe says, or null when it does not make it so. */
    Crafting.Layout layout(Data.Recipe r, Level now) {
        if (!titles.ready()) return null;
        if (core.d.looks.containsKey(Crafting.key(r.name))) return new Crafting.Layout("cutter", 0, List.of());
        load(now);
        if (named != titles.edition() || layouts.size() > 2 * MAX_KEPT) { named = titles.edition(); layouts.clear(); }
        if (!layouts.containsKey(r)) layouts.put(r, lay(r));
        return layouts.get(r);
    }
    private static final int MAX_KEPT = 5000;

    private Crafting.Layout lay(Data.Recipe r) {
        Item made = titles.find(r.name);
        Map<Item, Integer> left = new LinkedHashMap<>();
        Map<Item, String> names = new HashMap<>();
        for (Data.Amount a : r.from) {
            Item i = titles.find(a.name);
            if (i == null) return null;
            left.merge(i, a.qty, Integer::sum); names.put(i, a.name);
        }
        int pieces = left.values().stream().mapToInt(n -> n).sum();
        Way best = null;
        Item[] put = null;
        for (Way w : made == null ? List.<Way>of() : ways.getOrDefault(made, List.of())) {
            if (w.out != r.out || w.slots.size() != pieces || best != null && (best.kind < w.kind || best.kind == w.kind && best.id.compareTo(w.id) <= 0)) continue;
            Item[] in = new Item[pieces];
            if (fill(w, 0, new LinkedHashMap<>(left), in)) { best = w; put = in; }
        }
        if (best == null) return null;
        List<String> cells = new ArrayList<>();
        for (int c : best.cells) cells.add(c < 0 ? "" : names.get(put[c]));
        return new Crafting.Layout(AT[best.kind], best.width, cells);
    }
    /** Puts what the recipe takes into the slots, each where it fits. */
    private static boolean fill(Way w, int at, Map<Item, Integer> left, Item[] put) {
        if (at == put.length) return true;
        for (var e : left.entrySet()) {
            if (e.getValue() == 0 || !Arrays.asList(w.slots.get(at)).contains(e.getKey())) continue;
            put[at] = e.getKey();
            e.setValue(e.getValue() - 1);
            if (fill(w, at + 1, left, put)) return true;
            e.setValue(e.getValue() + 1);
        }
        return false;
    }

    /** Touched only with Domum Ornamentum installed. */
    private static final class Domum {
        static boolean take(Object r, Map<ResourceLocation, Integer> cutter) {
            if (!(r instanceof ArchitectsCutterRecipe a)) return false;
            if (a.getBlockName() != null) cutter.merge(a.getBlockName(), a.getCount(), Math::max);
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

    /** Recipes the checklist lacks for these things and everything that goes into them. */
    List<Data.Recipe> forThings(List<ItemStack> things, Level now) {
        load(now);
        Map<String, Data.Recipe> out = new LinkedHashMap<>();
        Map<String, Data.Recipe> have = new HashMap<>();
        have.putAll(Crafting.index(core.d.recipes));
        Set<Item> done = new HashSet<>();
        for (ItemStack s : things) {
            List<Item> parts = materials(s);
            if (parts.isEmpty()) { expand(s.getItem(), have, out, done, new HashSet<>()); continue; }
            Integer count = cutter.get(BuiltInRegistries.ITEM.getKey(s.getItem()));
            String name = titles.of(s);
            if (count == null) continue; // stays whole
            if (!have.containsKey(Crafting.key(name))) add(out, name, Math.max(count, parts.size()), parts);
            for (Item i : parts) expand(i, have, out, done, new HashSet<>());
        }
        return List.copyOf(out.values());
    }

    private static final int MAX_VARIANTS = 16;
    /** Every way to make the thing, the simplest first, each with the recipes `have` lacks for it; null while there are no names. */
    List<Choices.Option> variants(String name, Map<String, Data.Recipe> have, Level now) {
        if (!titles.ready()) return null;
        load(now);
        Item made = titles.find(name);
        if (made == null || gathered(made)) return List.of();
        Set<Item> above = new HashSet<>(Set.of(made));
        record Found(Way way, List<Item> parts) {}
        List<Found> plain = new ArrayList<>(), swapped = new ArrayList<>();
        for (Way w : ways.getOrDefault(made, List.of())) { List<Item> parts = pick(w, made, above, null); if (parts != null) plain.add(new Found(w, parts)); }
        plain.sort((a, b) -> compare(made, a.way, a.parts, b.way, b.parts));
        // the same with other planks, other stone…
        for (Found f : plain) for (Item x : f.way.slots.stream().max(java.util.Comparator.comparingInt(a -> a.length)).orElseThrow()) {
            if (path(x).startsWith("stripped_") || f.parts.contains(x)) continue;
            List<Item> parts = pick(f.way, made, above, x);
            if (parts != null) swapped.add(new Found(f.way, parts));
        }
        int own = plain.size();
        plain.addAll(swapped);
        List<Choices.Option> out = new ArrayList<>();
        for (int k = 0; k < plain.size() && out.size() < MAX_VARIANTS; k++) {
            Found f = plain.get(k);
            Map<String, Data.Recipe> one = new HashMap<>(), more = new LinkedHashMap<>();
            add(one, name, f.way.out, f.parts);
            if (one.isEmpty()) continue;
            Set<Item> done = new HashSet<>();
            for (Item x : f.parts) expand(x, have, more, done, new HashSet<>(above));
            out.add(new Choices.Option(one.values().iterator().next(), List.copyOf(more.values()), k >= own));
        }
        return out;
    }

    private void add(Map<String, Data.Recipe> out, String name, int count, List<Item> from) {
        Map<String, Integer> sum = new LinkedHashMap<>();
        for (Item i : from) sum.merge(titles.of(i), 1, Integer::sum);
        if (out.size() >= MAX || sum.keySet().stream().anyMatch(n -> Crafting.key(n).equals(Crafting.key(name)))) return;
        Data.Recipe r = new Data.Recipe();
        r.name = name; r.out = count;
        sum.forEach((n, q) -> r.from.add(new Data.Amount(n, q)));
        out.putIfAbsent(Crafting.key(name), r);
    }

    /** `above`: what this is being made for, so nothing is made out of itself. */
    private void expand(Item i, Map<String, Data.Recipe> have, Map<String, Data.Recipe> out, Set<Item> done, Set<Item> above) {
        if (!done.add(i)) return;
        above.add(i);
        String name = titles.of(i);
        Data.Recipe known = have.get(Crafting.key(name));
        List<Item> next = new ArrayList<>();
        if (known != null) for (Data.Amount a : known.from) { Item x = titles.exact(a.name); if (x != null) next.add(x); }
        else {
            List<Item> best = null;
            Way way = null;
            for (Way w : gathered(i) ? List.<Way>of() : ways.getOrDefault(i, List.of())) {
                List<Item> parts = pick(w, i, above, null);
                if (parts != null && (way == null || compare(i, w, parts, way, best) < 0)) { way = w; best = parts; }
            }
            if (way != null) { add(out, name, way.out, best); next.addAll(new HashSet<>(best)); }
        }
        for (Item x : next) expand(x, have, out, done, above);
        above.remove(i);
    }

    /** «red_bed» → «bed», or null for a thing without a colour. Dyes are left out: mixing them is how they are made. */
    private static String uncoloured(Item i) {
        String p = path(i);
        for (DyeColor c : DyeColor.values()) if (p.startsWith(c.getName() + "_")) { String rest = p.substring(c.getName().length() + 1); return rest.equals("dye") ? null : rest; }
        return null;
    }
    /** One is the other in another colour: a white bed can be dyed out of a red one, but nobody makes it so. Wool is, out of the white wool of sheep. */
    private static boolean repainted(Item made, Item from) { String base = uncoloured(made); return base != null && made != from && base.equals(uncoloured(from)) && !gathered(from); }

    private Object mended, mendedNames;

    /** Before 0.14.4 coloured things were made out of the same things of other colours. Such recipes give way to proper ones. */
    void mend(Follow follow, Level now) {
        if (!titles.ready() || mended == core.d.recipes && mendedNames == titles.edition()) return;
        List<Data.Recipe> good = new ArrayList<>(), bad = new ArrayList<>();
        for (Data.Recipe r : core.d.recipes) (Boolean.TRUE.equals(r.game) && repainted(r) ? bad : good).add(r);
        if (!bad.isEmpty()) {
            Set<String> used = new HashSet<>();
            for (Data.Build b : core.d.builds) for (Data.Goal g : b.goals) used.add(Crafting.key(g.name));
            for (Data.Recipe r : good) for (Data.Amount a : r.from) used.add(Crafting.key(a.name));
            List<Data.Recipe> lost = bad.stream().filter(r -> used.contains(Crafting.key(r.name))).toList();
            core.undos.values().removeIf(u -> u.recipes != null);
            core.d.recipes = good;
            follow.learn(forThings(lost.stream().map(r -> new ItemStack(titles.find(r.name))).toList(), now), lost.stream().map(r -> r.name).toList());
            core.syncOutdated();
            core.save();
        }
        mended = core.d.recipes; mendedNames = titles.edition();
    }
    private boolean repainted(Data.Recipe r) {
        Item made = titles.find(r.name);
        return made != null && r.from.stream().map(a -> titles.find(a.name)).anyMatch(i -> i != null && repainted(made, i));
    }

    private static boolean gathered(Item i) { return "minecraft".equals(BuiltInRegistries.ITEM.getKey(i).getNamespace()) && GATHERED.contains(path(i)); }

    /** What to put in: of the things that fit a slot, `rather`, one the checklist knows, then the first. Null when this way is no use. */
    private List<Item> pick(Way w, Item made, Set<Item> above, Item rather) {
        List<Item> out = new ArrayList<>();
        for (Item[] fit : w.slots) {
            Item best = null;
            for (Item i : fit) {
                if (above.contains(i) || repainted(made, i)) continue;
                if (i == rather) { best = i; break; }
                if (best == null || !titles.isKnown(best) && titles.isKnown(i)) best = i;
            }
            if (best == null) return null;
            out.add(best);
        }
        String p = path(made), first = path(out.get(0));
        if (w.kind == 2 && (first.endsWith("_ore") || new ItemStack(out.get(0)).isDamageableItem())) return null;
        if (p.endsWith("_ingot") && w.kind == 0 && new HashSet<>(out).size() == 1) return null; // out of nuggets or a block
        // unpacking: a thing out of the block that is itself made of it
        if (out.size() == 1 && w.kind == 0 && !p.endsWith("_nugget"))
            for (Way back : ways.getOrDefault(out.get(0), List.of()))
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
