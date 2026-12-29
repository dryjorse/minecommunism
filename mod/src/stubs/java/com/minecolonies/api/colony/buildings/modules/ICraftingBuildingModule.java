package com.minecolonies.api.colony.buildings.modules;

import com.minecolonies.api.colony.requestsystem.token.IToken;

public interface ICraftingBuildingModule extends IBuildingModule {
    java.util.List<IToken<?>> getRecipes();
    void replaceRecipe(IToken<?> old, IToken<?> now);
    void removeRecipe(IToken<?> token);
    boolean isDisabled(IToken<?> token);
}
