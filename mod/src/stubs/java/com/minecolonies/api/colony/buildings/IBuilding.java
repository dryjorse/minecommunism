package com.minecolonies.api.colony.buildings;

import com.google.common.collect.ImmutableCollection;
import com.minecolonies.api.colony.ICitizenData;
import com.minecolonies.api.colony.buildings.registry.BuildingEntry;
import com.minecolonies.api.colony.modules.IBuildingModuleContainer;
import com.minecolonies.api.colony.requestsystem.resolver.IRequestResolver;

import java.util.Set;

public interface IBuilding extends IBuildingModuleContainer, ICommonBuilding, ISchematicProvider {
    Set<ICitizenData> getAllAssignedCitizen();
    ImmutableCollection<IRequestResolver<?>> getResolvers();
    BuildingEntry getBuildingType();
}
