package com.minecolonies.core.colony.buildings.modules;

import com.minecolonies.api.colony.buildings.modules.ICraftingBuildingModule;
import com.minecolonies.api.colony.requestsystem.token.IToken;

public abstract class AbstractCraftingBuildingModule implements ICraftingBuildingModule {
    public void handleRecipeUpdate(IToken<?> token) { throw new AssertionError(); }
}
