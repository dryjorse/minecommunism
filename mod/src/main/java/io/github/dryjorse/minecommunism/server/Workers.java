package io.github.dryjorse.minecommunism.server;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.api.crafting.ItemStorage;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import com.minecolonies.core.colony.requestsystem.resolvers.PrivateWorkerCraftingRequestResolver;
import com.minecolonies.core.colony.requestsystem.resolvers.PublicWorkerCraftingRequestResolver;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Which things for the builds the colonies make or bring themselves. A workshop counts as MineColonies counts it for a builder's request:
 * built, with a worker, with the recipe taught and not switched off. Loaded only with that mod.
 */
final class Workers {
    private static final int DEEP = 12, MAX_LACK = 4;

    private final Core core;
    private final Titles titles;
    Workers(Core core, Titles titles) { this.core = core; this.titles = titles; }

    void look() {
        if (!titles.ready()) return;
        Map<String, Hands> now = new HashMap<>();
        for (IColony c : IColonyManager.getInstance().getAllColonies()) {
            String key = c.getDimension().location() + "|" + c.getID();
            Data.Colony ours = core.d.colonies.stream().filter(x -> x.link != null && key.equals(x.link.key)).findFirst().orElse(null);
            if (ours == null) continue;
            Shops shops = null;
            for (Data.Build b : core.d.builds) {
                if (b.isOff() || !ours.id.equals(b.colonyId)) continue;
                if (shops == null) shops = new Shops(c);
                now.put(b.id, hands(b, shops, core.stock.getOrDefault(ours.id, Map.of())));
            }
        }
        boolean same = now.keySet().equals(core.hands.keySet());
        for (var e : now.entrySet()) same = same && e.getValue().same(core.hands.get(e.getKey()));
        if (same) return;
        core.hands = now;
        core.d.v++; // seen by the players, but nothing to keep
    }

    private Hands hands(Data.Build b, Shops shops, Map<String, Integer> stock) {
        Hands h = new Hands();
        String hut = b.game == null ? null : b.game.hut;
        Map<String, Integer> rest = new HashMap<>(stock);
        Map<String, Data.Amount> ask = new LinkedHashMap<>();
        for (Data.Goal g : b.goals) {
            String k = Crafting.key(g.name);
            ItemStack s = stack(g.name);
            if (s.isEmpty() || g.left() == 0) continue;
            Node n = shops.find(s, hut);
            h.ways.put(k, stock.getOrDefault(k, 0) >= g.left() ? new Hands.Way("stock", "", List.of()) : way(n));
            ask(n, g.name, g.left(), rest, ask);
        }
        h.ask.addAll(ask.values());
        for (Data.Share i : core.d.items) if (i.buildId.equals(b.id) && !h.ways.containsKey(Crafting.key(i.resource))) {
            ItemStack s = stack(i.resource);
            if (!s.isEmpty()) h.ways.put(Crafting.key(i.resource), way(shops.find(s, hut)));
        }
        return h;
    }

    /** The thing behind a name; a decorated block with what it is made of. */
    private ItemStack stack(String name) {
        String look = core.d.looks.get(Crafting.key(name));
        if (look != null) try { return ItemStack.of(TagParser.parseTag(look)); } catch (CommandSyntaxException e) { return ItemStack.EMPTY; }
        Item i = titles.find(name);
        return i == null ? ItemStack.EMPTY : new ItemStack(i);
    }

