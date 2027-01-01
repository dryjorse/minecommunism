package com.minecolonies.api.colony;

import com.minecolonies.api.colony.managers.interfaces.ICitizenManager;
import com.minecolonies.api.colony.managers.interfaces.IRegisteredStructureManager;
import com.minecolonies.api.colony.permissions.IPermissions;
import com.minecolonies.api.colony.workorders.IWorkManager;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public interface IColony {
    int getID();
    int getDay();
    String getName();
    net.minecraft.core.BlockPos getCenter();
    ResourceKey<Level> getDimension();
    Level getWorld();
    IPermissions getPermissions();
    IWorkManager getWorkManager();
    IRegisteredStructureManager getServerBuildingManager();
    ICitizenManager getCitizenManager();
    net.minecraft.nbt.ListTag getColonyFlag();
    net.minecraft.ChatFormatting getTeamColonyColor();
    ColonyState getState();
    int getLoadedChunkCount();
}
