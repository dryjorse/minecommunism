package io.github.dryjorse.minecommunism.server;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import io.github.dryjorse.minecommunism.MineCommunism;
import io.github.dryjorse.minecommunism.dev.Racks;
import io.github.dryjorse.minecommunism.dev.Stage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Not part of the mod's jar. What we say of the colony's workshops against what MineColonies does with the request of a builder. Needs a saved colony, as {@link Racks}. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class WhoMakes {
    @GameTest(template = "empty", timeoutTicks = 400) public static void whoMakesIt(GameTestHelper h) throws Exception {
        if (!ModList.get().isLoaded("minecolonies") || !Racks.bring(h.getLevel())) { MineCommunism.LOG.info("[hands] no colony to look at"); h.succeed(); return; }
        h.runAfterDelay(150, () -> { try { check(); h.succeed(); } catch (RuntimeException e) { throw e; } catch (Exception e) { throw new IllegalStateException(e); } });
    }
    private static void check() throws Exception {
        Core core = new Core(new Data());
        int bad = 0, looked = 0;
        for (IColony c : IColonyManager.getInstance().getAllColonies()) {
            long t0 = System.nanoTime();
            Workers.Shops shops = new Workers(core, new Titles(core)).new Shops(c);
            IBuilding builder = null;
            for (IBuilding b : c.getServerBuildingManager().getBuildings().values()) if (b.getBuildingType().getRegistryName().getPath().equals("builder") && b.getBuildingLevel() > 0 && !b.getAllAssignedCitizen().isEmpty()) builder = b;
            if (builder == null) continue;
            String hut = builder.getPosition().getX() + "," + builder.getPosition().getY() + "," + builder.getPosition().getZ();
            List<ItemStack> ask = new ArrayList<>();
            for (Item i : shops.made()) ask.add(new ItemStack(i));
            int plain = ask.size();
            for (ItemStack s : shops.outs()) if (s.hasTag()) ask.add(s.copyWithCount(1));
            MineCommunism.LOG.info("[hands] {} of them decorated or marked", ask.size() - plain);
            int made = ask.size(), step = Math.max(1, BuiltInRegistries.ITEM.size() / 250), n = 0;
            for (Item i : BuiltInRegistries.ITEM) if (n++ % step == 0 && !shops.made().contains(i) && !new ItemStack(i).isEmpty()) ask.add(new ItemStack(i));
            long t1 = System.nanoTime();
            for (ItemStack s : ask) shops.find(s, hut);
            MineCommunism.LOG.info("[hands] {} things in {} ms, the workshops in {} ms", ask.size(), (System.nanoTime() - t1) / 1e6, (t1 - t0) / 1e6);
            Map<String, Integer> sum = new TreeMap<>();
            for (ItemStack s : ask) {
                Workers.Node ours = shops.find(s, hut);
                boolean shop = ours.kind().equals("craft") || ours.kind().equals("part");
                Object wish = Class.forName("com.minecolonies.api.colony.requestsystem.requestable.Stack").getConstructor(ItemStack.class).newInstance(s.copy());
                Object token = Stage.call(builder, "createRequest", wish, true);
                Object rm = Stage.call(c, "getRequestManager");
                String who = Stage.call(rm, "getResolverForRequest", token).getClass().getSimpleName();
                boolean theirs = who.contains("WorkerCrafting");
                sum.merge(ours.kind() + " → " + who, 1, Integer::sum);
                looked++;
                // a decorated thing without its materials is no thing a builder would ask for
                if (ours.kind().equals("gather") && theirs) MineCommunism.LOG.info("[hands] brought and made: {}", s);
                if (shop != theirs && !ours.kind().equals("gather")) { bad++; if (bad < 25) MineCommunism.LOG.warn("[hands] {} {}: we say {} by {}, MineColonies: {}", c.getName(), s, ours.kind(), ours.by(), who); }
            }
            MineCommunism.LOG.info("[hands] {}: {} things made, {}", c.getName(), made, sum);
            MineCommunism.LOG.info("[hands] at work: {}", shops.staffed.keySet());
            for (Item i : shops.made()) { Workers.Node q = shops.find(new ItemStack(i), hut); MineCommunism.LOG.info("[hands]   {} {} by {} from {}", q.kind(), i, q.out(), q.from().stream().map(x -> x.what().getItem() + ":" + x.kind()).toList()); }
        }
        MineCommunism.LOG.info("[hands] looked at {}, differ {}", looked, bad);
        if (bad > 0) throw new IllegalStateException(bad + " of " + looked + " differ");
    }
}