    private Hands.Way way(Node n) {
        Set<String> lack = new LinkedHashSet<>();
        if (n.kind.equals("part")) lacks(n, lack);
        return new Hands.Way(n.kind, n.by, List.copyOf(lack).subList(0, Math.min(MAX_LACK, lack.size())));
    }
    private void lacks(Node n, Set<String> out) {
        if (n.from.isEmpty()) { if (n.asks()) out.add(titles.of(n.what)); return; }
        for (Node x : n.from) lacks(x, out);
    }
    /** Adds up what is to be brought for this many, after what lies in the warehouse. */
    private void ask(Node n, String name, long qty, Map<String, Integer> rest, Map<String, Data.Amount> out) {
        String k = Crafting.key(name);
        int have = (int) Math.min(qty, rest.getOrDefault(k, 0));
        if (have > 0) { rest.merge(k, -have, Integer::sum); qty -= have; }
        if (qty <= 0) return;
        if (n.asks()) { Data.Amount a = out.computeIfAbsent(k, x -> new Data.Amount(name, 0)); a.qty = (int) Math.min(Core.MAX_NEED, a.qty + qty); }
        long times = (qty + n.out - 1) / n.out;
        for (int i = 0; i < n.from.size(); i++) ask(n.from.get(i), titles.of(n.from.get(i).what), Math.min(Core.MAX_NEED, times * n.amounts.get(i)), rest, out);
    }

    /** How a thing comes to the colony; from: what its workshop needs for `out` of it, amounts of each. */
    record Node(ItemStack what, String kind, String by, int out, List<Node> from, List<Integer> amounts) {
        /** somebody has to bring this very thing */
        boolean asks() { return kind.equals("none") || kind.equals("rare"); }
        int lacks() { return asks() ? 1 : from.stream().mapToInt(Node::lacks).sum(); }
    }

    /** The workshops of one colony as they are now. */
    final class Shops {
        /** only: the hut that makes it for itself alone, null when it takes orders from everyone */
        private record Recipe(ItemStack out, List<ItemStorage> in, String by, String only) {}
        private final Map<Item, List<Recipe>> recipes = new HashMap<>();
        /** kind of a building with a worker → its name */
        final Map<String, String> staffed = new HashMap<>();
        private final Map<String, Node> found = new HashMap<>();
        private boolean cut;

        Shops(IColony c) {
            Map<IToken<?>, IRecipeStorage> all = IColonyManager.getInstance().getRecipeManager().getRecipes();
            for (IBuilding b : c.getServerBuildingManager().getBuildings().values()) {
                if (b.getBuildingLevel() < 1 || b.getAllAssignedCitizen().isEmpty()) continue;
                ResourceLocation type = b.getBuildingType().getRegistryName();
                String name = titles.text(Component.translatable("block.minecolonies.blockhut" + type.getPath())).trim();
                staffed.putIfAbsent(type.getPath(), name);
                boolean open = false, own = false;
                for (IRequestResolver<?> r : b.getResolvers()) { open |= r instanceof PublicWorkerCraftingRequestResolver; own |= r instanceof PrivateWorkerCraftingRequestResolver; }
                if (!open && !own) continue;
                BlockPos p = b.getPosition();
                for (AbstractCraftingBuildingModule m : b.getModulesByType(AbstractCraftingBuildingModule.class)) for (IToken<?> t : m.getRecipes()) {
                    IRecipeStorage r = all.get(t);
                    if (r == null || m.isDisabled(t)) continue;
                    // for itself a hut makes only what needs no furnace
                    if (!open && r.getIntermediate() != null && r.getIntermediate() != Blocks.AIR) continue;
                    List<ItemStack> outs = new ArrayList<>(List.of(r.getPrimaryOutput()));
                    if (r.getAlternateOutputs() != null) outs.addAll(r.getAlternateOutputs());
                    for (ItemStack out : outs) if (!out.isEmpty())
                        recipes.computeIfAbsent(out.getItem(), k -> new ArrayList<>()).add(new Recipe(out, r.getCleanedInput(), name, open ? null : p.getX() + "," + p.getY() + "," + p.getZ()));
                }
            }
        }

        /** Things some workshop of the colony has a recipe for. */
        Set<Item> made() { return recipes.keySet(); }
        List<ItemStack> outs() { return recipes.values().stream().flatMap(List::stream).map(Recipe::out).toList(); }

        /** hut: the place of the hut that builds with it, or null */
        Node find(ItemStack s, String hut) { return find(s, hut, new HashSet<>()); }

