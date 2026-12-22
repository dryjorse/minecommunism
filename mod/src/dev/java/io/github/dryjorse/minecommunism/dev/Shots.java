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
 * Script lines: wait N | shot NAME | click X Y (window pixels / gui scale) | type TEXT | key CODE | scroll N | build ID | my | close | open
 * tab MY|BUILDS|CRAFTS|PLAYERS | on LABEL (clicks a visible button, option or field) | clip FILE, saveclip FILE (clipboard)
 * colony NAME NICK:RANK... (founds a MineColonies colony, or adds the players to it; ranks: 1 officer, 2 friend, 3 neutral, 4 hostile)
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
            open(mc);
        }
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
            case "scroll" -> screen.mouseScrolled(0, 0, -Double.parseDouble(a));
            case "build" -> screen.show(a, 0);
            case "tab" -> screen.tab(a);
            case "on" -> { if (!screen.clickOn(a.replace("last ", ""), a.startsWith("last "))) MineCommunism.LOG.error("[shots] NOT FOUND: {}", a); }
            case "clip" -> mc.keyboardHandler.setClipboard(Files.readString(Path.of(a)));
            case "saveclip" -> Files.writeString(Path.of(a), mc.keyboardHandler.getClipboard());
            case "my" -> screen.show(null, 0);
            case "close" -> mc.setScreen(new TitleScreen());
            case "open" -> open(mc);
            case "world" -> {
                mc.createWorldOpenFlows().createFreshLevel("shots-" + System.currentTimeMillis(),
                        new LevelSettings("shots", GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT),
                        new WorldOptions(1, false, false), r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions());
                wait = 100;
            }
            case "press" -> {
                mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), Integer.parseInt(a), 0, 1, 0);
                mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), Integer.parseInt(a), 0, 0, 0);
            }
            case "colony" -> { String[] q = a.split(" "); mc.getSingleplayerServer().execute(() -> colony(mc, q[0], q)); }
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
    private static Object founded;

    private static void open(Minecraft mc) { screen = new ChecklistScreen(null); mc.setScreen(screen); }
}
