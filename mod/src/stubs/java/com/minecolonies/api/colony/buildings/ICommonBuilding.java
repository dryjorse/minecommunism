package com.minecolonies.api.colony.buildings;

import net.minecraft.core.BlockPos;

import java.util.List;

public interface ICommonBuilding {
    int getBuildingLevel();
    BlockPos getPosition();
    List<BlockPos> getContainers();
}