        private Node find(ItemStack s, String hut, Set<String> above) {
            CompoundTag look = looks(s);
            String k = BuiltInRegistries.ITEM.getKey(s.getItem()) + (look == null ? "" : look.toString());
            Node known = found.get(k + "|" + hut);
            if (known != null) return known;
            String worker = worker(s);
            if (worker != null) return keep(k + "|" + hut, new Node(s, "gather", worker, 1, List.of(), List.of()));
            if (above.size() >= DEEP || !above.add(k)) { cut = true; return nobody(s); }
            boolean before = cut;
            cut = false;
            Node best = null;
            for (Recipe r : recipes.getOrDefault(s.getItem(), List.of())) {
                if (r.only != null && !r.only.equals(hut) || !Objects.equals(looks(r.out), look)) continue;
                List<Node> from = new ArrayList<>();
                List<Integer> amounts = new ArrayList<>();
                for (ItemStorage i : r.in) { from.add(find(i.getItemStack(), hut, above)); amounts.add(Math.max(1, i.getAmount())); }
                int lacks = from.stream().mapToInt(Node::lacks).sum();
                if (best == null || lacks < best.lacks()) best = new Node(s, lacks == 0 ? "craft" : "part", r.by, Math.max(1, r.out.getCount()), from, amounts);
            }
            above.remove(k);
            if (best == null) best = nobody(s);
            // what was left out because it is being looked for further up may be found when asked for by itself
            if (!cut) keep(k + "|" + hut, best);
            cut |= before;
            return best;
        }
        private Node keep(String k, Node n) { found.put(k, n); return n; }
        private Node nobody(ItemStack s) {
            String miner = staffed.get("miner");
            return miner != null && RARE.contains(id(s)) ? new Node(s, "rare", miner, 1, List.of(), List.of()) : new Node(s, "none", "", 1, List.of(), List.of());
        }

        /** Who brings such a thing without any recipe, or null. */
        private String worker(ItemStack s) {
            if (looks(s) != null) return null;
            for (var e : BRING.entrySet()) if (staffed.containsKey(e.getKey())) for (String what : e.getValue())
                if (what.startsWith("#") ? s.is(TagKey.create(Registries.ITEM, new ResourceLocation(what.substring(1)))) : what.equals(id(s))) return staffed.get(e.getKey());
            return null;
        }
    }
    private static String id(ItemStack s) { ResourceLocation id = BuiltInRegistries.ITEM.getKey(s.getItem()); return id.getNamespace().equals("minecraft") ? id.getPath() : id.toString(); }
    /** What a decorated block is made of; an empty mark is no mark. */
    private static CompoundTag looks(ItemStack s) { CompoundTag t = s.getTagElement("textureData"); return t == null || t.isEmpty() ? null : t; }

    /** Workers without recipes: kind of the building → what they bring as a rule. */
    private static final Map<String, List<String>> BRING = new LinkedHashMap<>();
    static {
        BRING.put("lumberjack", List.of("oak_log", "spruce_log", "birch_log", "jungle_log", "acacia_log", "dark_oak_log", "mangrove_log", "cherry_log"));
        BRING.put("miner", List.of("cobblestone", "cobbled_deepslate"));
        BRING.put("farmer", List.of("wheat"));
        BRING.put("shepherd", List.of("white_wool"));
        BRING.put("cowboy", List.of("leather"));
        BRING.put("chickenherder", List.of("feather", "egg"));
        BRING.put("rabbithutch", List.of("rabbit_hide"));
        BRING.put("beekeeper", List.of("honeycomb"));
        BRING.put("florist", List.of("#minecraft:small_flowers", "#minecraft:tall_flowers"));
        BRING.put("plantation", List.of("sugar_cane", "cactus", "bamboo"));
    }
    /** A miner comes across these, but nobody can count on it. */
    private static final Set<String> RARE = Set.of("coal", "raw_iron", "raw_copper", "raw_gold", "iron_ore", "copper_ore", "gold_ore", "coal_ore", "redstone_ore", "lapis_ore", "diamond_ore", "emerald_ore",
            "redstone", "lapis_lazuli", "diamond", "emerald", "dirt", "gravel", "andesite", "diorite", "granite", "tuff");
}
