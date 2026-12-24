package com.minecolonies.api.colony.managers.interfaces.views;

import net.minecraft.core.BlockPos;

import java.util.Map;

public interface IRegisteredStructureManagerView {
    /** the values are IBuildingView */
    Map<BlockPos, ?> getBuildings();
}
