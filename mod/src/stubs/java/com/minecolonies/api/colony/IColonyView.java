package com.minecolonies.api.colony;

import com.minecolonies.api.colony.permissions.ColonyPlayer;
import com.minecolonies.api.colony.permissions.IPermissions;
import com.minecolonies.api.colony.managers.interfaces.views.IRegisteredStructureManagerView;
import com.minecolonies.api.colony.workorders.IWorkOrderView;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

public interface IColonyView {
    int getID();
    String getName();
    ResourceKey<Level> getDimension();
    Map<UUID, ColonyPlayer> getPlayers();
    IPermissions getPermissions();
    boolean isCoordInColony(Level level, BlockPos pos);
    IRegisteredStructureManagerView getClientBuildingManager();
    Collection<IWorkOrderView> getWorkOrders();
    IWorkOrderView getWorkOrder(int id);
}
