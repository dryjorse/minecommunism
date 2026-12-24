package com.minecolonies.core.colony.buildings;

import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.workorders.IBuilderWorkOrder;

public abstract class AbstractBuildingStructureBuilder implements IBuilding { public IBuilderWorkOrder getWorkOrder() { throw new AssertionError(); } }
