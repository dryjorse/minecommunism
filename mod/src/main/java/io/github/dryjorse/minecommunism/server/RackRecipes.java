package io.github.dryjorse.minecommunism.server;

import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.token.IToken;
import com.minecolonies.api.crafting.IRecipeStorage;
import com.minecolonies.core.colony.buildings.modules.AbstractCraftingBuildingModule;
import io.github.dryjorse.minecommunism.MineCommunism;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * Workshops of MineColonies that were taught the rack never got an order for it. Drawing a rack, Domum Ornamentum puts an empty
 * «textureData» on it, the teaching window sends the rack with that mark, and for MineColonies it is not the rack a builder asks for.
 * This takes the mark off. Only racks: a decorated block may be asked for with an empty mark, too.
 */
final class RackRecipes {
    private static final ResourceLocation RACK = new ResourceLocation("minecolonies", "blockminecoloniesrack");
    private static final String MARK = "textureData";

    private RackRecipes() {}

    static void clean() {
        Map<IToken<?>, IRecipeStorage> all = IColonyManager.getInstance().getRecipeManager().getRecipes();
        Map<IToken<?>, IToken<?>> cleaned = new HashMap<>();
        for (Map.Entry<IToken<?>, IRecipeStorage> e : all.entrySet()) if (unmark(e.getValue().getPrimaryOutput())) cleaned.put(e.getKey(), e.getKey());
        if (cleaned.isEmpty()) return;
        // taught once more, it is now the same recipe twice. MineColonies loads only the first of them again: everyone is to hold that one
        cleaned.replaceAll((token, same) -> {
            IRecipeStorage r = all.get(token);
            for (Map.Entry<IToken<?>, IRecipeStorage> e : all.entrySet()) if (e.getValue().equals(r)) return e.getKey();
            return token;
        });
        for (IColony c : IColonyManager.getInstance().getAllColonies())
            for (IBuilding b : c.getServerBuildingManager().getBuildings().values())
                for (AbstractCraftingBuildingModule m : b.getModulesByType(AbstractCraftingBuildingModule.class)) cleaned.forEach((token, first) -> {
                    if (!m.getRecipes().contains(token)) return;
                    if (!token.equals(first)) { if (m.getRecipes().contains(first)) m.removeRecipe(token); else m.replaceRecipe(token, first); }
                    m.markDirty();
                    // orders that wait for someone who can make a rack
                    if (!b.getAllAssignedCitizen().isEmpty()) m.handleRecipeUpdate(first);
                    MineCommunism.LOG.info("The workshop at {} of colony {} can take orders for racks now", b.getPosition().toShortString(), c.getID());
                });
    }

    private static boolean unmark(ItemStack s) {
        CompoundTag mark = s == null || s.isEmpty() ? null : s.getTagElement(MARK);
        if (mark == null || !mark.isEmpty() || !RACK.equals(BuiltInRegistries.ITEM.getKey(s.getItem()))) return false;
        s.removeTagKey(MARK);
        return true;
    }
}
