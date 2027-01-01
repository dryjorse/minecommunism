package io.github.dryjorse.minecommunism.server;

import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/** Not part of the mod's jar. Coloured things are made the usual way, not out of the same things of another colour. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class Colours {
    private static String show(Data.Recipe r) { return r.name + " x" + r.out + " <= " + r.from.stream().map(a -> a.name + " " + a.qty).collect(Collectors.joining(" + ")); }
    private static Titles named(Core core) { Titles t = new Titles(core); t.bring(Map.of("none", "none")); return t; }
    private static Data.Recipe of(String name, int out, Object... from) {
        Data.Recipe r = new Data.Recipe();
        r.id = Core.id(); r.name = name; r.out = out; r.game = true;
        for (int k = 0; k < from.length; k += 2) r.from.add(new Data.Amount((String) from[k], (Integer) from[k + 1]));
        return r;
    }

    @GameTest(template = "empty") public static void nothingIsRepainted(GameTestHelper h) {
        Core core = new Core(new Data());
        Titles titles = named(core);
        GameRecipes all = new GameRecipes(core, titles);
        int seen = 0;
        for (Item i : BuiltInRegistries.ITEM) {
            String p = BuiltInRegistries.ITEM.getKey(i).getPath();
            if (java.util.Arrays.stream(DyeColor.values()).noneMatch(c -> p.startsWith(c.getName() + "_"))) continue;
            List<Data.Recipe> found = all.forThings(List.of(new ItemStack(i)), h.getLevel());
            if (found.isEmpty()) continue;
            seen++;
            if (p.startsWith("white_") || p.startsWith("gray_")) MineCommunism.LOG.info("[colours] {}", found.stream().map(Colours::show).collect(Collectors.joining("; ")));
            for (Data.Recipe r : found) {
                Item made = titles.find(r.name);
                for (Data.Amount a : r.from) {
                    Item x = titles.find(a.name);
                    if (x == null || made == null || x == Items.WHITE_WOOL) continue;
                    String m = base(made), f = base(x);
                    h.assertTrue(m == null || !m.equals(f) || m.equals("dye"), show(r));
                }
            }
        }
        MineCommunism.LOG.info("[colours] {} coloured things looked at", seen);
        h.assertTrue(seen > 100, "only " + seen);
        h.succeed();
    }
    private static String base(Item i) {
        String p = BuiltInRegistries.ITEM.getKey(i).getPath();
        for (DyeColor c : DyeColor.values()) if (p.startsWith(c.getName() + "_")) return p.substring(c.getName().length() + 1);
        return null;
    }

    /** What 0.14.3 has saved: a tower's white bed out of a gray one, that one out of a red one. */
    @GameTest(template = "empty") public static void savedChainIsMended(GameTestHelper h) {
        Core core = new Core(new Data());
        Titles titles = named(core);
        String white = titles.of(Items.WHITE_BED), gray = titles.of(Items.GRAY_BED), black = titles.of(Items.BLACK_BED);
        List<Data.Recipe> next = new ArrayList<>(core.d.recipes);
        next.removeIf(r -> List.of(white, gray, black).contains(r.name));
        next.add(of(white, 1, gray, 1, titles.of(Items.WHITE_DYE), 1));
        next.add(of(gray, 1, black, 1, titles.of(Items.GRAY_DYE), 1));
        core.d.recipes = next;
        Data.Build b = new Data.Build();
        b.id = Core.id(); b.name = "Tower";
        Data.Goal g = new Data.Goal();
        g.id = Core.id(); g.name = white; g.qty = 2;
        b.goals.add(g);
        core.d.builds.add(b);
        core.syncOutdated();
        String before = roots(core, b);
        new GameRecipes(core, titles).mend(new Follow(core, 0), h.getLevel());
        String after = roots(core, b);
        MineCommunism.LOG.info("[colours] the tower needed {}, now {}", before, after);
        h.assertTrue(before.contains(black), "the test does not show the old fault: " + before);
        h.assertTrue(after.contains(titles.of(Items.WHITE_WOOL) + "=6") && !after.contains(black) && !after.contains(titles.of(Items.WHITE_DYE)), after);
        h.assertTrue(core.d.recipes.stream().noneMatch(r -> r.name.equals(gray)), "the gray bed's recipe has stayed");
        h.assertTrue(!core.outdated(b), "the tower is not recounted");
        h.succeed();
    }
    private static String roots(Core core, Data.Build b) {
        Map<String, Integer> m = new TreeMap<>();
        for (Data.Share s : core.itemsOf(b)) m.merge(s.resource, s.needed, Integer::sum);
        return m.toString();
    }
}
