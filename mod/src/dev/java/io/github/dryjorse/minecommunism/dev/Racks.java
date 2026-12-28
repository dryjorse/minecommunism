package io.github.dryjorse.minecommunism.dev;

import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Map;

/**
 * Not part of the mod's jar. Needs the real MineColonies and run-server/colonies.dat, a capabilities.dat of a world with a colony that has a sawmill with a worker who knows the rack:
 * without them it has nothing to look at. By reflection, as {@link Stage}.
 */
@GameTestHolder(MineCommunism.ID)
@PrefixGameTestTemplate(false)
public final class Racks {
    private static Object manager, colony, sawmill, workshop, builder, other, rack, taughtAgain;
    private static Object early;
    private static boolean brought;

    @GameTest(template = "empty", timeoutTicks = 700) public static void sawmillGetsOrdersForRacks(GameTestHelper h) throws Exception {
        if (!ModList.get().isLoaded("minecolonies") || !bring(h.getLevel()) || !find()) { MineCommunism.LOG.info("[racks] no colony to look at"); h.succeed(); return; }
        h.runAfterDelay(100, () -> run(() -> {
            h.assertTrue(output(rack).getTag() == null, "the recipe of the saved colony is still marked: " + output(rack).getTag());
            MineCommunism.LOG.info("[racks] the saved recipe is clean");
            // as the teaching window leaves it
            output(rack).getOrCreateTagElement("textureData");
            early = ask();
            MineCommunism.LOG.info("[racks] marked: goes to {}", who(early));
            h.assertFalse(sawmills(early), "the marked recipe was taken: this test shows nothing");
        }));
        h.runAfterDelay(200, () -> run(() -> {
            MineCommunism.LOG.info("[racks] mended: the same request goes to {}", who(early));
            h.assertTrue(sawmills(early), "the request that waited did not go to the sawmill");
            Object late = ask();
            MineCommunism.LOG.info("[racks] mended: a new request goes to {}", who(late));
            h.assertTrue(sawmills(late), "a new request did not go to the sawmill");
            // and once more, in another building
            Object b = Stage.call(Class.forName("com.minecolonies.api.crafting.RecipeStorage"), "builder", rack);
            Object token = Stage.call(Stage.call(Class.forName("com.minecolonies.api.colony.requestsystem.StandardFactoryController"), "getInstance"), "getNewInstance",
                    Class.forName("com.google.common.reflect.TypeToken").getMethod("of", Class.class).invoke(null, Class.forName("com.minecolonies.api.colony.requestsystem.token.IToken")));
            Stage.call(b, "withToken", token);
            ItemStack out = output(rack).copy();
            out.getOrCreateTagElement("textureData");
            Stage.call(b, "withPrimaryOutput", out);
            Object again = Stage.call(b, "build");
            Stage.call(manager, "addRecipe", again);
            taughtAgain = token;
            Stage.call(other, "addRecipeToList", token, false);
            h.assertTrue(holds(other, token), "not taught");
        }));
        h.runAfterDelay(300, () -> run(() -> {
            Object first = Stage.call(rack, "getToken");
            h.assertTrue(holds(workshop, first), "the sawmill lost its recipe");
            h.assertTrue(holds(other, first) && !holds(other, taughtAgain), "the second building is left with a recipe that will not be loaded again");
            CompoundTag saved = new CompoundTag();
            Stage.call(manager, "write", saved);
            Object loaded = Class.forName("com.minecolonies.core.colony.requestsystem.management.manager.StandardRecipeManager").getConstructor().newInstance();
            Stage.call(loaded, "read", saved);
            h.assertTrue(Stage.call(loaded, "getRecipe", first) != null, "the recipe is not loaded again");
            h.assertTrue(Stage.call(loaded, "getRecipe", taughtAgain) == null, "the double was expected to be dropped");
            MineCommunism.LOG.info("[racks] all right");
            h.succeed();
        }));
    }

    private interface Step { void go() throws Exception; }
    private static void run(Step s) {
        try { s.go(); } catch (RuntimeException e) { throw e; } catch (Exception e) { MineCommunism.LOG.error("[racks]", e); throw new IllegalStateException(e); }
    }

