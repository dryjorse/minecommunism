package com.minecolonies.api.colony.buildings;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Tuple;

public interface ISchematicProvider { Tuple<BlockPos, BlockPos> getCorners(); }
