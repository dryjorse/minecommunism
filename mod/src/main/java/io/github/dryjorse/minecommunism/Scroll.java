package io.github.dryjorse.minecommunism;

import com.ldtteam.blockui.BOScreen;
import com.minecolonies.core.client.gui.WindowResourceList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

/** MineColonies' resource scroll: when its window opens, the builder's list goes to the site. */
final class Scroll {
    private Scroll() {}

    /** The hut a scroll is bound to. */
    record Target(int colony, BlockPos hut) {}

    private static boolean broken;

    static void opening(Screen screen) {
        if (broken || screen == null || !ModList.get().isLoaded("minecolonies")) return;
        try {
            if (!Reader.isList(screen)) return;
            Target t = held();
            if (t != null) Store.get().scroll(t);
        } catch (LinkageError e) {
            broken = true;
            MineCommunism.LOG.warn("Cannot follow the resource scroll of MineColonies", e);
        }
    }

    private static Target held() {
        var player = Minecraft.getInstance().player;
        if (player == null) return null;
        for (InteractionHand h : InteractionHand.values()) {
            ItemStack s = player.getItemInHand(h);
            var id = ForgeRegistries.ITEMS.getKey(s.getItem());
            CompoundTag tag = s.getTag();
            if (id == null || !id.toString().equals("minecolonies:resourcescroll") || tag == null || !tag.contains("builder")) continue;
            CompoundTag p = tag.getCompound("builder");
            return new Target(tag.getInt("colony"), new BlockPos(p.getInt("x"), p.getInt("y"), p.getInt("z")));
        }
        return null;
    }

    static void say(String text) {
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(Component.literal("§a[Чек-лист]§r " + text), false);
    }

    /** Kept apart so MineColonies' classes are touched only when it is installed. */
    private static final class Reader {
        static boolean isList(Screen s) { return s instanceof BOScreen b && b.getWindow() instanceof WindowResourceList; }
    }
}
