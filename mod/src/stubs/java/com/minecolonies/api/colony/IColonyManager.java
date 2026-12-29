package com.minecolonies.api.colony;

import java.util.List;

/** Only the signatures of MineColonies this mod calls, to compile against. Never packed: the real mod answers in the game. */
public interface IColonyManager {
    static IColonyManager getInstance() { throw new AssertionError(); }
    List<IColony> getAllColonies();
    void deleteColonyByDimension(int id, boolean canDestroy, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> world);
    com.minecolonies.api.crafting.IRecipeManager getRecipeManager();
}
