package com.minecolonies.core.colony.buildings.moduleviews;

import com.minecolonies.api.colony.buildings.modules.IBuildingModuleView;
import com.minecolonies.core.colony.buildings.utils.BuildingBuilderResource;

import java.util.Map;

public class BuildingResourcesModuleView implements IBuildingModuleView {
    public int getWorkOrderId() { throw new AssertionError(); }
    public int getProgress() { throw new AssertionError(); }
    public Map<String, BuildingBuilderResource> getResources() { throw new AssertionError(); }
}