    /** A test server has no list of known players, and MineColonies does not load colonies without one. */
    public static boolean bring(net.minecraft.server.level.ServerLevel level) throws Exception {
        java.io.File f = new java.io.File("colonies.dat");
        if (!f.exists()) return false;
        if (brought) return true;
        brought = true;
        var services = net.minecraft.server.MinecraftServer.class.getDeclaredField("services");
        services.setAccessible(true);
        var s = (net.minecraft.server.Services) services.get(level.getServer());
        services.set(level.getServer(), new net.minecraft.server.Services(s.sessionService(), s.servicesKeySet(), s.profileRepository(),
                new net.minecraft.server.players.GameProfileCache(null, new java.io.File("known.json")) { @Override public java.util.Optional<com.mojang.authlib.GameProfile> get(java.util.UUID id) { return java.util.Optional.empty(); } }));
        var cap = (net.minecraftforge.common.capabilities.Capability<?>) Class.forName("com.minecolonies.core.MineColonies").getField("COLONY_MANAGER_CAP").get(null);
        Stage.call(Class.forName("com.minecolonies.core.colony.IColonyManagerCapability$Storage"), "readNBT", cap, level.getCapability(cap).orElseThrow(IllegalStateException::new), true,
                net.minecraft.nbt.NbtIo.readCompressed(f).getCompound("data").getCompound("minecolonies:colonymanager"));
        Stage.call(Stage.call(Class.forName("com.minecolonies.api.colony.IColonyManager"), "getInstance"), "onWorldLoad", level);
        return true;
    }

    private static boolean find() throws Exception {
        Object m = Stage.call(Class.forName("com.minecolonies.api.colony.IColonyManager"), "getInstance");
        manager = Stage.call(m, "getRecipeManager");
        Class<?> crafting = Class.forName("com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule");
        for (Object c : (List<?>) Stage.call(m, "getAllColonies"))
            for (Object b : ((Map<?, ?>) Stage.call(Stage.call(c, "getServerBuildingManager"), "getBuildings")).values()) {
                if (b.getClass().getSimpleName().equals("BuildingBuilder") && (sawmill == null || colony == c)) { builder = b; }
                for (Object k : (List<?>) Stage.call(b, "getModulesByType", crafting)) for (Object token : List.copyOf((List<?>) Stage.call(k, "getRecipes"))) {
                    Object r = Stage.call(manager, "getRecipe", token);
                    if (r == null || !output(r).is(rackItem())) continue;
                    colony = c; sawmill = b; workshop = k; rack = r;
                }
            }
        if (sawmill == null) return false;
        for (Object b : ((Map<?, ?>) Stage.call(Stage.call(colony, "getServerBuildingManager"), "getBuildings")).values()) if (b.getClass().getSimpleName().equals("BuildingBuilder")) builder = b;
        other = ((List<?>) Stage.call(builder, "getModulesByType", crafting)).get(0);
        MineCommunism.LOG.info("[racks] {} knows the rack, {} asks", sawmill, builder);
        return true;
    }
    private static net.minecraft.world.item.Item rackItem() { return ForgeRegistries.ITEMS.getValue(new ResourceLocation("minecolonies", "blockminecoloniesrack")); }
    private static ItemStack output(Object recipe) throws Exception { return (ItemStack) Stage.call(recipe, "getPrimaryOutput"); }
    private static boolean holds(Object module, Object token) throws Exception { return ((List<?>) Stage.call(module, "getRecipes")).contains(token); }

    /** What a builder does for a rack it is short of. */
    private static Object ask() throws Exception {
        Object wish = Class.forName("com.minecolonies.api.colony.requestsystem.requestable.Stack").getConstructor(ItemStack.class).newInstance(new ItemStack(rackItem()));
        return Stage.call(builder, "createRequest", wish, true);
    }
    private static Object resolver(Object token) throws Exception { return Stage.call(Stage.call(colony, "getRequestManager"), "getResolverForRequest", token); }
    private static String who(Object token) throws Exception { Object r = resolver(token); return r.getClass().getSimpleName(); }
    private static boolean sawmills(Object token) throws Exception { return ((java.util.Collection<?>) Stage.call(sawmill, "getResolvers")).contains(resolver(token)); }
}
