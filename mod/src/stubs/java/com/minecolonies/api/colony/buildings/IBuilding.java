package com.minecolonies.api.colony.buildings;

import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.modules.IBuildingModuleContainer;

import java.util.Set;

public interface IBuilding extends IBuildingModuleContainer, ICommonBuilding, ISchematicProvider {
    Set<ICitizenData> getAllAssignedCitizen();
}
