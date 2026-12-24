package com.minecolonies.api.colony;

import com.minecolonies.api.colony.managers.interfaces.IRegisteredStructureManager;
import com.minecolonies.api.colony.permissions.IPermissions;
import com.minecolonies.api.colony.workorders.IWorkManager;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public interface IColony {
    int getID();
    String getName();
    ResourceKey<Level> getDimension();
    Level getWorld();
    IPermissions getPermissions();
    IWorkManager getWorkManager();
    IRegisteredStructureManager getServerBuildingManager();
}
