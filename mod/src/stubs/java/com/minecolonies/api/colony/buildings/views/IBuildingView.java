package com.minecolonies.api.colony.buildings.views;

import com.minecolonies.api.colony.buildings.modules.IBuildingModuleView;
import net.minecraft.core.BlockPos;

public interface IBuildingView {
    BlockPos getPosition();
    int getBuildingLevel();
    <T extends IBuildingModuleView> T getModuleViewByType(Class<T> type);
}
