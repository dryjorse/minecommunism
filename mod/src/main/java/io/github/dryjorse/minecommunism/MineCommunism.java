package io.github.dryjorse.minecommunism;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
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

/** The build checklist inside the game. Client only: the server does not need the mod, the data lives on the site. */
@Mod(MineCommunism.ID)
public class MineCommunism {
    public static final String ID = "minecommunism";
    public static final Logger LOG = LogUtils.getLogger();

    static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.ConfigValue<String> SITE;
    public static final ForgeConfigSpec.BooleanValue DARK;
    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        SITE = b.comment("Address of the checklist site").define("site", "https://minecommunism.onrender.com");
        DARK = b.comment("Dark window").define("dark", true);
        SPEC = b.build();
    }

    public MineCommunism() {
        if (FMLEnvironment.dist == Dist.CLIENT) Client.init();
    }

    /** The key that opens the window, as the player sees it. */
    static String key() { return Client.OPEN.getTranslatedKeyMessage().getString(); }

    /** Kept apart so a dedicated server never loads client classes. */
    private static final class Client {
        private static final KeyMapping OPEN = new KeyMapping("key.minecommunism.open", KeyConflictContext.IN_GAME,
                InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, "key.categories.minecommunism");

        static void init() {
            ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, SPEC);
            FMLJavaModLoadingContext.get().getModEventBus().addListener((RegisterKeyMappingsEvent e) -> e.register(OPEN));
            MinecraftForge.EVENT_BUS.addListener((ScreenEvent.Opening e) -> Scroll.opening(e.getNewScreen()));
            MinecraftForge.EVENT_BUS.addListener((TickEvent.ClientTickEvent e) -> {
                if (e.phase != TickEvent.Phase.END) return;
                Store.get().tick();
                while (OPEN.consumeClick()) Minecraft.getInstance().setScreen(new ChecklistScreen(OPEN));
            });
        }
    }
}
