package io.github.dryjorse.minecommunism.server;

import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Not part of the mod's jar. Several ways to make a thing, and what lumberjacks are allowed to cut. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class Variants {
    private static String roots(Core core, Data.Build b) {
        Map<String, Integer> m = new TreeMap<>();
        for (Data.Share s : core.itemsOf(b)) m.merge(s.resource, s.needed, Integer::sum);
        return m.toString();
    }
    private static final class World {
        final Core core = new Core(new Data());
        final Titles titles = new Titles(core);
        final Follow follow = new Follow(core, 0);
        final GameRecipes recipes = new GameRecipes(core, titles);
        final Routes routes = new Routes(core, new Capes(core));
        final Data.Colony colony;
        final Data.User boss = core.meet("Boss"), friend, other;
        World(GameTestHelper h) {
            titles.bring(Map.of("none", "none"));
            core.layouts = r -> recipes.layout(r, h.getLevel());
            core.choices.source = (n, have) -> recipes.variants(n, have, h.getLevel());
            friend = core.meet("Friend"); other = core.meet("Other");
            colony = core.report("overworld|1", "Here", "Boss", List.of("Boss", "Friend", "Other"));
        }
        List<Follow.Hut> huts(int n, Item... things) {
            List<Follow.Thing> l = new ArrayList<>();
            for (Item i : things) l.add(new Follow.Thing(BuiltInRegistries.ITEM.getKey(i).toString(), titles.of(i), n, 0));
            return List.of(new Follow.Hut("0,0,0", "5,5,5", 7, 1, "BUILD", "Tower", 0, l, "Bob", 1));
        }
        void look(GameTestHelper h, List<Follow.Hut> huts, Item... things) {
            List<ItemStack> want = new ArrayList<>();
            for (Item i : things) want.add(new ItemStack(i));
            follow.follow(colony, new Follow.Report("overworld|1", Set.of("7@5,5,5", "8@9,9,9"), huts, Map.of()), x -> recipes.forThings(want, h.getLevel()), true);
        }
        Choices.Option with(Data.Build b, Item thing, Item in) {
            String name = titles.of(in);
            return core.choices.list(b, titles.of(thing)).stream().filter(o -> o.recipe().from.stream().anyMatch(a -> a.name.equals(name))).findFirst().orElseThrow(() -> new IllegalStateException("no way with " + name));
        }
        void undo(Data.User u, Data.Build b, String token) {
            JsonObject o = new JsonObject(); o.addProperty("token", token);
            routes.handle(u, "POST", "/api/builds/" + b.id + "/undo", o);
        }
        JsonObject ask(Data.User u, String m, Data.Build b, String name, String id) {
            JsonObject o = new JsonObject();
            o.addProperty("name", name); if (id != null) o.addProperty("id", id);
            return routes.handle(u, m, "/api/builds/" + b.id + "/variants", o);
        }
    }

    @GameTest(template = "empty") public static void dyeOutOfBones(GameTestHelper h) {
        World w = new World(h);
        Core core = w.core;
        Item dye = Items.LIGHT_GRAY_DYE;
        String name = w.titles.of(dye), bone = w.titles.of(Items.BONE), ink = w.titles.of(Items.INK_SAC);
        w.look(h, w.huts(64, dye), dye);
        Data.Build b = core.d.builds.get(0);
        String flower = roots(core, b);
        long v = core.d.v;
        JsonObject seen = w.ask(w.boss, "GET", b, name, null);
        h.assertTrue(core.d.v == v, "looking has changed something");
        for (var e : seen.getAsJsonArray("variants")) MineCommunism.LOG.info("[variants] {}", e);
        h.assertTrue(seen.getAsJsonArray("variants").size() >= 4, "only " + seen.getAsJsonArray("variants").size());
        // a second build, kept by hand, with the same thing
        Data.Build two = new Data.Build();
        two.id = Core.id(); two.name = "Two"; two.colonyId = w.colony.id; two.members = List.of(w.boss.id);
        core.d.builds.add(two);
        core.addGoal(two, name, 64, "");

        Choices.Option grey = w.with(b, dye, Items.BLACK_DYE);
        String undo = w.ask(w.boss, "POST", b, name, grey.id()).get("undo").getAsString();
        String picked = roots(core, b);
        MineCommunism.LOG.info("[variants] {} → {}", flower, picked);
        h.assertTrue(picked.contains(bone + "=15") && picked.contains(ink + "=22") && b.goals.size() == 1 && core.itemsOf(b).size() == 2, picked);
        h.assertTrue(roots(core, two).equals(flower), "the other build has changed: " + roots(core, two));
        Crafting.Layout l = core.layout(b, name);
        h.assertTrue(l != null && l.cells().contains(w.titles.of(Items.BLACK_DYE)) && l.cells().contains(w.titles.of(Items.WHITE_DYE)), "drawn: " + l);
        JsonObject theirs = w.ask(w.friend, "GET", b, name, null);
        h.assertTrue(theirs.toString().contains(ink), "a player does not see what goes in");
        h.assertTrue(theirs.getAsJsonArray("variants").get(0).getAsJsonObject().get("id").getAsString().equals(grey.id()), "the present one is not the first");

        // the builder goes on, the common recipes change, the server restarts
        w.look(h, List.of(new Follow.Hut("0,0,0", "5,5,5", 7, 1, "BUILD", "Tower", 10, List.of(new Follow.Thing(BuiltInRegistries.ITEM.getKey(dye).toString(), name, 64, 4)), "Bob", 1)), dye);
        h.assertTrue(core.itemsOf(b).size() == 2 && roots(core, b).contains(ink + "=20"), "after the builder: " + roots(core, b));
        core.syncOutdated();
        core.load(Core.GSON.fromJson(Core.GSON.toJson(core.d), Data.class));
        b = core.d.builds.stream().filter(x -> x.name.equals("Tower")).findFirst().orElseThrow();
        h.assertTrue(roots(core, b).contains(ink + "=20") && !core.outdated(b), "after a restart: " + roots(core, b));

        // the colony's next build starts the same way
        Data.Colony c = core.d.colonies.get(0);
        Data.Build next = w.follow.start(c, "overworld|1", new Follow.Hut("1,0,0", "9,9,9", 8, 1, "BUILD", "Next", 0, List.of(new Follow.Thing("minecraft:light_gray_dye", name, 64, 0)), "Bob", 1));
        h.assertTrue(roots(core, next).equals(picked), "the next build: " + roots(core, next));
        h.succeed();
    }

    @GameTest(template = "empty") public static void undoAndRights(GameTestHelper h) {
        World w = new World(h);
        Core core = w.core;
        String name = w.titles.of(Items.LIGHT_GRAY_DYE);
        w.look(h, w.huts(64, Items.LIGHT_GRAY_DYE), Items.LIGHT_GRAY_DYE);
        Data.Build b = core.d.builds.get(0);
        for (Data.Share s : core.itemsOf(b)) { s.assignee = w.friend.id; s.gathered = 10; }
        String before = roots(core, b), id = w.with(b, Items.LIGHT_GRAY_DYE, Items.BLACK_DYE).id();
        // somebody else's work is not taken away by a player who does not manage the build
        boolean refused = false;
        try { w.ask(w.other, "POST", b, name, id); } catch (Core.Refuse e) { refused = e.code == 403; }
        h.assertTrue(refused && roots(core, b).equals(before) && b.picks == null, "another player has changed it");
        JsonObject told = w.ask(w.other, "GET", b, name, null).getAsJsonArray("variants").get(1).getAsJsonObject();
        h.assertTrue(told.get("busy").getAsString().equals("Friend") && told.getAsJsonArray("loses").size() == 1, "told: " + told);
        // one's own may be changed, and the new things are theirs too
        String undo = w.ask(w.friend, "POST", b, name, id).get("undo").getAsString();
        h.assertTrue(!roots(core, b).equals(before) && core.itemsOf(b).stream().allMatch(s -> s.assignee.equals(w.friend.id)), "shares: " + Core.GSON.toJson(core.itemsOf(b)));
        h.assertTrue(w.colony.picks == null, "a player has chosen for the whole colony");
        // the builder looks again every few seconds: the choice can still be taken back, by the one who made it and no other player
        w.look(h, w.huts(64, Items.LIGHT_GRAY_DYE), Items.LIGHT_GRAY_DYE);
        refused = false;
        try { w.undo(w.other, b, undo); } catch (Core.Refuse e) { refused = e.code == 403; }
        h.assertTrue(refused, "another player has taken it back");
        w.undo(w.friend, b, undo);
        h.assertTrue(roots(core, b).equals(before) && b.picks == null && core.itemsOf(b).get(0).gathered == 10 && !core.outdated(b), "not taken back: " + roots(core, b));
        // the owner's choice, and back to the usual way
        undo = w.ask(w.boss, "POST", b, name, id).get("undo").getAsString();
        h.assertTrue(w.colony.picks != null, "the colony has not kept it");
        core.restore(b, undo);
        h.assertTrue(w.colony.picks == null, "the colony has kept what was taken back");
        w.ask(w.boss, "POST", b, name, id);
        String usual = core.choices.list(b, name).stream().filter(o -> o.recipe() == core.common(Crafting.key(name))).findFirst().orElseThrow().id();
        w.ask(w.boss, "POST", b, name, usual);
        h.assertTrue(roots(core, b).equals(before) && b.picks == null && w.colony.picks == null, "the usual way: " + roots(core, b) + " " + Core.GSON.toJson(b.picks));
        h.succeed();
    }

    /** Less oak and some spruce instead: oak is still needed for other things, and the spruce goes to whoever has the oak. */
    @GameTest(template = "empty") public static void newWoodHasAnOwner(GameTestHelper h) {
        World w = new World(h);
        Core core = w.core;
        Item[] things = {Items.OAK_LOG, Items.CHEST};
        w.look(h, w.huts(10, things), things);
        Data.Build b = core.d.builds.get(0);
        h.assertTrue(core.itemsOf(b).stream().allMatch(s -> s.assignee.equals(w.boss.id)), "not the owner's from the start");
        String before = roots(core, b);
        String undo = w.ask(w.boss, "POST", b, w.titles.of(Items.CHEST), w.with(b, Items.CHEST, Items.SPRUCE_PLANKS).id()).get("undo").getAsString();
        MineCommunism.LOG.info("[variants] {} -> {}", before, roots(core, b));
        h.assertTrue(core.itemsOf(b).size() == 2 && core.itemsOf(b).stream().allMatch(s -> s.assignee.equals(w.boss.id) && s.needed > 0), "nobody's: " + Core.GSON.toJson(core.itemsOf(b)));
        for (int k = 0; k < 3; k++) w.look(h, w.huts(10, things), things);
        w.undo(w.boss, b, undo);
        w.look(h, w.huts(10, things), things);
        h.assertTrue(roots(core, b).equals(before), "not taken back: " + roots(core, b));
        h.succeed();
    }

    /** Every craftable thing: no loops, no repeated ways, and quick enough. */
    @GameTest(template = "empty", timeoutTicks = 1200) public static void everyThing(GameTestHelper h) {
        World w = new World(h);
        int things = 0, some = 0, most = 0;
        long t = 0;
        StringBuilder show = new StringBuilder();
        for (Item i : BuiltInRegistries.ITEM) {
            List<Data.Recipe> r = w.recipes.forThings(List.of(new ItemStack(i)), h.getLevel());
            if (r.isEmpty()) continue;
            Data.Build b = new Data.Build();
            b.id = Core.id(); b.picks = new java.util.LinkedHashMap<>();
            for (Data.Recipe x : r) b.picks.put(Crafting.key(x.name), x);
            Data.Goal g = new Data.Goal(); g.id = Core.id(); g.name = w.titles.of(i); g.qty = 10; b.goals.add(g);
            long from = System.nanoTime();
            List<Choices.Option> l = w.core.choices.list(b, g.name);
            t += System.nanoTime() - from;
            things++;
            if (l.isEmpty()) continue;
            some++; most = Math.max(most, l.size());
            h.assertTrue(l.stream().map(Choices.Option::id).distinct().count() == l.size(), "twice: " + g.name);
            if (List.of("stick", "chest", "torch", "stone_stairs", "white_bed", "glass", "green_dye", "stone_bricks", "iron_ingot", "lantern", "oak_planks", "bookshelf", "furnace").contains(BuiltInRegistries.ITEM.getKey(i).getPath()))
                for (Choices.Option o : l) show.append("\n    ").append(g.name).append(o.swap() ? " ~ " : " = ").append(o.id());
        }
        MineCommunism.LOG.info("[variants] {} things, {} with a choice, {} at most, {} ms in all{}", things, some, most, t / 1e6, show);
        h.assertTrue(things > 300 && some > 20, things + " " + some);
        h.succeed();
    }

    /** Two huts with the saplings a real colony forbids in its own: the forbidden oak was still brought lately. The amounts are made up. */
    @GameTest(template = "empty") public static void onlyAllowedTrees(GameTestHelper h) {
        Map<String, Integer> oakHut = Map.of("oak_log", 400), spruceHut = Map.of("oak_log", 120, "spruce_log", 600);
        Set<String> a = Workers.cut(Set.of("spruce_sapling", "cherry_sapling"), x -> oakHut.getOrDefault(x, 0)).keySet();
        Set<String> b = Workers.cut(Set.of("cherry_sapling", "oak_sapling", "birch_sapling"), x -> spruceHut.getOrDefault(x, 0)).keySet();
        h.assertTrue(a.equals(Set.of("oak_log")) && b.equals(Set.of("spruce_log")), a + " " + b);
        h.succeed();
    }
}
