package com.minecolonies.core.colony.buildings.modules;

import com.minecolonies.api.colony.buildings.modules.IBuildingModule;
import com.minecolonies.core.colony.buildings.utils.BuildingBuilderResource;
import net.minecraft.network.FriendlyByteBuf;

import java.util.Map;

public class BuildingResourcesModule implements IBuildingModule {
    public Map<String, BuildingBuilderResource> getNeededResources() { throw new AssertionError(); }
    public void serializeToView(FriendlyByteBuf buf) { throw new AssertionError(); }
}
