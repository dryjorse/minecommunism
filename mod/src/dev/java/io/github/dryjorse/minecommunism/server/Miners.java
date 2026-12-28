package io.github.dryjorse.minecommunism.server;

import io.github.dryjorse.minecommunism.MineCommunism;
import io.github.dryjorse.minecommunism.dev.Racks;
import io.github.dryjorse.minecommunism.dev.Stage;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Not part of the mod's jar. Needs what {@link Racks} needs, and in the colony a miner and a builder with an order each. */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class Miners {
    @GameTest(template = "empty") public static void shaftsAreNoBuilds(GameTestHelper h) throws Exception {
        if (!ModList.get().isLoaded("minecolonies") || !Racks.bring(h.getLevel())) { MineCommunism.LOG.info("[miners] no colony to look at"); h.succeed(); return; }
        Core core = new Core(new Data());
        Titles titles = new Titles(core);
        titles.bring(Map.of("block.minecraft.stone", "Камень"));
        Follow follow = new Follow(core, 0);
        MineColonies colonies = new MineColonies(core, new Capes(core), follow, titles, new GameRecipes(core, titles));
        colonies.look(false, false); // the colonies get their places in the checklist

        int miners = 0, builders = 0;
        Object all = Stage.call(Class.forName("com.minecolonies.api.colony.IColonyManager"), "getInstance");
        Class<?> resources = Class.forName("com.minecolonies.core.colony.buildings.modules.BuildingResourcesModule");
        for (Object c : (List<?>) Stage.call(all, "getAllColonies")) for (Object b : ((Map<?, ?>) Stage.call(Stage.call(c, "getServerBuildingManager"), "getBuildings")).values()) {
            boolean miner = b.getClass().getSimpleName().equals("BuildingMiner");
            if (!miner && !b.getClass().getSimpleName().equals("BuildingBuilder")) continue;
            Object o = Stage.call(b, "getWorkOrder");
            if (o == null) continue;
            BlockPos p = (BlockPos) Stage.call(b, "getPosition"), to = (BlockPos) Stage.call(o, "getLocation");
            h.getLevel().getChunk(p); // stays loaded till the end of this tick
            // the workers count what they need only when they work
            Stage.call(((List<?>) Stage.call(b, "getModulesByType", resources)).get(0), "addNeededResource", new ItemStack(Items.STONE), 64);
            String key = h.getLevel().dimension().location() + "|" + Stage.call(c, "getID"), at = to.getX() + "," + to.getY() + "," + to.getZ();
            MineCommunism.LOG.info("[miners] {} at {} has the order {}", b.getClass().getSimpleName(), p, o.getClass().getSimpleName());
            if (!miner) { builders++; continue; }
            miners++;
            // as the versions before left it
            Follow.Hut was = new Follow.Hut(p.getX() + "," + p.getY() + "," + p.getZ(), at, (int) Stage.call(o, "getID"), 1, "BUILD", "Шахта", 0,
                    List.of(new Follow.Thing("minecraft:stone", "Камень", 64, 0)), "Miner", 1);
            Data.Build old = follow.start(core.linked(key), key, was);
            h.assertTrue(old != null && !core.itemsOf(old).isEmpty(), "nothing to take away: this test shows nothing");
            // and one that is long finished
            Data.Build done = follow.start(core.linked(key), key, new Follow.Hut(was.hut(), "1,2,3", 9999, 1, "BUILD", "Старая шахта", 100, was.items(), "Miner", 1));
            done.game.end = "done"; done.off = true;
        }
        h.assertTrue(miners > 0 && builders > 0, "the colonies have no miner or no builder at work: " + miners + ", " + builders);
        for (int k = 0; k < 2; k++) {
            colonies.look(true, false);
            for (Data.Build b : core.d.builds) MineCommunism.LOG.info("[miners] in the list: {} | {} | {}", b.name, b.game.builder, b.game.hut);
            h.assertTrue(core.d.builds.size() == builders, "builds: " + core.d.builds.size() + ", builders at work: " + builders);
            h.assertTrue(core.d.builds.stream().noneMatch(b -> b.name.contains("ахт") || b.game.at.equals("1,2,3")), "a shaft is still in the list");
            Set<String> ids = new java.util.HashSet<>(core.d.builds.stream().map(b -> b.id).toList());
            h.assertTrue(core.d.items.stream().allMatch(i -> ids.contains(i.buildId)), "shares of a shaft are left");
        }
        MineCommunism.LOG.info("[miners] all right");
        h.succeed();
    }
}
