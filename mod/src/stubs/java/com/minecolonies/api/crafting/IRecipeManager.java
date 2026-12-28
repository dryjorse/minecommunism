package com.minecolonies.api.crafting;

import com.google.common.collect.ImmutableMap;
import com.minecolonies.api.colony.requestsystem.token.IToken;

public interface IRecipeManager { ImmutableMap<IToken<?>, IRecipeStorage> getRecipes(); }
