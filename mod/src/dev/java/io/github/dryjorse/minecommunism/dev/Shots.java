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
 * Script lines: wait N | shot NAME | click X Y (window pixels / gui scale) | type TEXT | key CODE | wheel N | build ID or its number | my | close | open
 * tab MY|BUILDS|CRAFTS|PLAYERS | on LABEL (clicks a visible button, option or field) | clip FILE, saveclip FILE (clipboard)
 * colony NAME NICK:RANK... (founds a MineColonies colony, or adds the players to it; ranks: 1 officer, 2 friend, 3 neutral, 4 hostile)
 * builder (places a builder's hut near the player and hires a citizen) | order (the hut is ordered to be built) | cancel (the order is dropped)
 * leave (closes a window) | unfold KEY
 * hut ITEM N (puts things into the hut)
 * warehouse (places one) | store ITEM N (puts things into it) | run COMMAND | lan (others may join, port 25598) | gone (deletes the colony)
 * actor ID X Y Z YAW FLAG|- [slim|cape] (a player made of air, only in this game; FLAG as [["b",15],["cr",6]]) | move ID VX VY VZ | pose ID STANDING|CROUCHING|... | wear ID SLOT ITEM | ride ID
 * film PREFIX (a picture every tick, empty: stop) | cam X Y Z YAW PITCH | self | view back|front|first | hide on|off | uncap | fps LABEL (counts for the next 100 ticks)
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
        actors(mc);
        if (film != null) Screenshot.grab(mc.gameDirectory, film + String.format("-%03d.png", frame++), mc.getMainRenderTarget(), c -> {});
        if (script == null) {
            if (!(mc.screen instanceof TitleScreen) && mc.level == null && at == 0 && wait-- > 0) return;
            // "joined" first: the player is on the way to a server
            if (Files.readAllLines(Path.of(file)).get(0).equals("joined") && mc.player == null) return;
            script = Files.readAllLines(Path.of(file));
            wait = 20;
            mc.options.pauseOnLostFocus = false;
            if (!script.get(0).equals("joined") && System.getProperty("minecommunism.stage") == null) open(mc);
        }
        if (mc.screen instanceof net.minecraft.client.gui.screens.PauseScreen) mc.setScreen(null); // the window lost focus: the game must go on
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
            case "build" -> { var all = Store.get().state().builds; screen.show(a.matches("\\d") ? all.get(Integer.parseInt(a)).id : a, 0); }
            case "section" -> screen.section(a);
            case "tab" -> screen.tab(a);
            case "on" -> { if (!screen.clickOn(a.replace("last ", ""), a.startsWith("last "))) MineCommunism.LOG.error("[shots] NOT FOUND: {}", a); }
            case "clip" -> mc.keyboardHandler.setClipboard(Files.readString(Path.of(a)));
            case "saveclip" -> Files.writeString(Path.of(a), mc.keyboardHandler.getClipboard());
            case "my" -> screen.show(null, 0);
            case "close" -> mc.setScreen(new TitleScreen());
            case "open" -> open(mc);
            case "rejoin" -> { // like a server restart: everything is read from disk again
                mc.level.disconnect(); mc.clearLevel(new TitleScreen());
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
            case "lands" -> MineCommunism.LOG.info("[shots] LANDS {}: {}", a, io.github.dryjorse.minecommunism.MapBorders.count());
            case "enter" -> { mc.createWorldOpenFlows().loadLevel(new TitleScreen(), a); wait = 100; }
            case "press" -> {
                mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), Integer.parseInt(a), 0, 1, 0);
                mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), Integer.parseInt(a), 0, 0, 0);
            }
            case "fly", "colony", "cuts", "shop", "teach", "builder", "order", "hut", "cancel", "finish", "go", "place", "warehouse", "store", "lan", "gone", "flag", "kick", "pack" -> mc.player.connection.sendCommand("stage " + line);
            case "run" -> mc.player.connection.sendCommand(a);
            case "actor" -> {
                String[] q = a.split(" ");
                java.util.UUID id = java.util.UUID.nameUUIDFromBytes(q[0].getBytes());
                // the last bit of the id's hash decides between the wide and the slim model
                while (net.minecraft.client.resources.DefaultPlayerSkin.getSkinModelName(id).equals("slim") != (q.length > 6 && q[6].equals("slim"))) id = new java.util.UUID(id.getMostSignificantBits(), id.getLeastSignificantBits() + 1);
                var x = new net.minecraft.client.player.RemotePlayer(mc.level, new com.mojang.authlib.GameProfile(id, q[0])) {
                    // "cape": as if the account had a cape of the game itself
                    @Override public boolean isCapeLoaded() { return q.length > 6 && q[6].equals("cape"); }
                    @Override public net.minecraft.resources.ResourceLocation getCloakTextureLocation() { return isCapeLoaded() ? new net.minecraft.resources.ResourceLocation("textures/entity/bed/red.png") : null; }
                };
                double px = Double.parseDouble(q[1]), py = Double.parseDouble(q[2]), pz = Double.parseDouble(q[3]); float yaw = Float.parseFloat(q[4]);
                x.moveTo(px, py, pz, yaw, 0); x.yHeadRot = x.yBodyRot = x.yHeadRotO = x.yBodyRotO = yaw;
                x.xCloak = x.xCloakO = px; x.yCloak = x.yCloakO = py; x.zCloak = x.zCloakO = pz;
                x.getEntityData().set(new net.minecraft.network.syncher.EntityDataAccessor<>(17, net.minecraft.network.syncher.EntityDataSerializers.BYTE), (byte) 127);
                mc.level.addPlayer(x.getId(), x);
                actors.put(q[0], x); speed.put(q[0], new double[3]);
                if (!q[5].equals("-")) flags.add(id.toString(), com.google.gson.JsonParser.parseString(q[5]));
                io.github.dryjorse.minecommunism.Cape.accept(flags);
                wait = 0;
            }
            case "move" -> { String[] q = a.split(" "); speed.put(q[0], new double[]{Double.parseDouble(q[1]), Double.parseDouble(q[2]), Double.parseDouble(q[3])}); actors.get(q[0]).setSprinting(q.length > 4); wait = 0; }
            case "pose" -> { String[] q = a.split(" "); actors.get(q[0]).setPose(net.minecraft.world.entity.Pose.valueOf(q[1])); actors.get(q[0]).setShiftKeyDown(q[1].equals("CROUCHING")); wait = 0; }
            case "wear" -> { String[] q = a.split(" "); actors.get(q[0]).setItemSlot(net.minecraft.world.entity.EquipmentSlot.byName(q[1]), new net.minecraft.world.item.ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation(q[2])))); wait = 0; }
            case "inventory" -> mc.setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            case "prefer" -> { io.github.dryjorse.minecommunism.Cape.packs = a.equals("pack") ? new java.util.HashSet<>(actors.values().stream().map(x -> x.getUUID()).toList()) : java.util.Set.of(); wait = 0; }
            case "hood" -> { io.github.dryjorse.minecommunism.Cape.hoods = a.equals("on") ? new java.util.HashSet<>(actors.values().stream().map(x -> x.getUUID()).toList()) : java.util.Set.of(); wait = 0; }
            case "look" -> { String[] q = a.split(" "); var x = actors.get(q[0]); x.yHeadRot = x.yHeadRotO = x.getYRot() + Float.parseFloat(q[1]); x.setXRot(Float.parseFloat(q[2])); x.xRotO = x.getXRot(); speed.remove(q[0]); wait = 0; }
            case "radar" -> { // the actor as a player the server tells JourneyMap about: in the list of players and in the map's own
                var x = actors.get(a);
                var c = mc.getConnection();
                for (var fd : c.getClass().getDeclaredFields()) if (java.util.Map.class.isAssignableFrom(fd.getType())) {
                    fd.setAccessible(true);
                    @SuppressWarnings("unchecked") var m = (java.util.Map<Object, Object>) fd.get(c);
                    if (m != null && m.get(mc.player.getUUID()) instanceof net.minecraft.client.multiplayer.PlayerInfo) m.put(x.getUUID(), new net.minecraft.client.multiplayer.PlayerInfo(x.getGameProfile(), false));
                }
                Class<?> r = Class.forName("journeymap.common.util.PlayerRadarManager");
                @SuppressWarnings("unchecked") var known = (java.util.Map<Object, Object>) r.getMethod("getPlayers").invoke(r.getMethod("getInstance").invoke(null));
                known.put(x.getUUID(), x);
                wait = 0;
            }
            case "hoods" -> MineCommunism.LOG.info("[shots] HOODS {}: {}", a, io.github.dryjorse.minecommunism.Cape.hoods.size());
            case "mapped" -> { // whom JourneyMap is about to show
                var l = (List<?>) Class.forName("journeymap.client.model.entity.EntityHelper").getMethod("getPlayersNearby").invoke(null);
                StringBuilder b = new StringBuilder();
                for (Object o : l) { Object en = ((java.lang.ref.WeakReference<?>) o.getClass().getField("entityRef").get(o)).get(); b.append(en instanceof net.minecraft.world.entity.player.Player q ? q.getGameProfile().getName() : String.valueOf(en)).append(' '); }
                MineCommunism.LOG.info("[shots] MAPPED {}: {} of {} [{}]", a, l.size(), mc.level.players().size(), b);
            }
            case "swing" -> { actors.get(a).swing(net.minecraft.world.InteractionHand.MAIN_HAND); wait = 0; }
            case "ride" -> {
                var x = actors.get(a); var horse = net.minecraft.world.entity.EntityType.HORSE.create(mc.level);
                horse.moveTo(x.getX(), x.getY(), x.getZ(), x.getYRot(), 0); horse.yBodyRot = horse.yBodyRotO = x.getYRot(); horse.setNoAi(true);
                mc.level.putNonPlayerEntity(horse.getId(), horse); x.startRiding(horse, true); speed.remove(a); wait = 0;
            }
            case "film" -> { film = a.isEmpty() ? null : a; frame = 0; wait = 0; }
            case "view" -> mc.options.setCameraType(a.equals("first") ? net.minecraft.client.CameraType.FIRST_PERSON : a.equals("back") ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            case "hide" -> mc.options.hideGui = a.equals("on");
            case "await" -> { if (mc.getSingleplayerServer().getPlayerCount() < 2) at--; wait = 10; } // until somebody joins
            case "uncap" -> { mc.options.enableVsync().set(false); mc.options.framerateLimit().set(260); }
            case "fps" -> { drawn = 0; from = System.nanoTime(); label = a; wait = 100; }
            case "flags" -> { io.github.dryjorse.minecommunism.Cape.accept(a.equals("on") ? flags : new com.google.gson.JsonObject()); wait = 0; }
            case "load" -> { // a backpack
                Class.forName("com.tiviacz.travelersbackpack.capability.CapabilityUtils").getMethod("equipBackpack", net.minecraft.world.entity.player.Player.class, net.minecraft.world.item.ItemStack.class)
                        .invoke(null, actors.get(a), new net.minecraft.world.item.ItemStack(net.minecraftforge.registries.ForgeRegistries.ITEMS.getValue(new net.minecraft.resources.ResourceLocation("travelersbackpack", "standard"))));
                wait = 0;
            }
            case "follow" -> { // ID DISTANCE YAW PITCH SPIN: the camera stays with the actor
                String[] q = a.split(" ");
                target = actors.get(q[0]); far = Double.parseDouble(q[1]); spin = Float.parseFloat(q[4]);
                eye = net.minecraft.world.entity.EntityType.MARKER.create(mc.level);
                eye.setYRot(Float.parseFloat(q[2])); eye.setXRot(Float.parseFloat(q[3])); place(); place();
                mc.setCameraEntity(eye); wait = 0;
            }
            case "self" -> mc.setCameraEntity(mc.player);
            case "cam" -> {
                String[] q = a.split(" ");
                var eye = net.minecraft.world.entity.EntityType.MARKER.create(mc.level);
                eye.moveTo(Double.parseDouble(q[0]), Double.parseDouble(q[1]), Double.parseDouble(q[2]), Float.parseFloat(q[3]), Float.parseFloat(q[4]));
                eye.xo = eye.getX(); eye.yo = eye.getY(); eye.zo = eye.getZ(); eye.yRotO = eye.getYRot(); eye.xRotO = eye.getXRot();
                mc.setCameraEntity(eye); wait = 0;
            }
            case "stroke" -> screen.stroke(java.util.Arrays.stream(a.split(" ")).mapToInt(Integer::parseInt).toArray());
            case "drop" -> screen.onFilesDrop(List.of(Path.of(a)));
            case "drawn" -> { // ACTOR FILE: a flag somebody has drawn, as the server sends it
                String[] q = a.split(" ");
                var who = new com.google.gson.JsonObject(); var all = new com.google.gson.JsonObject();
                who.addProperty(actors.get(q[0]).getUUID().toString(), "c"); all.addProperty("c", Files.readString(Path.of(q[1])).trim());
                io.github.dryjorse.minecommunism.Cape.draw(who, all); wait = 0;
            }
            case "unfold" -> screen.unfold(a);
            case "leave" -> mc.setScreen(null);
            default -> { }
        }
    }

    private static final java.util.Map<String, net.minecraft.client.player.RemotePlayer> actors = new java.util.LinkedHashMap<>();
    private static final java.util.Map<String, double[]> speed = new java.util.HashMap<>();
    private static final com.google.gson.JsonObject flags = new com.google.gson.JsonObject();
    private static String film, label; private static int frame; private static long drawn, from;
    @SubscribeEvent public static void frame(TickEvent.RenderTickEvent e) { if (e.phase == TickEvent.Phase.END) drawn++; }
    private static net.minecraft.client.player.RemotePlayer target; private static net.minecraft.world.entity.Entity eye; private static double far; private static float spin;
    private static void place() {
        eye.xo = eye.getX(); eye.yo = eye.getY(); eye.zo = eye.getZ(); eye.yRotO = eye.getYRot(); eye.xRotO = eye.getXRot();
        eye.setYRot(eye.getYRot() + spin);
        var d = net.minecraft.world.phys.Vec3.directionFromRotation(eye.getXRot(), eye.getYRot()).scale(-far);
        eye.setPos(target.getX() + d.x, target.getY() + 1.05 + d.y, target.getZ() + d.z);
    }
    /** They move as other players do: the game gets their new place every tick and walks them there. */
    private static void actors(Minecraft mc) {
        if (label != null && wait == 1) { MineCommunism.LOG.info("[shots] FPS {}: {}", label, Math.round(drawn * 1e9 / (System.nanoTime() - from))); label = null; }
        if (target != null) place();
        actors.forEach((n, p) -> { double[] v = speed.get(n); if (v != null) p.lerpTo(p.getX() + v[0], p.getY() + v[1], p.getZ() + v[2], p.getYRot(), 0, 1, false); });
    }
    private static String folder;
    private static void open(Minecraft mc) { screen = new ChecklistScreen(null); mc.setScreen(screen); }
}
