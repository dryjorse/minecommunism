package com.minecolonies.api.colony.managers.interfaces;

import com.minecolonies.api.colony.buildings.ICommonBuilding;
import net.minecraft.core.BlockPos;

import java.util.Map;

public interface ICommonRegisteredStructureManager<B extends ICommonBuilding, T> { Map<BlockPos, B> getBuildings(); }
