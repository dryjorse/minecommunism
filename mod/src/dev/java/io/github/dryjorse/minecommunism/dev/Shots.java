package io.github.dryjorse.minecommunism.dev;

import io.github.dryjorse.minecommunism.ChecklistScreen;
import io.github.dryjorse.minecommunism.MineCommunism;
import io.github.dryjorse.minecommunism.Store;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Not part of the mod's jar. With -Pshots=script.txt the game opens the window, follows the script and quits.
 * Script lines: wait N | shot NAME | click X Y (window pixels / gui scale) | type TEXT | key CODE | wheel N | build ID | my | close | open
 * tab MY|BUILDS|CRAFTS|PLAYERS | on LABEL (clicks a visible button, option or field) | clip FILE, saveclip FILE (clipboard)
 * colony NAME NICK:RANK... (founds a MineColonies colony, or adds the players to it; ranks: 1 officer, 2 friend, 3 neutral, 4 hostile)
 * builder (places a builder's hut near the player and hires a citizen) | order (the hut is ordered to be built) | cancel (the order is dropped)
 * scroll give|air|ground (a resource scroll bound to the hut; then used through the real client) | leave (closes a window) | blur on|off (hides the current order's number)
 * hut ITEM N (puts things into the hut) | dump (logs what the client knows about builders)
 * world (creates and enters a flat world) | press CODE (through the game's own keyboard handler)
 */
@Mod.EventBusSubscriber(modid = MineCommunism.ID, value = Dist.CLIENT)
public final class Shots {
    private static List<String> script;
    private static int at, wait = 40;
    private static ChecklistScreen screen;

    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent e) throws Exception {
        String file = System.getProperty("minecommunism.shots");
        if (file == null || e.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.getOverlay() != null) return;
        if (script == null) {
            if (!(mc.screen instanceof TitleScreen) && mc.level == null && at == 0 && wait-- > 0) return;
            script = Files.readAllLines(Path.of(file));
            wait = 20;
            mc.options.pauseOnLostFocus = false;
            open(mc);
        }
        if (mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen) mc.setScreen(null); // the window lost focus: the game must go on
        if (blur && mc.level != null) blur(mc);
        if (wait-- > 0) return;
        if (at >= script.size()) { mc.stop(); return; }
        String line = script.get(at++).trim();
        String[] p = line.split(" ", 2);
        String a = p.length > 1 ? p[1] : "";
        wait = 4;
        MineCommunism.LOG.info("[shots] {} | screen {} | phase {} {}", line, mc.screen == null ? "none" : mc.screen.getClass().getSimpleName(), Store.get().phase(), Store.get().message());
        switch (p[0]) {
            case "wait" -> wait = Integer.parseInt(a);
            case "shot" -> Screenshot.grab(mc.gameDirectory, a + ".png", mc.getMainRenderTarget(), c -> {});
            case "click" -> { String[] q = a.split(" "); screen.mouseClicked(Double.parseDouble(q[0]), Double.parseDouble(q[1]), 0); }
            case "type" -> { for (char c : a.toCharArray()) screen.charTyped(c, 0); }
            case "key" -> screen.keyPressed(Integer.parseInt(a), 0, 0);
            case "wheel" -> screen.mouseScrolled(0, 0, -Double.parseDouble(a));
            case "build" -> screen.show(a, 0);
            case "tab" -> screen.tab(a);
            case "on" -> { if (!screen.clickOn(a.replace("last ", ""), a.startsWith("last "))) MineCommunism.LOG.error("[shots] NOT FOUND: {}", a); }
            case "clip" -> mc.keyboardHandler.setClipboard(Files.readString(Path.of(a)));
            case "saveclip" -> Files.writeString(Path.of(a), mc.keyboardHandler.getClipboard());
            case "my" -> screen.show(null, 0);
            case "close" -> mc.setScreen(new TitleScreen());
            case "open" -> open(mc);
            case "rejoin" -> { // like a server restart: everything is read from disk again
                mc.level.disconnect(); mc.clearLevel(new TitleScreen());
                founded = hut = null;
                mc.createWorldOpenFlows().loadLevel(new TitleScreen(), folder);
                wait = 100;
            }
            case "world" -> {
                folder = "shots-" + System.currentTimeMillis();
                mc.createWorldOpenFlows().createFreshLevel(folder,
                        new LevelSettings("shots", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(1, false, false), r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
                wait = 100;
            }
            case "press" -> {
                mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), Integer.parseInt(a), 0, 1, 0);
                mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), Integer.parseInt(a), 0, 0, 0);
            }
            case "colony" -> { String[] q = a.split(" "); mc.getSingleplayerServer().execute(() -> colony(mc, q[0], q)); }
            case "builder", "order", "hut", "cancel", "finish", "go", "place" -> mc.getSingleplayerServer().execute(() -> { try { builder(mc, p[0], a.split(" ")); } catch (Exception x) { MineCommunism.LOG.error("[shots] " + line, x); } });
            case "scroll" -> {
                var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation("minecolonies", "resourcescroll"));
                var hand = net.minecraft.world.InteractionHand.MAIN_HAND;
                if (a.equals("give")) mc.getSingleplayerServer().execute(() -> {
                    var stack = new net.minecraft.world.item.ItemStack(item);
                    var tag = stack.getOrCreateTag();
                    tag.putInt("colony", 1);
                    var pos = new net.minecraft.nbt.CompoundTag();
                    pos.putInt("x", hutPos.getX()); pos.putInt("y", hutPos.getY()); pos.putInt("z", hutPos.getZ());
                    tag.put("builder", pos);
                    mc.getSingleplayerServer().getPlayerList().getPlayers().get(0).setItemInHand(hand, stack);
                });
                else if (a.equals("ground")) {
                    var below = mc.player.blockPosition().below();
                    mc.gameMode.useItemOn(mc.player, hand, new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(below), net.minecraft.core.Direction.UP, below, false));
                } else mc.gameMode.useItem(mc.player, hand);
            }
            case "blur" -> blur = a.equals("on");
            case "leave" -> mc.setScreen(null);
            case "dump" -> { try { dump(mc); } catch (Exception x) { MineCommunism.LOG.error("[shots] dump", x); } }
            default -> { }
        }
    }

    /** By reflection: only a run with the real MineColonies needs this. */
    private static void colony(Minecraft mc, String name, String[] nicks) {
        try {
            var player = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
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
    private static boolean blur;
    /** As if MineColonies named an order the client does not know. */
    private static void blur(Minecraft mc) throws Exception {
        for (Object c : (Iterable<?>) call(call(Class.forName("com.minecolonies.api.colony.IColonyManager"), "getInstance"), "getColonyViews", mc.level))
            for (Object b : ((java.util.Map<?, ?>) call(call(c, "getClientBuildingManager"), "getBuildings")).values()) {
                Object v = call(b, "getModuleViewByType", Class.forName("com.minecolonies.core.colony.buildings.moduleviews.BuildingResourcesModuleView"));
                if (v == null) continue;
                var f = v.getClass().getDeclaredField("workOrderId");
                f.setAccessible(true);
                f.setInt(v, 999);
            }
    }
    private static String folder;
    private static Object founded, hut;
    private static net.minecraft.core.BlockPos hutPos;

    /** The first public method with this name that takes these arguments. */
    private static Object call(Object on, String name, Object... args) throws Exception {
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

    private static void builder(Minecraft mc, String what, String[] a) throws Exception {
        var player = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0);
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
            case "order" -> { call(hut, "requestUpgrade", player, hutPos); MineCommunism.LOG.info("[shots] orders {}", call(call(founded, "getWorkManager"), "getWorkOrders")); }
            case "place" -> { // what the builder does with every block: takes it out of the hut and off the list
                var stack = new net.minecraft.world.item.ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(a[0])));
                int n = Integer.parseInt(a[1]);
                call(call(hut, "getModule", Class.forName("com.minecolonies.core.colony.buildings.modules.BuildingResourcesModule"), (java.util.function.Predicate<Object>) m -> true), "reduceNeededResource", stack, n);
                var chest = level.getBlockEntity(hutPos).getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER).orElseThrow(IllegalStateException::new);
                for (int i = 0; i < chest.getSlots() && n > 0; i++) if (chest.getStackInSlot(i).is(stack.getItem())) n -= chest.extractItem(i, n, false).getCount();
            }
            case "go" -> { var sp = (net.minecraft.server.level.ServerPlayer) player; int x = Integer.parseInt(a[0]); sp.teleportTo(sp.getX() + x, sp.getY() + (x > 0 ? 60 : -60), sp.getZ()); sp.getAbilities().mayfly = true; sp.getAbilities().flying = x > 0; sp.onUpdateAbilities(); }
            case "finish" -> { // the order goes first, the new level a little later
                builder(mc, "cancel", a);
                call(hut, "setBuildingLevel", Integer.parseInt(a[0])); call(hut, "markDirty");
            }
            case "cancel" -> { Object wm = call(founded, "getWorkManager"); for (Object o : List.copyOf(((java.util.Map<?, ?>) call(wm, "getWorkOrders")).values())) call(wm, "removeWorkOrder", call(o, "getID")); }
            default -> {
                var item = net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(a[0]));
                var chest = level.getBlockEntity(hutPos).getCapability(net.minecraftforge.common.capabilities.ForgeCapabilities.ITEM_HANDLER).orElseThrow(IllegalStateException::new);
                for (int n = Integer.parseInt(a[1]); n > 0; n -= 64) net.minecraftforge.items.ItemHandlerHelper.insertItem(chest, new net.minecraft.world.item.ItemStack(item, Math.min(64, n)), false);
            }
        }
    }

    private static void say(String s) throws Exception {
        Files.writeString(Path.of("dump.txt"), java.time.LocalTime.now().withNano(0) + " " + s + "\n", java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }
    private static void dump(Minecraft mc) throws Exception {
        for (Object c : (Iterable<?>) call(call(Class.forName("com.minecolonies.api.colony.IColonyManager"), "getInstance"), "getColonyViews", mc.level)) {
            for (Object o : (Iterable<?>) call(c, "getWorkOrders")) say("order " + call(o, "getID") + " " + ((net.minecraft.network.chat.Component) call(o, "getDisplayName")).getString().replace("\n", " / ") + " " + call(o, "getWorkOrderType") + " by " + call(o, "getClaimedBy") + " level " + call(o, "getTargetLevel") + " stage " + call(o, "getStage"));
            for (Object b : ((java.util.Map<?, ?>) call(call(c, "getClientBuildingManager"), "getBuildings")).values()) {
                Object v = call(b, "getModuleViewByType", Class.forName("com.minecolonies.core.colony.buildings.moduleviews.BuildingResourcesModuleView"));
                if (v == null) continue;
                StringBuilder s = new StringBuilder();
                for (Object r : ((java.util.Map<?, ?>) call(v, "getResources")).values()) s.append(call(r, "getName")).append(' ').append(call(r, "getAvailable")).append('/').append(call(r, "getAmount")).append(", ");
                say("builder " + call(b, "getID") + " order " + call(v, "getWorkOrderId") + " " + call(v, "getProgress") + "%: " + s);
            }
        }
    }

    private static void open(Minecraft mc) { screen = new ChecklistScreen(null); mc.setScreen(screen); }
}
