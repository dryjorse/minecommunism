package io.github.dryjorse.minecommunism.dev;

import com.mojang.brigadier.arguments.StringArgumentType;
import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.List;

/** Not part of the mod's jar. The command /stage makes colonies and builders on the server, for the scripts of {@link Shots}. */
@Mod.EventBusSubscriber(modid = MineCommunism.ID)
public final class Stage {
    @SubscribeEvent public static void commands(RegisterCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("stage").then(Commands.argument("what", StringArgumentType.greedyString()).executes(c -> {
            String[] p = StringArgumentType.getString(c, "what").split(" ", 2);
            String[] a = (p.length > 1 ? p[1] : "").split(" ");
            try {
                if (p[0].equals("fly")) { // fly WORLD X Y Z
                    var w = c.getSource().getServer().getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION, new net.minecraft.resources.ResourceLocation(a[0])));
                    ServerPlayer who = c.getSource().getPlayerOrException();
                    who.setGameMode(GameType.SPECTATOR);
                    who.teleportTo(w, Double.parseDouble(a[1]), Double.parseDouble(a[2]), Double.parseDouble(a[3]), 180, 30);
                    return 1;
                }
                if (p[0].equals("colony")) colony(c.getSource().getPlayerOrException(), a[0], a); else builder(c.getSource().getPlayerOrException(), p[0], a); }
            catch (Exception x) { MineCommunism.LOG.error("[shots] stage " + p[0], x); }
            return 1;
        })));
    }

    /** By reflection: only a run with the real MineColonies needs this. */
    private static void colony(ServerPlayer player, String name, String[] nicks) {
        try {
            Class<?> im = Class.forName("com.minecolonies.api.colony.IColonyManager"), ic = Class.forName("com.minecolonies.api.colony.IColony"),
                    ip = Class.forName("com.minecolonies.api.colony.permissions.IPermissions"), rank = Class.forName("com.minecolonies.api.colony.permissions.Rank");
            Object m = im.getMethod("getInstance").invoke(null);
            if (founded == null) founded = im.getMethod("createColony", net.minecraft.world.level.Level.class, net.minecraft.core.BlockPos.class, net.minecraft.world.entity.player.Player.class, String.class, String.class)
                    .invoke(m, player.level(), player.blockPosition(), player, name, "Medieval Oak");
            Object p = ic.getMethod("getPermissions").invoke(founded);
            for (int k = 1; k < nicks.length; k++) {
                String[] q = nicks[k].split(":");
                ip.getMethod("addPlayer", java.util.UUID.class, String.class, rank).invoke(p, java.util.UUID.nameUUIDFromBytes(q[0].getBytes()), q[0], ip.getMethod("getRank", int.class).invoke(p, Integer.parseInt(q[1])));
            }
            MineCommunism.LOG.info("[shots] colony {} ready", founded);
        } catch (Exception e) { MineCommunism.LOG.error("[shots] colony", e); }
    }
    private static Object founded, hut, shop;
    private static net.minecraft.core.BlockPos hutPos, storePos;

    /** The first public method with this name that takes these arguments. */
    public static Object call(Object on, String name, Object... args) throws Exception {
        Class<?> c = on instanceof Class<?> k ? k : on.getClass();
        for (var m : c.getMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            boolean fits = true;
            for (int i = 0; i < args.length; i++) {
                Class<?> t = m.getParameterTypes()[i];
                if (args[i] != null && !t.isPrimitive() && !t.isInstance(args[i])) fits = false;
            }
            if (!fits) continue;
            m.setAccessible(true);
            return m.invoke(on instanceof Class<?> ? null : on, args);
        }
        throw new NoSuchMethodException(c + "." + name);
    }

    private static void builder(ServerPlayer player, String what, String[] a) throws Exception {
        var level = player.level();
        switch (what) {
            case "builder" -> {
                hutPos = player.blockPosition().offset(6, 0, 6);
                var block = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(new net.minecraft.resources.ResourceLocation("minecolonies", "blockhutbuilder"));
                level.setBlockAndUpdate(hutPos, block.defaultBlockState());
                call(block, "onBlockPlacedByBuildTool", level, hutPos, level.getBlockState(hutPos), player, new net.minecraft.world.item.ItemStack(block), false, "Medieval Oak", "fundamentals/builder1.blueprint");
                hut = call(call(founded, "getServerBuildingManager"), "getBuilding", hutPos);
                Object citizens = call(founded, "getCitizenManager");
                Object data = call(citizens, "createAndRegisterCivilianData");
                call(citizens, "spawnOrCreateCitizen", data, level, player.blockPosition().offset(3, 0, 3));
                Object worker = call(hut, "getModule", Class.forName("com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule"), (java.util.function.Predicate<Object>) m -> true);
                MineCommunism.LOG.info("[shots] hut {} hired {}", hut, call(worker, "assignCitizen", data));
            }
            case "shop" -> { // shop sawmill craftsmanship/carpentry/sawmill1 DX: built, with a worker
                var at = player.blockPosition().offset(Integer.parseInt(a[2]), 0, -8);
                var block = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(new net.minecraft.resources.ResourceLocation("minecolonies", "blockhut" + a[0]));
                level.setBlockAndUpdate(at, block.defaultBlockState());
                call(block, "onBlockPlacedByBuildTool", level, at, level.getBlockState(at), player, new net.minecraft.world.item.ItemStack(block), false, "Medieval Oak", a[1] + ".blueprint");
                shop = call(call(founded, "getServerBuildingManager"), "getBuilding", at);
                call(shop, "setBuildingLevel", 1);
                Object citizens = call(founded, "getCitizenManager"), data = call(citizens, "createAndRegisterCivilianData");
                call(citizens, "spawnOrCreateCitizen", data, level, player.blockPosition().offset(3, 0, 3));
                Object worker = call(shop, "getModule", Class.forName("com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule"), (java.util.function.Predicate<Object>) m -> true);
                MineCommunism.LOG.info("[shots] shop {} hired {}", shop, call(worker, "assignCitizen", data));
            }
            case "teach" -> { // teach oak_planks:4 oak_log:1 …
                Class<?> storage = Class.forName("com.minecolonies.api.crafting.ItemStorage");
                List<Object> in = new java.util.ArrayList<>();
                net.minecraft.world.item.ItemStack out = null;
                for (String x : a) {
                    String[] q = x.split(":");
                    var st = new net.minecraft.world.item.ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(q[0])), Integer.parseInt(q[1]));
                    if (out == null) out = st; else in.add(storage.getConstructor(net.minecraft.world.item.ItemStack.class).newInstance(st));
                }
                Object r = call(call(call(call(call(Class.forName("com.minecolonies.api.crafting.RecipeStorage"), "builder"), "withInputs", in), "withPrimaryOutput", out), "withGridSize", 3), "build");
                Object token = call(call(call(Class.forName("com.minecolonies.api.colony.IColonyManager"), "getInstance"), "getRecipeManager"), "checkOrAddRecipe", r);
                call(call(shop, "getModule", Class.forName("com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule"), (java.util.function.Predicate<Object>) m -> true), "addRecipeToList", token, false);
            }
            case "cuts" -> { // "cuts oak_log 300 -spruce_sapling": the hut placed last has brought this much today; with a minus: the sapling is forbidden
                for (String x : a) if (x.startsWith("-")) {
                    Object list = call(shop, "getModule", Class.forName("com.minecolonies.core.colony.buildings.modules.ItemListModule"), (java.util.function.Predicate<Object>) m -> true);
                    call(list, "addItem", Class.forName("com.minecolonies.api.crafting.ItemStorage").getConstructor(net.minecraft.world.item.ItemStack.class).newInstance(new net.minecraft.world.item.ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(x.substring(1))))));
                }
                Object st = call(call(shop, "getModule", Class.forName("com.minecolonies.core.colony.buildings.modules.BuildingStatisticsModule"), (java.util.function.Predicate<Object>) m -> true), "getBuildingStatisticsManager");
                call(st, "incrementBy", "item_obtained;block.minecraft." + a[0], Integer.parseInt(a[1]), call(founded, "getDay"));
            }
            case "order" -> { // "order 3": the hut is taken for a second-level one and ordered up to the third
                if (a.length > 0 && a[0].matches("\\d")) call(hut, "setBuildingLevel", Integer.parseInt(a[0]) - 1);
                call(hut, "requestUpgrade", player, hutPos); MineCommunism.LOG.info("[shots] orders {}", call(call(founded, "getWorkManager"), "getWorkOrders")); }
            case "place" -> { // what the builder does with every block: takes it out of the hut and off the list
                var stack = new net.minecraft.world.item.ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(a[0])));
                int n = Integer.parseInt(a[1]);
                call(call(hut, "getModule", Class.forName("com.minecolonies.core.colony.buildings.modules.BuildingResourcesModule"), (java.util.function.Predicate<Object>) m -> true), "reduceNeededResource", stack, n);
                var chest = level.getBlockEntity(hutPos).getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER).orElseThrow(IllegalStateException::new);
                for (int i = 0; i < chest.getSlots() && n > 0; i++) if (chest.getStackInSlot(i).is(stack.getItem())) n -= chest.extractItem(i, n, false).getCount();
            }
            case "go" -> { var sp = player; int x = Integer.parseInt(a[0]); sp.teleportTo(sp.getX() + x, sp.getY() + (x > 0 ? 60 : -60), sp.getZ()); sp.getAbilities().mayfly = true; sp.getAbilities().flying = x > 0; sp.onUpdateAbilities(); }
            case "finish" -> { // the order goes first, the new level a little later
                builder(player, "cancel", a);
                call(hut, "setBuildingLevel", Integer.parseInt(a[0])); call(hut, "markDirty");
            }
            case "cancel" -> { Object wm = call(founded, "getWorkManager"); for (Object o : List.copyOf(((java.util.Map<?, ?>) call(wm, "getWorkOrders")).values())) call(wm, "removeWorkOrder", call(o, "getID")); }
            case "warehouse" -> {
                storePos = player.blockPosition().offset(-6, 0, 6);
                var block = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getValue(new net.minecraft.resources.ResourceLocation("minecolonies", "blockhutwarehouse"));
                level.setBlockAndUpdate(storePos, block.defaultBlockState());
                call(block, "onBlockPlacedByBuildTool", level, storePos, level.getBlockState(storePos), player, new net.minecraft.world.item.ItemStack(block), false, "Medieval Oak", "craftsmanship/storage/warehouse1.blueprint");
            }
            case "flag" -> call(founded, "setColonyFlag", ((net.minecraft.nbt.CompoundTag) net.minecraft.nbt.TagParser.parseTag("{F:" + String.join(" ", a) + "}")).getList("F", 10));
            case "kick" -> { Object p = call(founded, "getPermissions"); call(p, "removePlayer", java.util.UUID.nameUUIDFromBytes(a[0].getBytes())); }
            case "pack" -> Class.forName("com.tiviacz.travelersbackpack.capability.CapabilityUtils").getMethod("equipBackpack", net.minecraft.world.entity.player.Player.class, net.minecraft.world.item.ItemStack.class)
                    .invoke(null, player, new net.minecraft.world.item.ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation("travelersbackpack", "standard"))));
            case "lan" -> { level.getServer().publishServer(GameType.CREATIVE, false, 25598); level.getServer().setUsesAuthentication(false); }
            case "gone" -> { Object m = call(Class.forName("com.minecolonies.api.colony.IColonyManager"), "getInstance"); call(m, "deleteColonyByDimension", call(founded, "getID"), false, level.dimension()); }
            default -> {
                var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(a[0]));
                var chest = level.getBlockEntity(what.equals("store") ? storePos : hutPos).getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER).orElseThrow(IllegalStateException::new);
                for (int n = Integer.parseInt(a[1]); n > 0; n -= 64) net.minecraftforge.items.ItemHandlerHelper.insertItem(chest, new net.minecraft.world.item.ItemStack(item, Math.min(64, n)), false);
            }
        }
    }
}
