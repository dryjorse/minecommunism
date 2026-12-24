package com.minecolonies.api.colony.workorders;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

public interface IWorkOrderView {
    int getID();
    int getTargetLevel();
    WorkOrderType getWorkOrderType();
    BlockPos getLocation();
    /** the hut of the builder who took it */
    BlockPos getClaimedBy();
    int getPriority();
    Component getDisplayName();
}
