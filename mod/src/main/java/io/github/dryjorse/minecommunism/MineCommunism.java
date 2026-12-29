package io.github.dryjorse.minecommunism;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import io.github.dryjorse.minecommunism.server.Host;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

/** The build checklist inside the game. The data lives on the server, the window in the player's game. */
@Mod(MineCommunism.ID)
public class MineCommunism {
    public static final String ID = "minecommunism";
    public static final Logger LOG = LogUtils.getLogger();

    static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue DARK, MAP_FLAGS;
    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        DARK = b.comment("Dark window").define("dark", true);
        MAP_FLAGS = b.comment("The flag of a colony covers its whole land on the map; false: a small one at the town hall").define("mapFlags", true);
        SPEC = b.build();
    }

    public MineCommunism() {
        Net.init();
        Host.init();
        if (FMLEnvironment.dist == Dist.CLIENT) Client.init();
    }

    /** what the player has to press for the hood; asked only by the window */
    static String hoodKey() {
        String id = Client.HOOD.saveString(), letter = id.replace("key.keyboard.", "");
        // the game itself would name a letter after the layout chosen now, Ш for I
        return Client.HOOD.isUnbound() ? "не назначена" : letter.length() == 1 ? letter.toUpperCase() : Client.HOOD.getTranslatedKeyMessage().getString();
    }

    /** Kept apart so a dedicated server never loads client classes. */
    private static final class Client {
        private static final KeyMapping OPEN = new KeyMapping("key.minecommunism.open", KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.minecommunism");

        private static final KeyMapping HOOD = new KeyMapping("key.minecommunism.hood", KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_I, "key.categories.minecommunism");

        static void init() {
            ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, SPEC);
            FMLJavaModLoadingContext.get().getModEventBus().addListener((RegisterKeyMappingsEvent e) -> { e.register(OPEN); e.register(HOOD); });
            Net.onAnswer = Api::answered;
            Net.onChanged = v -> Store.get().changed(v);
            Net.onCapes = Cape::fetch;
            Net.onBorders = MapBorders::fetch;
            FMLJavaModLoadingContext.get().getModEventBus().addListener(Cape::layers);
            MinecraftForge.EVENT_BUS.addListener(Cape::before);
            MinecraftForge.EVENT_BUS.addListener(Cape::name);
            MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> Store.get().joined());
            MinecraftForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> Store.get().left());
            MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent e) -> {
                if (e.phase != TickEvent.Phase.END) return;
                Store.get().tick();
                while (OPEN.consumeClick()) Minecraft.getInstance().setScreen(new ChecklistScreen(OPEN));
                while (HOOD.consumeClick()) Cape.hood();
            });
        }
    }
}
