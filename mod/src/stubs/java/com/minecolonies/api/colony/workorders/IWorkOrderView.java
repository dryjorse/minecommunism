package com.minecolonies.api.colony.workorders;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

public interface IWorkOrderView {
    int getID();
    int getTargetLevel();
    WorkOrderType getWorkOrderType();
    BlockPos getLocation();
    Component getDisplayName();
}
