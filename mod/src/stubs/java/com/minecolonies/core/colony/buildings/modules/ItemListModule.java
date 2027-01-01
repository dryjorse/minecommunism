package com.minecolonies.core.colony.buildings.modules;

import com.minecolonies.api.colony.buildings.modules.IBuildingModule;
import com.minecolonies.api.crafting.ItemStorage;

public class ItemListModule implements IBuildingModule {
    public String getId() { throw new AssertionError(); }
    public com.google.common.collect.ImmutableList<ItemStorage> getList() { throw new AssertionError(); }
}
