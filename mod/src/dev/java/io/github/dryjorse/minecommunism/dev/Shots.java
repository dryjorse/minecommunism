package io.github.dryjorse.minecommunism.dev;

import io.github.dryjorse.minecommunism.ChecklistScreen;
import io.github.dryjorse.minecommunism.MineCommunism;
import io.github.dryjorse.minecommunism.Store;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Not part of the mod's jar. With -Pshots=script.txt the game opens the window, follows the script and quits.
 * Script lines: wait N | shot NAME | click X Y (window pixels / gui scale) | type TEXT | key CODE | scroll N | build ID | my | close | open | theme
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
        MineCommunism.LOG.info("[shots] {} | phase {} {}", line, Store.get().phase(), Store.get().message());
        switch (p[0]) {
            case "wait" -> wait = Integer.parseInt(a);
            case "shot" -> Screenshot.grab(mc.gameDirectory, a + ".png", mc.getMainRenderTarget(), c -> {});
            case "click" -> { String[] q = a.split(" "); screen.mouseClicked(Double.parseDouble(q[0]), Double.parseDouble(q[1]), 0); }
            case "type" -> { for (char c : a.toCharArray()) screen.charTyped(c, 0); }
            case "key" -> screen.keyPressed(Integer.parseInt(a), 0, 0);
            case "scroll" -> screen.mouseScrolled(0, 0, -Double.parseDouble(a));
            case "build" -> screen.show(a, 0);
            case "my" -> screen.show(null, 0);
            case "close" -> mc.setScreen(new TitleScreen());
            case "open" -> open(mc);
            default -> { }
        }
    }

    private static void open(Minecraft mc) { screen = new ChecklistScreen(null); mc.setScreen(screen); }
}
